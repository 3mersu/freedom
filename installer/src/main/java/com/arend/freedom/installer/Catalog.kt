package com.arend.freedom.installer

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One app from repo/index.json. */
data class CatalogApp(
    val id: String,
    val packageName: String,
    val names: Map<String, String>,
    val descriptions: Map<String, String>,
    val category: String,
    val required: Boolean,
    val apkUrl: String,
    /** versionCode of the published APK; 0 when the catalog has no version (never "update"). */
    val version: Long = 0,
) {
    fun name(lang: String) = names[lang] ?: names["en"] ?: id
    fun description(lang: String) = descriptions[lang] ?: descriptions["en"] ?: ""
}

object Catalog {
    /** Catalog published by CI next to the APKs, with version numbers. */
    const val INDEX_URL = "https://github.com/3mersu/freedom/releases/download/nightly/index.json"

    /** Fallback: the catalog in the repository (no version numbers). */
    const val REPO_INDEX_URL = "https://raw.githubusercontent.com/3mersu/freedom/main/repo/index.json"

    /** Installed versionCode, or -1 when not installed. */
    enum class State { NOT_INSTALLED, UPDATE, CURRENT }

    fun state(app: CatalogApp, installedVersion: Long): State = when {
        installedVersion < 0 -> State.NOT_INSTALLED
        app.version > installedVersion -> State.UPDATE
        else -> State.CURRENT
    }

    fun parse(json: String): List<CatalogApp> {
        val root = JSONObject(json)
        val apps = root.getJSONArray("apps")
        return (0 until apps.length()).map { i ->
            val a = apps.getJSONObject(i)
            CatalogApp(
                id = a.getString("id"),
                packageName = a.getString("package"),
                names = a.optJSONObject("name").toMap(),
                descriptions = a.optJSONObject("description").toMap(),
                category = a.optString("category", "other"),
                required = a.optBoolean("required", false),
                apkUrl = a.getString("apk"),
                version = a.optLong("version", 0),
            )
        }
    }

    private fun JSONObject?.toMap(): Map<String, String> =
        this?.keys()?.asSequence()?.associateWith { getString(it) }.orEmpty()

    /** Downloads and parses the catalog. Call from a background thread. */
    fun fetch(): List<CatalogApp> = runCatching { fetch(INDEX_URL) }.getOrElse { fetch(REPO_INDEX_URL) }

    fun fetch(url: String): List<CatalogApp> = parse(get(url).use { it.inputStream.bufferedReader().readText() })

    /** APK size in bytes from a HEAD request, or -1 when unknown. Call from a background thread. */
    fun sizeOf(url: String): Long = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        try { conn.contentLengthLong } finally { conn.disconnect() }
    }.getOrDefault(-1L)

    fun get(url: String): HttpURLConnection {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 60_000
        }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            error("HTTP ${conn.responseCode} for $url")
        }
        return conn
    }
}

private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T =
    try { block(this) } finally { disconnect() }
