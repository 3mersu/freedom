package com.arend.freedom.tools.editor

/** Pure text helpers for the editor (unit-tested). */
object TextOps {
    const val MAX_BYTES = 2L * 1024 * 1024

    fun lineCount(text: String): Int = if (text.isEmpty()) 1 else text.count { it == '\n' } + 1

    /** Next match of [query] at or after [from], wrapping around; -1 when absent. Case-insensitive. */
    fun findNext(text: String, query: String, from: Int): Int {
        if (query.isEmpty()) return -1
        val start = from.coerceIn(0, text.length)
        val i = text.indexOf(query, start, ignoreCase = true)
        return if (i >= 0) i else text.indexOf(query, 0, ignoreCase = true)
    }

    /** Display name from a path or content URI segment ("primary:Freedom/home/a.txt" → "a.txt"). */
    fun displayName(raw: String): String = raw.substringAfterLast('/').substringAfterLast(':')
}
