package com.arend.freedom.tools.usbwriter

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * USB Mass Storage "Bulk-Only Transport" with SCSI commands: how phones and PCs talk to
 * USB drives. Written from the public specs (USB MSC BOT 1.0, SCSI SBC). No Android
 * dependency: the USB connection is behind [UsbPipe], so all of this is unit-tested.
 */
interface UsbPipe {
    /** Bulk OUT; returns bytes sent or < 0 on error. */
    fun send(buf: ByteArray, off: Int, len: Int): Int
    /** Bulk IN; returns bytes received or < 0 on error. */
    fun receive(buf: ByteArray, off: Int, len: Int): Int
    /** Clears a stalled endpoint (CLEAR_FEATURE ENDPOINT_HALT). */
    fun clearHalt(input: Boolean) {}
}

object Cdb {
    fun testUnitReady() = ByteArray(6)
    fun inquiry() = byteArrayOf(0x12, 0, 0, 0, 36, 0)
    fun requestSense() = byteArrayOf(0x03, 0, 0, 0, 18, 0)
    fun readCapacity10() = ByteArray(10).also { it[0] = 0x25 }
    fun synchronizeCache10() = ByteArray(10).also { it[0] = 0x35 }
    fun write10(lba: Long, blocks: Int) = rw10(0x2A, lba, blocks)
    fun read10(lba: Long, blocks: Int) = rw10(0x28, lba, blocks)

    private fun rw10(op: Int, lba: Long, blocks: Int): ByteArray {
        require(lba in 0..0xFFFFFFFFL && blocks in 1..0xFFFF)
        return ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN)
            .put(op.toByte()).put(0).putInt(lba.toInt()).put(0).putShort(blocks.toShort()).put(0)
            .array()
    }
}

object Bot {
    const val CBW_SIGNATURE = 0x43425355
    const val CSW_SIGNATURE = 0x53425355
    const val CBW_SIZE = 31
    const val CSW_SIZE = 13

    fun cbw(tag: Int, dataLength: Int, dataIn: Boolean, cdb: ByteArray, lun: Int = 0): ByteArray {
        require(cdb.size in 1..16)
        return ByteBuffer.allocate(CBW_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(CBW_SIGNATURE).putInt(tag).putInt(dataLength)
            .put(if (dataIn) 0x80.toByte() else 0).put(lun.toByte()).put(cdb.size.toByte())
            .put(cdb).array().copyOf(CBW_SIZE)
    }

    class Csw(val tag: Int, val residue: Int, val status: Int)

    fun parseCsw(b: ByteArray): Csw? {
        if (b.size < CSW_SIZE) return null
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.int != CSW_SIGNATURE) return null
        return Csw(bb.int, bb.int, bb.get().toInt() and 0xFF)
    }
}

/** A USB drive as numbered blocks. */
interface BlockDevice {
    val blockSize: Int
    val blockCount: Long
    fun write(lba: Long, data: ByteArray, blocks: Int)
    fun read(lba: Long, data: ByteArray, blocks: Int)
    fun sync() {}
}

class UsbDriveInfo(val vendor: String, val product: String, val blockSize: Int, val blockCount: Long) {
    val bytes: Long get() = blockSize.toLong() * blockCount
}

/** SCSI over Bulk-Only Transport on one LUN. */
class ScsiDrive(private val pipe: UsbPipe, private val maxPacket: Int = 16 * 1024) : BlockDevice {
    private var tag = 1
    override var blockSize = 512
        private set
    override var blockCount = 0L
        private set

    /** Wakes the drive up and reads its name and size. */
    fun open(): UsbDriveInfo {
        val inq = ByteArray(36)
        command(Cdb.inquiry(), inq, 36, dataIn = true)
        // Some drives need a few tries while they spin up.
        var ready = false
        repeat(5) {
            if (!ready) ready = runCatching { command(Cdb.testUnitReady(), null, 0, dataIn = false) }.isSuccess
            if (!ready) { runCatching { requestSense() }; Thread.sleep(300) }
        }
        val cap = ByteArray(8)
        command(Cdb.readCapacity10(), cap, 8, dataIn = true)
        val bb = ByteBuffer.wrap(cap).order(ByteOrder.BIG_ENDIAN)
        val lastLba = bb.int.toLong() and 0xFFFFFFFFL
        val size = bb.int
        if (lastLba == 0xFFFFFFFFL) throw IOException("drives over 2 TB are not supported")
        if (size !in 512..4096) throw IOException("unsupported block size $size")
        blockSize = size
        blockCount = lastLba + 1
        return UsbDriveInfo(
            vendor = String(inq, 8, 8, Charsets.US_ASCII).trim(),
            product = String(inq, 16, 16, Charsets.US_ASCII).trim(),
            blockSize = size,
            blockCount = blockCount,
        )
    }

    override fun write(lba: Long, data: ByteArray, blocks: Int) {
        command(Cdb.write10(lba, blocks), data, blocks * blockSize, dataIn = false)
    }

    override fun read(lba: Long, data: ByteArray, blocks: Int) {
        command(Cdb.read10(lba, blocks), data, blocks * blockSize, dataIn = true)
    }

    override fun sync() {
        // Optional in SCSI; some cheap drives reject it, which is harmless.
        runCatching { command(Cdb.synchronizeCache10(), null, 0, dataIn = false) }
    }

    private fun requestSense(): ByteArray {
        val b = ByteArray(18)
        command(Cdb.requestSense(), b, 18, dataIn = true)
        return b
    }

    private fun command(cdb: ByteArray, data: ByteArray?, length: Int, dataIn: Boolean) {
        val t = tag++
        val cbw = Bot.cbw(t, length, dataIn, cdb)
        if (pipe.send(cbw, 0, cbw.size) != cbw.size) throw IOException("USB: command not sent")
        var done = 0
        while (data != null && done < length) {
            val n = minOf(maxPacket, length - done)
            val r = if (dataIn) pipe.receive(data, done, n) else pipe.send(data, done, n)
            if (r < 0) { pipe.clearHalt(dataIn); break }
            done += r
            if (dataIn && r < n) break // short packet: the drive sent less, the CSW says why
        }
        val csw = ByteArray(Bot.CSW_SIZE)
        var got = pipe.receive(csw, 0, csw.size)
        if (got < 0) {
            pipe.clearHalt(true)
            got = pipe.receive(csw, 0, csw.size)
        }
        val status = Bot.parseCsw(csw.copyOf(maxOf(got, 0)))
            ?: throw IOException("USB: no answer from the drive")
        if (status.tag != t) throw IOException("USB: answer out of order")
        if (status.status != 0) throw IOException("USB: the drive refused command 0x%02x".format(cdb[0]))
        if (data != null && done < length && !dataIn) throw IOException("USB: write interrupted")
    }
}
