package com.arend.freedom.tools.wifi

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiTest {
    private fun ap(bssid: String = "A4:00:00:00:00:01", mhz: Int = 2437, rssi: Int = -50, caps: String = "[ESS]", seen: Long = 0) =
        AccessPoint(bssid, "x", mhz, rssi, caps, lastSeen = seen)

    @Test fun readsTheSecurity() {
        val expected = mapOf(
            "" to Security.OPEN,
            "[ESS]" to Security.OPEN,
            "[ESS][WPS]" to Security.OPEN,
            "[WEP][ESS]" to Security.WEP,
            "[WPA-PSK-TKIP][ESS]" to Security.WPA,
            "[WPA-PSK-CCMP+TKIP][WPA2-PSK-CCMP+TKIP][ESS]" to Security.WPA_WPA2,
            "[WPA2-PSK-TKIP][ESS]" to Security.WPA2_TKIP,
            "[WPA2-PSK-CCMP][ESS][WPS]" to Security.WPA2,
            "[WPA2-PSK-CCMP-128][RSN-PSK-CCMP-128][ESS]" to Security.WPA2,
            "[WPA2-FT/PSK-CCMP-128][RSN-FT/PSK-CCMP-128][ESS]" to Security.WPA2,
            "[WPA2-PSK-CCMP][RSN-PSK+SAE-CCMP][ESS][MFPC]" to Security.WPA2_WPA3,
            "[RSN-SAE-CCMP][ESS][MFPR][MFPC]" to Security.WPA3,
            "[RSN-SAE+SAE_EXT_KEY-GCMP-256][ESS][MFPR]" to Security.WPA3,
            "[WPA2-EAP/SHA1-CCMP][RSN-EAP/SHA1-CCMP][ESS]" to Security.WPA2_ENTERPRISE,
            "[RSN-EAP_SUITE_B_192-GCMP-256][ESS][MFPR]" to Security.WPA3_ENTERPRISE,
            "[RSN-OWE-CCMP][ESS][MFPR]" to Security.OWE,
            "[RSN-OWE_TRANSITION-CCMP][ESS]" to Security.OWE_TRANSITION,
            "[WAPI-WAPI-PSK-SMS4][ESS]" to Security.OTHER,
        )
        for ((caps, security) in expected) assertEquals(caps, security, Security.of(caps))
    }

    @Test fun onlyOpenAndOutdatedAreFlagged() {
        assertEquals(setOf(Security.OPEN, Security.OWE_TRANSITION), Security.entries.filter { it.risk == Risk.OPEN }.toSet())
        assertEquals(setOf(Security.WEP, Security.WPA, Security.WPA2_TKIP), Security.entries.filter { it.risk == Risk.WEAK }.toSet())
    }

    @Test fun findsChannelAndBand() {
        val expected = listOf(
            Triple(2412, 1, Band.GHZ_2), Triple(2472, 13, Band.GHZ_2), Triple(2484, 14, Band.GHZ_2),
            Triple(5180, 36, Band.GHZ_5), Triple(5825, 165, Band.GHZ_5), Triple(5885, 177, Band.GHZ_5),
            Triple(5935, 2, Band.GHZ_6), Triple(5955, 1, Band.GHZ_6), Triple(7115, 233, Band.GHZ_6),
            Triple(58320, 1, Band.GHZ_60),
        )
        for ((mhz, channel, band) in expected) {
            assertEquals("$mhz", channel, ap(mhz = mhz).channel)
            assertEquals("$mhz", band, ap(mhz = mhz).band)
        }
        assertNull(ap(mhz = 900).channel)
        assertNull(ap(mhz = 900).band)
    }

    @Test fun distanceTakesTheFrequencyIntoAccount() {
        assertEquals(Distance.VERY_CLOSE, ap(rssi = -40).distance)
        assertEquals(Distance.CLOSE, ap(rssi = -60).distance)
        assertEquals(Distance.MEDIUM, ap(rssi = -64).distance)
        assertEquals(Distance.CLOSE, ap(rssi = -64, mhz = 5500).distance)
        assertEquals(Distance.FAR, ap(rssi = -90).distance)
    }

    @Test fun strongestFirstAndStaleLast() {
        val now = 100_000L
        val list = listOf(
            ap("A4:00:00:00:00:01", rssi = -80, seen = now),
            ap("A4:00:00:00:00:02", rssi = -30, seen = now - AccessPoint.STALE_MS - 1),
            ap("A4:00:00:00:00:03", rssi = -50, seen = now),
        )
        assertEquals(listOf("03", "01", "02"), list.bySignal(now).map { it.bssid.takeLast(2) })
    }

    @Test fun filters() {
        val open = ap("A4:00:00:00:00:01")
        val mixed = ap("A4:00:00:00:00:02", mhz = 5180, caps = "[RSN-PSK+SAE-CCMP]")
        val list = listOf(open, mixed)
        assertEquals(list, list.filter(null, null))
        assertEquals(listOf(mixed), list.filter(Band.GHZ_5, null))
        assertEquals(listOf(open), list.filter(null, SecurityFilter.OPEN))
        // A network that accepts both shows up in both.
        assertEquals(listOf(mixed), list.filter(null, SecurityFilter.WPA2))
        assertEquals(listOf(mixed), list.filter(null, SecurityFilter.WPA3))
        assertTrue(list.filter(Band.GHZ_2, SecurityFilter.WPA3).isEmpty())
    }

    @Test fun findsTheMaker() {
        val makers = Makers(sequenceOf("Big\tA40000", "Small\tA400001"))
        assertEquals(Maker("Small", guess = false), makers.of(ap("A4:00:00:1F:00:00")))
        assertEquals(Maker("Big", guess = false), makers.of(ap("A4:00:00:2F:00:00")))
        assertEquals(Maker("Big", guess = true), makers.of(ap("A6:00:00:2F:00:00")))
        assertNull(makers.of(ap("00:00:00:00:00:01")))
        assertFalse(ap("A4:00:00:2F:00:00").virtual)
    }

    @Test fun readsTheRealList() {
        val makers = File("../bluetooth/src/main/assets/makers.txt").useLines { Makers(it) }
        assertTrue(makers.of(ap("50:C7:BF:00:00:01"))!!.name.contains("TP-Link", ignoreCase = true))
    }
}
