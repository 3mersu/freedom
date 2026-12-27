package com.arend.freedom.tools.hash

import java.io.InputStream
import java.security.MessageDigest

/**
 * How pasted checksums compare with the calculated ones. Usually only one algorithm is present, but a
 * download page may list several: all of them must match.
 */
data class Comparison(val matching: List<String>, val different: List<String>) {
    /** False when the pasted text has no checksum of a calculated algorithm. */
    val comparable: Boolean get() = matching.isNotEmpty() || different.isNotEmpty()
    val ok: Boolean get() = matching.isNotEmpty() && different.isEmpty()
}

/** Checksum helpers (no Android dependency, unit-tested). */
object Hashes {
    val algorithms = listOf("MD5", "SHA-1", "SHA-256", "SHA-512")

    private val hexRun = Regex("(?<![0-9A-Za-z])[0-9a-fA-F]+(?![0-9A-Za-z])")
    private val separators = Regex("[\\s:-]+")

    fun ofText(text: String): Map<String, String> = ofStream(text.byteInputStream())

    /** [onRead] gets the total of bytes read so far; it may throw to stop. */
    fun ofStream(input: InputStream, onRead: (Long) -> Unit = {}): Map<String, String> {
        val digests = algorithms.associateWith { MessageDigest.getInstance(it) }
        val buf = ByteArray(64 * 1024)
        var total = 0L
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                digests.values.forEach { d -> d.update(buf, 0, n) }
                total += n
                onRead(total)
            }
        }
        return digests.mapValues { (_, d) -> d.digest().joinToString("") { b -> "%02x".format(b) } }
    }

    /**
     * Compares [results] with the checksums found in [expected]: a lone hash, a "hash  file" line, a whole
     * SHA256SUMS list (one of its lines must match) or bytes separated by spaces, colons or hyphens.
     */
    fun compare(results: Map<String, String>, expected: String): Comparison {
        val joined = expected.replace(separators, "").lowercase()
        val candidates = hexRun.findAll(expected).map { it.value.lowercase() }.toSet() +
            if (joined.all { it in "0123456789abcdef" }) setOf(joined) else emptySet()
        val present = results.filterValues { value -> candidates.any { it.length == value.length } }
        val (matching, different) = present.entries.partition { it.value in candidates }
        return Comparison(matching.map { it.key }, different.map { it.key })
    }
}
