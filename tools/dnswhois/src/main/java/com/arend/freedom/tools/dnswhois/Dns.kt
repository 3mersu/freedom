package com.arend.freedom.tools.dnswhois

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress

enum class RecordType(val code: Int) { A(1), AAAA(28), CNAME(5), MX(15), NS(2), TXT(16), SOA(6) }

data class DnsRecord(val name: String, val type: RecordType, val ttl: Long, val value: String)

/** [exists] is false when the DNS says there is no such name at all. */
data class DnsAnswer(val exists: Boolean, val records: List<DnsRecord>)

/**
 * DNS over HTTPS (RFC 8484) with public resolvers. It uses the binary DNS format because the
 * resolvers' JSON has no standard and changes without notice.
 */
object Dns {
    val RESOLVERS = listOf("https://cloudflare-dns.com/dns-query", "https://dns.google/dns-query")

    private const val NXDOMAIN = 3
    private const val MESSAGE = "application/dns-message"

    /** Tries the next resolver when one can't be reached or can't answer. */
    fun lookup(name: String, type: RecordType): DnsAnswer {
        var failure = IOException("no resolver")
        for (url in RESOLVERS) {
            try {
                val reply = Http.request(url, MESSAGE, query(name, type))
                if (reply.code != 200) throw IOException("HTTP ${reply.code}")
                return parse(reply.body)
            } catch (e: IOException) {
                failure = e
            }
        }
        throw failure
    }

    fun query(name: String, type: RecordType): ByteArray = ByteArrayOutputStream().apply {
        // Id 0 (the reply is matched by the HTTP request), recursion desired, one question.
        write(byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        name.split('.').forEach { label ->
            write(label.length)
            write(label.toByteArray(Charsets.US_ASCII))
        }
        write(byteArrayOf(0, 0, type.code.toByte(), 0, 1))
    }.toByteArray()

    fun parse(message: ByteArray): DnsAnswer = try {
        Reader(message).answer()
    } catch (e: IndexOutOfBoundsException) {
        throw IOException("Bad DNS message", e)
    }

    private class Reader(private val data: ByteArray) {
        private var at = 0

        private fun u8() = data[at++].toInt() and 0xFF
        private fun u16() = u8() shl 8 or u8()
        private fun u32() = u16().toLong() shl 16 or u16().toLong()

        fun answer(): DnsAnswer {
            at = 2
            val flags = u16()
            val code = flags and 0xF
            if (flags and 0x8000 == 0 || (code != 0 && code != NXDOMAIN)) throw IOException("DNS error $code")
            val questions = u16()
            val answers = u16()
            at = 12
            repeat(questions) { name(); at += 4 }
            val records = (1..answers).mapNotNull { record() }
            return DnsAnswer(code != NXDOMAIN, records)
        }

        /** Null for types this app doesn't show, such as signatures. */
        private fun record(): DnsRecord? {
            val owner = name()
            val code = u16()
            at += 2
            val ttl = u32()
            val length = u16()
            val end = at + length
            val type = RecordType.entries.firstOrNull { it.code == code }
            val value = type?.let { value(it, length, end) }
            at = end
            return value?.let { DnsRecord(owner, type, ttl, it) }
        }

        private fun value(type: RecordType, length: Int, end: Int): String = when (type) {
            RecordType.A, RecordType.AAAA -> {
                if (length != (if (type == RecordType.A) 4 else 16)) throw IOException("Bad address")
                val bytes = data.copyOfRange(at, end)
                if (type == RecordType.A) InetAddress.getByAddress(bytes).hostAddress.orEmpty() else ipv6(bytes)
            }
            RecordType.CNAME, RecordType.NS -> name()
            RecordType.MX -> "${u16()} ${name()}"
            RecordType.TXT -> {
                // Long texts come in pieces of up to 255 bytes that belong together.
                val text = ByteArrayOutputStream()
                while (at < end) {
                    val size = u8()
                    if (at + size > end) throw IOException("Bad text")
                    text.write(data, at, size)
                    at += size
                }
                text.toByteArray().decodeToString().map { if (it.isISOControl()) ' ' else it }.joinToString("")
            }
            RecordType.SOA -> (listOf(name(), name()) + List(5) { u32().toString() }).joinToString(" ")
        }

        /** A name may end with a pointer to an earlier part of the message. */
        private fun name(): String {
            val labels = mutableListOf<String>()
            var back = -1
            var jumps = 0
            while (true) {
                val size = u8()
                if (size == 0) break
                if (size and 0xC0 == 0xC0) {
                    val target = (size and 0x3F shl 8) or u8()
                    if (back < 0) back = at
                    if (++jumps > 64) throw IOException("DNS name loop")
                    at = target
                } else {
                    labels += String(data, at, size, Charsets.ISO_8859_1)
                    at += size
                    if (labels.size > 128) throw IOException("DNS name too long")
                }
            }
            if (back >= 0) at = back
            return labels.joinToString(".").ifEmpty { "." }
        }
    }

    /** Short form (RFC 5952): the longest run of zeros becomes "::". Java always writes all the groups. */
    private fun ipv6(bytes: ByteArray): String {
        val groups = (0 until 16 step 2).map { (bytes[it].toInt() and 0xFF shl 8) or (bytes[it + 1].toInt() and 0xFF) }
        var start = 0
        var size = 0
        for (from in groups.indices) {
            val run = groups.drop(from).takeWhile { it == 0 }.size
            if (run > size) { start = from; size = run }
        }
        fun text(part: List<Int>) = part.joinToString(":") { it.toString(16) }
        return if (size < 2) text(groups) else text(groups.take(start)) + "::" + text(groups.drop(start + size))
    }
}
