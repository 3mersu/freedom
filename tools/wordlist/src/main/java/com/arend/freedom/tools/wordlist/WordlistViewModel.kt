package com.arend.freedom.tools.wordlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arend.freedom.core.FreedomStorage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class GenPhase { IDLE, GENERATING, DONE, STOPPED, ERROR }

/** Everything the screen shows about a generation run. */
data class GenState(
    val phase: GenPhase = GenPhase.IDLE,
    /** Lines written so far (deduped by the engine). */
    val produced: Long = 0,
    /** Estimated total; -1 means "too big to count", 0 means unknown. */
    val estimated: Long = 0,
    /** First lines of the result, shown as a live preview. */
    val preview: List<String> = emptyList(),
    /** Absolute path of the saved file once something was written. */
    val savedPath: String = "",
    /** Human message for the ERROR phase. */
    val error: String = "",
    /** True when the error is specifically "no storage access", so the UI can offer to grant it. */
    val needsStorage: Boolean = false,
) {
    val running: Boolean get() = phase == GenPhase.GENERATING
}

/**
 * Owns the running generation so rotating the screen doesn't interrupt it. The sequence is
 * consumed on [Dispatchers.IO] and streamed straight to a file, with the line count published
 * through a [StateFlow] a few times a second — never blocking the UI thread (the bug the old
 * Bruteforce had, where progress sat at 0, came from doing the work on the main thread).
 */
class WordlistViewModel : ViewModel() {
    private val _state = MutableStateFlow(GenState())
    val state: StateFlow<GenState> = _state.asStateFlow()

    private var job: Job? = null

    /** Folder where generated wordlists are saved, ready for the Bruteforce tool's picker. */
    private val outputDir: File get() = File(FreedomStorage.root, "wordlists")

    /** Quick, synchronous-ish preview: the first [limit] lines plus an estimated total. */
    fun preview(estimate: Long, limit: Int = 15, source: () -> Sequence<String>) {
        if (_state.value.running) return
        viewModelScope.launch(Dispatchers.Default) {
            val lines = ArrayList<String>(limit)
            val it = source().iterator()
            while (lines.size < limit && it.hasNext()) lines.add(it.next())
            _state.update { it.copy(phase = GenPhase.IDLE, preview = lines, estimated = estimate, produced = 0, error = "", savedPath = "") }
        }
    }

    /**
     * Streams every line of [source] into Freedom/wordlists/[fileName].txt, counting as it goes.
     * Stops cleanly when [stop] is called, keeping whatever was written so far.
     */
    fun generate(fileName: String, estimate: Long, source: () -> Sequence<String>) {
        if (_state.value.running) return
        if (!FreedomStorage.hasAccess()) {
            _state.update { it.copy(phase = GenPhase.ERROR, needsStorage = true, error = "") }
            return
        }
        _state.update { it.copy(phase = GenPhase.GENERATING, produced = 0, estimated = estimate, error = "", needsStorage = false, savedPath = "") }

        job = viewModelScope.launch(Dispatchers.IO) {
            val safe = sanitize(fileName)
            val file = File(outputDir, "$safe.txt")
            var count = 0L
            val result = runCatching {
                outputDir.mkdirs()
                file.bufferedWriter().use { w ->
                    for (line in source()) {
                        ensureActive() // throws if the job was cancelled by stop()
                        w.write(line)
                        w.write("\n")
                        count++
                        // Publish progress a little at a time; cheap and keeps the UI live.
                        if (count % 2000L == 0L) _state.update { it.copy(produced = count) }
                    }
                }
            }
            val stopped = !isActive
            _state.update {
                when {
                    result.isSuccess -> it.copy(phase = GenPhase.DONE, produced = count, savedPath = file.absolutePath)
                    stopped -> it.copy(phase = GenPhase.STOPPED, produced = count, savedPath = file.absolutePath)
                    else -> it.copy(
                        phase = GenPhase.ERROR,
                        produced = count,
                        savedPath = if (count > 0) file.absolutePath else "",
                        error = result.exceptionOrNull()?.message ?: "",
                    )
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    /** Clears any error so the user can try again (e.g. after granting storage access). */
    fun clearError() {
        if (_state.value.phase == GenPhase.ERROR) _state.update { it.copy(phase = GenPhase.IDLE, error = "", needsStorage = false) }
    }

    override fun onCleared() {
        job?.cancel()
        super.onCleared()
    }

    private fun sanitize(name: String): String {
        val base = name.trim().ifEmpty { "wordlist" }
            .map { if (it.isLetterOrDigit() || it in "._-") it else '_' }
            .joinToString("")
            .trim('.', '_', '-')
        return base.ifEmpty { "wordlist" }.take(64)
    }
}
