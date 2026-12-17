package com.arend.freedom.tools.usbwriter

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A pretend USB drive that speaks Bulk-Only Transport, backed by a byte array. */
private class FakeUsbDrive(blocks: Int, val bs: Int = 512) : UsbPipe {
    val disk = ByteArray(blocks * bs)
    private var pendingOut: ByteArray? = null
    private var outLba = 0L
    private var outGot = 0
    private var inData = ByteArray(0)
    private var inPos = 0
    private var csw: ByteArray? = null
    private var tag = 0

    override fun send(buf: ByteArray, off: Int, len: Int): Int {
        val out = pendingOut
        if (out != null) {
            System.arraycopy(buf, off, out, outGot, len)
            outGot += len
            if (outGot == out.size) {
                System.arraycopy(out, 0, disk, (outLba * bs).toInt(), out.size)
                pendingOut = null
                csw = cswFor(0)
            }
            return len
        }
        val b = ByteBuffer.wrap(buf, off, len).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(Bot.CBW_SIGNATURE, b.int)
        tag = b.int
        val length = b.int
        b.get(); b.get(); b.get()
        val cdb = ByteArray(16).also { b.get(it) }
        val be = ByteBuffer.wrap(cdb).order(ByteOrder.BIG_ENDIAN)
        when (cdb[0].toInt() and 0xFF) {
            0x12 -> reply(ByteArray(36).also { "FREEDOM TestDrive       ".toByteArray().copyInto(it, 8) })
            0x00, 0x35 -> csw = cswFor(0)
            0x25 -> reply(ByteBuffer.allocate(8).putInt(disk.size / bs - 1).putInt(bs).array())
            0x2A -> { outLba = be.getInt(2).toLong(); pendingOut = ByteArray(length); outGot = 0 }
            0x28 -> {
                val lba = be.getInt(2)
                reply(disk.copyOfRange(lba * bs, lba * bs + length))
            }
            else -> csw = cswFor(1)
        }
        return len
    }

    private fun reply(data: ByteArray) { inData = data; inPos = 0; csw = null }

    override fun receive(buf: ByteArray, off: Int, len: Int): Int {
        if (inPos < inData.size) {
            val n = minOf(len, inData.size - inPos)
            System.arraycopy(inData, inPos, buf, off, n)
            inPos += n
            if (inPos == inData.size) csw = cswFor(0)
            return n
        }
        val c = csw ?: return -1
        csw = null
        System.arraycopy(c, 0, buf, off, c.size)
        return c.size
    }

    private fun cswFor(status: Int) = ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(Bot.CSW_SIGNATURE).putInt(tag).putInt(0).put(status.toByte()).array()
}

class UsbWriterTest {
    @Test fun cdbLayouts() {
        assertArrayEquals(byteArrayOf(0x2A, 0, 0, 1, 0, 2, 0, 0, 8, 0), Cdb.write10(0x10002, 8))
        assertArrayEquals(byteArrayOf(0x28, 0, 0, 0, 0, 0, 0, 0, 1, 0), Cdb.read10(0, 1))
        val cbw = Bot.cbw(7, 512, true, Cdb.read10(0, 1))
        assertEquals(31, cbw.size)
        assertEquals(0x55.toByte(), cbw[0]); assertEquals(0x80.toByte(), cbw[12]); assertEquals(10.toByte(), cbw[14])
    }

    @Test fun opensDriveAndReadsNameAndSize() {
        val info = ScsiDrive(FakeUsbDrive(2048)).open()
        assertEquals("FREEDOM", info.vendor)
        assertEquals("TestDrive", info.product)
        assertEquals(2048L * 512, info.bytes)
    }

    @Test fun writesPadsAndVerifiesThroughUsb() {
        val fake = FakeUsbDrive(4096)
        val drive = ScsiDrive(fake, maxPacket = 1000).also { it.open() }
        val image = ByteArray(300_123) { (it * 31 + 7).toByte() }
        image[510] = 0x55; image[511] = 0xAA.toByte()
        val writer = ImageWriter(drive, chunkBytes = 64 * 1024)
        var last = 0L
        writer.write(ByteArrayInputStream(image), image.size.toLong()) { d, _ -> last = d }
        assertEquals(image.size.toLong(), last)
        assertArrayEquals(image, fake.disk.copyOf(image.size))
        assertTrue(fake.disk.copyOfRange(image.size, 300_544).all { it == 0.toByte() })
        assertNull(writer.verify(ByteArrayInputStream(image), image.size.toLong()) { _, _ -> })
        fake.disk[1234] = (fake.disk[1234] + 1).toByte()
        assertEquals(1234L, writer.verify(ByteArrayInputStream(image), image.size.toLong()) { _, _ -> })
        assertTrue(ImageWriter.looksBootable(image))
        assertFalse(ImageWriter.looksBootable(ByteArray(512)))
    }

    @Test(expected = IOException::class)
    fun refusesImageLargerThanDrive() {
        val drive = ScsiDrive(FakeUsbDrive(8)).also { it.open() }
        ImageWriter(drive).write(ByteArrayInputStream(ByteArray(5000)), 5000) { _, _ -> }
    }

    @Test(expected = ImageWriter.Cancelled::class)
    fun cancelStops() {
        val drive = ScsiDrive(FakeUsbDrive(512)).also { it.open() }
        val w = ImageWriter(drive, chunkBytes = 4096)
        w.write(ByteArrayInputStream(ByteArray(100_000)), 100_000) { _, _ -> w.cancelled = true }
    }
}
