package com.arend.freedom.tools.dirbuster

/** How interesting a response is, decided only by its HTTP status code. */
enum class Hit {
    /** 2xx: the path exists and is served. */
    OK,

    /** 3xx: the path exists but redirects somewhere (often a directory → trailing slash, or a login). */
    REDIRECT,

    /** 401/403: the path exists but is protected. Still a useful find. */
    FORBIDDEN,

    /** Any other code that is not a plain "not found" (405, 500…): worth a look. */
    OTHER,

    /** 404 (or 410): nothing there. Counted, not listed. */
    MISSING,

    /** The request itself failed (timeout, no route, bad TLS). Counted, not listed. */
    ERROR,
}

/**
 * Pure, Android-free helpers for the directory scan: building URLs, reading the path list and
 * classifying responses. Kept apart from the networking in [DirBuster] so they can be unit-tested.
 */
object Paths {

    /**
     * Turns what the user typed into a base URL to probe under, or null when it is empty.
     * Adds http:// when no scheme is given (CTF targets are usually plain http), keeps a single
     * trailing slash, and drops any query or fragment the user pasted.
     */
    fun cleanBase(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        s = s.substringBefore('?').substringBefore('#')
        if (!s.contains("://")) s = "http://$s"
        // Must have a host after the scheme.
        val afterScheme = s.substringAfter("://")
        if (afterScheme.isBlank() || afterScheme.startsWith("/")) return null
        return s.trimEnd('/') + "/"
    }

    /** Joins a cleaned base URL (ending in "/") with a single path, dropping the path's leading slashes. */
    fun joinUrl(base: String, path: String): String =
        base.trimEnd('/') + "/" + path.trimStart('/')

    /**
     * Reads a wordlist the user typed or loaded into clean path entries: one per line or comma,
     * trimmed, without blanks, comments (#…) or leading slashes, and without duplicates. Order is kept.
     */
    fun parseList(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in text.split('\n', '\r', ',')) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            out += line.trimStart('/')
        }
        return out.toList()
    }

    /**
     * Reads the extensions to also try, e.g. "php, .html ,txt" → ["php", "html", "txt"].
     * Leading dots and blanks are dropped; duplicates removed; order kept.
     */
    fun parseExtensions(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in text.split('\n', '\r', ',', ' ')) {
            val ext = raw.trim().trimStart('.').lowercase()
            if (ext.isNotEmpty()) out += ext
        }
        return out.toList()
    }

    /**
     * Expands a word list with the extensions: every word on its own, plus word.ext for each
     * extension (skipping words that already end in that extension). Duplicates removed, order kept.
     */
    fun expand(words: List<String>, extensions: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (word in words) {
            if (word.isEmpty()) continue
            out += word
            if (word.endsWith("/")) continue // a directory: extensions make no sense
            for (ext in extensions) {
                if (!word.endsWith(".$ext", ignoreCase = true)) out += "$word.$ext"
            }
        }
        return out.toList()
    }

    /** Classifies an HTTP status code. Code 0 means the request never got a response. */
    fun classify(code: Int): Hit = when (code) {
        0 -> Hit.ERROR
        in 200..299 -> Hit.OK
        in 300..399 -> Hit.REDIRECT
        401, 403 -> Hit.FORBIDDEN
        404, 410 -> Hit.MISSING
        else -> Hit.OTHER
    }

    /** True for codes worth showing the user (everything but "missing" and "error"). */
    fun isFinding(code: Int): Boolean = when (classify(code)) {
        Hit.OK, Hit.REDIRECT, Hit.FORBIDDEN, Hit.OTHER -> true
        Hit.MISSING, Hit.ERROR -> false
    }
}
