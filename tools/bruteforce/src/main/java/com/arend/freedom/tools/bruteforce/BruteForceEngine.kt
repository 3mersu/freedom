package com.arend.freedom.tools.bruteforce

import java.util.zip.CRC32
import java.util.zip.Inflater
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin offline password recovery for ZIP and RAR5 archives the user already owns.
 *
 * No `Runtime.exec`, no native libraries: the archive bytes are parsed by hand and every
 * candidate password is tested in memory, so a wrong guess costs only a little arithmetic
 * instead of a re-read of the file.
 *
 *  - ZIP  : classic PKWARE / ZipCrypto. A candidate is first screened against the 1-byte
 *           "check byte" of the local encryption header (≈1/256 survive), then confirmed by
 *           decrypting + inflating the entry and matching its stored CRC-32.
 *  - RAR5 : AES-256 with PBKDF2-HMAC-SHA256. A candidate is derived into the archive's
 *           8-byte password-check value and compared, exactly as the format intends.
 *
 * This is scoped to local files the user picks. It does not target anyone else's data.
 */
object BruteForceEngine {

    // ---------------------------------------------------------------------------------------
    // Public model
    // ---------------------------------------------------------------------------------------

    enum class Format { ZIP, RAR5, RAR4, UNKNOWN }

    /** Result of inspecting an archive: either something we can attack, or a reason we can't. */
    sealed interface Prepared {
        val format: Format
    }

    /** A ZIP ready to attack: one or more encrypted entries, each with its verification material. */
    data class ZipPrepared(val entries: List<ZipEntry>) : Prepared {
        override val format = Format.ZIP
    }

    /** A RAR5 archive whose header carries a password-check value we can match against. */
    data class Rar5Prepared(
        /** Iteration count exponent: PBKDF2 runs 2^kdfCount times. */
        val kdfCount: Int,
        val salt: ByteArray,
        /** First 8 bytes of the header's 12-byte check value. */
        val passwordCheck: ByteArray,
        val headersEncrypted: Boolean,
    ) : Prepared {
        override val format = Format.RAR5
    }

    /** We recognised the format but can't verify passwords from headers alone. */
    data class Unsupported(override val format: Format, val reason: String) : Prepared

    data class ZipEntry(
        val name: String,
        val flag: Int,
        val method: Int,
        val modTime: Int,
        val crc: Long,
        /** Full encrypted blob: 12-byte encryption header followed by the compressed data. */
        val data: ByteArray,
    ) {
        /**
         * Byte a correct password must reproduce as the 12th decrypted header byte.
         * When the data-descriptor flag (bit 3) is set the local CRC is zero, so the spec
         * falls back to the high byte of the mod-time; otherwise it's the high byte of the CRC.
         */
        val checkByte: Int get() = if (flag and 0x08 != 0) (modTime ushr 8) and 0xff else (crc ushr 24).toInt() and 0xff
    }

    data class Result(val found: String?, val tries: Long, val elapsedMs: Long)

    // ---------------------------------------------------------------------------------------
    // Inspection
    // ---------------------------------------------------------------------------------------

    fun detect(d: ByteArray): Format = when {
        d.size >= 4 && d[0] == 'P'.code.toByte() && d[1] == 'K'.code.toByte() &&
            ((d[2].toInt() == 0x03 && d[3].toInt() == 0x04) || (d[2].toInt() == 0x05 && d[3].toInt() == 0x06)) -> Format.ZIP
        d.size >= 8 && matches(d, RAR5_SIG) -> Format.RAR5
        d.size >= 7 && matches(d, RAR4_SIG) -> Format.RAR4
        else -> Format.UNKNOWN
    }

    fun prepare(d: ByteArray): Prepared = when (detect(d)) {
        Format.ZIP -> prepareZip(d)
        Format.RAR5 -> prepareRar5(d)
        Format.RAR4 -> Unsupported(Format.RAR4, "RAR4 (legacy) is not supported — only RAR5.")
        Format.UNKNOWN -> Unsupported(Format.UNKNOWN, "Not a ZIP or RAR5 archive.")
    }

