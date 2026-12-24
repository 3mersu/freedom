package com.arend.freedom.tools.portscanner

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

/** Owns the running scan, so rotating the screen doesn't interrupt it. */
class ScanViewModel : ViewModel() {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var job: Job? = null
    private var startedAt = 0L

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
}
