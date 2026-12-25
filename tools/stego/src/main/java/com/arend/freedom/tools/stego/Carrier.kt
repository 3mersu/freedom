package com.arend.freedom.tools.stego

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException
import kotlin.math.abs

/**
 * Pixels or audio samples that can hold one hidden bit each, in their lowest bit.
 * In every [stride] bytes from [start] on, the first [used] ones are slots.
 */
abstract class Carrier(val bytes: ByteArray, private val start: Int, private val stride: Int, private val used: Int, val slots: Int) {
    private fun offset(slot: Int) = start + slot / used * stride + slot % used

    fun get(slot: Int): Int = bytes[offset(slot)].toInt() and 1

    fun set(slot: Int, bit: Int) {
        val at = offset(slot)
        bytes[at] = ((bytes[at].toInt() and 0xFE) or bit).toByte()
    }

    /** Writes the whole file, without any loss. */
    abstract fun write(out: OutputStream)

    companion object {
        const val HEADER = 12

        fun isWav(header: ByteArray) = header.size >= HEADER &&
            String(header, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(header, 8, 4, Charsets.ISO_8859_1) == "WAVE"

        fun isPng(header: ByteArray) = header.size >= 8 && header.copyOf(8).contentEquals(PngCarrier.SIGNATURE)
    }
}

/**
 * 8-bit RGB (or RGBA) pixels saved as PNG; transparency is never touched.
 *
 * Android's own PNG code is not used here: it multiplies colors by the transparency and may convert
 * color spaces, and either one would destroy the hidden bits.
 */
class PngCarrier(val width: Int, val height: Int, val alpha: Boolean, pixels: ByteArray) :
    Carrier(pixels, 0, channels(alpha), 3, slots(width, height)) {

    override fun write(out: OutputStream) {
        val buffered = BufferedOutputStream(out)
        buffered.write(SIGNATURE)
        val header = ByteBuffer.allocate(13).putInt(width).putInt(height)
            .put(8).put(if (alpha) 6 else 2).put(0).put(0).put(0)
        chunk(buffered, "IHDR", header.array(), 13)
        val idat = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) = chunk(buffered, "IDAT", b.copyOfRange(off, off + len), len)
        }
        val deflater = Deflater()
        try {
            val zip = DeflaterOutputStream(idat, deflater, 64 * 1024)
            val bpp = channels(alpha)
            val row = width * bpp
            val line = ByteArray(row + 1)
            line[0] = PAETH.toByte()
            for (y in 0 until height) {
                val at = y * row
                for (x in 0 until row) {
                    line[x + 1] = (bytes[at + x] - predict(bytes, at + x, x, y, row, bpp)).toByte()
                }
                zip.write(line)
            }
            zip.finish()
        } finally {
            deflater.end()
        }
        chunk(buffered, "IEND", ByteArray(0), 0)
        buffered.flush()
    }

    companion object {
        val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        private const val PAETH = 4

        fun channels(alpha: Boolean) = if (alpha) 4 else 3

        /** One slot for each of red, green and blue. */
        fun slots(width: Int, height: Int): Int =
            (width.toLong() * height * 3).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        private fun chunk(out: OutputStream, type: String, data: ByteArray, length: Int) {
            val name = type.toByteArray(Charsets.ISO_8859_1)
            val crc = CRC32().apply { update(name); update(data, 0, length) }
            out.write(ByteBuffer.allocate(4).putInt(length).array())
            out.write(name)
            out.write(data, 0, length)
            out.write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
        }

        /** Paeth predictor (PNG specification, 9.4) for the byte at [at], which is column [x] of row [y]. */
        private fun predict(b: ByteArray, at: Int, x: Int, y: Int, row: Int, bpp: Int): Int {
            val left = if (x >= bpp) b[at - bpp].toInt() and 0xFF else 0
            val up = if (y > 0) b[at - row].toInt() and 0xFF else 0
            val corner = if (x >= bpp && y > 0) b[at - row - bpp].toInt() and 0xFF else 0
            val p = left + up - corner
            val a = abs(p - left)
            val u = abs(p - up)
            val c = abs(p - corner)
            return if (a <= u && a <= c) left else if (u <= c) up else corner
        }

        /** Reads the PNG kinds this app writes; any other kind cannot hold anything hidden by it. */
        fun read(input: InputStream): PngCarrier = try {
            readPng(DataInputStream(input))
        } catch (e: EOFException) {
            throw StegoException(Problem.DAMAGED)
        } catch (e: ZipException) {
            throw StegoException(Problem.DAMAGED)
        }

        private fun readPng(input: DataInputStream): PngCarrier {
            val signature = ByteArray(8).also(input::readFully)
            if (!isPng(signature)) throw StegoException(Problem.UNSUPPORTED)
            if (input.readInt() != 13 || input.readInt() != IHDR) throw StegoException(Problem.DAMAGED)
            val width = input.readInt()
            val height = input.readInt()
            val depth = input.readUnsignedByte()
            val color = input.readUnsignedByte()
            input.readUnsignedShort()
            val interlaced = input.readUnsignedByte() != 0
            input.readInt()
            if (width <= 0 || height <= 0) throw StegoException(Problem.DAMAGED)
            if (depth != 8 || color != 2 && color != 6 || interlaced) throw StegoException(Problem.NOTHING_FOUND)

            val alpha = color == 6
            val bpp = channels(alpha)
            if (width.toLong() * height * bpp > Int.MAX_VALUE - 16) throw StegoException(Problem.MEMORY)
            val row = width * bpp
            val pixels = ByteArray(row * height)
            val inflater = Inflater()
            try {
                val data = DataInputStream(InflaterInputStream(ImageData(input), inflater, 64 * 1024))
                for (y in 0 until height) {
                    val filter = data.readUnsignedByte()
                    val at = y * row
                    data.readFully(pixels, at, row)
                    when (filter) {
                        0 -> Unit
                        1 -> for (i in at + bpp until at + row) pixels[i] = (pixels[i] + pixels[i - bpp]).toByte()
                        2 -> if (y > 0) for (i in at until at + row) pixels[i] = (pixels[i] + pixels[i - row]).toByte()
                        3 -> for (x in 0 until row) {
                            val left = if (x >= bpp) pixels[at + x - bpp].toInt() and 0xFF else 0
                            val up = if (y > 0) pixels[at + x - row].toInt() and 0xFF else 0
                            pixels[at + x] = (pixels[at + x] + (left + up) / 2).toByte()
                        }
                        PAETH -> for (x in 0 until row) {
                            pixels[at + x] = (pixels[at + x] + predict(pixels, at + x, x, y, row, bpp)).toByte()
                        }
                        else -> throw StegoException(Problem.DAMAGED)
                    }
                }
            } finally {
                inflater.end()
            }
            return PngCarrier(width, height, alpha, pixels)
        }

        private const val IHDR = 0x49484452
        private const val IDAT = 0x49444154
        private const val IEND = 0x49454E44

        /** The contents of all IDAT chunks, one after the other. */
        private class ImageData(private val input: DataInputStream) : InputStream() {
            private var left = 0
            private var ended = false

            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (left == 0) if (!nextChunk()) return -1
                val n = input.read(b, off, minOf(len, left))
                if (n < 0) throw EOFException()
                left -= n
                if (left == 0) input.readInt() // CRC. The secret has its own, stronger check.
                return n
            }

            private fun nextChunk(): Boolean {
                while (!ended) {
                    val length = input.readInt()
                    val type = input.readInt()
                    if (length < 0) throw StegoException(Problem.DAMAGED)
                    when {
                        type == IEND -> ended = true
                        type == IDAT && length > 0 -> { left = length; return true }
                        else -> discard(length.toLong() + 4)
                    }
                }
                return false
            }

            private fun discard(count: Long) {
                val buffer = ByteArray(8 * 1024)
                var rest = count
                while (rest > 0) {
                    val n = minOf(rest, buffer.size.toLong()).toInt()
                    input.readFully(buffer, 0, n)
                    rest -= n
                }
            }
        }
    }
}

