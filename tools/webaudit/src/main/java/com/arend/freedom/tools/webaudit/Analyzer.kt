package com.arend.freedom.tools.webaudit

import java.util.Locale

enum class Status { PASS, WARN, FAIL, INFO }

/** One line of the report. [id] picks the text shown to the user; [value] is what was seen. */
data class Check(val id: String, val status: Status, val value: String = "")

/** What the fetcher saw. Header names are lower-case; a header can repeat (Set-Cookie). */
class Observation(
    val finalUrl: String,
    val statusCode: Int,
    val headers: Map<String, List<String>>,
    val redirects: List<String>,
    /** null when the site was given as https and http was not tried, true/false otherwise. */
    val httpRedirectsToHttps: Boolean?,
    val tls: TlsInfo?,
    val htmlHead: String,
) {
    fun header(name: String): String? = headers[name.lowercase(Locale.ROOT)]?.firstOrNull()
    fun all(name: String): List<String> = headers[name.lowercase(Locale.ROOT)].orEmpty()
}

class TlsInfo(
    val protocol: String,
    val cipher: String,
    val subject: String,
    val issuer: String,
    val daysLeft: Long,
    val keyAlgorithm: String,
    val keyBits: Int,
    val signatureAlgorithm: String,
    val altNames: List<String>,
)

/**
 * Passive checks, the same kind as public "security headers" graders: it only reads what the
 * site sends to any visitor and explains how to improve it.
 */
