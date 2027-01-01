package com.arend.freedom.tools.portscanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class NmapPhase { IDLE, RUNNING, DONE, STOPPED, FAILED }

/** Everything the screen shows about an nmap (Termux) scan. */
data class NmapState(
    val phase: NmapPhase = NmapPhase.IDLE,
    val host: String = "",
    val command: String = "",
    val rows: List<Nmap.Row> = emptyList(),
    /** Raw nmap output, shown so the user sees NSE notes and warnings too. */
    val output: String = "",
    val error: String? = null,
    val elapsedMs: Long = 0,
) {
    val running: Boolean get() = phase == NmapPhase.RUNNING
}

/**
 * Shared state for the Termux/nmap scan. The [NmapScanService] runs the scan off the main process's
 * UI and writes here; the screen only reads it. A singleton so the foreground service and the
 * activity see the same scan even across rotation or a trip to another app.
 */
object NmapScanHub {
    private val _state = MutableStateFlow(NmapState())
    val state: StateFlow<NmapState> = _state.asStateFlow()

    fun start(host: String, command: String) {
        _state.value = NmapState(phase = NmapPhase.RUNNING, host = host, command = command)
    }

    fun update(change: (NmapState) -> NmapState) = _state.update(change)

    fun clear() {
        _state.value = NmapState()
    }
}
