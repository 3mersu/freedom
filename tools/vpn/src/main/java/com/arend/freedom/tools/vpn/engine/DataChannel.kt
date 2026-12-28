package com.arend.freedom.tools.vpn.engine

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal enum class DataCipher(val label: String, val keySize: Int, val aead: Boolean, val java: String) {
    AES_256_GCM("AES-256-GCM", 32, true, "AES/GCM/NoPadding"),
    AES_192_GCM("AES-192-GCM", 24, true, "AES/GCM/NoPadding"),
    AES_128_GCM("AES-128-GCM", 16, true, "AES/GCM/NoPadding"),
    CHACHA20_POLY1305("CHACHA20-POLY1305", 32, true, "ChaCha20-Poly1305"),
    AES_256_CBC("AES-256-CBC", 32, false, "AES/CBC/PKCS5Padding"),
    AES_192_CBC("AES-192-CBC", 24, false, "AES/CBC/PKCS5Padding"),
    AES_128_CBC("AES-128-CBC", 16, false, "AES/CBC/PKCS5Padding");

    /** ChaCha20 only exists from Android 9 on. */
    val available by lazy { runCatching { Cipher.getInstance(java) }.isSuccess }

    companion object {
        fun of(name: String) = entries.firstOrNull { it.label.equals(name, true) && it.available }
    }
}

/** What goes in front of each packet when the server has compression on. This client never compresses. */
internal enum class Framing {
    NONE,
    /** `comp-lzo`: one byte in front. */
    PREFIX,
    /** `compress` and `compress lz4`: the first byte moves to the end and a mark takes its place. */
    SWAP,
    /** `compress stub-v2` and `lz4-v2`: nothing, unless the packet starts with the mark. */
    V2;

    companion object {
        /** From a `comp-lzo` or `compress` line. */
        fun of(option: List<String>): Framing = when {
            option[0] == "comp-lzo" -> PREFIX
            option.size == 1 || option[1] == "stub" || option[1] == "lz4" -> SWAP
            option[1] == "lzo" -> PREFIX
            option[1] == "stub-v2" || option[1] == "lz4-v2" -> V2
            option[1] == "migrate" -> NONE
            else -> throw VpnException(Failure.UNSUPPORTED, option.joinToString(" "))
        }
    }
}

/**
 * Encrypts and decrypts the packets of the VPN with the keys of one negotiation.
 * [keys] has 256 bytes: cipher and HMAC keys of the client, then of the server, 64 bytes each.
 * [encrypt] can be called from several threads; [decrypt] only from one.
 */