    /** True if a candidate password unlocks the prepared archive. */
    fun verify(prepared: Prepared, password: String): Boolean = when (prepared) {
        is ZipPrepared -> {
            val e = prepared.entries.first()
            zipQuickCheck(e, password) && zipFullCheck(e, password)
        }
        is Rar5Prepared -> rar5Verify(prepared, password)
        else -> false
    }

    /**
     * Brute-forces every combination of [charset] from [minLen] to [maxLen] characters.
     * [onProgress] is called on every attempt (it only stores two volatiles, so it's cheap) so
     * the UI's counter moves from the first try; [shouldStop] lets the UI cancel and is polled
     * every [STOP_CHECK] attempts to keep the hot loop tight.
     */
    fun attack(
        prepared: Prepared,
        charset: String,
        minLen: Int,
        maxLen: Int,
        onProgress: (tries: Long, lastCandidate: String) -> Unit = { _, _ -> },
        shouldStop: () -> Boolean = { false },
    ): Result {
        val chars = charset.toCharArray()
        val start = System.currentTimeMillis()
        var tries = 0L
        if (chars.isEmpty() || prepared is Unsupported) return Result(null, 0, 0)

        for (len in minLen..maxLen) {
            val idx = IntArray(len)            // odometer over charset indices
            val buf = CharArray(len)
            while (true) {
                for (i in 0 until len) buf[i] = chars[idx[i]]
                val candidate = String(buf)
                tries++
                val hit = verify(prepared, candidate)
                onProgress(tries, candidate)   // report every attempt so the log stays live
                if (hit) return Result(candidate, tries, System.currentTimeMillis() - start)
                if (tries and STOP_CHECK == 0L && shouldStop()) return Result(null, tries, System.currentTimeMillis() - start)
                // increment odometer; carry from the last digit
                var pos = len - 1
                while (pos >= 0) {
                    idx[pos]++
                    if (idx[pos] < chars.size) break
                    idx[pos] = 0; pos--
                }
                if (pos < 0) break             // rolled over: this length is exhausted
            }
            if (shouldStop()) return Result(null, tries, System.currentTimeMillis() - start)
        }
        return Result(null, tries, System.currentTimeMillis() - start)
    }

    /**
     * Tries each entry of a wordlist in order (e.g. the bundled common-passwords file). Blank
     * lines are skipped. [onProgress] fires on every attempt and [shouldStop] lets the UI cancel.
     */
    fun attackWordlist(
        prepared: Prepared,
        words: List<String>,
        onProgress: (tries: Long, lastCandidate: String) -> Unit = { _, _ -> },
        shouldStop: () -> Boolean = { false },
    ): Result {
        val start = System.currentTimeMillis()
        var tries = 0L
        if (prepared is Unsupported) return Result(null, 0, 0)
        for (raw in words) {
            val w = raw.trim()
            if (w.isEmpty()) continue
            tries++
            val hit = verify(prepared, w)
            onProgress(tries, w)
            if (hit) return Result(w, tries, System.currentTimeMillis() - start)
            if (tries and STOP_CHECK == 0L && shouldStop()) return Result(null, tries, System.currentTimeMillis() - start)
        }
        return Result(null, tries, System.currentTimeMillis() - start)
    }

    // ---------------------------------------------------------------------------------------
    // ZIP  (APPNOTE.TXT — local file header 4.3.7, central directory 4.3.12, ZipCrypto 6.1)
    // ---------------------------------------------------------------------------------------

