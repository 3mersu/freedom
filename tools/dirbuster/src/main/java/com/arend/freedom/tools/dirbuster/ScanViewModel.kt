package com.arend.freedom.tools.dirbuster

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Phase { IDLE, SCANNING, DONE, STOPPED, BAD_URL }

/** One path worth showing: it answered with something other than "not found". */
data class Finding(val path: String, val url: String, val code: Int, val location: String?)

/** Everything the screen shows about a scan. The progress and the list are both derived from this. */
data class ScanState(
    val id: Int = 0,
    val phase: Phase = Phase.IDLE,
    val base: String = "",
    val total: Int = 0,
    val done: Int = 0,
    val lastPath: String = "",
    /** Interesting paths, in the order they were found. */
    val findings: List<Finding> = emptyList(),
    val missing: Int = 0,
    val errors: Int = 0,
    val elapsedMs: Long = 0,
) {
    val running: Boolean get() = phase == Phase.SCANNING

    fun plus(probe: Probe, base: String): ScanState = copy(
        done = done + 1,
        lastPath = probe.path,
        findings = if (Paths.isFinding(probe.code)) {
            findings + Finding(probe.path, Paths.joinUrl(base, probe.path), probe.code, probe.location)
        } else {
            findings
        },
        missing = if (Paths.classify(probe.code) == Hit.MISSING) missing + 1 else missing,
        errors = if (Paths.classify(probe.code) == Hit.ERROR) errors + 1 else errors,
    )
}

/** Owns the running scan, so rotating the screen doesn't interrupt it. */
class ScanViewModel : ViewModel() {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var job: Job? = null
    private var startedAt = 0L

    fun start(rawBase: String, paths: List<String>, userAgent: String, concurrency: Int, timeoutMs: Int) {
        if (_state.value.running) return
        val id = _state.value.id + 1
        val base = Paths.cleanBase(rawBase)
        if (base == null || paths.isEmpty()) {
            _state.value = ScanState(id, Phase.BAD_URL)
            return
        }
        startedAt = SystemClock.elapsedRealtime()
        _state.value = ScanState(id, Phase.SCANNING, base, total = paths.size)
        job = viewModelScope.launch(Dispatchers.IO) {
            DirBuster.scan(base, paths, userAgent, concurrency, timeoutMs) { probe ->
                update(id) { it.plus(probe, base) }
            }
            finish(id, Phase.DONE)
        }
    }

    fun stop() {
        update(_state.value.id) { it.copy(phase = Phase.STOPPED, elapsedMs = elapsed()) }
        job?.cancel()
    }

    private fun finish(id: Int, phase: Phase) =
        _state.update { if (it.id == id && it.running) it.copy(phase = phase, elapsedMs = elapsed()) else it }

    private fun elapsed() = SystemClock.elapsedRealtime() - startedAt

    /** Ignores late results from a scan that was already stopped or replaced. */
    private fun update(id: Int, change: (ScanState) -> ScanState) =
        _state.update { if (it.id == id && it.running) change(it) else it }
}
