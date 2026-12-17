package com.arend.freedom.tools.webaudit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyzerTest {
    private fun obs(headers: Map<String, List<String>>, url: String = "https://example.org/", http: Boolean? = true, tls: TlsInfo? = goodTls, html: String = "") =
        Observation(url, 200, headers, emptyList(), http, tls, html)

    private val goodTls = TlsInfo("TLSv1.3", "TLS_AES_128_GCM_SHA256", "example.org", "Let's Encrypt", 60, "EC", 256, "SHA256withECDSA", listOf("example.org"))

    private val strong = mapOf(
        "strict-transport-security" to listOf("max-age=63072000; includeSubDomains"),
        "content-security-policy" to listOf("default-src 'self'; frame-ancestors 'none'"),
        "x-content-type-options" to listOf("nosniff"),
        "referrer-policy" to listOf("strict-origin-when-cross-origin"),
        "permissions-policy" to listOf("camera=()"),
        "set-cookie" to listOf("sid=1; Path=/; Secure; HttpOnly; SameSite=Lax"),
    )

    private fun statusOf(checks: List<Check>, id: String) = checks.first { it.id == id }.status

    @Test fun hardenedSiteGetsTopGrade() {
        val checks = Analyzer.analyze(obs(strong))
        assertTrue(checks.none { it.status == Status.FAIL || it.status == Status.WARN })
        assertEquals("A+", Analyzer.grade(checks))
    }

    @Test fun bareSiteFailsHeadersAndLeaksVersions() {
        val checks = Analyzer.analyze(obs(mapOf(
            "server" to listOf("Apache/2.4.29 (Ubuntu)"),
            "x-powered-by" to listOf("PHP/7.2.1"),
            "set-cookie" to listOf("PHPSESSID=abc; path=/"),
        ), http = false))
        listOf("hsts", "csp", "clickjacking", "nosniff").forEach { assertEquals(it, Status.FAIL, statusOf(checks, it)) }
        assertEquals(Status.WARN, statusOf(checks, "http_redirect"))
        assertEquals(Status.WARN, statusOf(checks, "server_version"))
        assertEquals(Status.WARN, statusOf(checks, "powered_by"))
        assertEquals("PHPSESSID: Secure, HttpOnly, SameSite", checks.first { it.id == "cookie_flags" }.value)
        assertTrue(Analyzer.grade(checks) in setOf("D", "F"))
    }

    @Test fun plainHttpIsF() {
        val checks = Analyzer.analyze(obs(emptyMap(), url = "http://example.org/", http = null, tls = null))
        assertEquals("F", Analyzer.grade(checks))
    }

    @Test fun weakTlsAndCspAndCors() {
        val tls = TlsInfo("TLSv1", "TLS_RSA_WITH_3DES_EDE_CBC_SHA", "a", "b", 5, "RSA", 1024, "SHA1withRSA", emptyList())
        val h = strong + mapOf(
            "content-security-policy" to listOf("script-src 'self' 'unsafe-inline'"),
            "access-control-allow-origin" to listOf("*"),
            "access-control-allow-credentials" to listOf("true"),
        )
        val checks = Analyzer.analyze(obs(h, tls = tls, html = "<meta name=\"generator\" content=\"WordPress 6.4\">"))
        listOf("tls_version", "cipher", "cert_key", "cors").forEach { assertEquals(it, Status.FAIL, statusOf(checks, it)) }
        assertEquals(Status.WARN, statusOf(checks, "cert_expiry"))
        assertEquals(Status.WARN, statusOf(checks, "csp_weak"))
        assertTrue(checks.first { it.id == "tech" }.value.contains("WordPress 6.4"))
    }

    @Test fun normalizeAddsHttps() {
        assertEquals("https://example.org", Fetcher.normalize(" example.org "))
        assertEquals("http://a.b", Fetcher.normalize("http://a.b"))
    }
}
