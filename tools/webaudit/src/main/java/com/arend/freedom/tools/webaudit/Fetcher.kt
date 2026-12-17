package com.arend.freedom.tools.webaudit

import java.net.HttpURLConnection
import java.net.IDN
import java.net.URL
import java.security.cert.X509Certificate
import java.security.interfaces.ECKey
import java.security.interfaces.RSAKey
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Visits a site like a browser would: one page load (following up to 8 redirects), one TLS
 * handshake to read the certificate, and, when the site was given without https, one plain
 * http request to see if it redirects. Nothing else is sent.
 */
object Fetcher {
    fun normalize(input: String): String {
        val t = input.trim()
        return if (t.contains("://")) t else "https://$t"
    }

    fun observe(input: String): Observation {
        val start = URL(normalize(input))
        require(start.protocol == "http" || start.protocol == "https") { "only http and https" }
        val host = IDN.toASCII(start.host)

        var url = start
        val redirects = mutableListOf<String>()
        var conn: HttpURLConnection
        while (true) {
            conn = open(url)
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            if (code in 300..399 && location != null && redirects.size < 8) {
                redirects += url.toString()
                url = URL(url, location)
                conn.disconnect()
                continue
            }
            break
        }
        val headers = conn.headerFields.filterKeys { it != null }
            .mapKeys { it.key.lowercase(Locale.ROOT) }
            .mapValues { it.value.orEmpty() }
        val html = runCatching {
            (if (conn.responseCode >= 400) conn.errorStream else conn.inputStream)?.use { s ->
                val buf = ByteArray(64 * 1024)
                var n = 0
                while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                String(buf, 0, n, Charsets.UTF_8)
            }.orEmpty()
        }.getOrDefault("")
        val status = conn.responseCode
        conn.disconnect()

        val httpRedirects = if (!input.trim().startsWith("https://", true)) checkHttpRedirect(host) else null
        val finalUrl = url.toString()
        val tls = if (finalUrl.startsWith("https://")) runCatching { tls(IDN.toASCII(url.host), if (url.port > 0) url.port else 443) }.getOrNull() else null
        return Observation(finalUrl, status, headers, redirects, httpRedirects, tls, html)
    }

    private fun open(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) FreedomWebAudit/1")
        setRequestProperty("Accept", "text/html,*/*")
    }

    private fun checkHttpRedirect(host: String): Boolean? = runCatching {
        val c = open(URL("http://$host/"))
        try {
            val loc = c.getHeaderField("Location").orEmpty()
            c.responseCode in 300..399 && loc.startsWith("https://", true)
        } finally { c.disconnect() }
    }.getOrNull()

    private fun tls(host: String, port: Int): TlsInfo {
        val socket = SSLSocketFactory.getDefault().createSocket(host, port) as SSLSocket
        socket.soTimeout = 15_000
        socket.use { s ->
            // SNI is set by the platform from the host name.
            s.startHandshake()
            val session = s.session
            val cert = session.peerCertificates.first() as X509Certificate
            val key = cert.publicKey
            val bits = when (key) {
                is RSAKey -> key.modulus.bitLength()
                is ECKey -> key.params.order.bitLength()
                else -> 0
            }
            val days = (cert.notAfter.time - System.currentTimeMillis()) / 86_400_000L
            val alt = runCatching { cert.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() } }.getOrNull().orEmpty()
            return TlsInfo(
                protocol = session.protocol,
                cipher = session.cipherSuite,
                subject = cn(cert.subjectX500Principal.name),
                issuer = cn(cert.issuerX500Principal.name),
                daysLeft = days,
                keyAlgorithm = key.algorithm,
                keyBits = bits,
                signatureAlgorithm = cert.sigAlgName,
                altNames = alt.take(20),
            )
        }
    }

    private fun cn(dn: String) = Regex("(?:^|,)\\s*(?:CN|O)=([^,]+)").find(dn)?.groupValues?.get(1) ?: dn
}