object Analyzer {
    fun analyze(o: Observation): List<Check> {
        val out = mutableListOf<Check>()
        // An error page often lacks the headers the real pages have.
        if (o.statusCode >= 400) out += Check("http_status", Status.WARN, o.statusCode.toString())
        val https = o.finalUrl.startsWith("https://", ignoreCase = true)
        out += if (https) Check("https", Status.PASS) else Check("https", Status.FAIL)
        when (o.httpRedirectsToHttps) {
            true -> out += Check("http_redirect", Status.PASS)
            false -> out += Check("http_redirect", Status.WARN)
            null -> {}
        }

        o.tls?.let { t ->
            out += when (t.protocol) {
                "TLSv1.3" -> Check("tls_version", Status.PASS, t.protocol)
                "TLSv1.2" -> Check("tls_version", Status.PASS, t.protocol)
                else -> Check("tls_version", Status.FAIL, t.protocol)
            }
            out += when {
                t.daysLeft < 0 -> Check("cert_expiry", Status.FAIL, t.daysLeft.toString())
                t.daysLeft < 14 -> Check("cert_expiry", Status.WARN, t.daysLeft.toString())
                else -> Check("cert_expiry", Status.PASS, t.daysLeft.toString())
            }
            val weakKey = (t.keyAlgorithm == "RSA" && t.keyBits in 1..2047) || t.signatureAlgorithm.contains("SHA1", true) ||
                t.signatureAlgorithm.contains("MD5", true)
            out += Check("cert_key", if (weakKey) Status.FAIL else Status.PASS, "${t.keyAlgorithm} ${t.keyBits} · ${t.signatureAlgorithm}")
            val weakCipher = listOf("RC4", "3DES", "_DES_", "NULL", "EXPORT", "anon").any { t.cipher.contains(it, true) }
            out += Check("cipher", if (weakCipher) Status.FAIL else Status.PASS, t.cipher)
            out += Check("cert_info", Status.INFO, "${t.subject} — ${t.issuer}")
        }

        // HSTS: tells browsers to always use HTTPS.
        val hsts = o.header("strict-transport-security")
        if (https) {
            val maxAge = hsts?.let { Regex("max-age\\s*=\\s*\"?(\\d+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toLongOrNull() }
            out += when {
                hsts == null || maxAge == null -> Check("hsts", Status.FAIL)
                maxAge < 15_552_000 -> Check("hsts", Status.WARN, hsts)
                else -> Check("hsts", Status.PASS, hsts)
            }
        }

        val csp = o.header("content-security-policy")
        out += when {
            csp == null -> Check("csp", Status.FAIL)
            listOf("'unsafe-inline'", "'unsafe-eval'").any { csp.contains(it, true) } || Regex("(script-src|default-src)[^;]*\\s\\*(\\s|;|$)").containsMatchIn(csp) ->
                Check("csp_weak", Status.WARN, csp.take(200))
            else -> Check("csp", Status.PASS, csp.take(200))
        }

        val xfo = o.header("x-frame-options")
        val frameAncestors = csp?.contains("frame-ancestors", true) == true
        out += if (xfo != null || frameAncestors) Check("clickjacking", Status.PASS, xfo ?: "frame-ancestors") else Check("clickjacking", Status.FAIL)

        val xcto = o.header("x-content-type-options")
        out += if (xcto.equals("nosniff", true)) Check("nosniff", Status.PASS) else Check("nosniff", Status.FAIL)

        val referrer = o.header("referrer-policy")
        out += when {
            referrer == null -> Check("referrer", Status.WARN)
            referrer.contains("unsafe-url", true) -> Check("referrer", Status.WARN, referrer)
            else -> Check("referrer", Status.PASS, referrer)
        }

        out += if (o.header("permissions-policy") != null) Check("permissions", Status.PASS) else Check("permissions", Status.INFO)

        // CORS: any site may read responses; dangerous together with credentials.
        val acao = o.header("access-control-allow-origin")
        if (acao == "*" && o.header("access-control-allow-credentials").equals("true", true)) out += Check("cors", Status.FAIL)
        else if (acao == "*") out += Check("cors_open", Status.INFO)

        // Version numbers help attackers pick exploits.
        val server = o.header("server")
        if (server != null && Regex("\\d").containsMatchIn(server)) out += Check("server_version", Status.WARN, server)
        listOf("x-powered-by", "x-aspnet-version", "x-aspnetmvc-version", "x-generator").forEach { h ->
            o.header(h)?.let { out += Check("powered_by", Status.WARN, "$h: $it") }
        }

        o.all("set-cookie").forEach { c ->
            val name = c.substringBefore('=').trim()
            val attrs = c.split(';').drop(1).map { it.trim().lowercase(Locale.ROOT) }
            val missing = listOfNotNull(
                "Secure".takeIf { https && attrs.none { it == "secure" } },
                "HttpOnly".takeIf { attrs.none { it == "httponly" } },
                "SameSite".takeIf { attrs.none { it.startsWith("samesite") } },
            )
            out += if (missing.isEmpty()) Check("cookie", Status.PASS, name) else Check("cookie_flags", Status.WARN, "$name: ${missing.joinToString(", ")}")
        }

        technologies(o).takeIf { it.isNotEmpty() }?.let { out += Check("tech", Status.INFO, it.joinToString(", ")) }
        if (o.redirects.isNotEmpty()) out += Check("redirects", Status.INFO, (o.redirects + o.finalUrl).joinToString(" → "))
        return out
    }

    /** A to F, like public graders: failures cost more than warnings. */
    fun grade(checks: List<Check>): String {
        if (checks.any { it.id == "https" && it.status == Status.FAIL }) return "F"
        val score = 100 - checks.sumOf { c ->
            when (c.status) {
                Status.FAIL -> if (c.id in setOf("tls_version", "cert_expiry", "cert_key", "cipher", "cors")) 40 else 15
                Status.WARN -> 5
                else -> 0
            }.toInt()
        }
        return when {
            score >= 95 -> "A+"
            score >= 85 -> "A"
            score >= 70 -> "B"
            score >= 55 -> "C"
            score >= 40 -> "D"
            else -> "F"
        }
    }

    private fun technologies(o: Observation): List<String> {
        val found = linkedSetOf<String>()
        val html = o.htmlHead
        Regex("<meta[^>]+name=[\"']generator[\"'][^>]+content=[\"']([^\"']{1,60})", RegexOption.IGNORE_CASE).find(html)?.let { found += it.groupValues[1] }
        if (html.contains("wp-content", true)) found += "WordPress"
        if (html.contains("/_next/", true)) found += "Next.js"
        if (html.contains("data-reactroot", true)) found += "React"
        if (o.header("cf-ray") != null) found += "Cloudflare"
        if (o.header("x-vercel-id") != null) found += "Vercel"
        if (o.header("x-amz-cf-id") != null) found += "Amazon CloudFront"
        o.header("server")?.let { found += it }
        return found.toList()
    }
}
