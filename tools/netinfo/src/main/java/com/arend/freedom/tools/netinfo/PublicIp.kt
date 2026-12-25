package com.arend.freedom.tools.netinfo

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Asks a public service which address this device has on the internet. */
object PublicIp {
    private val V4 = listOf("https://api4.ipify.org", "https://ipv4.icanhazip.com")
    private val V6 = listOf("https://api6.ipify.org", "https://ipv6.icanhazip.com")

    fun v4(): String? = first(V4) { Subnet.ipv4(it) != null }
    fun v6(): String? = first(V6, ::isIpv6)

    /** Only accepts an address: a captive portal could answer with a whole page. */
    fun isIpv6(text: String) =
        text.length <= 45 && text.count { it == ':' } >= 2 && text.all { it in "0123456789abcdefABCDEF:." }

    private fun first(urls: List<String>, valid: (String) -> Boolean): String? =
        urls.firstNotNullOfOrNull { url ->
            try {
                get(url).trim().takeIf(valid)
            } catch (_: IOException) {
                null
            }
        }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        try {
            return connection.inputStream.reader().use { r ->
                val buffer = CharArray(64)
                var n = 0
                while (n < buffer.size) {
                    val read = r.read(buffer, n, buffer.size - n)
                    if (read < 0) break
                    n += read
                }
                String(buffer, 0, n)
            }
        } finally {
            connection.disconnect()
        }
    }
}
