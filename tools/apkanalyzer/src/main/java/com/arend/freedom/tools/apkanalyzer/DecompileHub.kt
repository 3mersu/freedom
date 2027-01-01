package com.arend.freedom.tools.apkanalyzer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DecompilePhase { IDLE, RUNNING, DONE, STOPPED, FAILED }

/** Everything the screen shows about a Termux decompile/diff run. */
data class DecompileState(
    val phase: DecompilePhase = DecompilePhase.IDLE,
    /** What is running, e.g. "jadx" / "apktool" / "diff", shown in the status line. */
    val label: String = "",
    /** Raw Termux output (tool log + summary). */
    val output: String = "",
    val error: String? = null,
    val elapsedMs: Long = 0,
) {
    val running: Boolean get() = phase == DecompilePhase.RUNNING
}

/**
 * Shared state for the Termux decompile. The [DecompileService] runs the command off the UI process
 * and writes here; the screen only reads it. A singleton so the foreground service and the activity
 * see the same run across rotation or a trip to another app. Mirrors the Port Scanner's scan hub.
 */
object DecompileHub {
    private val _state = MutableStateFlow(DecompileState())
    val state: StateFlow<DecompileState> = _state.asStateFlow()

    fun start(label: String) {
        _state.value = DecompileState(phase = DecompilePhase.RUNNING, label = label)
    }

    fun update(change: (DecompileState) -> DecompileState) = _state.update(change)

    fun clear() {
        _state.value = DecompileState()
    }
}
