package com.arend.freedom.launcher

import java.io.File
import java.text.Normalizer

/**
 * Matching and file lookup for the launcher's universal search. No Android dependency, so it
 * is unit-tested. Matching ignores case and accents ("configuracoes" finds "Configurações").
 */
object Search {

    private val marks = Regex("\\p{M}+")

    fun normalize(s: String): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

    /**
     * How well [text] matches [query]: 3 = starts with it, 2 = a word starts with it,
     * 1 = contains it, null = no match. Higher is better.
     */
    fun score(query: String, text: String): Int? {
        val q = normalize(query.trim())
        if (q.isEmpty()) return null
        val t = normalize(text)
        return when {
            t.startsWith(q) -> 3
            t.split(' ', '-', '_', '.', '/').any { it.startsWith(q) } -> 2
            t.contains(q) -> 1
            else -> null
        }
    }

    /** Best score among a label and its extra keywords (keywords count one point less). */
    fun scoreAny(query: String, label: String, keywords: List<String>): Int? {
        val best = keywords.mapNotNull { score(query, it) }.maxOrNull()?.minus(1)?.coerceAtLeast(1)
        return listOfNotNull(score(query, label), best).maxOrNull()
    }

    /**
     * Files and folders under [roots] whose name matches [query], best matches first.
     * Bounded so it stays quick on old phones: skips hidden entries and Android/,
     * stops after [maxScan] entries or [maxDepth] levels.
     */
    fun findFiles(
        roots: List<File>,
        query: String,
        limit: Int = 8,
        maxScan: Int = 4000,
        maxDepth: Int = 6,
    ): List<File> {
        if (normalize(query.trim()).length < 2) return emptyList()
        val found = mutableListOf<Pair<Int, File>>()
        var scanned = 0
        val queue = ArrayDeque<Pair<File, Int>>()
        roots.distinctBy { it.absolutePath }.filter { it.isDirectory }.forEach { queue.add(it to 0) }
        while (queue.isNotEmpty() && scanned < maxScan) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (f in children.sortedBy { it.name }) {
                if (++scanned > maxScan) break
                if (f.name.startsWith(".") || (depth == 0 && f.name == "Android")) continue
                score(query, f.name)?.let { found += it to f }
                if (f.isDirectory && depth + 1 < maxDepth) queue.add(f to depth + 1)
            }
        }
        return found.sortedWith(compareByDescending<Pair<Int, File>> { it.first }.thenBy { it.second.name.length })
            .take(limit)
            .map { it.second }
    }

    private val textExtensions = setOf(
        "txt", "md", "log", "csv", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "sh",
        "c", "h", "cpp", "yml", "yaml", "ini", "conf", "cfg", "properties", "toml", "sql", "lst",
    )

    /** Text files open in the Freedom editor; everything else opens its folder in Files. */
    fun isText(f: File): Boolean = f.isFile && f.extension.lowercase() in textExtensions
}