    private fun prepareZip(d: ByteArray): Prepared {
        // The End Of Central Directory record ends the file (sig 0x06054b50). Scan back for it;
        // allow for a trailing comment of up to 64 KiB.
        var eocd = -1
        var i = d.size - 22
        val floor = maxOf(0, d.size - 22 - 0xffff)
        while (i >= floor) {
            if (u32(d, i) == 0x06054b50L) { eocd = i; break }
            i--
        }
        if (eocd < 0) return Unsupported(Format.ZIP, "No End Of Central Directory record found.")

        val total = u16(d, eocd + 10)              // EOCD offset 10: total entries
        val cdOffset = u32(d, eocd + 16).toInt()   // EOCD offset 16: central directory offset
        val entries = ArrayList<ZipEntry>()
        var p = cdOffset
        repeat(total) {
            if (p + 46 > d.size || u32(d, p) != 0x02014b50L) return@repeat
            // Central directory header offsets: 8 flag, 10 method, 12 modTime, 16 crc,
            // 20 compressedSize, 28 nameLen, 30 extraLen, 32 commentLen, 42 localHeaderOffset.
            val flag = u16(d, p + 8)
            val method = u16(d, p + 10)
            val modTime = u16(d, p + 12)
            val crc = u32(d, p + 16)
            val cSize = u32(d, p + 20).toInt()
            val nLen = u16(d, p + 28)
            val eLen = u16(d, p + 30)
            val cLen = u16(d, p + 32)
            val lho = u32(d, p + 42).toInt()
            if (flag and 0x01 != 0 && lho + 30 <= d.size) {
                val name = String(d, p + 46, nLen, Charsets.UTF_8)
                // Local file header offsets: 26 nameLen, 28 extraLen; encrypted data starts right after.
                val lNameLen = u16(d, lho + 26)
                val lExtraLen = u16(d, lho + 28)
                val dataStart = lho + 30 + lNameLen + lExtraLen
                val end = dataStart + cSize
                if (dataStart in 0..d.size && end <= d.size && cSize >= 12) {
                    entries.add(ZipEntry(name, flag, method, modTime, crc, d.copyOfRange(dataStart, end)))
                }
            }
            p += 46 + nLen + eLen + cLen
        }
        return if (entries.isEmpty())
            Unsupported(Format.ZIP, "No encrypted entries (the archive isn't password-protected).")
        else ZipPrepared(entries)
    }

    /** Decrypts only the 12-byte header and checks the last byte — a cheap first screen. */
    private fun zipQuickCheck(e: ZipEntry, password: String): Boolean {
        var k0 = 0x12345678L; var k1 = 0x23456789L; var k2 = 0x34567890L
        for (c in password) {
            k0 = crc32(k0, c.code and 0xff)
            k1 = (k1 + (k0 and 0xff)) and 0xffffffffL
            k1 = (k1 * 134775813L + 1) and 0xffffffffL
            k2 = crc32(k2, ((k1 ushr 24) and 0xff).toInt())
        }
        var last = 0
        for (i in 0 until 12) {
            val temp = ((k2 or 2) and 0xffff).toInt()
            val plain = (e.data[i].toInt() and 0xff) xor (((temp * (temp xor 1)) ushr 8) and 0xff)
            k0 = crc32(k0, plain)
            k1 = (k1 + (k0 and 0xff)) and 0xffffffffL
            k1 = (k1 * 134775813L + 1) and 0xffffffffL
            k2 = crc32(k2, ((k1 ushr 24) and 0xff).toInt())
            last = plain
        }
        return last == e.checkByte
    }

