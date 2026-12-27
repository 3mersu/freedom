package com.arend.freedom.tools.hash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HashesTest {
    private val abc = Hashes.ofText("abc")

    @Test fun knownValues() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", abc["MD5"])
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", abc["SHA-1"])
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", abc["SHA-256"])
        assertEquals(
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a" +
                "2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f",
            abc["SHA-512"],
        )
    }

    @Test fun readsWholeStreamAndReportsProgress() {
        val bytes = ByteArray(200_000) { it.toByte() }
        var last = 0L
        val r = Hashes.ofStream(bytes.inputStream()) { last = it }
        assertEquals(200_000L, last)
        assertEquals(java.security.MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }, r["MD5"])
    }

    @Test fun compareOneHash() {
        assertEquals(listOf("MD5"), Hashes.compare(abc, " 900150983CD24FB0D6963F7D28E17F72 ").matching)
        assertTrue(Hashes.compare(abc, "90:01:50:98:3c:d2:4f:b0:d6:96:3f:7d:28:e1:7f:72").ok)
        val wrong = Hashes.compare(abc, "900150983cd24fb0d6963f7d28e17f73")
        assertFalse(wrong.ok)
        assertEquals(listOf("MD5"), wrong.different)
    }

    @Test fun compareIncompleteOrOtherText() {
        listOf("deadbeef", "", "not a hash", "900150983cd24fb0d6963f7d28e17f7").forEach {
            assertFalse(it, Hashes.compare(abc, it).comparable)
        }
    }

    @Test fun compareChecksumFiles() {
        val sha = abc.getValue("SHA-256")
        assertTrue(Hashes.compare(abc, "$sha  abc.txt").ok)
        assertTrue(Hashes.compare(abc, "$sha *abc.txt\n").ok)
        assertTrue(Hashes.compare(abc, "SHA256 (abc.txt) = $sha").ok)
        assertTrue(Hashes.compare(abc, "sha256:$sha").ok)
        assertTrue(Hashes.compare(abc, "${"0".repeat(64)}  other.iso\n$sha  abc.txt").ok)
    }

    /** A good MD5 must not hide a SHA-256 that differs. */
    @Test fun compareNeedsEveryAlgorithmToMatch() {
        val c = Hashes.compare(abc, "MD5: ${abc["MD5"]}\nSHA-256: ${"0".repeat(64)}")
        assertFalse(c.ok)
        assertEquals(listOf("MD5"), c.matching)
        assertEquals(listOf("SHA-256"), c.different)
    }
}
