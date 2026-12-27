package com.arend.freedom.tools.nfc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NdefContentTest {
    private fun bytes(hex: String) = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun textKeepsAccentsAndLanguage() {
        val record = NdefContent.text("Olá", "pt")
        assertArrayEquals(bytes("02 70 74 4F 6C C3 A1"), record.payload)
        assertEquals(Content.Text("pt", "Olá"), NdefContent.decode(record))
    }

    @Test
    fun readsUtf16Text() {
        val payload = bytes("82 65 6E") + "Olá".toByteArray(Charsets.UTF_16BE)
        assertEquals(Content.Text("en", "Olá"), NdefContent.decode(Record(1, "T".toByteArray(), payload)))
    }

    @Test
    fun linksAreShortenedWithTheLongestPrefix() {
        val cases = mapOf(
            "https://www.exemplo.com" to 2, "https://exemplo.com" to 4, "http://exemplo.com" to 3,
            "tel:+5511999999999" to 5, "mailto:a@b.com" to 6, "geo:-23.5,-46.6" to 0, "urn:nfc:sn" to 0x23,
        )
        for ((uri, code) in cases) {
            val record = NdefContent.link(uri)
            assertEquals(uri, code, record.payload[0].toInt())
            assertEquals(Content.Link(uri), NdefContent.decode(record))
        }
    }

    @Test
    fun completesTypedLinks() {
        assertEquals("https://exemplo.com", NdefContent.cleanLink(" exemplo.com "))
        assertEquals("https://exemplo.com:8080/a", NdefContent.cleanLink("exemplo.com:8080/a"))
        assertEquals("https://localhost:3000", NdefContent.cleanLink("localhost:3000"))
        assertEquals("http://exemplo.com", NdefContent.cleanLink("HTTP://exemplo.com"))
        assertEquals("tel:190", NdefContent.cleanLink("tel:190"))
        assertNull(NdefContent.cleanLink(""))
        assertNull(NdefContent.cleanLink("tel:"))
        assertNull(NdefContent.cleanLink("dois nomes"))
    }

    @Test
    fun contactEscapesSpecialCharacters() {
        val record = NdefContent.contact("Silva; Ana", "+55 11 9999", "", "A, B")
        assertEquals("text/vcard", record.typeName)
        assertEquals(
            Content.Contact(
                "BEGIN:VCARD\r\nVERSION:3.0\r\nN:;Silva\\; Ana;;;\r\nFN:Silva\\; Ana\r\nORG:A\\, B\r\nTEL:+55 11 9999\r\nEND:VCARD\r\n",
            ),
            NdefContent.decode(record),
        )
    }

    @Test
    fun wifiRoundTrip() {
        assertEquals(
            Content.Wifi(listOf(WifiNetwork("Casa", "segredo123", WifiNetwork.WPA_WPA2))),
            NdefContent.decode(NdefContent.wifi("Casa", "segredo123")),
        )
        val open = NdefContent.wifi("Praça", "")
        assertEquals(Content.Wifi(listOf(WifiNetwork("Praça", "", WifiNetwork.OPEN))), NdefContent.decode(open))
        // Credential, network index, name: the layout that Android reads.
        assertArrayEquals(bytes("10 0E 00 29 10 26 00 01 01 10 45 00 06"), open.payload.copyOf(13))
    }

    @Test
    fun wifiLimits() {
        assertTrue(NdefContent.validWifi("Casa", ""))
        assertTrue(NdefContent.validWifi("Casa", "12345678"))
        assertTrue(NdefContent.validWifi("Casa", "a".repeat(64)))
        assertFalse(NdefContent.validWifi("Casa", "g".repeat(64)))
        assertFalse(NdefContent.validWifi("Casa", "1234567"))
        assertFalse(NdefContent.validWifi("", "12345678"))
        assertFalse(NdefContent.validWifi("a".repeat(33), ""))
    }

    @Test
    fun readsSmartPoster() {
        // Two records inside: the title "Oi" and http://a.co
        val payload = bytes("91 01 05 54 02 70 74 4F 69 51 01 05 55 03 61 2E 63 6F")
        assertEquals(Content.SmartPoster("http://a.co", listOf("Oi")), NdefContent.decode(Record(1, "Sp".toByteArray(), payload)))
    }

    @Test
    fun readsOtherKinds() {
        fun decode(tnf: Int, type: String, payload: ByteArray) = NdefContent.decode(Record(tnf, type.toByteArray(), payload))
        assertEquals(Content.Empty, decode(0, "", ByteArray(0)))
        assertEquals(Content.App("com.exemplo"), decode(4, "android.com:pkg", "com.exemplo".toByteArray()))
        assertEquals(Content.Data("application/json", "{}"), decode(2, "application/json", "{}".toByteArray()))
        assertEquals(Content.Data("image/png", null), decode(2, "image/png", bytes("89 50 4E 47 00")))
        assertEquals(Content.Link("https://a.co"), decode(3, "https://a.co", ByteArray(0)))
        assertEquals(Content.Unknown, decode(5, "", byteArrayOf(1)))
    }

    @Test
    fun malformedRecordsAreUnknown() {
        fun wellKnown(type: String, payload: ByteArray) = NdefContent.decode(Record(1, type.toByteArray(), payload))
        assertEquals(Content.Unknown, wellKnown("T", ByteArray(0)))
        assertEquals(Content.Unknown, wellKnown("T", bytes("05 65")))
        assertEquals(Content.Unknown, wellKnown("U", bytes("7F 61")))
        assertEquals(Content.Unknown, wellKnown("Sp", bytes("D1 01 FF 55")))
        assertEquals(Content.Unknown, wellKnown("Sp", bytes("C1 01 FF FF FF FF 55"))) // negative size
        val wifi = NdefContent.wifi("Casa", "segredo123")
        assertEquals(Content.Unknown, NdefContent.decode(Record(2, wifi.type, wifi.payload.dropLast(3).toByteArray())))
    }

    @Test
    fun sizeCountsTheHeader() {
        assertEquals(3 + 1 + 7, messageSize(NdefContent.text("Olá", "pt")))
        assertEquals(6 + 1 + 303, messageSize(NdefContent.text("a".repeat(300), "pt")))
        assertEquals(3, messageSize(Record(0, ByteArray(0), ByteArray(0))))
    }
}