    /** Full confirmation: decrypt the whole entry, inflate if needed, match the stored CRC-32. */
    private fun zipFullCheck(e: ZipEntry, password: String): Boolean {
        var k0 = 0x12345678L; var k1 = 0x23456789L; var k2 = 0x34567890L
        for (c in password) {
            k0 = crc32(k0, c.code and 0xff)
            k1 = (k1 + (k0 and 0xff)) and 0xffffffffL
            k1 = (k1 * 134775813L + 1) and 0xffffffffL
            k2 = crc32(k2, ((k1 ushr 24) and 0xff).toInt())
        }
        val out = ByteArray(e.data.size - 12)
        for (i in e.data.indices) {
            val temp = ((k2 or 2) and 0xffff).toInt()
            val plain = (e.data[i].toInt() and 0xff) xor (((temp * (temp xor 1)) ushr 8) and 0xff)
            k0 = crc32(k0, plain)
            k1 = (k1 + (k0 and 0xff)) and 0xffffffffL
            k1 = (k1 * 134775813L + 1) and 0xffffffffL
            k2 = crc32(k2, ((k1 ushr 24) and 0xff).toInt())
            if (i >= 12) out[i - 12] = plain.toByte()
        }
        val plainData = try {
            when (e.method) {
                0 -> out                                   // stored
                8 -> {                                      // deflate
                    val inf = Inflater(true).apply { setInput(out) }
                    val bo = java.io.ByteArrayOutputStream()
                    val tmp = ByteArray(8192)
                    while (!inf.finished()) {
                        val n = inf.inflate(tmp)
                        if (n == 0 && inf.needsInput()) break
                        bo.write(tmp, 0, n)
                    }
                    inf.end()
                    bo.toByteArray()
                }
                else -> return false
            }
        } catch (_: Exception) {
            return false
        }
        val crc = CRC32().apply { update(plainData) }
        return crc.value == e.crc
    }

    // ---------------------------------------------------------------------------------------
    // RAR5  (rarlab format spec — block layout + FHEXTRA_CRYPT / HEAD_CRYPT records)
    // ---------------------------------------------------------------------------------------

    private fun prepareRar5(d: ByteArray): Prepared {
        var pos = RAR5_SIG.size                 // 8-byte signature: 52 61 72 21 1A 07 01 00
        while (pos + 4 < d.size) {
            // Common block header: CRC32(4) | HeaderSize(vint) | HeaderType(vint) | HeaderFlags(vint)
            pos += 4                            // skip header CRC32
            val (headerSize, p1) = vint(d, pos); pos = p1
            val headerStart = pos
            val (headerType, p2) = vint(d, pos); pos = p2
            val (headerFlags, p3) = vint(d, pos); pos = p3
            var extraAreaSize = 0L
            var dataSize = 0L
            if (headerFlags and 0x01L != 0L) { val (v, pp) = vint(d, pos); extraAreaSize = v; pos = pp }
            if (headerFlags and 0x02L != 0L) { val (v, pp) = vint(d, pos); dataSize = v; pos = pp }
            val headerEnd = headerStart + headerSize.toInt()
            if (headerEnd > d.size) break

            when (headerType) {
                4L -> {   // HEAD_CRYPT: whole-archive (headers-encrypted) password record
                    parseCryptRecord(d, pos, hasIv = false)?.let { (kdf, salt, check) ->
                        return Rar5Prepared(kdf, salt, check, headersEncrypted = true)
                    }
                    return Unsupported(Format.RAR5, "Encrypted-header RAR5 without a password-check value.")
                }
                2L -> {   // HEAD_FILE: look for an FHEXTRA_CRYPT record at the end of the header
                    if (extraAreaSize > 0) {
                        val extraStart = headerEnd - extraAreaSize.toInt()
                        findFileCryptRecord(d, extraStart, headerEnd)?.let { (kdf, salt, check) ->
                            return Rar5Prepared(kdf, salt, check, headersEncrypted = false)
                        }
                    }
                }
            }
            pos = headerEnd + dataSize.toInt()
        }
        return Unsupported(Format.RAR5, "No encrypted entry with a password-check value found.")
    }

    /** Walks the extra-area records of a file header for record type 1 (FHEXTRA_CRYPT). */
    private fun findFileCryptRecord(d: ByteArray, start: Int, end: Int): Triple<Int, ByteArray, ByteArray>? {
        var pos = start
        while (pos < end) {
            val (recSize, p1) = vint(d, pos); val recDataStart = p1
            val (recType, p2) = vint(d, p1)
            val recEnd = recDataStart + recSize.toInt()   // size counts from after its own vint
            if (recType == 1L) return parseCryptRecord(d, p2, hasIv = true)
            pos = recEnd
            if (recSize <= 0) break
        }
        return null
    }

