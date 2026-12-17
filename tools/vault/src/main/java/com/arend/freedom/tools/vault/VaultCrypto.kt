package com.arend.freedom.tools.vault

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Vault file format (all big-endian):
 *   "FVLT" | version (1) | PBKDF2 iterations (int) | salt (16) | IV (12) | AES-256-GCM ciphertext
 * The key comes from the master password with PBKDF2-HMAC-SHA256. GCM authenticates the data,
 * so a wrong password or a tampered file is detected, never silently decrypted to garbage.
 */
object VaultCrypto {
    private val MAGIC = byteArrayOf('F'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
    private const val VERSION = 1
    const val DEFAULT_ITERATIONS = 150_000
    private val random = SecureRandom()

    class WrongPassword : Exception("wrong password or damaged file")

    /**
     * An unlocked vault's key. Saving reuses the key (and its salt) with a fresh random IV each
     * time, so edits are instant even on old phones; only unlocking pays for PBKDF2.
     */
    class Session(private val key: ByteArray, private val salt: ByteArray, private val iterations: Int) {
        fun seal(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also(random::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(MAGIC)
            val ct = cipher.doFinal(plain)
            return ByteArrayOutputStream().also { bos ->
                DataOutputStream(bos).use { out ->
                    out.write(MAGIC); out.writeByte(VERSION); out.writeInt(iterations); out.write(salt); out.write(iv); out.write(ct)
                }
            }.toByteArray()
        }

        fun wipe() = key.fill(0)
    }

    /** New key from a new master password (new salt). */
    fun newSession(password: CharArray, iterations: Int = DEFAULT_ITERATIONS): Session {
        val salt = ByteArray(16).also(random::nextBytes)
        return Session(pbkdf2(password, salt, iterations, 32), salt, iterations)
    }

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray =
        newSession(password, iterations).let { s -> s.seal(plain).also { s.wipe() } }

    /** Decrypts and returns the plain data plus a session to save changes with. */
    fun open(data: ByteArray, password: CharArray): Pair<ByteArray, Session> {
        val inp = DataInputStream(data.inputStream())
        val magic = ByteArray(4).also(inp::readFully)
        if (!magic.contentEquals(MAGIC) || inp.readUnsignedByte() != VERSION) throw WrongPassword()
        val iterations = inp.readInt()
        if (iterations !in 1_000..10_000_000) throw WrongPassword()
        val salt = ByteArray(16).also(inp::readFully)
        val iv = ByteArray(12).also(inp::readFully)
        val ct = inp.readBytes()
        val key = pbkdf2(password, salt, iterations, 32)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(MAGIC)
            return cipher.doFinal(ct) to Session(key, salt, iterations)
        } catch (e: java.security.GeneralSecurityException) {
            key.fill(0)
            throw WrongPassword()
        }
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray =
        open(data, password).let { (plain, session) -> session.wipe(); plain }

    /**
     * PBKDF2-HMAC-SHA256 (RFC 8018), written out because Android only ships the SHA-256
     * variant from Android 8; Freedom supports Android 7.
     */
    fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val pw = String(password).toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        require(pw.isNotEmpty()) { "empty password" }
        mac.init(SecretKeySpec(pw, "HmacSHA256"))
        pw.fill(0)
        val out = ByteArray(length)
        var block = 1
        var pos = 0
        val u = ByteArray(32)
        val t = ByteArray(32)
        while (pos < length) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            mac.doFinal(u, 0)
            System.arraycopy(u, 0, t, 0, 32)
            for (i in 1 until iterations) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (j in 0 until 32) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val n = minOf(32, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            block++
        }
        return out
    }
}
