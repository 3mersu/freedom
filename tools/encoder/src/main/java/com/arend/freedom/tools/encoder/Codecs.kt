package com.arend.freedom.tools.encoder

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import kotlin.io.encoding.Base64

/** Decoded bytes as something to show: the text itself, or hex when they are not readable text. */
data class Decoded(val text: String, val binary: Boolean = false)

/**
 * Encoders and decoders (no Android dependency, unit-tested).
 * Decoders forgive what is common in copied text (spaces, line breaks, missing padding) and
 * return null when the input is not in that format.
 */
object Codecs {
    private const val HEX = "0123456789abcdef"
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    fun toBase64(text: String, urlSafe: Boolean = false): String {
        val bytes = text.encodeToByteArray()
        return if (urlSafe) Base64.UrlSafe.encode(bytes).trimEnd('=') else Base64.encode(bytes)
    }

    /**
     * Accepts the standard and URL-safe alphabets. Written by hand because library decoders reject
     * leftover bits in the last character, which CTF challenges sometimes use to hide data.
     */
    fun fromBase64(text: String): ByteArray? {
        val s = text.filterNot { it.isWhitespace() }.trimEnd('=')
        if (s.length % 4 == 1) return null
        val out = ByteArray((s.length * 3L / 4).toInt())
        var bits = 0
        var count = 0
        var n = 0
        for (ch in s) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            bits = (bits shl 6) or v
            count += 6
            if (count >= 8) {
                count -= 8
                out[n++] = (bits shr count).toByte()
            }
        }
        return out
    }

    fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append(HEX[(b.toInt() shr 4) and 15])
            append(HEX[b.toInt() and 15])
        }
    }

    /** Accepts `48 69`, `48:69`, `0x48, 0x69` and `\x48\x69` too. */
    fun fromHex(text: String): ByteArray? {
        val s = text.replace(Regex("""0[xX]|\\[xX]|[\s:,;-]"""), "")
        if (s.length % 2 != 0) return null
        return ByteArray(s.length / 2) {
            val high = hexDigit(s[it * 2])
            val low = hexDigit(s[it * 2 + 1])
            if (high < 0 || low < 0) return null
            (high * 16 + low).toByte()
        }
    }

    fun toUrl(text: String): String = buildString {
        for (b in text.encodeToByteArray()) {
            val ch = (b.toInt() and 0xFF).toChar()
            if (ch in UNRESERVED) append(ch)
            else append('%').append(toHex(byteArrayOf(b)).uppercase())
        }
    }

    /** A `%` that is not followed by two hex digits is kept as it is. */
    fun fromUrl(text: String, plusAsSpace: Boolean = false): ByteArray {
        val input = text.encodeToByteArray()
        val out = ByteArrayOutputStream(input.size)
        var i = 0
        while (i < input.size) {
            val ch = input[i].toInt().toChar()
            if (ch == '%' && i + 2 < input.size) {
                val high = hexDigit(input[i + 1].toInt().toChar())
                val low = hexDigit(input[i + 2].toInt().toChar())
                if (high >= 0 && low >= 0) {
                    out.write(high * 16 + low)
                    i += 3
                    continue
                }
            }
            out.write(if (ch == '+' && plusAsSpace) ' '.code else input[i].toInt())
            i++
        }
        return out.toByteArray()
    }

    /** Caesar shift of the letters A-Z; 13 is ROT13. A negative [shift] undoes a positive one. */
    fun rot(text: String, shift: Int = 13): String {
        val k = shift.mod(26)
        return buildString(text.length) {
            for (ch in text) append(
                when (ch) {
                    in 'a'..'z' -> 'a' + (ch - 'a' + k) % 26
                    in 'A'..'Z' -> 'A' + (ch - 'A' + k) % 26
                    else -> ch
                },
            )
        }
    }

    fun show(bytes: ByteArray): Decoded {
        val text = utf8(bytes)
        return if (text != null && text.none { it.isISOControl() && it !in "\t\n\r" }) Decoded(text)
        else Decoded(toHex(bytes), binary = true)
    }

    /** The text in [bytes], or null when they are not valid UTF-8. */
    fun utf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    // Not Char.digitToInt: it also takes digits of other scripts.
    private fun hexDigit(ch: Char): Int = HEX.indexOf(if (ch in 'A'..'F') ch + 32 else ch)
}