    /**
     * Parses a crypt record from [p]:
     *   EncVersion(vint) | Flags(vint) | KDFCount(1) | Salt(16) | [IV(16) for file records] | [CheckValue(12)]
     * CheckValue is present only when Flags bit 0 is set; its first 8 bytes are the password check.
     */
    private fun parseCryptRecord(d: ByteArray, p: Int, hasIv: Boolean): Triple<Int, ByteArray, ByteArray>? {
        var pos = p
        val (_, p1) = vint(d, pos); pos = p1                 // EncVersion (0)
        val (flags, p2) = vint(d, pos); pos = p2             // Flags
        if (flags and 0x01L == 0L) return null              // no password-check value → can't verify
        if (pos >= d.size) return null
        val kdf = d[pos].toInt() and 0xff; pos += 1          // KDFCount (iterations = 2^kdf)
        if (pos + 16 > d.size) return null
        val salt = d.copyOfRange(pos, pos + 16); pos += 16   // Salt (16)
        if (hasIv) pos += 16                                 // IV (16) — only in file records
        if (pos + 8 > d.size) return null
        val check = d.copyOfRange(pos, pos + 8)              // first 8 bytes of the 12-byte check value
        return Triple(kdf, salt, check)
    }

    /**
     * Derives the 8-byte password check for [password] and compares it to the archive's.
     * RAR5 extends PBKDF2-HMAC-SHA256 (2^kdfCount iterations for the AES key) by 16 further
     * iterations for the data HMAC key and 16 more for the check value, which is XOR-folded to 8 bytes.
     */
    private fun rar5Verify(t: Rar5Prepared, password: String): Boolean {
        val pwd = password.toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pwd, "HmacSHA256")) }

        // U1 = HMAC(pwd, salt || 0x00000001)
        mac.update(t.salt); mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val fn = u.copyOf()

        val iterations = 1 shl t.kdfCount
        fun grind(times: Int) {
            repeat(times) {
                mac.reset(); mac.update(u); u = mac.doFinal()
                for (j in fn.indices) fn[j] = (fn[j].toInt() xor u[j].toInt()).toByte()
            }
        }
        grind(iterations - 1)   // Fn now = AES key (unused here)
        grind(16)               // Fn now = data HMAC key (unused here)
        grind(16)               // Fn now = password-check basis

        val check = ByteArray(8)
        for (i in fn.indices) check[i % 8] = (check[i % 8].toInt() xor fn[i].toInt()).toByte()
        return check.contentEquals(t.passwordCheck)
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** Poll the cancel flag this often (power-of-two mask), so the hot loop stays tight. */
    private const val STOP_CHECK = 0xFFL
    private val RAR5_SIG = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    private val RAR4_SIG = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)

    private val CRC_TABLE = LongArray(256) { n ->
        var c = n.toLong()
        repeat(8) { c = if (c and 1L != 0L) 0xedb88320L xor (c ushr 1) else c ushr 1 }
        c and 0xffffffffL
    }

    private fun crc32(crc: Long, b: Int): Long = (crc ushr 8) xor CRC_TABLE[((crc xor b.toLong()) and 0xff).toInt()]

    private fun u16(d: ByteArray, o: Int) = (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8)

    private fun u32(d: ByteArray, o: Int) =
        (d[o].toLong() and 0xff) or ((d[o + 1].toLong() and 0xff) shl 8) or
            ((d[o + 2].toLong() and 0xff) shl 16) or ((d[o + 3].toLong() and 0xff) shl 24)

    /** Reads a RAR variable-length integer (little-endian base-128); returns value and next offset. */
    private fun vint(d: ByteArray, offset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = offset
        while (pos < d.size && shift < 64) {
            val b = d[pos].toInt() and 0xff
            result = result or ((b.toLong() and 0x7f) shl shift)
            pos++
            if (b and 0x80 == 0) break
            shift += 7
        }
        return result to pos
    }

    private fun matches(d: ByteArray, sig: ByteArray): Boolean {
        for (i in sig.indices) if (d[i] != sig[i]) return false
        return true
    }
}
