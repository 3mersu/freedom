package com.arend.freedom.tools.vpn.engine

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor

/** The key derivation of TLS 1.0 (RFC 2246, section 5), which OpenVPN uses for the keys of the data. */
internal object Prf {
    fun derive(secret: ByteArray, label: String, seed: ByteArray, size: Int): ByteArray {
        val half = (secret.size + 1) / 2
        val full = label.toByteArray(Charsets.US_ASCII) + seed
        val md5 = expand("HmacMD5", secret.copyOf(half), full, size)
        val sha1 = expand("HmacSHA1", secret.copyOfRange(secret.size - half, secret.size), full, size)
        return ByteArray(size) { md5[it] xor sha1[it] }
    }

    private fun expand(algorithm: String, secret: ByteArray, seed: ByteArray, size: Int): ByteArray {
        val mac = Mac.getInstance(algorithm).apply { init(SecretKeySpec(secret, algorithm)) }
        val out = ByteArray(size)
        var a = seed
        var at = 0
        while (at < size) {
            a = mac.doFinal(a)
            mac.update(a); mac.update(seed)
            val block = mac.doFinal()
            val n = minOf(block.size, size - at)
            block.copyInto(out, at, 0, n)
            at += n
        }
        return out
    }
}
