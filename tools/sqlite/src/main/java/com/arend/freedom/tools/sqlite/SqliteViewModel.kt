package com.arend.freedom.tools.sqlite

import android.app.Application
import android.net.Uri
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

enum class Problem { NOT_SQLITE, NO_SPACE, UNREADABLE, BROKEN }

enum class Notice { SAVED, COPY_SAVED, SAVE_DENIED, SAVE_FAILED }

sealed interface FileState {
    data object None : FileState
    data class Copying(val name: String, val read: Long, val size: Long?) : FileState
    data class Failed(val problem: Problem, val detail: String = "") : FileState

    /**
     * [original] is the chosen file. [separate] means that the database uses a "-wal" file, so its original
     * can't be replaced alone: a leftover "-wal" would be mixed into the new content and corrupt it.
     */
    data class Open(
        val name: String,
        val size: Long,
        val original: Uri,
        val separate: Boolean,
        val hasWal: Boolean,
        val entries: List<Entry>,
        val writable: Boolean = false,
        val unsaved: Boolean = false,
    ) : FileState
}

/** Rows of [query], a page at a time. [total] comes later, because counting a big table is slow. */
data class Rows(
    val query: String,
    val page: Page? = null,
    val total: Long? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

data class TableState(val entry: Entry, val structure: Structure? = null, val rows: Rows)

sealed interface SqlState {
    data object None : SqlState
    /** A change can't be stopped halfway: Android has no way to interrupt it. */
    data class Running(val canStop: Boolean) : SqlState
    data class Failed(val reason: SqlFailure, val detail: String = "") : SqlState
    /** [rows] is the result of the last statement that gives rows. */
    data class Done(val changed: Int?, val statements: Int, val rows: Rows?, val pages: Boolean) : SqlState
}

enum class SqlFailure { SQLITE, READ_ONLY, TRANSACTION }

/** [complete] is false when the full values couldn't be read, and what is shown was cut. */
data class RowState(val columns: List<String>, val cells: List<Cell>, val number: Long, val complete: Boolean)

/**
 * The open database. The chosen file is never opened directly: it is copied to the app's private folder,
 * because Android's SQLite needs a real path and because this way nothing done here can damage the original.
 */
class SqliteViewModel(app: Application) : AndroidViewModel(app) {
    var file by mutableStateOf<FileState>(FileState.None)
        private set
    var table by mutableStateOf<TableState?>(null)
        private set
    var sql by mutableStateOf("")
    var result by mutableStateOf<SqlState>(SqlState.None)
        private set
    var row by mutableStateOf<RowState?>(null)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set
    /** Saving, or changing between reading and writing. */
    var busy by mutableStateOf(false)
        private set

    private val resolver = app.contentResolver
    /** Everything that touches the copy runs here, one at a time. */
    private val worker = Executors.newSingleThreadExecutor()
    private val root = File(app.noBackupFilesDir, "work")
    private val folder = File(root, System.nanoTime().toString())
    private val copy = File(folder, "copy.db")
    private var database: Database? = null

    private var fileJob: Job? = null
    private var tableJob: Job? = null
    private var sqlJob: Job? = null
    private var rowJob: Job? = null

    init {
        // Copies left behind when Android closed the app.
        if (!cleaned) root.listFiles().orEmpty().let { old -> worker.execute { old.forEach { it.deleteRecursively() } } }
        cleaned = true
    }

    override fun onCleared() {
        worker.execute {
            closeDatabase()
            folder.deleteRecursively()
        }
        worker.shutdown()
    }

    /** Runs [block] on the worker. Cancelling the coroutine interrupts the query. */
    private suspend fun <T> work(block: (CancellationSignal) -> T): T = suspendCancellableCoroutine { waiting ->
        val signal = CancellationSignal()
        waiting.invokeOnCancellation { signal.cancel() }
        worker.execute { if (waiting.isActive) waiting.resumeWith(runCatching { block(signal) }) }
    }

    // ---------------- File ----------------

    fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        listOf(fileJob, tableJob, sqlJob, rowJob).forEach { it?.cancel() }
        table = null
        row = null
        result = SqlState.None
        notice = null
        busy = false
        file = FileState.Copying("", 0, null)
        fileJob = viewModelScope.launch {
            file = try {
                work { load(uris, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Refused) {
                FileState.Failed(e.problem)
            } catch (e: Exception) {
                // SQLite refused it: broken, or made with something this phone doesn't have.
                FileState.Failed(Problem.BROKEN, Sql.reason(e.message))
            }
        }
    }

    private class Refused(val problem: Problem) : Exception()

    private fun load(uris: List<Uri>, signal: CancellationSignal): FileState {
        closeDatabase()
        folder.deleteRecursively()
        folder.mkdirs()
        val heads = uris.associateWith { uri -> reading { source(uri).use(::head) } }
        val main = uris.firstOrNull { Part.of(heads.getValue(it)) == Part.DATABASE } ?: throw Refused(Problem.NOT_SQLITE)
        val wal = uris.firstOrNull { Part.of(heads.getValue(it)) == Part.WAL }
        val (name, size) = describe(main)
        if (size != null && folder.usableSpace < size + SPARE) throw Refused(Problem.NO_SPACE)

        copyIn(main, copy, signal) { show(FileState.Copying(name, it, size)) }
        if (wal != null) copyIn(wal, File("$copy-wal"), signal) {}
        val opened = Database(copy, writable = false)
        database = opened
        return FileState.Open(
            name = name, size = copy.length(), original = main, separate = wal != null || Part.usesWal(heads.getValue(main)),
            hasWal = wal != null, entries = opened.entries(),
        )
    }

    private fun show(progress: FileState.Copying) {
        viewModelScope.launch { if (file is FileState.Copying) file = progress }
    }

    private fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: android.os.OperationCanceledException) {
        throw e
    } catch (_: Exception) {
        // Files come from any app: it may be gone, denied or broken halfway.
        throw Refused(if (folder.usableSpace < SPARE) Problem.NO_SPACE else Problem.UNREADABLE)
    }

    private fun source(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException()

    private fun head(input: InputStream): ByteArray {
        val bytes = ByteArray(Part.HEAD)
        var got = 0
        while (got < bytes.size) {
            val n = input.read(bytes, got, bytes.size - got)
            if (n < 0) break
            got += n
        }
        return bytes.copyOf(got)
    }

    private fun copyIn(uri: Uri, to: File, signal: CancellationSignal, onRead: (Long) -> Unit) = reading {
        source(uri).use { input -> to.outputStream().use { pump(input, it, signal, onRead) } }
    }

    private fun pump(input: InputStream, output: OutputStream, signal: CancellationSignal?, onRead: (Long) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var shown = 0L
        while (true) {
            signal?.throwIfCanceled()
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
            total += n
            if (total - shown >= PROGRESS_STEP) {
                shown = total
                onRead(total)
            }
        }
    }

    private fun describe(uri: Uri): Pair<String, Long?> {
        val fallback = uri.lastPathSegment.orEmpty()
        return try {
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            resolver.query(uri, columns, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val name = c.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(c::getString) ?: fallback
                name to c.getColumnIndex(columns[1]).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)
            } ?: (fallback to null)
        } catch (_: Exception) {
            fallback to null
        }
    }

    private fun closeDatabase() {
        database?.close()
        database = null
    }

    fun allowWriting(allow: Boolean) = change { state ->
        work {
            closeDatabase()
            // If it can't be opened for writing, reading must go on working.
            val opened = runCatching { Database(copy, allow) }.getOrElse { Database(copy, writable = false) }
            database = opened
            state.copy(writable = opened.writable)
        }
    }

    fun saveToOriginal() = change { save(it, it.original, Notice.SAVED) }

    fun saveCopy(to: Uri) = change { save(it, to, Notice.COPY_SAVED) }

    private suspend fun save(state: FileState.Open, to: Uri, success: Notice): FileState.Open {
        val outcome = work {
            // Closed, SQLite leaves everything in the main file.
            closeDatabase()
            try {
                // "t" cuts what is left of a longer old file.
                val output = resolver.openOutputStream(to, "wt") ?: throw IOException()
                output.use { out -> copy.inputStream().use { pump(it, out, null) {} } }
                success
            } catch (_: SecurityException) {
                Notice.SAVE_DENIED
            } catch (_: Exception) {
                Notice.SAVE_FAILED
            } finally {
                database = Database(copy, state.writable)
            }
        }
        notice = outcome
        return state.copy(size = copy.length(), unsaved = state.unsaved && outcome != success)
    }

    private fun change(block: suspend (FileState.Open) -> FileState.Open) {
        val state = file as? FileState.Open ?: return
        if (busy || result is SqlState.Running) return
        listOf(tableJob, rowJob).forEach { it?.cancel() }
        busy = true
        notice = null
        fileJob = viewModelScope.launch {
            file = try {
                block(state)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FileState.Failed(Problem.BROKEN, Sql.reason(e.message))
            }
            busy = false
        }
    }

    // ---------------- Tables ----------------

    fun openTable(entry: Entry) {
        table = TableState(entry, rows = Rows("SELECT * FROM ${Sql.quote(entry.name)}"))
        loadTable(0)
    }

    fun closeTable() {
        tableJob?.cancel()
        table = null
    }

    /** Moves the open table to the page that starts at row [offset]. */
    fun loadTable(offset: Long) {
        val start = table ?: return
        tableJob?.cancel()
        table = start.copy(rows = start.rows.copy(loading = true, error = null))
        tableJob = viewModelScope.launch {
            var state = start
            if (state.structure == null) {
                state = state.copy(structure = attempt { work { db().structure(state.entry) } }.getOrNull())
                table = state
            }
            state = state.copy(rows = load(state.rows, offset))
            table = state
            if (state.rows.total == null && state.rows.error == null) {
                val total = attempt { work { db().count(state.entry.name, it) } }.getOrNull()
                table = state.copy(rows = state.rows.copy(total = total))
            }
        }
    }

    private suspend fun load(rows: Rows, offset: Long): Rows = attempt { work { db().page(rows.query, offset, PAGE, it) } }.fold(
        { rows.copy(page = it, loading = false, error = null) },
        { rows.copy(loading = false, error = Sql.reason(it.message)) },
    )

    private fun db() = checkNotNull(database)

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---------------- SQL ----------------

    fun run(statements: List<Statement>) {
        val state = file as? FileState.Open ?: return
        if (statements.isEmpty() || busy || result is SqlState.Running) return
        val writes = statements.any { it.mayWrite }
        notice = null
        result = SqlState.Running(canStop = !writes)
        sqlJob = viewModelScope.launch {
            val done = attempt { work { db().run(statements, PAGE, it) } }.fold(::describe, ::describe)
            if (state.writable) refresh(state)
            result = done
        }
    }

    fun stop() {
        sqlJob?.cancel()
        result = SqlState.None
    }

    /** Moves the result to the page that starts at row [offset]. */
    fun loadResult(offset: Long) {
        val done = result as? SqlState.Done ?: return
        val rows = done.rows ?: return
        sqlJob?.cancel()
        result = done.copy(rows = rows.copy(loading = true, error = null))
        sqlJob = viewModelScope.launch { result = done.copy(rows = load(rows, offset)) }
    }

    private fun describe(outcomes: List<Outcome>): SqlState {
        val last = outcomes.lastOrNull { it.page != null }
        val changes = outcomes.mapNotNull { it.changed }
        return SqlState.Done(
            changed = if (changes.isEmpty()) null else changes.sum(),
            statements = outcomes.size,
            rows = last?.let { Rows(it.statement.sql, it.page, loading = false) },
            pages = last?.statement?.kind == Kind.QUERY,
        )
    }

    private fun describe(error: Throwable): SqlState = when (error) {
        is ReadOnlyException, is android.database.sqlite.SQLiteReadOnlyDatabaseException -> SqlState.Failed(SqlFailure.READ_ONLY)
        is TransactionException -> SqlState.Failed(SqlFailure.TRANSACTION)
        else -> SqlState.Failed(SqlFailure.SQLITE, Sql.reason(error.message))
    }

    /** What is on the screen may not be in the database any more. */
    private suspend fun refresh(state: FileState.Open) {
        val (entries, changed) = attempt { work { db().entries() to db().changed() } }.getOrNull() ?: return
        if (!changed) return
        tableJob?.cancel()
        table = null
        file = state.copy(entries = entries, unsaved = true, size = copy.length())
    }

    // ---------------- Row ----------------

    /** Shows row [index] of [rows], reading it again when the list has only the start of a value. */
    fun openRow(rows: Rows, index: Int) {
        val page = rows.page ?: return
        val cells = page.rows[index]
        val at = page.first + index
        val cut = cells.any { it.isCut }
        row = RowState(page.columns, cells, at + 1, complete = !cut)
        if (!cut) return
        rowJob?.cancel()
        rowJob = viewModelScope.launch {
            val full = attempt { work { db().page(rows.query, at, 1, it) } }.getOrNull()?.rows?.firstOrNull() ?: return@launch
            // The order may have changed, for example with ORDER BY random().
            if (full.size == cells.size && cells.indices.all { cells[it].startsLike(full[it]) }) {
                row = RowState(page.columns, full, at + 1, complete = true)
            }
        }
    }

    fun closeRow() {
        rowJob?.cancel()
        row = null
    }

    companion object {
        const val PAGE = 50
        private const val PROGRESS_STEP = 4L * 1024 * 1024
        /** Room for SQLite's temporary files. */
        private const val SPARE = 16L * 1024 * 1024
        private var cleaned = false
    }
}
