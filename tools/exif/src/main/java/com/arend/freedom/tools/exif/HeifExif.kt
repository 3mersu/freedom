package com.arend.freedom.tools.exif

import com.drew.lang.ByteArrayReader
import com.drew.metadata.Metadata
import com.drew.metadata.exif.ExifReader
import com.drew.metadata.xmp.XmpReader

/**
 * Finds the EXIF and XMP of HEIC, HEIF and AVIF photos wherever they are in the file.
 *
 * The file is a list of boxes: "meta" is the index, and says where each item (image, EXIF, …) is.
 * The metadata library only finds an EXIF that comes after the image, in the "mdat" box; this reads
 * the others.
 */
internal class HeifExif private constructor(private val b: ByteArray) {
    private class Box(val type: String, val start: Int, val end: Int)

    private fun number(at: Int, size: Int): Long {
        if (at < 0 || at + size > b.size) throw IndexOutOfBoundsException("$at")
        return (0 until size).fold(0L) { n, i -> (n shl 8) or (b[at + i].toLong() and 0xFF) }
    }

    private fun text(at: Int, size: Int): String {
        if (at < 0 || at + size > b.size) throw IndexOutOfBoundsException("$at")
        return String(b, at, size, Charsets.ISO_8859_1)
    }

    /** The boxes between [from] and [end]; a damaged one ends the list. */
    private fun boxes(from: Int, end: Int): List<Box> {
        val result = mutableListOf<Box>()
        var at = from
        while (at + 8 <= end) {
            val short = number(at, 4)
            val header = if (short == 1L) 16 else 8
            if (at + header > end) break
            val size = when (short) {
                0L -> (end - at).toLong()
                1L -> number(at + 8, 8)
                else -> short
            }
            if (size < header || size > end - at) break
            result += Box(text(at + 4, 4), at + header, at + size.toInt())
            at += size.toInt()
        }
        return result
    }

    /** Item number to its type; for "mime" items, the content type. */
    private fun types(iinf: Box): Map<Long, String> {
        val first = iinf.start + 4 + if (number(iinf.start, 1) == 0L) 2 else 4
        return boxes(first, iinf.end).filter { it.type == "infe" }.mapNotNull { infe ->
            val version = number(infe.start, 1)
            if (version < 2) return@mapNotNull null
            val idSize = if (version == 2L) 2 else 4
            val id = number(infe.start + 4, idSize)
            val typeAt = infe.start + 4 + idSize + 2
            val type = text(typeAt, 4)
            // A "mime" item has a name and then the content type, each ended by a zero.
            id to if (type == "mime") text(typeAt + 4, infe.end - typeAt - 4).split('\u0000').getOrElse(1) { "" } else type
        }.toMap()
    }

    /** The content of each item in [wanted]. */
    private fun contents(iloc: Box, idat: Box?, wanted: Set<Long>): Map<Long, ByteArray> {
        val version = number(iloc.start, 1)
        val sizes = number(iloc.start + 4, 2).toInt()
        val offsetSize = sizes shr 12 and 0xF
        val lengthSize = sizes shr 8 and 0xF
        val baseSize = sizes shr 4 and 0xF
        val indexSize = if (version > 0) sizes and 0xF else 0
        val idSize = if (version < 2) 2 else 4
        var at = iloc.start + 6
        fun next(size: Int): Long = number(at, size).also { at += size }

        val result = hashMapOf<Long, ByteArray>()
        repeat(next(idSize).coerceAtMost(MAX_ITEMS).toInt()) {
            val id = next(idSize)
            val method = if (version > 0) next(2).toInt() and 0xF else 0
            next(2) // Which file: always this one.
            val base = next(baseSize)
            var content = ByteArray(0)
            repeat(next(2).toInt()) {
                next(indexSize)
                val offset = next(offsetSize)
                val length = next(lengthSize)
                if (id in wanted) {
                    // Method 1 counts from the "idat" box, inside the index itself.
                    val zero = if (method == 1) idat?.start ?: return@repeat else 0
                    val from = zero + base + offset
                    val to = if (length == 0L) b.size.toLong() else from + length
                    if (method <= 1 && from in 0..to && to <= b.size && content.size + to - from <= b.size) {
                        content += b.copyOfRange(from.toInt(), to.toInt())
                    }
                }
            }
            if (content.isNotEmpty()) result[id] = content
        }
        return result
    }

    private fun addTo(metadata: Metadata) {
        val meta = boxes(0, b.size).firstOrNull { it.type == "meta" } ?: return
        val index = boxes(meta.start + 4, meta.end)
        val types = types(index.firstOrNull { it.type == "iinf" } ?: return)
            .filterValues { it == "Exif" || it == "application/rdf+xml" }
        val iloc = index.firstOrNull { it.type == "iloc" } ?: return
        contents(iloc, index.firstOrNull { it.type == "idat" }, types.keys).toSortedMap().forEach { (id, item) ->
            if (types[id] == "Exif") tiffStart(item)?.let { ExifReader().extract(ByteArrayReader(item.copyOfRange(it, item.size)), metadata) }
            else XmpReader().extract(item, metadata)
        }
    }

    /** The item starts with the distance to the TIFF header; some cameras get it wrong, so it is checked. */
    private fun tiffStart(item: ByteArray): Int? {
        fun isTiff(at: Long) = at >= 0 && at + 4 <= item.size &&
            String(item, at.toInt(), 4, Charsets.ISO_8859_1).let { it == "II*\u0000" || it == "MM\u0000*" }
        val declared = if (item.size < 4) 0 else ByteArrayReader(item).getUInt32(0) + 4
        return (sequenceOf(declared) + (0L..64L)).firstOrNull(::isTiff)?.toInt()
    }

    companion object {
        private const val MAX_ITEMS = 10_000L

        /** Adds what the photo in [bytes] has to [metadata]; a damaged file adds what could be read. */
        fun addTo(metadata: Metadata, bytes: ByteArray) {
            try {
                HeifExif(bytes).addTo(metadata)
            } catch (_: IndexOutOfBoundsException) {
                // A box points outside the file.
            }
        }
    }
}
