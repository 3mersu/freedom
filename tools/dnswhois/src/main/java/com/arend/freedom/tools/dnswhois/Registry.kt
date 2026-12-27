package com.arend.freedom.tools.dnswhois

import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** What a registry says about a domain. Null or empty: it didn't say. */
data class Registration(
    val domain: String,
    /** Server that answered. */
    val source: String,
    /** Name, organization, document, e-mail and country, whichever are public. */
    val registrant: List<String> = emptyList(),
    val registrar: String? = null,
    val created: String? = null,
    val updated: String? = null,
    val expires: String? = null,
    val nameServers: List<String> = emptyList(),
    val status: List<String> = emptyList(),
    val dnssec: Boolean? = null,
    /** The whole answer, when it came as text. */
    val raw: String? = null,
)

sealed interface RegistryResult {
    data class Found(val registration: Registration) : RegistryResult
    data object NotRegistered : RegistryResult
    /** This ending has no public registration service. */
    data object Unsupported : RegistryResult
}

/**
 * Registration data: RDAP, the official successor of WHOIS, and the classic WHOIS (port 43) for
 * the endings that don't have RDAP yet or when it fails.
 */
object Registry {
    private const val BOOTSTRAP = "https://data.iana.org/rdap/dns.json"

    /** IANA's list of RDAP servers, kept while the app is open. */
    private val servers = AtomicReference<Map<String, String>?>(null)

    fun lookup(domain: String): RegistryResult {
        val names = Domain.candidates(domain)
        if (names.isEmpty()) return RegistryResult.NotRegistered
        val rdapFailure = try {
            val base = Rdap.serverFor(domain, rdapServers())
            if (base != null) return first(names) { Rdap.lookup(base, it) }
            null
        } catch (e: IOException) {
            e
        }
        val whois = Whois.serverFor(domain.substringAfterLast('.'))
            ?: if (rdapFailure != null) throw rdapFailure else return RegistryResult.Unsupported
        return first(names) { Whois.lookup(whois, it) }
    }

    private fun first(names: List<String>, find: (String) -> Registration?): RegistryResult =
        names.firstNotNullOfOrNull(find)?.let { RegistryResult.Found(it) } ?: RegistryResult.NotRegistered

    private fun rdapServers(): Map<String, String> = servers.get() ?: run {
        val reply = Http.request(BOOTSTRAP, "application/json")
        if (reply.code != 200) throw IOException("HTTP ${reply.code}")
        Rdap.parseServers(reply.body.decodeToString()).also { servers.set(it) }
    }
}
