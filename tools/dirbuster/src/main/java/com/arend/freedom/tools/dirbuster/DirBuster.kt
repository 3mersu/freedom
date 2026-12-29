package com.arend.freedom.tools.dirbuster

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** The response to one probed path. [code] is the HTTP status, or 0 when the request failed. */
data class Probe(val path: String, val code: Int, val location: String?)

/**
 * Directory/file finder: requests many paths under a base URL at once and reports each result.
 * Plain HttpURLConnection, no root and no external binaries, like the rest of Freedom.
 */
object DirBuster {

    private const val MAX_BODY_DRAIN = 2048

    /**
     * Accepts any TLS certificate. Authorized CTF, lab and self-hosted targets routinely use
     * self-signed or hostname-mismatched certificates (and are often reached by raw IP), which the
     * default verifier rejects — so every https probe would fail before the server even answers.
     * This is a scanner for targets the user is allowed to test, so it connects like `curl -k`.
     * Applied only to this tool's own connections, never to the whole app.
     */
    private val trustAllFactory: SSLSocketFactory by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }.socketFactory
    }

    /**
     * Probes every path with up to [concurrency] requests at a time and calls [onResult] after each
     * one, from background threads. Redirects are NOT followed, so a 301/302 is reported as itself
     * (with its Location). Cancelling the caller disconnects the requests in flight so it stops
     * right away instead of waiting for their timeouts.
     */
    suspend fun scan(
        base: String,
        paths: List<String>,
        userAgent: String,
        concurrency: Int,
        timeoutMs: Int,
        onResult: (Probe) -> Unit,
    ) = coroutineScope {
        val inFlight = ConcurrentHashMap.newKeySet<HttpURLConnection>()
        // Blocking connects ignore cancellation; disconnecting them is what wakes them up.
        val closer = launch(Dispatchers.Default) {
            try {
                awaitCancellation()
            } finally {
                inFlight.forEach { runCatching { it.disconnect() } }
            }
        }
        val next = AtomicInteger(0)
        val dispatcher = Dispatchers.IO.limitedParallelism(concurrency)
        List(minOf(concurrency, paths.size).coerceAtLeast(1)) {
            launch(dispatcher) {
                while (true) {
                    val index = next.getAndIncrement()
                    val path = paths.getOrNull(index) ?: break
                    ensureActive()
                    val probe = request(base, path, userAgent, timeoutMs, inFlight)
                    ensureActive()
                    onResult(probe)
                }
            }
        }.joinAll()
        closer.cancel()
    }

    private fun request(
        base: String,
        path: String,
        userAgent: String,
        timeoutMs: Int,
        inFlight: MutableSet<HttpURLConnection>,
    ): Probe {
        val url = Paths.joinUrl(base, path)
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "*/*")
                // Reach https targets with self-signed or mismatched certs (CTF, labs, raw IPs).
                if (this is HttpsURLConnection) {
                    sslSocketFactory = trustAllFactory
                    setHostnameVerifier { _, _ -> true }
                }
            }
            inFlight += conn
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            // Read and drop a little of the body so the socket can be reused by keep-alive.
            runCatching {
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                stream?.use { it.read(ByteArray(MAX_BODY_DRAIN)) }
            }
            Probe(path, code, location)
        } catch (_: IOException) {
            Probe(path, 0, null)
        } catch (_: IllegalStateException) {
            // openConnection on a disconnected/closed connection after cancellation.
            Probe(path, 0, null)
        } finally {
            conn?.let { inFlight -= it; runCatching { it.disconnect() } }
        }
    }
}
