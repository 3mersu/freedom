package com.arend.freedom.tools.devweb

/** Small, Android-free helpers for the dev browser, so they can be unit-tested. */
object WebTools {

    /** Turns what the user typed into a URL: adds https:// when missing, or searches when it is not a URL. */
    fun normalizeInput(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("file:") || s.startsWith("about:")) return s
        // Looks like a domain (has a dot and no spaces) → assume https.
        return if (!s.contains(' ') && s.contains('.')) "https://$s"
        else "https://duckduckgo.com/?q=" + s.replace(" ", "+")
    }

    /** Host part of a URL, or the whole thing when it cannot be parsed. */
    fun hostOf(url: String): String =
        Regex("^[a-zA-Z]+://([^/:?#]+)").find(url)?.groupValues?.get(1) ?: url

    /** A short tag for a request, from its MIME type or URL extension. */
    fun shortType(mime: String?, url: String): String {
        val m = mime?.lowercase() ?: ""
        return when {
            m.contains("html") -> "html"
            m.contains("css") -> "css"
            m.contains("javascript") || m.contains("ecmascript") -> "js"
            m.startsWith("image/") -> "img"
            m.startsWith("video/") || m.startsWith("audio/") -> "media"
            m.startsWith("font/") || m.contains("font") -> "font"
            m.contains("json") -> "json"
            m.isNotEmpty() -> m.substringAfter('/').take(6)
            else -> when (extensionOf(url)) {
                "css" -> "css"; "js" -> "js"
                "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp" -> "img"
                "mp4", "webm", "m4v", "mov", "mp3", "m4a", "ogg", "wav" -> "media"
                "woff", "woff2", "ttf", "otf" -> "font"
                "json" -> "json"; "html", "htm" -> "html"
                else -> "other"
            }
        }
    }

    private fun extensionOf(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('/', "").substringAfterLast('.', "").lowercase()

    /** A reasonable file name to save a URL under, using [mime] to pick an extension when needed. */
    fun fileNameFor(url: String, mime: String? = null): String {
        val clean = url.substringBefore('?').substringBefore('#')
        var name = clean.substringAfterLast('/', "").ifBlank { hostOf(url) }
        if (name.isBlank() || name == hostOf(url)) name = (hostOf(url).ifBlank { "download" })
        if (!name.contains('.')) {
            val ext = when {
                mime == null -> null
                mime.contains("html") -> "html"
                mime.startsWith("image/") -> mime.substringAfter('/').substringBefore(';')
                mime.startsWith("video/") -> mime.substringAfter('/').substringBefore(';')
                mime.contains("json") -> "json"
                else -> null
            }
            if (ext != null) name = "$name.$ext"
        }
        return sanitize(name)
    }

    fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "download" }
}
