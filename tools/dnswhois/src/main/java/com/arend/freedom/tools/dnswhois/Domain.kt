package com.arend.freedom.tools.dnswhois

import java.net.IDN

/** Turns what the user typed or pasted into a domain name, and finds which part of it is registered. */
object Domain {
    private val LABEL = Regex("[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")

    /** Second-level names that registries use as categories, as in example.com.br or example.co.uk. */
    private val CATEGORIES = setOf("com", "net", "org", "gov", "edu", "mil", "co", "ac", "or", "ne", "go", "gob", "gouv", "nom", "me", "ltd", "plc", "sch", "nhs")

    /** Accepts links and e-mail addresses too; accents become punycode. Null when it isn't a domain. */
    fun clean(text: String): String? {
        val host = text.trim()
            .substringAfter("://")
            .takeWhile { it !in "/?#" }
            .substringAfterLast('@')
            .substringBefore(':')
            .removeSuffix(".")
        val ascii = try {
            IDN.toASCII(host).lowercase()
        } catch (_: IllegalArgumentException) {
            return null
        }
        val labels = ascii.split('.')
        return ascii.takeIf {
            it.length <= 253 && labels.size >= 2 && labels.all(LABEL::matches) &&
                // The last label is never a number: this is an IP address.
                !labels.last().all(Char::isDigit)
        }
    }

    /**
     * Names to ask the registry for, in order. Only the registered domain has a record, so
     * www.example.com.br also tries example.com.br, but never com.br.
     */
    fun candidates(domain: String): List<String> {
        val labels = domain.split('.')
        val category = labels.size > 2 && labels.last().length == 2 && labels[labels.size - 2] in CATEGORIES
        val shortest = if (category) 3 else 2
        return (labels.size downTo shortest)
            .map { labels.takeLast(it).joinToString(".") }
            .filter { '_' !in it }
    }
}
