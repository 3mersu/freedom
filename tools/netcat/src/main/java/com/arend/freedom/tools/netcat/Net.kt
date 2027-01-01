package com.arend.freedom.tools.netcat

import java.net.Inet4Address
import java.net.NetworkInterface

/** What the user is doing: waiting for a connection, or reaching out to one. */
enum class Mode { LISTEN, CONNECT }

enum class Protocol { TCP, UDP }

/** What is appended to each line the user sends. Reverse shells usually need a newline. */
enum class LineEnding(val suffix: String) {
    LF("\n"),
    CRLF("\r\n"),
    NONE(""),
}

/** Pure helpers, kept out of the Android classes so they can be unit-tested. */
object Net {
    const val DEFAULT_PORT = "3333"

    /** Ports below this need root on Android, which Freedom never has. */
    const val FIRST_UNPRIVILEGED_PORT = 1024

    /** Parses a port; null when it is not a whole number in 1..65535. */
    fun parsePort(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..65535 }

    /** True for ports that the system only lets root bind (< 1024). */
    fun isPrivileged(port: Int): Boolean = port < FIRST_UNPRIVILEGED_PORT

    /** Trims a host and drops a scheme or path if the user pasted a whole URL. Leaves IPv6 colons alone. */
    fun cleanHost(text: String): String =
        text.trim().substringAfter("://").substringBefore("/").trim()

    /**
     * This device's own IPv4 addresses (Wi-Fi, mobile data, VPN tunnel…), so a listener can tell the
     * user where to point the reverse shell. Loopback is left out.
     */
    fun localIps(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { it.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }.getOrDefault(emptyList())
}
