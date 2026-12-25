package com.arend.freedom.tools.encoder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecsTest {
    private fun ByteArray?.text() = this?.decodeToString()

    @Test fun base64KnownVectors() {
        // RFC 4648, section 10.
        val vectors = mapOf("" to "", "f" to "Zg==", "fo" to "Zm8=", "foo" to "Zm9v", "foob" to "Zm9vYg==", "fooba" to "Zm9vYmE=", "foobar" to "Zm9vYmFy")
        for ((plain, encoded) in vectors) {
            assertEquals(encoded, Codecs.toBase64(plain))
            assertEquals(plain, Codecs.fromBase64(encoded).text())
        }
        assertEquals("b2zDoQ==", Codecs.toBase64("olá"))
    }

    @Test fun base64DecodesEveryByte() {
        val all = ByteArray(256) { it.toByte() }
        assertArrayEquals(all, Codecs.fromBase64(java.util.Base64.getEncoder().encodeToString(all)))
        assertArrayEquals(all, Codecs.fromBase64(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(all)))
    }

    @Test fun base64Variants() {
        assertEquals("fn5-Pz8_", Codecs.toBase64("~~~???", urlSafe = true))
        assertEquals("fn5+Pz8/", Codecs.toBase64("~~~???"))
        assertEquals("Zg", Codecs.toBase64("f", urlSafe = true))
        assertEquals("foob", Codecs.fromBase64("Zm9v\n Yg").text())
        assertEquals("leftover bits are ignored", "f", Codecs.fromBase64("Zh==").text())
        assertNull(Codecs.fromBase64("Zm9vY"))
        assertNull(Codecs.fromBase64("Zm9*"))
        assertNull(Codecs.fromBase64("Zg==Zg=="))
    }

    @Test fun hex() {
        assertEquals("6f6cc3a1", Codecs.toHex("olá".encodeToByteArray()))
        for (s in listOf("4869", "48 69", "48:69", "0x48, 0x69", "\\x48\\x69", "0x4869", "48\n69")) assertEquals(s, "Hi", Codecs.fromHex(s).text())
        assertEquals("olá", Codecs.fromHex("6F6CC3A1").text())
        assertNull(Codecs.fromHex("486"))
        assertNull(Codecs.fromHex("4g"))
        assertNull(Codecs.fromHex("٤٨"))
    }

    @Test fun url() {
        assertEquals("a%20b%26c%3D%2F%3Fol%C3%A1~-._", Codecs.toUrl("a b&c=/?olá~-._"))
        assertEquals("a b&c=/?olá", Codecs.fromUrl("a%20b%26c%3d%2F%3Fol%C3%A1").text())
        assertEquals("a+b", Codecs.fromUrl("a+b").text())
        assertEquals("a b+", Codecs.fromUrl("a+b%2B", plusAsSpace = true).text())
        assertEquals("100% é %zz %4", Codecs.fromUrl("100% é %zz %4").text())
        assertEquals("A", Codecs.fromUrl("%41").text())
    }

    @Test fun rot() {
        assertEquals("Uryyb, Jbeyq! 123 á", Codecs.rot("Hello, World! 123 á"))
        assertEquals("Hello", Codecs.rot(Codecs.rot("Hello")))
        assertEquals("def abc", Codecs.rot("abc xyz", 3))
        assertEquals("abc xyz", Codecs.rot("def abc", -3))
    }

    @Test fun showsBinaryAsHex() {
        assertEquals(Decoded("olá\n"), Codecs.show("olá\n".encodeToByteArray()))
        assertEquals(Decoded("fffe", binary = true), Codecs.show(byteArrayOf(-1, -2)))
        assertEquals(Decoded("4100", binary = true), Codecs.show(byteArrayOf(65, 0)))
        assertTrue(Codecs.show(ByteArray(0)).text.isEmpty())
    }
}
