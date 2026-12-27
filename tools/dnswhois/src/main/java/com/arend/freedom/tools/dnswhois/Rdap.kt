package com.arend.freedom.tools.dnswhois

import java.io.IOException
import java.net.URL
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Registration Data Access Protocol (RFC 9082 and 9083): the registries' data as JSON over HTTPS. */
object Rdap {
    private const val TYPE = "application/rdap+json"
    private val HIDDEN = Regex("redacted|not disclosed|data protected|withheld", RegexOption.IGNORE_CASE)

    /** Reads IANA's list (RFC 9224) as ending → server. Only HTTPS servers. */
    fun parseServers(json: String): Map<String, String> = parsing {
        val services = JSONObject(json).getJSONArray("services")
        buildMap {
            for (i in 0 until services.length()) {
                val service = services.getJSONArray(i)
                val url = service.getJSONArray(1).strings().firstOrNull { it.startsWith("https://") } ?: continue
                service.getJSONArray(0).strings().forEach { put(it.lowercase(), url.removeSuffix("/") + "/") }
            }
        }
    }

    /** The longest ending in the list wins. */
    fun serverFor(domain: String, servers: Map<String, String>): String? =
        generateSequence(domain) { it.substringAfter('.', "").ifEmpty { null } }.firstNotNullOfOrNull(servers::get)

    /** Null when the domain isn't registered. */
    fun lookup(base: String, domain: String): Registration? {
        val url = base + "domain/" + domain
        val reply = Http.request(url, TYPE)
        when (reply.code) {
            200 -> Unit
            // Some registries call a subdomain an invalid request instead of not found.
            400, 404, 422 -> return null
            else -> throw IOException("HTTP ${reply.code}")
        }
        val json = reply.body.decodeToString()
        val registry = parse(json, domain, URL(url).host)
        if (registry.registrant.isNotEmpty()) return registry
        // .com and others only know the registrar, which is who has the registrant's data.
        val more = registrarLink(json) ?: return registry
        return try {
            val detail = Http.request(more, TYPE)
            if (detail.code != 200) registry
            else registry.copy(registrant = parse(detail.body.decodeToString(), domain, "").registrant)
        } catch (_: IOException) {
            registry
        }
    }

    fun parse(json: String, domain: String, source: String): Registration = parsing {
        val o = JSONObject(json)
        val entities = entities(o)
        val events = o.objects("events").associate { it.optString("eventAction") to it.optString("eventDate") }
        Registration(
            domain = o.optString("ldhName").lowercase().removeSuffix(".").ifEmpty { domain },
            source = source,
            registrant = entities.firstOrNull { it.role("registrant") }?.let(::contact).orEmpty(),
            registrar = entities.firstOrNull { it.role("registrar") }
                ?.let { card(it, "fn") ?: card(it, "org") ?: it.optString("handle").ifEmpty { null } },
            created = events["registration"],
            updated = events["last changed"],
            expires = events["expiration"],
            nameServers = o.objects("nameservers").map { it.optString("ldhName").lowercase().removeSuffix(".") }
                .filter { it.isNotEmpty() },
            status = o.optJSONArray("status")?.strings().orEmpty(),
            dnssec = o.optJSONObject("secureDNS")?.takeIf { it.has("delegationSigned") }?.optBoolean("delegationSigned"),
        )
    }

    fun registrarLink(json: String): String? = parsing {
        JSONObject(json).objects("links").firstOrNull {
            it.optString("rel") == "related" && it.optString("type") == TYPE && it.optString("href").startsWith("https://")
        }?.optString("href")
    }

    private fun entities(o: JSONObject): List<JSONObject> = o.objects("entities").flatMap { listOf(it) + entities(it) }

    private fun JSONObject.role(name: String) = optJSONArray("roles")?.strings().orEmpty().contains(name)

    private fun contact(entity: JSONObject): List<String> {
        val ids = entity.objects("publicIds").map { "${it.optString("type").uppercase()} ${it.optString("identifier")}".trim() }
        return (listOf(card(entity, "fn"), card(entity, "org")) + ids + listOf(card(entity, "email"), card(entity, "adr")))
            .filterNotNull().filter { it.isNotEmpty() }.distinct()
    }

    /** A property of the entity's contact card (jCard, RFC 7095): [name, parameters, type, value]. */
    private fun card(entity: JSONObject, name: String): String? {
        val properties = entity.optJSONArray("vcardArray")?.optJSONArray(1) ?: return null
        val property = (0 until properties.length()).mapNotNull(properties::optJSONArray)
            .firstOrNull { it.optString(0) == name } ?: return null
        val value = property.opt(3)
        val text = when {
            // Of an address, only the country (its last part) matters here.
            name == "adr" -> (value as? JSONArray)?.let { it.optString(it.length() - 1) }.orEmpty()
                .ifBlank { property.optJSONObject(1)?.optString("cc").orEmpty() }
            value is JSONArray -> value.strings().filter { it.isNotBlank() }.joinToString(", ")
            else -> value?.toString().orEmpty()
        }
        return text.trim().takeIf { it.isNotEmpty() && !HIDDEN.containsMatchIn(it) }
    }

    private fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }

    private fun JSONObject.objects(key: String): List<JSONObject> =
        optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()

    /** An answer that isn't what it should be counts as a failed request. */
    private inline fun <T> parsing(read: () -> T): T = try {
        read()
    } catch (e: JSONException) {
        throw IOException("Bad RDAP answer", e)
    }
}
