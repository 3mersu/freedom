package com.arend.freedom.core

import java.io.File

/**
 * The search engine, with no Android dependencies so it can be unit-tested.
 *
 * It walks a folder tree and reports files (and folders) that match a query, either
 * because the query appears in the file's **name**, in its **content**, or both. One
 * filter chooses which: [Mode.BOTH] (the default), [Mode.CONTENT] or [Mode.NAME].
 */
object Search {

    enum class Mode { BOTH, CONTENT, NAME }

    data class Options(
        val query: String,
        val mode: Mode = Mode.BOTH,
        val ignoreCase: Boolean = true,
        val regex: Boolean = false,
        /** Lowercase extensions to limit content search to; empty = every text file. */
        val extensions: Set<String> = emptySet(),
        val maxResults: Int = 1000,
        val maxFileBytes: Long = 8L * 1024 * 1024,
        val maxLineLen: Int = 4000,
    )

    data class Hit(
        val path: String,
        val name: String,
        val isDir: Boolean,
        /** True when the query matched the file/folder name. */
        val nameMatch: Boolean,
        /** 1-based line of the first content match, or 0 when only the name matched. */
        val line: Int,
        /** Number of content matches in the file. */
        val matches: Int,
        /** The matching line (trimmed), or the name when only the name matched. */
        val snippet: String,
    )

    /** Thrown when the query is empty or an invalid regular expression. */
    class BadQuery(message: String) : Exception(message)

    private fun interface TextMatcher {
        /** Index of the first match in [s], or -1. */
        fun find(s: String): Int
    }

    private fun matcher(o: Options): TextMatcher {
        if (o.query.isEmpty()) throw BadQuery("empty")
        return if (o.regex) {
            val opts = if (o.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            val rx = try { Regex(o.query, opts) } catch (e: Exception) { throw BadQuery(e.message ?: "regex") }
            TextMatcher { s -> rx.find(s)?.range?.first ?: -1 }
        } else {
            TextMatcher { s -> s.indexOf(o.query, ignoreCase = o.ignoreCase) }
        }
    }

    /**
     * Walks [root] and calls [emit] for each match. [isText] decides which files are read
     * for content. [stop] lets the caller cancel; the walk also stops at [Options.maxResults].
     */
    fun run(
        root: File,
        o: Options,
        isText: (File) -> Boolean,
        stop: () -> Boolean = { false },
        emit: (Hit) -> Unit,
    ) {
        val m = matcher(o)
        val wantName = o.mode != Mode.CONTENT
        val wantContent = o.mode != Mode.NAME
        var count = 0
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            if (stop() || count >= o.maxResults) return
            val children = stack.removeLast().listFiles() ?: continue
            for (child in children) {
                if (stop() || count >= o.maxResults) return
                if (child.isDirectory) {
                    if (wantName && m.find(child.name) >= 0) {
                        emit(Hit(child.path, child.name, true, true, 0, 0, child.name)); count++
                    }
                    stack.addLast(child)
                    continue
                }
                val extOk = o.extensions.isEmpty() || child.extension.lowercase() in o.extensions
                if (!extOk) continue
                val nameMatched = wantName && m.find(child.name) >= 0
                var line = 0
                var matches = 0
                var snippet = ""
                if (wantContent && isText(child) && child.length() <= o.maxFileBytes) {
                    val r = scanContent(child, o, m)
                    line = r.first; matches = r.second; snippet = r.third
                }
                if (nameMatched || matches > 0) {
                    emit(Hit(child.path, child.name, false, nameMatched, line, matches,
                        snippet.ifEmpty { child.name }))
                    count++
                }
            }
        }
    }

    /** Returns (firstLine, matchCount, snippet). */
    private fun scanContent(f: File, o: Options, m: TextMatcher): Triple<Int, Int, String> {
        var first = 0
        var count = 0
        var snippet = ""
        runCatching {
            f.bufferedReader(Charsets.UTF_8).useLines { lines ->
                var n = 0
                for (raw in lines) {
                    n++
                    val line = if (raw.length > o.maxLineLen) raw.substring(0, o.maxLineLen) else raw
                    val idx = m.find(line)
                    if (idx >= 0) {
                        count++
                        if (first == 0) { first = n; snippet = snippet(line, idx) }
                    }
                }
            }
        }
        return Triple(first, count, snippet)
    }

    private fun snippet(line: String, idx: Int, width: Int = 140): String {
        if (line.length <= width) return line.trim()
        val start = (idx - width / 3).coerceIn(0, (line.length - width).coerceAtLeast(0))
        val end = (start + width).coerceAtMost(line.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < line.length) "…" else ""
        return (prefix + line.substring(start, end) + suffix).trim()
    }
}
