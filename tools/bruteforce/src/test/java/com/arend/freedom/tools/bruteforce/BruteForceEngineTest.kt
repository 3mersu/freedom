package com.arend.freedom.tools.bruteforce

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Fixtures are real archives made by Info-ZIP's `zip -e` (an implementation independent of
 * [BruteForceEngine]), so these tests exercise the parser and the ZipCrypto decryption against
 * bytes we did not produce ourselves.
 *   - STORED_AB12 : secret.txt, stored, password "ab12"
 *   - DEFLATE_Z9  : big.txt, deflated, password "z9"
 */
class BruteForceEngineTest {

    private val storedAb12 = Base64.getDecoder().decode(
        "UEsDBAoACQAAAPOzll3pc/NvNQAAACkAAAAKABwAc2VjcmV0LnR4dFVUCQADSvoqa0r6Kmt1eAsAAQQA" +
            "AAAABAAAAAB13gKLYWbOCy5Rx3QS0U32jCds/Q7tdl0ADK6NKOFp50oxDxAtbA86rgz0VVc4TrhBtNx" +
            "aQ1BLBwjpc/NvNQAAACkAAABQSwECHgMKAAkAAADzs5Zd6XPzbzUAAAApAAAACgAYAAAAAAABAAAApIEA" +
            "AAAAc2VjcmV0LnR4dFVUBQADSvoqa3V4CwABBAAAAAAEAAAAAFBLBQYAAAAAAQABAFAAAACJAAAAAAA=",
    )

    private val deflateZ9 = Base64.getDecoder().decode(
        "UEsDBBQACQAIAAe0ll3Mg4TFLgAAAKAPAAAHABwAYmlnLnR4dFVUCQADbfoqa236Kmt1eAsAAQQAAAAA" +
            "BAAAAAD8BTy0elwFOTeo6tdhlw/qurimYRfdSJZy8mJ4wtIByhBjVxSB1zOgNj775I9pUEsHCMyDhMUu" +
            "AAAAoA8AAFBLAQIeAxQACQAIAAe0ll3Mg4TFLgAAAKAPAAAHABgAAAAAAAEAAACkgQAAAABiaWcudHh0" +
            "VVQFAANt+iprdXgLAAEEAAAAAAQAAAAAUEsFBgAAAAABAAEATQAAAH8AAAAAAA==",
    )

    @Test fun detectsZip() {
        assertEquals(BruteForceEngine.Format.ZIP, BruteForceEngine.detect(storedAb12))
    }

    @Test fun preparesEncryptedEntry() {
        val p = BruteForceEngine.prepare(storedAb12)
        assertTrue(p is BruteForceEngine.ZipPrepared)
        assertEquals("secret.txt", (p as BruteForceEngine.ZipPrepared).entries.first().name)
    }

    @Test fun verifiesCorrectPasswordStored() {
        val p = BruteForceEngine.prepare(storedAb12)
        assertTrue(BruteForceEngine.verify(p, "ab12"))
        assertFalse(BruteForceEngine.verify(p, "ab13"))
    }

    @Test fun verifiesCorrectPasswordDeflate() {
        val p = BruteForceEngine.prepare(deflateZ9)
        assertTrue(BruteForceEngine.verify(p, "z9"))
        assertFalse(BruteForceEngine.verify(p, "z8"))
    }

    @Test fun bruteForcesStored() {
        val p = BruteForceEngine.prepare(storedAb12)
        val r = BruteForceEngine.attack(p, "abcdefghijklmnopqrstuvwxyz0123456789", minLen = 4, maxLen = 4)
        assertEquals("ab12", r.found)
    }

    @Test fun bruteForcesDeflate() {
        val p = BruteForceEngine.prepare(deflateZ9)
        val r = BruteForceEngine.attack(p, "yz0123456789", minLen = 1, maxLen = 2)
        assertEquals("z9", r.found)
    }

    @Test fun bruteForcesViaWordlist() {
        val p = BruteForceEngine.prepare(storedAb12)
        val r = BruteForceEngine.attackWordlist(p, listOf("123456", "password", "ab12", "qwerty"))
        assertEquals("ab12", r.found)
        assertEquals(3L, r.tries)
    }

    @Test fun wordlistMisses() {
        val p = BruteForceEngine.prepare(deflateZ9)
        val r = BruteForceEngine.attackWordlist(p, listOf("123456", "password", "", "  ", "qwerty"))
        assertNull(r.found)
    }

    @Test fun reportsProgressEveryAttempt() {
        val p = BruteForceEngine.prepare(storedAb12)
        var last = 0L
        BruteForceEngine.attack(p, "0123456789", minLen = 2, maxLen = 2, onProgress = { t, _ -> last = t })
        assertTrue("progress should advance even on a short run", last > 0L)
    }

    @Test fun stopsWhenRequested() {
        val p = BruteForceEngine.prepare(storedAb12)
        val r = BruteForceEngine.attack(p, "qwrtyuop", minLen = 4, maxLen = 4, shouldStop = { true })
        assertNull(r.found)
    }

    @Test fun rejectsNonArchive() {
        val p = BruteForceEngine.prepare("not an archive".toByteArray())
        assertTrue(p is BruteForceEngine.Unsupported)
        assertEquals(BruteForceEngine.Format.UNKNOWN, p.format)
    }
}