internal class DataChannel(
    private val keyId: Int,
    keys: ByteArray,
    private val cipher: DataCipher,
    digest: Digest,
    private val framing: Framing,
    /** Sent in each packet so the server knows the client even if its address changes. Null on old servers. */
    private val peerId: Int?,
) {
    private val outKey = SecretKeySpec(keys, 0, cipher.keySize, if (cipher == DataCipher.CHACHA20_POLY1305) "ChaCha20" else "AES")
    private val inKey = SecretKeySpec(keys, 128, cipher.keySize, outKey.algorithm)
    private val outCipher = Cipher.getInstance(cipher.java)
    private val inCipher = Cipher.getInstance(cipher.java)
    private val outMac: Mac? = if (cipher.aead) null else digest.mac(keys, 64)
    private val inMac: Mac? = if (cipher.aead) null else digest.mac(keys, 192)
    private val macSize = digest.size
    /** Number of the packet (4 bytes, set each time) and a fixed part that comes from the keys. */
    private val outNonce = ByteArray(12).also { keys.copyInto(it, 4, 64, 72) }
    private val inNonce = ByteArray(12).also { keys.copyInto(it, 4, 192, 200) }
    private val random = SecureRandom()
    private val iv = ByteArray(16)
    private var number = 0
    private val window = ReplayWindow()
    private var outClear = ByteArray(2048)
    private var inClear = ByteArray(2048)

    /** Time to negotiate again: the packet numbers must never repeat with the same key. */
    val worn: Boolean get() = number > 0x40000000

    @Synchronized
    fun encrypt(data: ByteArray, length: Int): ByteArray {
        if (number == Int.MAX_VALUE) throw VpnException(Failure.NETWORK, "packet numbers ran out")
        number++
        val header = if (peerId == null) byteArrayOf(((Op.DATA_V1 shl 3) or keyId).toByte())
        else ByteBuffer.allocate(4).putInt((((Op.DATA_V2 shl 3) or keyId) shl 24) or (peerId and 0xFFFFFF)).array()
        if (outClear.size < length + 16) outClear = ByteArray(length + 512)
        var n = 0
        if (!cipher.aead) { putInt(outClear, 0, number); n = 4 }
        n = frame(data, length, outClear, n)

        if (cipher.aead) {
            putInt(outNonce, 0, number)
            val h = header.size + 4
            val out = ByteArray(h + TAG + n)
            header.copyInto(out)
            putInt(out, header.size, number)
            outCipher.init(Cipher.ENCRYPT_MODE, outKey, nonce(outNonce))
            // Old packets authenticate only the number, new ones also the header.
            if (peerId == null) outCipher.updateAAD(out, 1, 4) else outCipher.updateAAD(out, 0, h)
            val sealed = outCipher.doFinal(outClear, 0, n)
            // Java puts the tag at the end, OpenVPN before the data.
            sealed.copyInto(out, h, n, n + TAG)
            sealed.copyInto(out, h + TAG, 0, n)
            return out
        }
        random.nextBytes(iv)
        outCipher.init(Cipher.ENCRYPT_MODE, outKey, IvParameterSpec(iv))
        val sealed = outCipher.doFinal(outClear, 0, n)
        outMac!!.update(iv); outMac.update(sealed)
        return header + outMac.doFinal() + iv + sealed
    }

    /** Calls [use] with the packet. False when it isn't authentic or came twice. */
    fun decrypt(packet: ByteArray, length: Int, use: (ByteArray, Int, Int) -> Unit): Boolean {
        val header = if (packet[0].toInt() and 0xFF shr 3 == Op.DATA_V2) 4 else 1
        if (inClear.size < length + 32) inClear = ByteArray(length + 512)
        val n: Int
        val start: Int
        val id: Int
        if (cipher.aead) {
            val h = header + 4
            val sealed = length - h - TAG
            if (sealed < 0) return false
            id = getInt(packet, header)
            packet.copyInto(inNonce, 0, header, h)
            inCipher.init(Cipher.DECRYPT_MODE, inKey, nonce(inNonce))
            if (header == 1) inCipher.updateAAD(packet, 1, 4) else inCipher.updateAAD(packet, 0, h)
            // Data first and then the tag, as Java wants. AEAD ciphers release nothing before the tag is checked.
            val joined = ByteArray(sealed + TAG)
            packet.copyInto(joined, 0, h + TAG, length)
            packet.copyInto(joined, sealed, h, h + TAG)
            n = runCatching { inCipher.doFinal(joined, 0, joined.size, inClear, 0) }.getOrElse { return false }
            start = 0
        } else {
            val body = header + macSize
            if (length < body + 32) return false
            inMac!!.update(packet, body, length - body)
            if (!MessageDigest.isEqual(inMac.doFinal(), packet.copyOfRange(header, body))) return false
            inCipher.init(Cipher.DECRYPT_MODE, inKey, IvParameterSpec(packet, body, 16))
            n = runCatching { inCipher.doFinal(packet, body + 16, length - body - 16, inClear, 0) }.getOrElse { return false }
            if (n < 4) return false
            id = getInt(inClear, 0)
            start = 4
        }
        if (!window.accept(id)) return false
        unframe(inClear, start, n - start, use)
        return true
    }

    private fun nonce(bytes: ByteArray): AlgorithmParameterSpec =
        if (cipher == DataCipher.CHACHA20_POLY1305) IvParameterSpec(bytes) else GCMParameterSpec(TAG * 8, bytes)

    private fun frame(data: ByteArray, length: Int, out: ByteArray, at: Int): Int {
        var n = at
        when (framing) {
            Framing.NONE -> Unit
            Framing.PREFIX -> out[n++] = PLAIN
            Framing.SWAP -> if (length > 0) {
                out[n] = PLAIN_SWAP
                data.copyInto(out, n + 1, 1, length)
                out[n + length] = data[0]
                return n + length + 1
            }
            Framing.V2 -> if (length > 0 && data[0] == MARK_V2) { out[n++] = MARK_V2; out[n++] = 0 }
        }
        data.copyInto(out, n, 0, length)
        return n + length
    }

    private fun unframe(b: ByteArray, at: Int, n: Int, use: (ByteArray, Int, Int) -> Unit) {
        if (n == 0) return
        when (framing) {
            Framing.NONE -> use(b, at, n)
            Framing.PREFIX -> if (b[at] == PLAIN) use(b, at + 1, n - 1) else compressed()
            Framing.SWAP -> if (b[at] == PLAIN_SWAP) { b[at] = b[at + n - 1]; use(b, at, n - 1) } else compressed()
            Framing.V2 -> when {
                b[at] != MARK_V2 -> use(b, at, n)
                n > 2 && b[at + 1] == 0.toByte() -> use(b, at + 2, n - 2)
                else -> compressed()
            }
        }
    }

    private fun compressed(): Nothing = throw VpnException(Failure.UNSUPPORTED, "compression")

    companion object {
        private const val TAG = 16
        private const val PLAIN = 0xFA.toByte()
        private const val PLAIN_SWAP = 0xFB.toByte()
        private const val MARK_V2 = 0x50.toByte()

        /** The most bytes that the encryption adds to a packet. */
        fun overhead(cipher: DataCipher, digest: Digest) = if (cipher.aead) 4 + 4 + TAG + 2 else 4 + digest.size + 16 + 4 + 2 + 16

        internal fun putInt(b: ByteArray, at: Int, v: Int) {
            for (i in 0..3) b[at + i] = (v ushr (24 - 8 * i)).toByte()
        }

        internal fun getInt(b: ByteArray, at: Int): Int = ByteBuffer.wrap(b, at, 4).int
    }
}

