package com.arend.freedom.tools.nfc

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {
    private fun bytes(vararg values: Int) = values.map { it.toByte() }.toByteArray()

    /** Behaves like an NTAG: reads 4 pages, starting over from page 0 at the end or at [protectedFrom]. */
    private class FakeTag(
        val pages: List<ByteArray>,
        val version: ByteArray? = null,
        val protectedFrom: Int = pages.size,
        /** Some phones give the refusal as a byte, others as an error. */
        val errors: Boolean = false,
    ) {
        var asleep = false
        fun send(command: ByteArray): ByteArray {
            if (asleep) throw IOException("asleep")
            val page = command.getOrNull(1)?.u()
            if (page == null) return version ?: refuse()
            if (page >= protectedFrom) return refuse()
            return (0..3).map { pages[(page + it) % protectedFrom] }.reduce(ByteArray::plus)
        }
        private fun refuse(): ByteArray {
            asleep = true
            if (errors) throw IOException("refused")
            return byteArrayOf(0)
        }
        fun reader() = Type2(::send) { asleep = false }
    }

    private fun pages(count: Int, capability: ByteArray = bytes(0xE1, 0x10, 0x12, 0)) =
        List(count) { if (it == 3) capability else bytes(0xA0, it, it xor 0xFF, 7) }

    private val ntag213 = bytes(0, 4, 4, 2, 1, 0, 0x0F, 3)

    @Test
    fun recognizesModels() {
        assertEquals(Type2Model("NTAG213", 45), Type2.modelOf(ntag213))
        assertEquals("NTAG215", Type2.modelOf(bytes(0, 4, 4, 2, 1, 0, 0x11, 3))?.name)
        assertEquals("NTAG216", Type2.modelOf(bytes(0, 4, 4, 2, 1, 0, 0x13, 3))?.name)
        assertEquals("MIFARE Ultralight EV1 (48 bytes)", Type2.modelOf(bytes(0, 4, 3, 1, 1, 0, 0x0B, 3))?.name)
        assertNull("NTAG I2C has another layout", Type2.modelOf(bytes(0, 4, 4, 5, 2, 1, 0x13, 3)))
        assertNull(Type2.modelOf(bytes(0)))
    }

    @Test
    fun dumpsTheWholeTag() {
        val tag = FakeTag(pages(45), ntag213)
        val reader = tag.reader()
        val dump = reader.dump(reader.model())
        assertEquals(45, dump.size)
        dump.forEachIndexed { i, line -> assertArrayEquals("page $i", tag.pages[i], line.bytes) }
    }

    @Test
    fun protectedPagesAreNotMistakenForTheFirstOnes() {
        for (from in 5..9) for (errors in listOf(false, true)) {
            val tag = FakeTag(pages(45), ntag213, protectedFrom = from, errors = errors)
            val dump = tag.reader().dump(Type2Model("NTAG213", 45))
            assertEquals(45, dump.size)
            dump.forEachIndexed { i, line ->
                if (i < from) assertArrayEquals("page $i of $from", tag.pages[i], line.bytes) else assertNull("page $i of $from", line.bytes)
            }
        }
    }

    @Test
    fun unknownModelUsesTheDeclaredSize() {
        val declared = FakeTag(pages(45)).reader()
        assertNull(declared.model())
        assertEquals(40, declared.dump(null).size) // 4 + 0x12 * 8 / 4
        assertEquals(16, FakeTag(pages(16, capability = ByteArray(4))).reader().dump(null).size)
    }

    @Test
    fun aTagThatLeftEndsTheReading() {
        val gone = Type2({ throw IOException() }) { throw IOException("gone") }
        assertThrows(IOException::class.java) { gone.dump(null) }
    }

    @Test
    fun classicTriesTheKnownKeysOnEachSector() {
        val factory = ByteArray(6) { -1 }
        val card = object : ClassicCard {
            var opened = -1
            override val sectors = 3
            override fun firstBlock(sector: Int) = sector * 4
            override fun blocks(sector: Int) = 4
            // Sector 0: key B only. Sector 1: unknown key. Sector 2: A opens it, but only B reads the last block.
            override fun open(sector: Int, key: ByteArray, keyB: Boolean): Boolean {
                val ok = key.contentEquals(factory) && (sector == 2 || sector == 0 && keyB)
                opened = if (!ok) -1 else sector * 2 + (if (keyB) 1 else 0)
                return ok
            }
            override fun read(block: Int): ByteArray {
                if (opened / 2 != block / 4 || opened < 0) throw IOException("closed")
                if (block == 11 && opened % 2 == 0) { opened = -1; throw IOException("needs key B") }
                return ByteArray(16) { block.toByte() }
            }
            override fun reconnect() { opened = -1 }
        }
        val dump = Classic.dump(card)
        assertEquals(listOf(0, 1, 2), dump.map { it.sector })
        assertTrue(dump[1].lines.all { it.bytes == null })
        for (sector in listOf(0, 2)) dump[sector].lines.forEach { assertEquals(it.number, it.bytes!![0].toInt()) }
        assertEquals((8..11).toList(), dump[2].lines.map { it.number })
    }

    @Test
    fun writesTheDump() {
        val lines = listOf(MemoryLine(0, "Oi!\n".toByteArray()), MemoryLine(1, null))
        assertEquals("  0  4F 69 21 0A  Oi!.\n  1  ?? ?? ?? ??", dump(listOf(MemorySection(null, lines)), "Setor"))
        assertTrue(dump(listOf(MemorySection(2, listOf(MemoryLine(8, null)))), "Setor").startsWith("Setor 2\n  8  ??"))
    }
}
