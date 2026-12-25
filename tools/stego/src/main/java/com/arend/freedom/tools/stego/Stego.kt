package com.arend.freedom.tools.stego

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class Problem { OPEN_FAILED, UNSUPPORTED, NOT_LOSSLESS, DAMAGED, NOTHING_FOUND, CARRIER_FULL, SECRET_TOO_BIG, MEMORY, SAVE_FAILED }

/** [needed] and [available] are bytes, set for [Problem.CARRIER_FULL]. */
class StegoException(val problem: Problem, val needed: Int = 0, val available: Int = 0) : Exception(problem.name)

/** What is hidden: a file, or a text message when [name] is null. */
class Secret(val name: String?, val data: ByteArray)

/**
 * Hides a secret in the lowest bits of a [Carrier]. This is Freedom's own format, not steghide's:
 *
 * - slots 0 to 127, in order: random salt (16 bytes);
 * - the other slots, in an order that depends on the password: sealed header (version, body length),
 *   then the sealed body (deflated: kind, name, data).
 *
 * PBKDF2-HMAC-SHA256 turns the password and salt into the keys, and AES-256-GCM seals both parts. The salt
 * is new every time, so each key is used once and fixed nonces are safe. Without the password there
 * is no signature to find, only bits that look random.
 */
object Stego {
    private const val VERSION = 1
    private const val ITERATIONS = 150_000
    private const val SALT = 16
    private const val TAG = 16
    private const val HEADER = 5 + TAG
    const val MAX_SECRET = 64 * 1024 * 1024
    private const val MAX_NAME = 255

    /** How many bytes (after compression) fit in this many slots. */
    fun capacity(slots: Int): Int = (slots / 8 - SALT - HEADER - TAG).coerceAtLeast(0)

    /** Writes [secret] into [carrier]. Nothing is changed when it does not fit. */
    fun hide(carrier: Carrier, password: String, secret: Secret) {
        if (secret.data.size > MAX_SECRET) throw StegoException(Problem.SECRET_TOO_BIG)
        val body = pack(secret)
        val available = capacity(carrier.slots)
        if (body.size > available) throw StegoException(Problem.CARRIER_FULL, body.size, available)

        val salt = ByteArray(SALT).also(SecureRandom()::nextBytes)
        val keys = Keys(password, salt)
        val header = ByteBuffer.allocate(5).put(VERSION.toByte()).putInt(body.size + TAG).array()
        writeBits(carrier, salt, 0) { it }
        val order = keys.order(carrier.slots)
        writeBits(carrier, keys.crypt(Cipher.ENCRYPT_MODE, 0, header), 0, order)
        writeBits(carrier, keys.crypt(Cipher.ENCRYPT_MODE, 1, body), HEADER * 8, order)
    }

    /** Throws [Problem.NOTHING_FOUND] when the password is wrong or nothing is hidden: the two look the same. */
    fun reveal(carrier: Carrier, password: String): Secret {
        val room = carrier.slots / 8 - SALT - HEADER
        if (room < TAG) throw StegoException(Problem.NOTHING_FOUND)
        val keys = Keys(password, readBits(carrier, SALT, 0) { it })
        val order = keys.order(carrier.slots)
        val header = try {
            ByteBuffer.wrap(keys.crypt(Cipher.DECRYPT_MODE, 0, readBits(carrier, HEADER, 0, order)))
        } catch (e: GeneralSecurityException) {
            throw StegoException(Problem.NOTHING_FOUND)
        }
        if (header.get().toInt() != VERSION) throw StegoException(Problem.UNSUPPORTED)
        val length = header.getInt()
        if (length !in TAG..room) throw StegoException(Problem.DAMAGED)
        return try {
            unpack(keys.crypt(Cipher.DECRYPT_MODE, 1, readBits(carrier, length, HEADER * 8, order)))
        } catch (e: GeneralSecurityException) {
            throw StegoException(Problem.DAMAGED)
        } catch (e: IOException) {
            throw StegoException(Problem.DAMAGED)
        }
    }

    private fun pack(secret: Secret): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(DeflaterOutputStream(bytes)).use {
            it.writeBoolean(secret.name != null)
            it.writeUTF(secret.name.orEmpty().take(MAX_NAME))
            it.write(secret.data)
        }
    }.toByteArray()

    private fun unpack(body: ByteArray): Secret = DataInputStream(InflaterInputStream(body.inputStream())).use { input ->
        val isFile = input.readBoolean()
        val name = input.readUTF()
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            // A tiny body can inflate to gigabytes.
            if (data.size() + n > MAX_SECRET) throw StegoException(Problem.SECRET_TOO_BIG)
            data.write(buffer, 0, n)
        }
        Secret(if (isFile) name else null, data.toByteArray())
    }

    private inline fun writeBits(carrier: Carrier, data: ByteArray, from: Int, slot: (Int) -> Int) {
        for (i in 0 until data.size * 8) carrier.set(slot(from + i), data[i shr 3].toInt() shr (7 - (i and 7)) and 1)
    }

    private inline fun readBits(carrier: Carrier, count: Int, from: Int, slot: (Int) -> Int): ByteArray {
        val data = ByteArray(count)
        for (i in 0 until count * 8) {
            data[i shr 3] = (data[i shr 3].toInt() shl 1 or carrier.get(slot(from + i))).toByte()
        }
        return data
    }

    private class Keys(password: String, salt: ByteArray) {
        // The same accented password can be typed as different code points on different phones.
        private val master = pbkdf2(Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(), salt, ITERATIONS)
        private val aes = SecretKeySpec(derive("aes"), "AES")

        private fun derive(purpose: String): ByteArray = hmac(master).doFinal(purpose.toByteArray())

        fun crypt(mode: Int, nonce: Int, data: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, aes, GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putInt(8, nonce).array()))
            doFinal(data)
        }

        /** Where each bit after the salt goes. */
        fun order(slots: Int): (Int) -> Int {
            val shuffle = Shuffle(slots - SALT * 8, derive("order"))
            return { SALT * 8 + shuffle[it] }
        }
    }

    private fun hmac(key: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }

    /** First block of PBKDF2-HMAC-SHA256 (RFC 8018), written out because Android only ships it from Android 8 on. */
    internal fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = hmac(password)
        mac.update(salt)
        var u = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }
}

/**
 * A shuffled order of 0 until [size] that needs no table in memory: a small Feistel network, applied
 * again while the result is out of range. It only spreads the bits around; AES protects the secret.
 */
internal class Shuffle(private val size: Int, key: ByteArray) {
    private val half = (33 - Integer.numberOfLeadingZeros((size - 1).coerceAtLeast(1))) / 2
    private val mask = (1 shl half) - 1
    private val keys = IntArray(4).also { ByteBuffer.wrap(key).asIntBuffer().get(it) }

    operator fun get(index: Int): Int {
        var v = index
        do {
            var left = v ushr half
            var right = v and mask
            for (k in keys) {
                var x = (right xor k) * -0x61c88647
                x = (x xor (x ushr 15)) * -0x7a143595
                x = x xor (x ushr 13)
                val next = left xor (x and mask)
                left = right
                right = next
            }
            v = left shl half or right
        } while (v < 0 || v >= size)
        return v
    }
}
