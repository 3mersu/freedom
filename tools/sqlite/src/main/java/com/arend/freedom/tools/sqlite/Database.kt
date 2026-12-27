package com.arend.freedom.tools.sqlite

import android.database.AbstractWindowedCursor
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import java.io.Closeable
import java.io.File

data class Entry(val name: String, val view: Boolean)

data class Column(val name: String, val type: String, val key: Boolean, val notNull: Boolean, val default: String?)

/** [extras] are the indexes and triggers of the table, as SQL. */
data class Structure(val columns: List<Column>, val links: List<String>, val sql: String, val extras: List<String>)

/** [first] is the position of the first row, from 0. */
data class Page(val columns: List<String>, val rows: List<List<Cell>>, val first: Long, val more: Boolean)

/** What came out of a statement: [page] when it gives rows, [changed] when it changes them. */
data class Outcome(val statement: Statement, val page: Page?, val changed: Int?)

class ReadOnlyException : Exception()
class TransactionException : Exception()

/** An SQLite file opened with Android's own SQLite. Not for the main thread. */
class Database(private val file: File, val writable: Boolean) : Closeable {
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(
        file.path,
        null,
        // When writing, Android would add its android_metadata table and rebuild indexes for the phone's language.
        if (writable) SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS else SQLiteDatabase.OPEN_READONLY,
        // The default handler deletes a corrupt file.
        { },
    ).apply {
        // Android keeps compiled queries, and a kept "SELECT *" doesn't see a column added later.
        if (writable) setMaxSqlCacheSize(1)
    }
    private var last = stamp()

    /** Whether the file was written since it was opened, or since the last call. */
    fun changed(): Boolean = stamp().let { now -> (now != last).also { last = now } }

    private fun stamp() = file.lastModified() to file.length()

    override fun close() = db.close()

    fun entries(): List<Entry> =
        db.rawQuery("SELECT name, type FROM sqlite_master WHERE type IN ('table','view') ORDER BY type, name COLLATE NOCASE", null).use { c ->
            c.map { Entry(getString(0).orEmpty(), getString(1) == "view") }
        }

    fun structure(entry: Entry): Structure {
        val name = Sql.quote(entry.name)
        val columns = db.rawQuery("PRAGMA table_info($name)", null).use { c ->
            c.map { Column(getString(1).orEmpty(), getString(2).orEmpty(), getInt(5) > 0, getInt(3) != 0, getString(4)) }
        }
        val links = db.rawQuery("PRAGMA foreign_key_list($name)", null).use { c ->
            // Without a target column, the link is to the other table's primary key.
            c.map { "${getString(3)} → ${getString(2)}" + getString(4)?.let { "($it)" }.orEmpty() }
        }
        val own = db.rawQuery("SELECT sql FROM sqlite_master WHERE name = ? AND type IN ('table','view')", arrayOf(entry.name))
            .use { c -> c.map { getString(0) } }.firstOrNull().orEmpty()
        val extras = db.rawQuery(
            "SELECT sql FROM sqlite_master WHERE tbl_name = ? AND type IN ('index','trigger') AND sql IS NOT NULL ORDER BY type, name",
            arrayOf(entry.name),
        ).use { c -> c.map { getString(0) } }
        return Structure(columns, links, own, extras)
    }

    fun count(table: String, signal: CancellationSignal): Long =
        db.rawQuery("SELECT count(*) FROM ${Sql.quote(table)}", null, signal).use { it.moveToFirst(); it.getLong(0) }

    /** Rows [offset] to [offset] + [limit] of a query that only reads. */
    fun page(query: String, offset: Long, limit: Int, signal: CancellationSignal): Page {
        // Not executed: only compiled, for the names and so that an error is about the original text.
        val columns = db.rawQuery(query, null).use { it.columnNames.toList() }
        val cut = (WINDOW_BUDGET / (limit + 1) / columns.size / MAX_CHAR_BYTES).coerceIn(MIN_CUT, if (limit == 1) MAX_CUT_ONE else MAX_CUT)
        val rows = db.rawQuery(Sql.page(query, columns.size, limit + 1, offset, cut), null, signal).use { c ->
            c.map { columns.indices.map { i -> cell(i * 2, cut) } }
        }
        return Page(columns, rows.take(limit), offset, rows.size > limit)
    }

