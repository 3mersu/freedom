package com.arend.freedom.tools.wifi

import kotlin.math.log10

enum class Band(val label: String) {
    GHZ_2("2.4 GHz"), GHZ_5("5 GHz"), GHZ_6("6 GHz"), GHZ_60("60 GHz");

    companion object {
        fun of(mhz: Int): Band? = when (mhz) {
            in 2400..2500 -> GHZ_2
            in 4900..5924 -> GHZ_5
            in 5925..7125 -> GHZ_6
            in 57000..71000 -> GHZ_60
            else -> null
        }
    }
}

enum class Risk { NONE, WEAK, OPEN }

enum class Security(val risk: Risk = Risk.NONE) {
    OPEN(Risk.OPEN),
    /** The open half of a pair: devices that know OWE are sent to an encrypted twin, the others stay in the clear. */
    OWE_TRANSITION(Risk.OPEN),
    WEP(Risk.WEAK),
    WPA(Risk.WEAK),
    /** WPA2 with the cipher of the first WPA. */
    WPA2_TKIP(Risk.WEAK),
    WPA_WPA2,
    WPA2,
    WPA2_WPA3,
    WPA3,
    OWE,
    WPA2_ENTERPRISE,
    WPA3_ENTERPRISE,
    /** Protected by something this app doesn't know. */
    OTHER;

    companion object {
        private val BLOCK = Regex("""\[([^]]*)]""")

        /** From what Android writes in ScanResult.capabilities, e.g. "[WPA2-PSK-CCMP][RSN-PSK+SAE-CCMP][ESS][WPS]". */
        fun of(capabilities: String): Security {
            val blocks = BLOCK.findAll(capabilities).map { it.groupValues[1] }.toList()
            // Android calls WPA2 and WPA3 "RSN", the name in the standard, and repeats part of it as "WPA2".
            val rsn = blocks.filter { it.startsWith("RSN") || it.startsWith("WPA2-") || it.startsWith("WPA3-") }
            val wpa = blocks.any { it.startsWith("WPA-") }
            fun has(key: String) = rsn.any { key in it }
            return when {
                rsn.isEmpty() -> when {
                    wpa -> WPA
                    blocks.any { it.startsWith("WEP") } -> WEP
                    // Only security blocks have parts: the others are plain words, like ESS.
                    blocks.any { '-' in it } -> OTHER
                    else -> OPEN
                }
                has("OWE_TRANSITION") -> OWE_TRANSITION
                has("OWE") -> OWE
                has("SUITE_B") -> WPA3_ENTERPRISE
                rsn.none { "CCMP" in it || "GCMP" in it } && has("TKIP") -> WPA2_TKIP
                has("EAP") -> WPA2_ENTERPRISE
                has("PSK") -> if (wpa) WPA_WPA2 else if (has("SAE")) WPA2_WPA3 else WPA2
                has("SAE") -> WPA3
                else -> OTHER
            }
        }
    }
}

enum class Distance { VERY_CLOSE, CLOSE, MEDIUM, FAR }

/** One radio of a router or repeater. The same network usually has several, one or more for each band. */
data class AccessPoint(
    val bssid: String,
    /** Null: the network hides its name. */
    val ssid: String?,
    /** Of the main channel, in MHz. */
    val frequency: Int,
    /** In dBm. */
    val rssi: Int,
    val capabilities: String,
    /** In MHz; "80+80" has two blocks apart. */
    val width: String? = null,
    /** Generation of Wi-Fi: 4 for 802.11n and so on. */
    val generation: Int? = null,
    /** In milliseconds since the phone started. */
    val lastSeen: Long = 0,
) {
    val band: Band? get() = Band.of(frequency)
    val channel: Int? get() = channel(frequency)
    val security: Security = Security.of(capabilities)
    val wps: Boolean get() = "[WPS" in capabilities

    /**
     * Made up by the router (locally administered) instead of given by the maker: how one radio
     * announces several networks.
     */
    val virtual: Boolean get() = bssid.take(2).toInt(16) and LOCAL != 0

    /**
     * Compares signals as if every network were in 2.4 GHz: at the same distance, higher frequencies arrive weaker.
     * Walls and the power of the router weigh as much as the distance, so there are no meters here.
     */
    val distance: Distance
        get() = (rssi + 20 * log10(frequency / 2437.0)).let {
            when {
                it >= -45 -> Distance.VERY_CLOSE
                it >= -60 -> Distance.CLOSE
                it >= -75 -> Distance.MEDIUM
                else -> Distance.FAR
            }
        }

    companion object {
        const val LOCAL = 0x02
        /** Longer than two of the scans that Android allows. */
        const val STALE_MS = 70_000L

        fun channel(mhz: Int): Int? = when {
            mhz == 2484 -> 14
            mhz in 2412..2472 -> (mhz - 2407) / 5
            // 4.9 GHz, used in Japan and by public safety.
            mhz in 4900..4999 -> (mhz - 4000) / 5
            mhz in 5000..5924 -> (mhz - 5000) / 5
            mhz == 5935 -> 2
            mhz in 5955..7115 -> (mhz - 5950) / 5
            mhz in 58320..70200 -> (mhz - 56160) / 2160
            else -> null
        }
    }
}

/** Strongest first. The ones not heard for a while go last: their signal says nothing about now. */
fun Collection<AccessPoint>.bySignal(now: Long): List<AccessPoint> = sortedWith(
    compareBy<AccessPoint> { now - it.lastSeen > AccessPoint.STALE_MS }
        .thenByDescending { it.rssi }
        .thenBy { it.bssid },
)

enum class SecurityFilter(vararg val types: Security) {
    OPEN(Security.OPEN, Security.OWE_TRANSITION),
    WEAK(Security.WEP, Security.WPA, Security.WPA2_TKIP),
    WPA2(Security.WPA_WPA2, Security.WPA2, Security.WPA2_WPA3, Security.WPA2_ENTERPRISE),
    WPA3(Security.WPA2_WPA3, Security.WPA3, Security.WPA3_ENTERPRISE, Security.OWE),
}

/** Null means all. */
fun List<AccessPoint>.filter(band: Band?, security: SecurityFilter?): List<AccessPoint> =
    filter { (band == null || it.band == band) && (security == null || it.security in security.types) }
