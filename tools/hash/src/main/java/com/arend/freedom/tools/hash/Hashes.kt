package com.arend.freedom.tools.hash

import java.io.InputStream
import java.security.MessageDigest

/** Checksum helpers (no Android dependency, unit-tested). */
object Hashes {
    val algorithms = listOf("MD5", "SHA-1", "SHA-256", "SHA-512")

    fun ofText(text: String): Map<String, String> = ofStream(text.byteInputStream())

    fun ofStream(input: InputStream): Map<String, String> {
        val digests = algorithms.associateWith { MessageDigest.getInstance(it) }
        val buf = ByteArray(64 * 1024)
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                digests.values.forEach { d -> d.update(buf, 0, n) }
            }
        }
        return digests.mapValues { (_, d) -> d.digest().joinToString("") { b -> "%02x".format(b) } }
    }

    /** Which result (if any) equals [expected], ignoring case and spaces. */
    fun matching(results: Map<String, String>, expected: String): String? {
        val e = expected.trim().lowercase().replace(" ", "")
        if (e.isEmpty()) return null
        return results.entries.firstOrNull { it.value == e }?.key
    }
}
