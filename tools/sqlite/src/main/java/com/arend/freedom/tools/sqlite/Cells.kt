package com.arend.freedom.tools.sqlite

/** A value of the database. [Text] and [Blob] may hold only the start of it; [size] is always the full one. */
sealed interface Cell {
    data object Null : Cell
    data class Number(val text: String) : Cell
    data class Text(val text: String, val size: Long, val cut: Boolean) : Cell
    data class Blob(val hex: String, val size: Long, val cut: Boolean) : Cell

    val isCut: Boolean get() = this is Text && cut || this is Blob && cut
}

/** Whether this can be the start of [other], which was read with more room. */
fun Cell.startsLike(other: Cell): Boolean = when {
    this is Cell.Text && other is Cell.Text -> size == other.size && other.text.startsWith(text)
    this is Cell.Blob && other is Cell.Blob -> size == other.size && other.hex.startsWith(hex)
    else -> this == other
}

/** The rows of a page as lines of monospace text (no Android dependency, unit-tested). */
class Grid(val columns: List<String>, rows: List<List<Cell>>) {
    /** Columns that fit in a line; Compose can't draw a line that is too wide. The others are in the row's screen. */
    val shown = minOf(columns.size, MAX_COLUMNS)
    private val widths = (0 until shown).map { c ->
        maxOf(columns[c].length, rows.maxOfOrNull { label(it[c]).length } ?: 0).coerceIn(1, MAX_WIDTH)
    }
    val header = (0 until shown).joinToString(GAP) { fit(columns[it], widths[it]) }

    /** The cells of a line, all filled to the width of their columns. */
    fun line(row: List<Cell>): List<String> = (0 until shown).map { fit(label(row[it]), widths[it]) }

    companion object {
        const val MAX_COLUMNS = 30
        const val MAX_WIDTH = 28
        const val GAP = "  "

        fun label(cell: Cell): String = when (cell) {
            Cell.Null -> "NULL"
            is Cell.Number -> cell.text
            is Cell.Text -> cell.text.take(MAX_WIDTH + 1)
            is Cell.Blob -> "BLOB ${cell.size} B"
        }

        private fun fit(text: String, width: Int): String {
            // Line breaks and other control characters would break the line.
            val clean = text.map { if (it.isISOControl()) ' ' else it }.joinToString("")
            return if (clean.length > width) clean.take(width - 1) + "…" else clean.padEnd(width)
        }
    }
}

/** Bytes as people read them: position, hexadecimal and text, 8 per line to fit a phone. */
object Dump {
    const val MAX = 2048
    private const val PER_LINE = 8

    fun of(hex: String): String = hex.take(MAX * 2).chunked(PER_LINE * 2).withIndex().joinToString("\n") { (line, digits) ->
        val bytes = digits.chunked(2)
        val text = bytes.map { it.toInt(16) }.joinToString("") { if (it in 32..126) it.toChar().toString() else "." }
        "%04X  %s  %s".format(line * PER_LINE, bytes.joinToString(" ").padEnd(PER_LINE * 3 - 1), text)
    }
}
