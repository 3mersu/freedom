package com.arend.freedom.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * A saved web app: a name, an address, and an optional custom icon (a file path in the
 * shared Freedom folder). Lives in core so both the WebApp tool and the launcher can use it.
 */
data class Site(val name: String, val url: String, val icon: String? = null)

/** Saved sites as JSON (stored in Freedom/config/webapps.json so users can edit or share it). */
object Sites {
    const val CONFIG_KEY = "webapps.json"

    val defaults = listOf(
        Site("Freedom", "https://github.com/3mersu/freedom"),
        Site("Wikipedia", "https://www.wikipedia.org"),
    )

    fun parse(json: String?): List<Site> {
        if (json.isNullOrBlank()) return defaults
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val url = normalizeUrl(o.optString("url")) ?: return@mapNotNull null
                val icon = o.optString("icon").takeIf { it.isNotBlank() }
                Site(o.optString("name").ifBlank { hostOf(url) }, url, icon)
            }
        }.getOrDefault(defaults)
    }

    fun serialize(sites: List<Site>): String =
        JSONArray(
            sites.map { s ->
                JSONObject().put("name", s.name).put("url", s.url)
                    .apply { s.icon?.let { put("icon", it) } }
            },
        ).toString(2)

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
