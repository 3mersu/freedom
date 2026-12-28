package com.arend.freedom.tools.vpn.engine

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/** Names of digests: what .ovpn files use, and what Java calls them. */
internal enum class Digest(val names: List<String>, val hmac: String, val size: Int) {
    MD5(listOf("MD5"), "HmacMD5", 16),
    SHA1(listOf("SHA1", "SHA-1"), "HmacSHA1", 20),
    SHA224(listOf("SHA224", "SHA2-224", "SHA-224"), "HmacSHA224", 28),
    SHA256(listOf("SHA256", "SHA2-256", "SHA-256"), "HmacSHA256", 32),
    SHA384(listOf("SHA384", "SHA2-384", "SHA-384"), "HmacSHA384", 48),
    SHA512(listOf("SHA512", "SHA2-512", "SHA-512"), "HmacSHA512", 64);

    fun mac(key: ByteArray, offset: Int): Mac = Mac.getInstance(hmac).apply { init(SecretKeySpec(key, offset, size, hmac)) }

    companion object {
        fun of(name: String): Digest = entries.firstOrNull { d -> d.names.any { it.equals(name.removePrefix("RSA-"), true) } }
            ?: throw VpnException(Failure.UNSUPPORTED, "auth $name")
    }
}

/**
 * Protects the control packets, which carry the TLS handshake, with the key that comes in the file.
 * A packet is `op(1) session(8) rest`; this adds and removes what goes between them.
 */
internal abstract class ControlWrap {
    /** Added in clear to the first packets, only in tls-crypt-v2. */
    open val wrappedKey: ByteArray? get() = null

    abstract fun wrap(head: ByteArray, rest: ByteArray): ByteArray

    /** The `rest`, or null when the packet isn't authentic. */
    abstract fun unwrap(packet: ByteArray, length: Int): ByteArray?

    companion object {
        const val HEAD = 9
        /** Tells a server that the client can send its wrapped key twice, so the server doesn't need to remember it. */
        private const val EARLY_NEGOTIATION = 0x0f000000

        fun of(p: Profile): ControlWrap = when (p.controlKey) {
            ControlKey.NONE -> Plain
            ControlKey.TLS_AUTH -> TlsAuth(staticKey(p.controlKeyText!!), p.keyDirection, Digest.of(p.auth))
            ControlKey.TLS_CRYPT -> TlsCrypt(staticKey(p.controlKeyText!!), null, 0)
            ControlKey.TLS_CRYPT_V2 -> {
                val all = pemBody(p.controlKeyText!!, "OpenVPN tls-crypt-v2 client key").let {
                    runCatching { Base64.Mime.decode(it) }.getOrNull()
                }
                if (all == null || all.size <= 256) throw VpnException(Failure.BAD_FILE, "tls-crypt-v2")
                TlsCrypt(all.copyOf(256), all.copyOfRange(256, all.size), EARLY_NEGOTIATION)
            }
        }

        private fun pemBody(text: String, name: String): String {
            val body = text.substringAfter("-----BEGIN $name-----", "").substringBefore("-----END $name-----", "")
            if (body.isBlank()) throw VpnException(Failure.BAD_FILE, "\"$name\" is missing")
            return body
        }

        /** 256 bytes: for each direction, 64 for the cipher and 64 for the HMAC. */
        private fun staticKey(text: String): ByteArray {
            val hex = pemBody(text, "OpenVPN Static key V1").filterNot { it.isWhitespace() }
            if (hex.length != 512 || hex.any { it.digitToIntOrNull(16) == null }) throw VpnException(Failure.BAD_FILE, "OpenVPN Static key V1")
            return ByteArray(256) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
    }
}

private object Plain : ControlWrap() {
    override fun wrap(head: ByteArray, rest: ByteArray) = head + rest
    override fun unwrap(packet: ByteArray, length: Int): ByteArray? = if (length < HEAD) null else packet.copyOfRange(HEAD, length)
}

/** Packet number and time, which make every protected packet unique. */
private class PacketStamp(start: Int) {
    private var number = start
    private val time = (System.currentTimeMillis() / 1000).toInt()
    fun next(): ByteArray = ByteBuffer.allocate(SIZE).putInt(++number).putInt(time).array()

    companion object { const val SIZE = 8 }
}

/** tls-auth: `head hmac stamp rest`, with the HMAC over `stamp head rest`. */
private class TlsAuth(key: ByteArray, direction: Int?, private val digest: Digest) : ControlWrap() {
    // Without a direction, both sides use the first half.
    private val out = digest.mac(key, if (direction == 1) 192 else 64)
    private val incoming = digest.mac(key, if (direction == 0) 192 else 64)
    private val stamp = PacketStamp(0)

    override fun wrap(head: ByteArray, rest: ByteArray): ByteArray {
        val s = stamp.next()
        out.update(s); out.update(head); out.update(rest)
        return head + out.doFinal() + s + rest
    }

    override fun unwrap(packet: ByteArray, length: Int): ByteArray? {
        val at = HEAD + digest.size
        val body = at + PacketStamp.SIZE
        if (length < body) return null
        incoming.update(packet, at, PacketStamp.SIZE)
        incoming.update(packet, 0, HEAD)
        incoming.update(packet, body, length - body)
        if (!MessageDigest.isEqual(incoming.doFinal(), packet.copyOfRange(HEAD, at))) return null
        return packet.copyOfRange(body, length)
    }
}

/** tls-crypt: `head stamp tag encrypted(rest)`. The tag is also the IV. */
private class TlsCrypt(key: ByteArray, override val wrappedKey: ByteArray?, firstNumber: Int) : ControlWrap() {
    // The client writes with the second half and reads with the first.
    private val outCipher = SecretKeySpec(key, 128, 32, "AES")
    private val outMac = Digest.SHA256.mac(key, 192)
    private val inCipher = SecretKeySpec(key, 0, 32, "AES")
    private val inMac = Digest.SHA256.mac(key, 64)
    private val cipher = Cipher.getInstance("AES/CTR/NoPadding")
    private val stamp = PacketStamp(firstNumber)

    override fun wrap(head: ByteArray, rest: ByteArray): ByteArray {
        val clear = head + stamp.next()
        outMac.update(clear); outMac.update(rest)
        val tag = outMac.doFinal()
        cipher.init(Cipher.ENCRYPT_MODE, outCipher, IvParameterSpec(tag, 0, 16))
        return clear + tag + cipher.doFinal(rest)
    }

    override fun unwrap(packet: ByteArray, length: Int): ByteArray? {
        val at = HEAD + PacketStamp.SIZE
        val body = at + 32
        if (length < body) return null
        val tag = packet.copyOfRange(at, body)
        cipher.init(Cipher.DECRYPT_MODE, inCipher, IvParameterSpec(tag, 0, 16))
        val rest = cipher.doFinal(packet, body, length - body) ?: ByteArray(0)
        inMac.update(packet, 0, at); inMac.update(rest)
        return if (MessageDigest.isEqual(inMac.doFinal(), tag)) rest else null
    }
}
