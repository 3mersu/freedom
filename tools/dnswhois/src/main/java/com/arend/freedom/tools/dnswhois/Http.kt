package com.arend.freedom.tools.dnswhois

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class HttpReply(val code: Int, val body: ByteArray)

object Http {
    private const val MAX_BYTES = 2_000_000
    const val TIMEOUT_MS = 8_000

    /** GET, or POST when there is a [body] (sent with the same type as [accept]). */
    fun request(url: String, accept: String, body: ByteArray? = null): HttpReply {
        val connection = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("Not HTTP")
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("Accept", accept)
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", accept)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            return HttpReply(code, if (code == 200) connection.inputStream.use(::read) else ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    /** Reads everything, but not without limit: the other side decides how much it sends. */
    fun read(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("Reply too long")
        }
    }
}
