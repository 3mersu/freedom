package com.arend.freedom.tools.dnswhois

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** The classic WHOIS (RFC 3912): one line sent to port 43, free text back. */
object Whois {
    private const val IANA = "whois.iana.org"
    private val HOST = Regex("[a-z0-9.-]+\\.[a-z0-9-]+")

    private val NOT_FOUND = Regex(
        "^(no match|not found|no entries found|no data found|no object found|nothing found|domain not found|" +
            "no information|(domain )?status: *(free|available)$|.*\\b(is available|not registered|not found|no match)\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val REGISTRANT = listOf("registrant name", "registrant organization", "registrant organisation", "registrant", "owner", "holder", "registrant country")
    private val REGISTRAR = listOf("registrar", "registrar name", "sponsoring registrar")
    private val CREATED = listOf("creation date", "created", "created on", "registered on", "registered", "registration time", "registration date")
    private val UPDATED = listOf("updated date", "last updated", "last-update", "changed", "last modified", "modified")
    private val EXPIRES = listOf("registry expiry date", "registrar registration expiration date", "expiry date", "expiration date", "expiration time", "expires on", "expires", "paid-till")
    private val NAME_SERVERS = listOf("name server", "name servers", "nserver", "nameserver", "nameservers")
    private val STATUS = listOf("domain status", "status", "state")

    /** WHOIS server of an ending, from IANA; null when it has none. */
    fun serverFor(ending: String): String? = parseServer(ask(IANA, ending))

    fun parseServer(text: String): String? =
        fields(text).firstOrNull { it.first == "whois" }?.second?.lowercase()?.takeIf(HOST::matches)

    /** Null when the domain isn't registered. */
    fun lookup(server: String, domain: String): Registration? {
        val question = if (server == "whois.denic.de") "-T dn $domain" else domain
        return parse(ask(server, question), domain, server)
    }

    fun parse(text: String, domain: String, source: String): Registration? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it[0] !in "%#>" }.toList()
        if (text.isBlank()) throw IOException("Empty WHOIS answer")
        val fields = fields(text)
        fun all(keys: List<String>) = keys.flatMap { key -> fields.filter { it.first == key }.map { it.second } }.distinct()
        fun one(keys: List<String>) = all(keys).firstOrNull()

        val registration = Registration(
            domain = domain,
            source = source,
            registrant = all(REGISTRANT).filterNot { it.contains("redacted", ignoreCase = true) },
            registrar = one(REGISTRAR),
            created = one(CREATED),
            updated = one(UPDATED),
            expires = one(EXPIRES),
            // Some registries put the server's address on the same line.
            nameServers = all(NAME_SERVERS).map { it.substringBefore(' ').lowercase().removeSuffix(".") }.distinct(),
            status = all(STATUS).map { it.substringBefore(" http") },
            raw = text.trim(),
        )
        val empty = registration.registrar == null && registration.created == null && registration.nameServers.isEmpty()
        // The message may come as a comment ("% No match for…"), so look at every line.
        val absent = text.lineSequence().any { NOT_FOUND.containsMatchIn(it.trim().trimStart('%', '#', '>', ' ')) }
        return registration.takeUnless { empty && (absent || lines.isEmpty()) }
    }

    /** "Key: value" lines, with the key in lower case. */
    private fun fields(text: String): List<Pair<String, String>> = text.lineSequence().mapNotNull { raw ->
        val line = raw.trim()
        val colon = line.indexOf(':')
        if (colon <= 0 || line[0] in "%#>") return@mapNotNull null
        val value = line.substring(colon + 1).trim()
        if (value.isEmpty()) null else line.substring(0, colon).trimEnd('.', ' ').lowercase() to value
    }.toList()

    private fun ask(server: String, question: String): String = Socket().use { socket ->
        socket.connect(InetSocketAddress(server, 43), Http.TIMEOUT_MS)
        socket.soTimeout = Http.TIMEOUT_MS
        socket.getOutputStream().apply {
            write("$question\r\n".toByteArray(Charsets.US_ASCII))
            flush()
        }
        val bytes = Http.read(socket.getInputStream())
        // Mostly UTF-8, but older servers still answer in Latin-1.
        val text = bytes.decodeToString()
        if ('\uFFFD' in text) String(bytes, Charsets.ISO_8859_1) else text
    }
}
