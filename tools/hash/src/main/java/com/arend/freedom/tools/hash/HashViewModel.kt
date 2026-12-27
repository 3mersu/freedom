package com.arend.freedom.tools.hash

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { TEXT, IDENTIFY, FILE }

sealed interface FileState {
    data object None : FileState
    /** [size] is null when the app that gave the file does not say it. */
    data class Reading(val name: String, val size: Long?, val read: Long) : FileState
    data class Failed(val name: String) : FileState
    data class Done(val name: String, val size: Long, val results: Map<String, String>) : FileState
}

sealed interface BcryptState {
    data object None : BcryptState
    data object Working : BcryptState
    data class Hash(val value: String) : BcryptState
    data class Checked(val ok: Boolean) : BcryptState
}

/**
 * What is on the screen. It is not saved state on purpose: Android would write passwords typed here
 * to disk, and a long text would exceed the size limit of saved state and crash the app.
 */
class HashViewModel(app: Application) : AndroidViewModel(app) {
    var mode by mutableStateOf(Mode.TEXT)
    var text by mutableStateOf("")
        private set
    var textExpected by mutableStateOf("")
        private set
    var cost by mutableStateOf("10")
    var pasted by mutableStateOf("")
    var fileExpected by mutableStateOf("")
    var file by mutableStateOf<FileState>(FileState.None)
        private set
    var bcrypt by mutableStateOf<BcryptState>(BcryptState.None)
        private set

    private var fileJob: Job? = null
    private var bcryptJob: Job? = null

    fun changeText(value: String) {
        text = value
        resetBcrypt()
    }

    fun changeTextExpected(value: String) {
        textExpected = value
        // A generated bcrypt still belongs to the text.
        if (bcrypt !is BcryptState.Hash) resetBcrypt()
    }

    /** A result must never stay next to a text it does not belong to. */
    private fun resetBcrypt() {
        bcryptJob?.cancel()
        bcrypt = BcryptState.None
    }

    fun makeBcrypt(cost: Int) {
        val input = text
        runBcrypt { BcryptState.Hash(Bcrypt.hash(input, cost)) }
    }

    fun checkBcrypt() {
        val input = text
        val hash = textExpected
        runBcrypt { BcryptState.Checked(Bcrypt.verify(input, hash)) }
    }

    private fun runBcrypt(work: () -> BcryptState) {
        bcryptJob?.cancel()
        bcrypt = BcryptState.Working
        bcryptJob = viewModelScope.launch { bcrypt = withContext(Dispatchers.Default) { work() } }
    }

    fun open(uri: Uri) {
        fileJob?.cancel()
        file = FileState.Reading(uri.lastPathSegment.orEmpty(), null, 0)
        fileJob = viewModelScope.launch {
            val (name, size) = withContext(Dispatchers.IO) { describe(uri) }
            file = FileState.Reading(name, size, 0)
            file = withContext(Dispatchers.IO) {
                try {
                    var total = 0L
                    var shown = 0L
                    val input = checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri))
                    val results = Hashes.ofStream(input) { read ->
                        ensureActive()
                        total = read
                        if (read - shown >= PROGRESS_STEP) {
                            shown = read
                            launch(Dispatchers.Main) { if (file is FileState.Reading) file = FileState.Reading(name, size, read) }
                        }
                    }
                    FileState.Done(name, total, results)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Files come from any app: it may be gone, denied or broken halfway.
                    FileState.Failed(name)
                }
            }
        }
    }

    private fun describe(uri: Uri): Pair<String, Long?> {
        val fallback = uri.lastPathSegment.orEmpty()
        return try {
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            getApplication<Application>().contentResolver.query(uri, columns, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val name = c.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(c::getString) ?: fallback
                name to c.getColumnIndex(columns[1]).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)
            } ?: (fallback to null)
        } catch (_: Exception) {
            fallback to null
        }
    }

    private companion object {
        const val PROGRESS_STEP = 4L * 1024 * 1024
    }
}
