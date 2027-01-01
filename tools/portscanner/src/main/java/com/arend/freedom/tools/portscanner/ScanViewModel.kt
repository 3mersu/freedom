package com.arend.freedom.tools.portscanner

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arend.freedom.core.termux.Termux
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Phase { IDLE, RESOLVING, SCANNING, DONE, STOPPED, HOST_NOT_FOUND }

/** Everything the screen shows about a scan. The progress and the log are both derived from this. */
data class ScanState(
    val id: Int = 0,
    val phase: Phase = Phase.IDLE,
    val host: String = "",
    val ip: String = "",
    val protocol: Protocol = Protocol.TCP,
    val total: Int = 0,
    val done: Int = 0,
    val lastPort: Int = 0,
    /** Open ports, in the order they were found. */
    val open: List<Int> = emptyList(),
    val closed: Int = 0,
    val noResponse: Int = 0,
    val unreachable: Int = 0,
    val elapsedMs: Long = 0,
) {
    val running: Boolean get() = phase == Phase.RESOLVING || phase == Phase.SCANNING

    fun plus(port: Int, result: PortState): ScanState = copy(
        done = done + 1,
        lastPort = port,
        open = if (result == PortState.OPEN) open + port else open,
        closed = if (result == PortState.CLOSED) closed + 1 else closed,
        noResponse = if (result == PortState.NO_RESPONSE) noResponse + 1 else noResponse,
        unreachable = if (result == PortState.UNREACHABLE) unreachable + 1 else unreachable,
    )
}

/** Where the Termux/nmap backend stands, so the screen knows what to show and offer. */
enum class TermuxStatus { UNKNOWN, CHECKING, NEEDS_APP, NEEDS_PERMISSION, NEEDS_SETUP, NEEDS_PKG, INSTALLING, READY }

data class TermuxUi(val status: TermuxStatus = TermuxStatus.UNKNOWN)

/** Owns the running scan, so rotating the screen doesn't interrupt it. */
class ScanViewModel : ViewModel() {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private val _termux = MutableStateFlow(TermuxUi())
    val termux: StateFlow<TermuxUi> = _termux.asStateFlow()

    private var job: Job? = null
    private var startedAt = 0L

    // --- Built-in Kotlin socket scan (no Termux) ------------------------------------------------

    fun start(host: String, ports: List<Int>, protocol: Protocol, concurrency: Int, timeoutMs: Int) {
        if (_state.value.running) return
        val id = _state.value.id + 1
        startedAt = SystemClock.elapsedRealtime()
        _state.value = ScanState(id, Phase.RESOLVING, host, protocol = protocol, total = ports.size)
        job = viewModelScope.launch(Dispatchers.IO) {
            val address = try {
                InetAddress.getByName(host)
            } catch (_: UnknownHostException) {
                return@launch update(id) { it.copy(phase = Phase.HOST_NOT_FOUND) }
            }
            update(id) { it.copy(phase = Phase.SCANNING, ip = address.hostAddress.orEmpty()) }
            PortScanner.scan(address, ports, protocol, concurrency, timeoutMs) { port, result ->
                update(id) { it.plus(port, result) }
            }
            update(id) { it.copy(phase = Phase.DONE, elapsedMs = elapsed()) }
        }
    }

    fun stop() {
        update(_state.value.id) { it.copy(phase = Phase.STOPPED, elapsedMs = elapsed()) }
        job?.cancel()
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - startedAt

    /** Ignores late results from a scan that was already stopped or replaced. */
    private fun update(id: Int, change: (ScanState) -> ScanState) =
        _state.update { if (it.id == id && it.running) change(it) else it }

    // --- Termux / nmap backend ------------------------------------------------------------------

    /**
     * Recomputes how ready the Termux backend is. Fast checks (app + permission) run inline;
     * whether the package is installed needs a Termux round-trip, so that runs in the background.
     */
    fun refreshTermux(context: Context) {
        val app = context.applicationContext
        when {
            !Termux.isInstalled(app) -> _termux.value = TermuxUi(TermuxStatus.NEEDS_APP)
            !Termux.hasPermission(app) -> _termux.value = TermuxUi(TermuxStatus.NEEDS_PERMISSION)
            else -> {
                _termux.value = TermuxUi(TermuxStatus.CHECKING)
                viewModelScope.launch(Dispatchers.IO) {
                    val out = Termux.run(app, Termux.Scripts.has(Nmap.BINARY))
                    _termux.value = TermuxUi(
                        when {
                            !out.reached -> TermuxStatus.NEEDS_APP
                            // Reachable but refused: usually allow-external-apps is off.
                            out.error != null -> TermuxStatus.NEEDS_SETUP
                            out.stdout.trim() == "ok" -> TermuxStatus.READY
                            else -> TermuxStatus.NEEDS_PKG
                        },
                    )
                }
            }
        }
    }

    /** Installs nmap in Termux (the user has already consented), then re-checks readiness. */
    fun installPackage(context: Context) {
        val app = context.applicationContext
        if (_termux.value.status == TermuxStatus.INSTALLING) return
        _termux.value = TermuxUi(TermuxStatus.INSTALLING)
        viewModelScope.launch(Dispatchers.IO) {
            Termux.run(app, Termux.Scripts.install(Nmap.PACKAGE))
            refreshTermux(app)
        }
    }

    /** Starts an nmap scan through the foreground service; output arrives via [NmapScanHub]. */
    fun startNmap(context: Context, host: String, ports: String, protocol: Protocol) {
        NmapScanService.start(context.applicationContext, host, Nmap.command(host, ports, protocol))
    }

    fun stopNmap(context: Context) = NmapScanService.stop(context.applicationContext)
}
