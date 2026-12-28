package com.arend.freedom.tools.vpn.engine

import java.io.ByteArrayInputStream
import java.net.Socket
import java.security.KeyFactory
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertPathValidator
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.security.auth.x500.X500Principal
import kotlin.io.encoding.Base64

/** Creates the TLS side of a connection: only the CA of the file is trusted, never the ones of the phone. */
internal class Tls(private val profile: Profile) {
    private val anchors = certificates(profile.ca).ifEmpty { bad("<ca> has no certificate") }
    private val context: SSLContext

    init {
        val chain = profile.cert?.let { certificates(it).ifEmpty { bad("<cert> has no certificate") } }
        val key = profile.key?.let { privateKey(it) }
        val identity = if (chain != null && key != null) arrayOf(Identity(chain.toTypedArray(), key)) else null
        context = SSLContext.getInstance("TLS").apply { init(identity, arrayOf(Trust()), null) }
    }

    fun engine(): SSLEngine = context.createSSLEngine().apply {
        useClientMode = true
        // Older versions are off even where the phone still has them.
        enabledProtocols = supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
    }

    /** Always offers the certificate of the file, whatever the server says it accepts. */
    private class Identity(private val chain: Array<X509Certificate>, private val key: PrivateKey) : X509ExtendedKeyManager() {
        private fun matches(type: String) = type.startsWith(key.algorithm) || (key.algorithm == "EC" && type.startsWith("ECDSA"))
        private fun choose(types: Array<out String>?) = if (types == null || types.any { matches(it) }) ALIAS else null

        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = choose(keyType)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = choose(keyType)
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun getCertificateChain(alias: String?) = chain
        override fun getPrivateKey(alias: String?) = key
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null

        private companion object { const val ALIAS = "client" }
    }

    /**
     * Checks the chain up to the CA of the file, that the certificate is of a server, and its name when the file
     * gives one. The address isn't compared, because OpenVPN certificates don't carry it.
     */
    private inner class Trust : X509ExtendedTrustManager() {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
            try {
                check(chain.toList())
            } catch (e: CertificateException) {
                throw e
            } catch (e: Exception) {
                throw CertificateException(e.message, e)
            }
        }

