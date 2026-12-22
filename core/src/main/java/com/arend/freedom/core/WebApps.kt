package com.arend.freedom.core

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * A saved web app. Each one lives in its own folder under Freedom/webapps, Kali-style:
 *
 * ```
 * Freedom/webapps/wikipedia/
 *   package.info   name=... url=...
 *   icon.png       optional custom icon
 * ```
 *
 * Any other files the app needs can sit in the same folder. The icon is read from icon.png;
 * when it is missing the launcher falls back to a default icon.
 */
data class WebApp(
    val slug: String,
    val name: String,
    val url: String,
    /** Free-form tags, searchable in the launcher (e.g. "capture the flag", "training"). */
    val tags: List<String> = emptyList(),
) {
    val dir: File get() = File(FreedomStorage.webapps, slug)
    val iconFile: File get() = File(dir, "icon.png")
    fun icon(): File? = iconFile.takeIf { it.isFile }
}

object WebAppStore {

    private const val INFO = "package.info"

    /**
     * Seeded only as a fallback when the installer could not download the default bundle, so the
     * menu is not completely bare. The real defaults ship as the filesystem bundle.
     */
    val defaults = listOf(
        WebApp("freedom", "Freedom", "https://github.com/3mersu/freedom"),
    )

    /** Every saved web app, in name order. Empty without storage access. */
    fun list(): List<WebApp> {
        if (!FreedomStorage.hasAccess()) return emptyList()
        val dirs = runCatching { FreedomStorage.webapps.listFiles { f -> f.isDirectory } }.getOrNull()
            ?: return emptyList()
        return dirs.mapNotNull { read(it) }.sortedBy { it.name.lowercase() }
    }

    fun get(slug: String): WebApp? = read(File(FreedomStorage.webapps, slug))

    private fun read(dir: File): WebApp? {
        if (!dir.isDirectory) return null
        val info = File(dir, INFO).takeIf { it.isFile } ?: return null
        val props = runCatching { info.readText() }.getOrNull()?.let(::parseInfo) ?: return null
        val url = Sites.normalizeUrl(props["url"].orEmpty()) ?: return null
        val name = props["name"].orEmpty().ifBlank { Sites.hostOf(url) }
        return WebApp(dir.name, name, url, parseTags(props["tags"]))
    }

    /** "a, b , c" -> ["a", "b", "c"], dropping blanks. */
    fun parseTags(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Creates or updates a web app. Returns the saved app, or null when it could not be written
     * (no storage access, or a bad URL). When [slug] is null a new folder is created from the name.
     */
    fun save(
        context: Context,
        name: String,
        url: String,
        iconUri: Uri?,
        tags: List<String> = emptyList(),
        slug: String? = null,
    ): WebApp? {
        if (!FreedomStorage.ensureLayout()) return null
        val cleanUrl = Sites.normalizeUrl(url) ?: return null
        val cleanName = name.trim().ifEmpty { Sites.hostOf(cleanUrl) }
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }
        val useSlug = slug ?: uniqueSlug(cleanName)
        val dir = File(FreedomStorage.webapps, useSlug)
        val ok = runCatching {
            dir.mkdirs()
            File(dir, INFO).writeText(buildString {
                append("name=$cleanName\n")
                append("url=$cleanUrl\n")
                if (cleanTags.isNotEmpty()) append("tags=${cleanTags.joinToString(", ")}\n")
            })
        }.isSuccess
        if (!ok) return null
        if (iconUri != null) copyIcon(context, dir, iconUri)
        return WebApp(useSlug, cleanName, cleanUrl, cleanTags)
    }

    fun remove(slug: String): Boolean {
        if (!FreedomStorage.isSafeName(slug)) return false
        return runCatching { File(FreedomStorage.webapps, slug).deleteRecursively() }.getOrDefault(false)
    }

    /** Removes the custom icon, so the app falls back to the default. */
    fun clearIcon(slug: String): Boolean =
        runCatching { File(File(FreedomStorage.webapps, slug), "icon.png").delete() }.getOrDefault(false)

    private fun copyIcon(context: Context, dir: File, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            File(dir, "icon.png").outputStream().use { input.copyTo(it) }
        } != null
    }.getOrDefault(false)

    /**
     * One-time move from the old single-file store (Freedom/config/webapps.json) to per-app
     * folders. Safe to call often: it only runs while webapps.json still exists.
     */
    fun migrate() {
        if (!FreedomStorage.hasAccess()) return
        val json = runCatching { File(FreedomStorage.config, Sites.CONFIG_KEY).takeIf { it.isFile }?.readText() }
            .getOrNull() ?: return
        FreedomStorage.ensureLayout()
        runCatching {
            parseLegacy(json).forEach { legacy ->
                val slug = uniqueSlug(legacy.name)
                val dir = File(FreedomStorage.webapps, slug)
                dir.mkdirs()
                File(dir, INFO).writeText("name=${legacy.name}\nurl=${legacy.url}\n")
                legacy.icon?.let { p ->
                    val src = File(p)
                    if (src.isFile) runCatching { src.copyTo(File(dir, "icon.png"), overwrite = true) }
                }
            }
            // Keep a backup instead of deleting, so nothing is lost.
            File(FreedomStorage.config, Sites.CONFIG_KEY).renameTo(File(FreedomStorage.config, "webapps.json.bak"))
        }
    }

    /** Seeds the two default web apps when there are none yet (first run with storage). */
    fun seedDefaults() {
        if (!FreedomStorage.hasAccess()) return
        if (File(FreedomStorage.config, Sites.CONFIG_KEY).isFile) return // migration handles this
        if (FreedomStorage.readConfig("webapps_seeded") == "1") return
        if (list().isNotEmpty()) { FreedomStorage.writeConfig("webapps_seeded", "1"); return }
        FreedomStorage.ensureLayout()
        defaults.forEach { d ->
            val dir = File(FreedomStorage.webapps, d.slug)
            if (!dir.exists()) {
                dir.mkdirs()
                runCatching { File(dir, INFO).writeText("name=${d.name}\nurl=${d.url}\n") }
            }
        }
        FreedomStorage.writeConfig("webapps_seeded", "1")
    }

    // ---- helpers ----

    fun uniqueSlug(name: String): String {
        val base = name.lowercase().map { if (it.isLetterOrDigit()) it else '-' }
            .joinToString("").trim('-').replace(Regex("-+"), "-").take(40).ifEmpty { "app" }
        var slug = base
        var n = 2
        while (File(FreedomStorage.webapps, slug).exists()) { slug = "$base-$n"; n++ }
        return slug
    }

    private fun parseInfo(text: String): Map<String, String> =
        text.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }.toMap()

    private data class Legacy(val name: String, val url: String, val icon: String?)

    private fun parseLegacy(json: String): List<Legacy> = runCatching {
        val arr = org.json.JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val url = Sites.normalizeUrl(o.optString("url")) ?: return@mapNotNull null
            Legacy(o.optString("name").ifBlank { Sites.hostOf(url) }, url, o.optString("icon").takeIf { it.isNotBlank() })
        }
    }.getOrDefault(emptyList())
}

/** URL helpers, shared by the launcher and the WebApp browser. */
object Sites {
    const val CONFIG_KEY = "webapps.json"

    /**
     * Turns what the user typed into a URL: adds https:// when there is no scheme.
     * Only http and https are allowed. Returns null when it is not a usable address.
     */
    fun normalizeUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || ' ' in t) return null
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(t)) t else "https://$t"
        val scheme = withScheme.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = hostOf(withScheme)
        if (host.isEmpty() || ('.' !in host && host != "localhost")) return null
        return withScheme
    }

    fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':')
}
