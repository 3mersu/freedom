package com.arend.freedom.core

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
    /** Part of the "Minimal" profile: the apps the system needs to run. */
    val essential: Boolean = false,
    /** Name of the community catalog it came from; null for official Freedom apps. */
    val source: String? = null,
    /** Optional https link to a square PNG, shown by the store before the app is installed. */
    val iconUrl: String? = null,
) {
    val isCommunity: Boolean get() = source != null

    fun name(lang: String) = names[lang] ?: names["en"] ?: id
    fun description(lang: String) = descriptions[lang] ?: descriptions["en"] ?: ""
}

object Catalog {
    /** Catalog published by CI next to the APKs, with version numbers. */
    const val INDEX_URL = "https://github.com/3mersu/freedom/releases/download/nightly/index.json"

    /** Fallback: the catalog in the repository (no version numbers). */
    const val REPO_INDEX_URL = "https://raw.githubusercontent.com/3mersu/freedom/main/repo/index.json"

    /** Config key (Freedom/config/catalogs): one community catalog URL per line. */
    const val CATALOGS_KEY = "catalogs"
    const val MAX_CATALOGS = 10

    /** Valid catalog URLs from the saved text: https only, no duplicates, at most [MAX_CATALOGS]. */
    fun parseUrls(text: String?): List<String> = text.orEmpty().lines().map { it.trim() }
        .filter { it.startsWith("https://") && it.length < 500 && !it.any(Char::isWhitespace) }
        .distinct().take(MAX_CATALOGS)

    fun isValidUrl(url: String): Boolean = parseUrls(url.trim()).isNotEmpty()

    /**
     * Apps from a community catalog. Their ids get a prefix so they never collide with the
     * official ones, and entries that use an official Freedom package name or a non-https APK
     * are dropped: a community catalog can't pose as Freedom itself.
     */
    fun parseCommunity(json: String, url: String): List<CatalogApp> {
        val name = runCatching { JSONObject(json).optString("name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { URL(url).host }.getOrDefault(url)
        return parse(json)
            .filter { !it.packageName.startsWith("com.arend.freedom.") && it.apkUrl.startsWith("https://") }
            .map { it.copy(id = "c:${url.hashCode().toUInt().toString(16)}:${it.id}", required = false, essential = false, source = name.take(60)) }
            .distinctBy { it.packageName }
    }

    /** Official catalog plus the community ones that load; failures are counted, not fatal. */
    class Loaded(val apps: List<CatalogApp>, val failedCatalogs: Int)

    fun fetchAll(communityUrls: List<String>): Loaded {
        val official = fetch()
        val taken = official.map { it.packageName }.toMutableSet()
        var failed = 0
        val community = communityUrls.flatMap { url ->
            runCatching { parseCommunity(get(url).use { it.inputStream.bufferedReader().readText() }, url) }
                .getOrElse { failed++; emptyList() }
        }.filter { taken.add(it.packageName) }
        return Loaded(official + community, failed)
    }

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
                essential = a.optBoolean("essential", false),
                iconUrl = a.optString("icon").takeIf { it.startsWith("https://") },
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