    /**
     * Runs [statements] in order. More than one run together: if one fails, none of them changes anything.
     * [done] gets the result of each one.
     */
    fun run(statements: List<Statement>, limit: Int, signal: CancellationSignal): List<Outcome> {
        if (statements.any { it.kind == Kind.TRANSACTION }) throw TransactionException()
        if (!writable && statements.any { it.kind == Kind.CHANGE || it.kind == Kind.STRUCTURE }) throw ReadOnlyException()
        if (statements.size == 1 || statements.none { it.mayWrite }) return statements.map { run(it, limit, signal) }
        db.beginTransaction()
        try {
            val outcomes = statements.map { run(it, limit, signal) }
            db.setTransactionSuccessful()
            return outcomes
        } finally {
            db.endTransaction()
        }
    }

    private fun run(statement: Statement, limit: Int, signal: CancellationSignal): Outcome {
        signal.throwIfCanceled()
        if (statement.kind == Kind.QUERY) return Outcome(statement, page(statement.sql, 0, limit, signal), null)
        db.rawQuery(statement.sql, null, signal).use { c ->
            if (c.columnCount > 0) return Outcome(statement, firstWindow(c, limit), null)
        }
        val changed = db.compileStatement(statement.sql).use { it.executeUpdateDelete() }
        return Outcome(statement, null, changed.takeIf { statement.kind == Kind.CHANGE })
    }

    /**
     * The rows of a statement that can't be cut into pages. Moving past what Android loaded at first would
     * run the statement again, and it may be an INSERT … RETURNING.
     */
    private fun firstWindow(cursor: Cursor, limit: Int): Page {
        val total = cursor.count
        val loaded = minOf(total, (cursor as AbstractWindowedCursor).window?.numRows ?: 0, limit)
        val rows = (0 until loaded).map { row ->
            cursor.moveToPosition(row)
            cursor.columnNames.indices.map { cursor.plainCell(it) }
        }
        return Page(cursor.columnNames.toList(), rows, 0, total > loaded)
    }

    private fun Cursor.cell(at: Int, cut: Int): Cell = when (getType(at)) {
        Cursor.FIELD_TYPE_NULL -> Cell.Null
        Cursor.FIELD_TYPE_INTEGER -> Cell.Number(getLong(at).toString())
        Cursor.FIELD_TYPE_FLOAT -> Cell.Number(getDouble(at).toString())
        Cursor.FIELD_TYPE_BLOB -> getBlob(at).orEmpty().let { Cell.Blob(hex(it, cut), getLong(at + 1), it.size > cut) }
        else -> getString(at).orEmpty().let { text ->
            // SQLite counts an emoji as one character and Kotlin as two.
            val whole = text.codePointCount(0, text.length) <= cut
            Cell.Text(if (whole) text else text.substring(0, text.offsetByCodePoints(0, cut)), getLong(at + 1), !whole)
        }
    }

    private fun Cursor.plainCell(at: Int): Cell = when (getType(at)) {
        Cursor.FIELD_TYPE_BLOB -> getBlob(at).orEmpty().let { Cell.Blob(hex(it, MAX_CUT_ONE), it.size.toLong(), it.size > MAX_CUT_ONE) }
        Cursor.FIELD_TYPE_STRING -> getString(at).orEmpty().let { Cell.Text(it.take(MAX_CUT_ONE), it.length.toLong(), it.length > MAX_CUT_ONE) }
        else -> cell(at, 0)
    }

    private fun hex(bytes: ByteArray, max: Int) = buildString {
        for (i in 0 until minOf(bytes.size, max)) {
            append(HEX[bytes[i].toInt() shr 4 and 15]).append(HEX[bytes[i].toInt() and 15])
        }
    }

    private fun ByteArray?.orEmpty() = this ?: ByteArray(0)

    private inline fun <T> Cursor.map(read: Cursor.() -> T): List<T> = buildList { while (moveToNext()) add(read()) }

    private companion object {
        const val HEX = "0123456789ABCDEF"
        /** Android's limit is 2 MB for each load; the rest is for its own bookkeeping. */
        const val WINDOW_BUDGET = 1_500_000
        const val MAX_CHAR_BYTES = 4
        const val MIN_CUT = 8
        const val MAX_CUT = 300
        const val MAX_CUT_ONE = 20_000
    }
}
