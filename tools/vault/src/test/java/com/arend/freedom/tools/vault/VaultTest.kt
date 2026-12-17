package com.arend.freedom.tools.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class VaultTest {
    @Test fun pbkdf2MatchesJdk() {
        val salt = "saltSALTsaltSALT".toByteArray()
        val pw = "correct horse battery staple".toCharArray()
        val jdk = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, 1000, 256)).encoded
        assertArrayEquals(jdk, VaultCrypto.pbkdf2(pw, salt, 1000, 32))
        // RFC 7914 test vector, first 32 bytes.
        val v = VaultCrypto.pbkdf2("passwd".toCharArray(), "salt".toByteArray(), 1, 32)
        assertEquals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc", v.joinToString("") { "%02x".format(it) })
    }

    @Test fun roundTripAndWrongPassword() {
        val vault = Vault().upsert(Entry(title = "Email", username = "me", password = "s3cr3t!")).upsert(Entry(title = "Bank"))
        val enc = VaultCrypto.encrypt(vault.toJson(), "master-pass".toCharArray(), iterations = 2000)
        assertEquals(vault, Vault.fromJson(VaultCrypto.decrypt(enc, "master-pass".toCharArray())))
        assertTrue(runCatching { VaultCrypto.decrypt(enc, "wrong".toCharArray()) }.exceptionOrNull() is VaultCrypto.WrongPassword)
        enc[enc.size - 1] = (enc[enc.size - 1] + 1).toByte()
        assertTrue(runCatching { VaultCrypto.decrypt(enc, "master-pass".toCharArray()) }.exceptionOrNull() is VaultCrypto.WrongPassword)
        // Same data, new salt and IV every time.
        assertNotEquals(
            VaultCrypto.encrypt(byteArrayOf(1), "a".toCharArray(), 1000).toList(),
            VaultCrypto.encrypt(byteArrayOf(1), "a".toCharArray(), 1000).toList(),
        )
    }

    @Test fun searchEditAndRemove() {
        val e = Entry(title = "GitHub", username = "freedom", url = "github.com")
        var v = Vault().upsert(e).upsert(Entry(title = "aliexpress"))
        assertEquals(listOf("aliexpress", "GitHub"), v.search("").map { it.title })
        assertEquals(listOf("GitHub"), v.search("FREE").map { it.title })
        v = v.upsert(e.copy(password = "x"))
        assertEquals(2, v.entries.size)
        assertEquals("x", v.entries.first { it.id == e.id }.password)
        assertEquals(1, v.remove(e.id).entries.size)
    }

    @Test fun generatorUsesEveryKindAndLength() {
        repeat(50) {
            val p = PasswordGenerator.generate(16)
            assertEquals(16, p.length)
            assertTrue(p.any { it.isUpperCase() } && p.any { it.isLowerCase() } && p.any { it.isDigit() } && p.any { !it.isLetterOrDigit() })
        }
        assertTrue(PasswordGenerator.generate(4, upper = false, digits = false, symbols = false).all { it.isLowerCase() })
        assertTrue(PasswordGenerator.entropyBits(PasswordGenerator.generate(20)) > 100)
        assertTrue(PasswordGenerator.entropyBits("aaaaaaaa") < 30)
    }
}