        private fun check(chain: List<X509Certificate>) {
            val server = chain.firstOrNull() ?: throw CertificateException("no certificate")
            // The server may also send the CA itself, which can't be part of the path.
            val path = chain.takeWhile { it !in anchors }
            if (path.isEmpty()) server.checkValidity() else {
                val rules = PKIXParameters(anchors.map { TrustAnchor(it, null) }.toSet()).apply { isRevocationEnabled = false }
                CertPathValidator.getInstance("PKIX").validate(CertificateFactory.getInstance("X.509").generateCertPath(path), rules)
            }
            if (profile.requireServerCertificate && server.extendedKeyUsage?.contains(SERVER_AUTH) != true) {
                throw CertificateException("this is not a server certificate")
            }
            profile.serverName?.let { (type, name) ->
                val common = commonName(server.subjectX500Principal)
                val ok = when (type) {
                    "name" -> common == name
                    "name-prefix" -> common?.startsWith(name) == true
                    // OpenVPN writes "C=BR, O=Org, CN=name"; X500Principal compares without caring about order of writing or spaces.
                    else -> sameSubject(server.subjectX500Principal, name)
                }
                if (!ok) throw CertificateException("the server is \"$common\", not \"$name\"")
            }
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?, socket: Socket?) = checkServerTrusted(chain, authType)
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?, engine: SSLEngine?) = checkServerTrusted(chain, authType)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = throw CertificateException()
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = throw CertificateException()
        override fun getAcceptedIssuers(): Array<X509Certificate> = anchors.toTypedArray()
    }

    companion object {
        private const val SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
        private const val BEGIN = "-----BEGIN "

        private fun bad(what: String): Nothing = throw VpnException(Failure.BAD_FILE, what)

        /** Some files have the certificate printed as text above the PEM block, so only the blocks are read. */
        internal fun certificates(text: String): List<X509Certificate> {
            val factory = CertificateFactory.getInstance("X.509")
            return Regex("$BEGIN(?:X509 |TRUSTED )?CERTIFICATE-----(.*?)-----END", RegexOption.DOT_MATCHES_ALL).findAll(text).map {
                try {
                    factory.generateCertificate(ByteArrayInputStream(Base64.Mime.decode(it.groupValues[1]))) as X509Certificate
                } catch (e: Exception) {
                    throw VpnException(Failure.BAD_FILE, "a certificate is damaged", e)
                }
            }.toList()
        }

        internal fun privateKey(text: String): PrivateKey {
            val match = Regex("$BEGIN([A-Z ]*)PRIVATE KEY-----(.*?)-----END", RegexOption.DOT_MATCHES_ALL).find(text) ?: bad("<key> has no private key")
            val (kind, body) = match.destructured
            if (kind.startsWith("ENCRYPTED") || "Proc-Type" in body) throw VpnException(Failure.UNSUPPORTED, "private key with a password")
            try {
                val der = Base64.Mime.decode(body)
                val pkcs8 = when (kind.trim()) {
                    "" -> der
                    "RSA" -> Der.pkcs8(Der.RSA, der)
                    "EC" -> Der.pkcs8(Der.ecAlgorithm(der), der)
                    else -> bad("${kind.trim()} key")
                }
                return listOf("RSA", "EC", "Ed25519").firstNotNullOfOrNull {
                    runCatching { KeyFactory.getInstance(it).generatePrivate(PKCS8EncodedKeySpec(pkcs8)) }.getOrNull()
                } ?: bad("the private key is damaged")
            } catch (e: IllegalArgumentException) {
                throw VpnException(Failure.BAD_FILE, "the private key is damaged", e)
            }
        }

        internal fun commonName(p: X500Principal): String? =
            Regex("(?:^|,)CN=((?:\\\\.|[^,\\\\])*)").find(p.getName(X500Principal.RFC2253))?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1")

        private fun sameSubject(p: X500Principal, text: String): Boolean {
            // RFC 2253 goes from the last part to the first, the opposite of OpenVPN.
            val reversed = text.split(Regex(",\\s*(?=[A-Za-z0-9.]+=)")).reversed().joinToString(",")
            return listOf(text, reversed).any { t -> runCatching { X500Principal(t) == p }.getOrDefault(false) }
        }
    }
}

/** Just enough DER to turn the older formats of private key into PKCS#8, the only one that Java reads. */
internal object Der {
    /** AlgorithmIdentifier of rsaEncryption. */
    val RSA = byteArrayOf(0x30, 0x0D, 0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01, 0x05, 0x00)
    private val EC_KEY = byteArrayOf(0x06, 0x07, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x02, 0x01)

    fun pkcs8(algorithm: ByteArray, key: ByteArray) = tlv(0x30, byteArrayOf(2, 1, 0) + algorithm + tlv(0x04, key))

    /** The curve is inside the key, in the field [0]. */
    fun ecAlgorithm(key: ByteArray): ByteArray {
        var at = header(key, 0).first
        while (at < key.size) {
            val (start, size) = header(key, at)
            require(size >= 0 && start + size <= key.size)
            if (key[at] == 0xA0.toByte()) return tlv(0x30, EC_KEY + key.copyOfRange(start, start + size))
            at = start + size
        }
        throw IllegalArgumentException("no curve")
    }

    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val n = body.size
        val length = when {
            n < 128 -> byteArrayOf(n.toByte())
            n < 256 -> byteArrayOf(0x81.toByte(), n.toByte())
            else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        }
        return byteArrayOf(tag.toByte()) + length + body
    }

    /** Where the content starts, and its size. */
    private fun header(b: ByteArray, at: Int): Pair<Int, Int> {
        require(at + 2 <= b.size)
        val first = b[at + 1].toInt() and 0xFF
        if (first < 128) return at + 2 to first
        val count = first and 0x7F
        require(count in 1..3 && at + 2 + count <= b.size)
        var n = 0
        for (i in 0 until count) n = (n shl 8) or (b[at + 2 + i].toInt() and 0xFF)
        return at + 2 + count to n
    }
}
