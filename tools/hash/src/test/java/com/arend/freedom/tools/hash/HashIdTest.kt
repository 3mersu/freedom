package com.arend.freedom.tools.hash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HashIdTest {
    private fun first(text: String) = HashId.identify(text)?.names?.first()

    @Test fun calculatedHashesAreRecognized() {
        Hashes.ofText("abc").forEach { (name, value) ->
            assertEquals(name, first(value))
            assertEquals(name, first(" ${value.uppercase()}\n"))
            assertFalse(HashId.identify(value)!!.certain)
        }
    }

    @Test fun sameSizeListsTheAlternatives() {
        val guess = HashId.identify("900150983cd24fb0d6963f7d28e17f72")!!
        assertTrue("NTLM" in guess.names)
        assertEquals(32, guess.hexDigits)
    }

    @Test fun marked() {
        mapOf(
            "$1\$salt$" + "a".repeat(22) to "md5crypt (Linux, Cisco)",
            "\$apr1\$salt$" + "a".repeat(22) to "Apache MD5 (apr1)",
            "$5\$rounds=5000\$salt$" + "a".repeat(43) to "sha256crypt (Linux)",
            "$6\$salt$" + "a".repeat(86) to "sha512crypt (Linux)",
            "\$argon2id\$v=19\$m=65536,t=3,p=4\$c2FsdA\$aGFzaA" to "Argon2id",
            "\$y\$j9T\$salt\$hash" to "yescrypt (Linux)",
            "\$P$" + "a".repeat(31) to "phpass (WordPress, phpBB)",
            "\$S$" + "a".repeat(52) to "Drupal 7 (SHA-512)",
            "pbkdf2_sha256\$600000\$salt\$hash=" to "Django PBKDF2",
            "{SHA}qZk+NkcGgWq6PiVxeFDCbJzQ2J0=" to "LDAP SHA (SHA-1)",
            "*" + "A".repeat(40) to "MySQL 4.1+",
            "md5" + "a".repeat(32) to "PostgreSQL MD5",
            "admin:500:${"a".repeat(32)}:${"b".repeat(32)}:::" to "Windows LM:NTLM",
        ).forEach { (text, name) ->
            assertEquals(text, name, first(text))
            assertTrue(text, HashId.identify(text)!!.certain)
        }
    }

    @Test fun otherWaysToWriteIt() {
        assertEquals("MD5", first("90:01:50:98:3c:d2:4f:b0:d6:96:3f:7d:28:e1:7f:72"))
        assertEquals("MD5 + salt", first("900150983cd24fb0d6963f7d28e17f72:s4lt"))
        assertEquals("MD5 (Base64)", first("kAFQmDzST7DWlj99KOF/cg=="))
        assertEquals("SHA-1 (Base64)", first("qZk+NkcGgWq6PiVxeFDCbJzQ2J0="))
        assertEquals("DES crypt (Unix)", first("ab./cdEFgh123"))
    }

    @Test fun unknown() {
        listOf("", "abc", "hello world", "900150983cd24fb0d6963f7d28e17f7", "z".repeat(32), "$2b$10\$short").forEach {
            assertNull(it, HashId.identify(it))
        }
    }
}
