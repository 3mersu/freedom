package com.arend.freedom.tools.bluetooth

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothTest {
    private fun bytes(hex: String) = hex.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun asset(name: String) = File("src/main/assets/$name").readLines().asSequence()

    private val names by lazy { Names(asset("makers.txt"), asset("companies.txt"), asset("uuids.txt")) }

    @Test fun readsAnAdvertisement() {
        val fields = Advert.parse(bytes("02 01 06  03 03 0F 18  05 09 4D 69 42 34  02 0A F4  04 16 0F 18 64"))
        assertEquals(listOf(0x01, 0x03, 0x09, 0x0A, 0x16), fields.map { it.type })
        assertEquals("MiB4", Advert.name(fields))
        assertEquals(listOf("180F"), Advert.services(fields))
        val (service, data) = Advert.serviceData(fields.last())!!
        assertEquals("180F", service)
        assertArrayEquals(bytes("64"), data)
    }

    @Test fun readsServicesOfEverySize() {
        val long = bytes("9E CA DC 24 0E E5 A9 E0 93 F3 A3 B5 01 00 40 6E")
        val fields = Advert.parse(bytes("05 02 0D 18 12 18  05 05 78 56 34 12  11 07") + long)
        assertEquals(listOf("180D", "1812", "12345678", "6e400001-b5a3-f393-e0a9-e50e24dcca9e"), Advert.services(fields))
        assertEquals("180F", Advert.short("0000180F-0000-1000-8000-00805F9B34FB"))
    }

    @Test fun keepsGoingAfterPaddingAndCutFields() {
        // Zeros between the advertisement and the scan response, and a last field that says it is longer.
        val fields = Advert.parse(bytes("02 01 1A 00 00 00 03 08 41 42 09 FF 4C 00 10"))
        assertEquals(listOf(0x01, 0x08, 0xFF), fields.map { it.type })
        assertEquals("AB", Advert.name(fields))
        assertArrayEquals(bytes("10"), Advert.manufacturer(fields.last())!!.second)
        assertTrue(Advert.parse(bytes("05")).isEmpty())
        assertTrue(Advert.parse(ByteArray(0)).isEmpty())
        // Lists and data too short for their UUID.
        assertTrue(Advert.services(Advert.parse(bytes("02 03 0F 02 16 0F 03 07 01 02"))).isEmpty())
    }

    @Test fun trimsOnlyTheFinalZeros() {
        assertArrayEquals(bytes("02 01 06"), Advert.trim(bytes("02 01 06 00 00 00")))
        // This zero belongs to the last field.
        assertArrayEquals(bytes("03 FF 4C 00"), Advert.trim(bytes("03 FF 4C 00 00 00")))
        assertArrayEquals(bytes("02 01 06 00 02 0A 00"), Advert.trim(bytes("02 01 06 00 02 0A 00")))
        assertArrayEquals(bytes("09 FF 4C"), Advert.trim(bytes("09 FF 4C")))
        assertEquals(0, Advert.trim(ByteArray(62)).size)
    }

    @Test fun readsAnIBeacon() {
        val field = Advert.parse(bytes("1A FF 4C 00 02 15 E2 C5 6D B5 DF FB 48 D2 B0 60 D0 F5 A7 10 96 E0 00 01 01 02 C5")).single()
        val (company, data) = Advert.manufacturer(field)!!
        assertEquals("Apple, Inc.", names.company(company))
        assertEquals(IBeacon("e2c56db5-dffb-48d2-b060-d0f5a71096e0", 1, 258, -59), Advert.iBeacon(company, data))
        assertNull(Advert.iBeacon(0x0075, data))
        assertNull(Advert.iBeacon(company, data.copyOf(22)))
    }

    @Test fun findsTheMaker() {
        assertEquals("Apple, Inc.", names.maker("00:03:93:12:34:56"))
        // 00:55:DA is shared by several makers, who get 7 digits each.
        assertEquals("Shinko Technos co.,ltd.", names.maker("00:55:da:01:23:45"))
        assertEquals("Converging Systems Inc.", names.maker("00:1B:C5:00:01:23"))
        assertNull(names.maker("FF:FF:FF:00:00:00"))
        assertEquals("Battery", names.service("180F"))
        assertNull(names.service("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
    }

    @Test fun tellsRandomAddresses() {
        fun ble(mac: String, random: Boolean? = null) = Nearby(mac, seenBle = true, randomAddress = random)
        assertEquals(AddressKind.STATIC, ble("C4:00:00:00:00:01").addressKind(false))
        assertEquals(AddressKind.RESOLVABLE, ble("4A:00:00:00:00:01").addressKind(false))
        assertEquals(AddressKind.NON_RESOLVABLE, ble("1A:00:00:00:00:01").addressKind(false))
        assertNull(ble("8A:00:00:00:00:01").addressKind(false))
        assertEquals(AddressKind.PUBLIC, ble("00:03:93:00:00:01").addressKind(true))
        // What Android says wins over the guess.
        assertEquals(AddressKind.RESOLVABLE, ble("4A:00:00:00:00:01", random = true).addressKind(true))
        assertEquals(AddressKind.PUBLIC, ble("4A:00:00:00:00:01", random = false).addressKind(false))
        assertEquals(AddressKind.PUBLIC, Nearby("4A:00:00:00:00:01", seenClassic = true).addressKind(false))
        // A phone that Android calls dual, and that the search for classic devices reported too.
        val phone = Nearby("71:00:00:00:00:01", seenClassic = true, seenBle = true, androidKind = Kind.DUAL)
        assertEquals(AddressKind.RESOLVABLE, phone.addressKind(false))
        assertEquals(AddressKind.PUBLIC, phone.addressKind(true))
        assertEquals(AddressKind.RESOLVABLE, phone.plus(Nearby(phone.mac, randomAddress = true)).addressKind(true))
    }

    @Test fun joinsWhatEachRadioHeard() {
        val advert = bytes("02 01 06")
        val both = Nearby("00:03:93:00:00:01", "Speaker", seenClassic = true, rssi = -60, firstSeen = 1, lastSeen = 1, count = 1, deviceClass = 0x240414)
            .plus(Nearby("00:03:93:00:00:01", seenBle = true, rssi = -50, firstSeen = 2, lastSeen = 2, count = 1, services = setOf("180F"), advert = advert))
            .plus(Nearby("00:03:93:00:00:01", seenBle = true, lastSeen = 3, count = 1, services = setOf("1812")))
        assertEquals(Kind.DUAL, both.kind)
        assertEquals("Speaker", both.name)
        assertEquals(-50, both.rssi)
        assertEquals(listOf(1L, 3L), listOf(both.firstSeen, both.lastSeen))
        assertEquals(3, both.count)
        assertEquals(setOf("180F", "1812"), both.services)
        assertEquals(0x240414, both.deviceClass)
        assertArrayEquals(advert, both.advert)
        assertEquals(Kind.DUAL, Nearby("00:03:93:00:00:01", seenBle = true, androidKind = Kind.DUAL).kind)
    }

    @Test fun sortsByCurrentSignal() {
        fun at(mac: String, rssi: Int?, seen: Long) = Nearby(mac, rssi = rssi, lastSeen = seen)
        val sorted = listOf(at("A", -80, 100_000), at("B", -30, 60_000), at("C", null, 100_000), at("D", -45, 99_000), at("E", -45, 98_000))
            .bySignal(now = 100_000)
        assertEquals(listOf("D", "E", "A", "C", "B"), sorted.map { it.mac })
    }

    @Test fun waitsBeforeTheSixthStart() {
        val limit = StartLimit(starts = 5, windowMs = 30_000)
        for (t in 0L..4L) {
            assertEquals(0, limit.waitMs(t * 1_000))
            limit.started(t * 1_000)
        }
        assertEquals(25_000, limit.waitMs(5_000))
        assertEquals(0, limit.waitMs(30_000))
        limit.started(30_000)
        assertEquals(1_000, limit.waitMs(30_000))
    }
}
