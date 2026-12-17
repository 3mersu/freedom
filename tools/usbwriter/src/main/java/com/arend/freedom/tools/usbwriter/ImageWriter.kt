package com.arend.freedom.tools.usbwriter

import java.io.IOException
import java.io.InputStream

/**
 * Copies a disk image (e.g. a Linux .iso) block by block to a [BlockDevice], like `dd`.
 * "Hybrid" ISOs, which most Linux distributions ship, boot from a USB drive written this way.
 */
class ImageWriter(
    private val device: BlockDevice,
    private val chunkBytes: Int = 1024 * 1024,
) {
    class Cancelled : IOException("cancelled")

    @Volatile var cancelled = false

    /** Writes [size] bytes from [input]. [progress] gets (bytes done, total). */
    fun write(input: InputStream, size: Long, progress: (Long, Long) -> Unit) {
        val bs = device.blockSize
        if (size <= 0) throw IOException("empty image")
        if (size > bs.toLong() * device.blockCount) throw IOException("image is larger than the drive")
        val chunk = (chunkBytes / bs).coerceIn(1, 0xFFFF) * bs
        val buf = ByteArray(chunk)
        var lba = 0L
        var done = 0L
        while (done < size) {
            if (cancelled) throw Cancelled()
            val want = minOf(chunk.toLong(), size - done).toInt()
            val n = readFully(input, buf, want)
            if (n <= 0) throw IOException("image ended early")
            // Last piece: pad to a whole block with zeros.
            val blocks = (n + bs - 1) / bs
            buf.fill(0, n, blocks * bs)
            device.write(lba, buf, blocks)
            lba += blocks
            done += n
            progress(done, size)
        }
        device.sync()
    }

    /** Reads the drive back and compares it with the image. Returns the first bad offset, or null. */
    fun verify(input: InputStream, size: Long, progress: (Long, Long) -> Unit): Long? {
        val bs = device.blockSize
        val chunk = (chunkBytes / bs).coerceIn(1, 0xFFFF) * bs
        val expected = ByteArray(chunk)
        val actual = ByteArray(chunk)
        var lba = 0L
        var done = 0L
        while (done < size) {
            if (cancelled) throw Cancelled()
            val want = minOf(chunk.toLong(), size - done).toInt()
            val n = readFully(input, expected, want)
            if (n <= 0) throw IOException("image ended early")
            val blocks = (n + bs - 1) / bs
            device.read(lba, actual, blocks)
            for (i in 0 until n) if (expected[i] != actual[i]) return done + i
            lba += blocks
            done += n
            progress(done, size)
        }
        return null
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Int {
        var off = 0
        while (off < len) {
            val r = input.read(buf, off, len - off)
            if (r < 0) break
            off += r
        }
        return off
    }

    companion object {
        /**
         * True when the image starts with a boot record (0x55AA at byte 510): hybrid ISOs
         * (Ubuntu, Debian, Kali, Mint, Fedora…) and raw disk images. Windows ISOs don't, and
         * won't boot when written like this.
         */
        fun looksBootable(head: ByteArray): Boolean =
            head.size >= 512 && head[510] == 0x55.toByte() && head[511] == 0xAA.toByte()
    }
}