/** Uncompressed (PCM) WAV audio. Everything except the lowest bit of the samples stays as it was. */
class WavCarrier private constructor(file: ByteArray, start: Int, sampleBytes: Int, samples: Int) :
    Carrier(file, start, sampleBytes, 1, samples) {

    override fun write(out: OutputStream) = out.write(bytes)

    companion object {
        private const val PCM = 1
        private const val EXTENSIBLE = 0xFFFE

        fun read(file: ByteArray): WavCarrier {
            if (!isWav(file)) throw StegoException(Problem.UNSUPPORTED)
            val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
            var sampleBytes = 0
            var at = HEADER.toLong()
            while (at + 8 <= file.size) {
                val pos = at.toInt()
                val id = String(file, pos, 4, Charsets.ISO_8859_1)
                val size = b.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val body = pos + 8
                if (id == "fmt ") {
                    if (size < 16 || body + size > file.size) throw StegoException(Problem.DAMAGED)
                    var format = b.getShort(body).toInt() and 0xFFFF
                    if (format == EXTENSIBLE && size >= 26) format = b.getShort(body + 24).toInt() and 0xFFFF
                    val bits = b.getShort(body + 14).toInt()
                    // Compressed or floating point audio has no harmless lowest bit.
                    if (format != PCM || bits !in listOf(8, 16, 24, 32)) throw StegoException(Problem.UNSUPPORTED)
                    sampleBytes = bits / 8
                } else if (id == "data") {
                    if (sampleBytes == 0) throw StegoException(Problem.DAMAGED)
                    // Recorders that were interrupted leave a wrong size here.
                    val length = minOf(size, (file.size - body).toLong()).toInt()
                    return WavCarrier(file, body, sampleBytes, length / sampleBytes)
                }
                at = body + size + (size and 1)
            }
            throw StegoException(Problem.DAMAGED)
        }
    }
}