/** Refuses packets that already came, but accepts them out of order up to a limit. */
internal class ReplayWindow {
    private val seen = LongArray(SIZE / 64)
    private var highest = 0L

    fun accept(packetNumber: Int): Boolean {
        val id = packetNumber.toLong() and 0xFFFFFFFFL
        if (id == 0L || id + SIZE <= highest) return false
        if (id > highest) {
            if (id - highest >= SIZE) seen.fill(0) else for (i in highest + 1..id) clear(i)
            highest = id
        } else if (seen[slot(id)] and bit(id) != 0L) return false
        seen[slot(id)] = seen[slot(id)] or bit(id)
        return true
    }

    private fun slot(id: Long) = (id % SIZE / 64).toInt()
    private fun bit(id: Long) = 1L shl (id % 64).toInt()
    private fun clear(id: Long) { seen[slot(id)] = seen[slot(id)] and bit(id).inv() }

    private companion object { const val SIZE = 1024 }
}

/** Types of packet, in the 5 high bits of the first byte. */
internal object Op {
    const val SOFT_RESET = 3
    const val CONTROL = 4
    const val ACK = 5
    const val DATA_V1 = 6
    const val HARD_RESET_CLIENT = 7
    const val HARD_RESET_SERVER = 8
    const val DATA_V2 = 9
    const val HARD_RESET_CLIENT_V3 = 10
    const val CONTROL_WITH_KEY = 11
}
