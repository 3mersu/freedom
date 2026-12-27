package com.arend.freedom.tools.nfc

import java.io.IOException

/** A line of a memory dump; null [bytes] when the tag refused to show it. */
class MemoryLine(val number: Int, val bytes: ByteArray?)

class MemorySection(val sector: Int?, val lines: List<MemoryLine>)

/** Model of a Type 2 tag. A page has 4 bytes. */
data class Type2Model(val name: String, val pages: Int)

/**
 * Type 2 tags (NTAG, MIFARE Ultralight and compatible), read with their own commands.
 * [send] sends a command and returns the answer. [reconnect] wakes the tag up: it goes quiet after refusing one.
 */
class Type2(private val send: (ByteArray) -> ByteArray, private val reconnect: () -> Unit) {

    /** Asks the tag for its model. Older ones, and many compatible ones, don't know this command. */
    fun model(): Type2Model? = ask(byteArrayOf(GET_VERSION))?.let(::modelOf)

    /** All pages. Without a known [model], the size comes from what the tag declares about itself. */
    fun dump(model: Type2Model?): List<MemoryLine> {
        val count = model?.pages ?: declaredPages()
        val pages = arrayOfNulls<ByteArray>(count)
        val first = read(0)
        var last: ByteArray? = null
        for (page in 0 until count) {
            val block = if (page % 4 == 0) (if (page == 0) first else read(page)).also { last = it } else last
            // Each read brings 4 pages, but past the end or a protected page the tag starts over
            // from page 0. Those would show up in the wrong place, so they are read on their own.
            val found = block?.page(page % 4)
            val startedOver = page % 4 != 0 && (0..2).any { first?.page(it).contentEquals(found) }
            // Protection always goes from one page to the end.
            pages[page] = (if (startedOver) read(page)?.page(0) else found) ?: break
        }
        return pages.mapIndexed(::MemoryLine)
    }

    private fun declaredPages(): Int {
        val capability = read(0)?.page(3) ?: return SMALLEST
        return if (capability[0] == 0xE1.toByte()) maxOf(SMALLEST, 4 + capability[2].u() * 2) else SMALLEST
    }

    private fun read(page: Int): ByteArray? = ask(byteArrayOf(READ, page.toByte()))?.takeIf { it.size == 16 }

    /** Null when the tag refuses. If it is gone, [reconnect] throws and ends the reading. */
    private fun ask(command: ByteArray): ByteArray? {
        val answer = try {
            send(command)
        } catch (_: IOException) {
            null
        }
        // A refusal comes as a lone byte, or as an error, depending on the phone.
        if (answer == null || answer.size <= 1) {
            reconnect()
            return null
        }
        return answer
    }

    private fun ByteArray.page(i: Int) = copyOfRange(i * 4, i * 4 + 4)

    companion object {
        private const val READ: Byte = 0x30
        private const val GET_VERSION: Byte = 0x60
        private const val SMALLEST = 16

        fun modelOf(version: ByteArray): Type2Model? {
            if (version.size != 8 || version[1].u() != 0x04) return null // 04: NXP
            val size = version[6].u()
            return when (version[2].u()) {
                0x03 -> when (size) {
                    0x0B -> Type2Model("MIFARE Ultralight EV1 (48 bytes)", 20)
                    0x0E -> Type2Model("MIFARE Ultralight EV1 (128 bytes)", 41)
                    else -> null
                }
                0x04 -> if (version[4].u() != 0x01) null else when (size) {
                    0x0B -> Type2Model("NTAG210", 20)
                    0x0E -> Type2Model("NTAG212", 41)
                    0x0F -> Type2Model("NTAG213", 45)
                    0x11 -> Type2Model("NTAG215", 135)
                    0x13 -> Type2Model("NTAG216", 231)
                    else -> null
                }
                else -> null
            }
        }
    }
}

/** The part of Android's MifareClassic that a dump needs. */
interface ClassicCard {
    val sectors: Int
    fun firstBlock(sector: Int): Int
    fun blocks(sector: Int): Int
    fun open(sector: Int, key: ByteArray, keyB: Boolean): Boolean
    fun read(block: Int): ByteArray
    fun reconnect()
}

/** MIFARE Classic opens each sector with a key. Only the public factory keys are used. */
object Classic {
    private val keys = listOf(
        byteArrayOf(-1, -1, -1, -1, -1, -1), // factory
        byteArrayOf(0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte()), // NDEF sectors
        byteArrayOf(0xA0.toByte(), 0xA1.toByte(), 0xA2.toByte(), 0xA3.toByte(), 0xA4.toByte(), 0xA5.toByte()), // NDEF directory
    )

    fun dump(card: ClassicCard): List<MemorySection> = (0 until card.sectors).map { sector ->
        val blocks = card.firstBlock(sector).let { it until it + card.blocks(sector) }
        val read = arrayOfNulls<ByteArray>(blocks.count())
        // A key may open only some of the blocks, so the others are tried with the next one.
        for (keyB in listOf(false, true)) for (key in keys) {
            if (read.all { it != null } || !card.open(sector, key, keyB)) continue
            for ((i, block) in blocks.withIndex()) {
                if (read[i] != null) continue
                try {
                    read[i] = card.read(block)
                } catch (_: IOException) {
                    card.reconnect()
                    if (!card.open(sector, key, keyB)) break
                }
            }
        }
        MemorySection(sector, blocks.mapIndexed { i, block -> MemoryLine(block, read[i]) })
    }
}
