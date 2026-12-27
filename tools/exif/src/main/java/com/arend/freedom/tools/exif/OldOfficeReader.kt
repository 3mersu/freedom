package com.arend.freedom.tools.exif

import com.arend.freedom.tools.exif.FileReport.Companion.factsOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Word, Excel and PowerPoint files from 97 to 2003. The file is a small file system (OLE2), and the
 * properties are in two of its files, "SummaryInformation" and "DocumentSummaryInformation".
 */
class OldOfficeReader private constructor(bytes: ByteArray) {
    private val b: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private val sector = 1 shl b.getShort(30).toInt().also { require(it in 7..16) }
    private val small = 1 shl b.getShort(32).toInt().also { require(it in 2..15) }
    private val limit = bytes.size / sector + 1

    /** For each sector, the one that follows it. */
    private val next: IntArray = run {
        val tables = mutableListOf<Int>()
        for (i in 0 until 109) b.getInt(76 + 4 * i).let { if (it >= 0) tables += it }
        var more = b.getInt(68)
        while (more >= 0 && tables.size < limit) {
            for (i in 0 until sector / 4 - 1) b.getInt(at(more) + 4 * i).let { if (it >= 0) tables += it }
            more = b.getInt(at(more) + sector - 4)
        }
        IntArray(tables.size * (sector / 4)) { b.getInt(at(tables[it / (sector / 4)]) + 4 * (it % (sector / 4))) }
    }

    private fun at(index: Int): Int = Math.multiplyExact(index + 1, sector)

    private fun chain(first: Int, table: IntArray): List<Int> {
        val result = mutableListOf<Int>()
        var i = first
        while (i in table.indices && result.size < limit * (sector / small)) { result += i; i = table[i] }
        return result
    }

    private fun content(first: Int): ByteArray {
        val chain = chain(first, next)
        val out = ByteArray(Math.multiplyExact(chain.size, sector))
        // The last sector of the file may be cut short.
        chain.forEachIndexed { i, s ->
            val n = minOf(sector, b.capacity() - at(s))
            if (n > 0) (b.duplicate().position(at(s)) as ByteBuffer).get(out, i * sector, n)
        }
        return out
    }

    private class Entry(val name: String, val type: Int, val first: Int, val size: Int)

    private fun read(): FileReport {
        val folder = ByteBuffer.wrap(content(b.getInt(48))).order(ByteOrder.LITTLE_ENDIAN)
        val entries = (0 until folder.capacity() / 128).map { i ->
            val e = i * 128
            val length = (folder.getShort(e + 64).toInt() - 2).coerceIn(0, 62)
            Entry(String(folder.array(), e, length, Charsets.UTF_16LE), folder.get(e + 66).toInt(), folder.getInt(e + 116), folder.getInt(e + 120))
        }
        val root = entries.first { it.type == 5 }
        val smallFiles by lazy { content(root.first) }
        val smallNext by lazy {
            val t = ByteBuffer.wrap(content(b.getInt(60))).order(ByteOrder.LITTLE_ENDIAN)
            IntArray(t.capacity() / 4) { t.getInt(it * 4) }
        }
        fun file(name: String): ByteArray? {
            val e = entries.firstOrNull { it.name == name && it.type == 2 } ?: return null
            if (e.size >= b.getInt(56)) return content(e.first)
            return chain(e.first, smallNext).fold(ByteArray(0)) { all, i -> all + smallFiles.copyOfRange(i * small, (i + 1) * small) }
        }
        val summary = file("\u0005SummaryInformation")?.let(::properties).orEmpty()
        val document = file("\u0005DocumentSummaryInformation")?.let(::properties).orEmpty()
        fun named(names: Map<Int, String>, values: Map<Int, String>) = names.mapNotNull { (id, name) -> values[id]?.let { name to it } }
        return FileReport(
            facts = factsOf(
                Fact.TITLE to summary[2], Fact.SUBJECT to summary[3], Fact.AUTHOR to summary[4], Fact.KEYWORDS to summary[5],
                Fact.COMMENT to summary[6], Fact.TEMPLATE to summary[7], Fact.LAST_AUTHOR to summary[8], Fact.REVISIONS to summary[9],
                Fact.PRINTED to summary[11], Fact.CREATED to summary[12], Fact.MODIFIED to summary[13],
                Fact.PAGES to summary[14]?.takeIf { it != "0" }, Fact.SOFTWARE to summary[18], Fact.COMPANY to document[15],
            ),
            groups = listOf(
                TagGroup("Summary", named(SUMMARY, summary)),
                TagGroup("Document", named(DOCUMENT, document)),
                TagGroup("Streams", entries.filter { it.type == 2 }.take(100).map { (it.name.clean() ?: "?") to "${it.size} B" }),
            ).filter { it.tags.isNotEmpty() },
        )
    }

    private fun properties(raw: ByteArray): Map<Int, String> {
        val p = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val section = p.getInt(44)
        val places = (0 until p.getInt(section + 4).coerceIn(0, 200)).associate { p.getInt(section + 8 + 8 * it) to section + p.getInt(section + 12 + 8 * it) }
        val codePage = places[1]?.let { p.getShort(it + 4).toInt() and 0xFFFF } ?: 1252
        val charset = attempt {
            when (codePage) { 65001 -> Charsets.UTF_8; 1200 -> Charsets.UTF_16LE; 10000 -> Charset.forName("x-MacRoman"); else -> Charset.forName("windows-$codePage") }
        } ?: Charsets.ISO_8859_1
        return places.mapNotNull { (id, at) ->
            val value = attempt {
                when (p.getInt(at)) {
                    2 -> p.getShort(at + 4).toString()
                    3 -> p.getInt(at + 4).toString()
                    11 -> (p.getShort(at + 4).toInt() != 0).toString()
                    30 -> String(raw, at + 8, p.getInt(at + 4).coerceIn(0, raw.size - at - 8), charset).substringBefore('\u0000')
                    31 -> String(raw, at + 8, (p.getInt(at + 4) * 2).coerceIn(0, raw.size - at - 8), Charsets.UTF_16LE).substringBefore('\u0000')
                    64 -> if (id == 10) minutes(p.getLong(at + 4)) else date(p.getLong(at + 4))
                    else -> null
                }
            }
            value?.clean()?.let { id to it }
        }.toMap()
    }

    private fun minutes(ticks: Long) = "${ticks / 600_000_000} min"

    /** Windows counts tenths of microseconds from 1601. */
    private fun date(ticks: Long): String? = if (ticks <= 0) null else
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(ticks / 10_000 - 11_644_473_600_000)).takeIf { it >= "1980" }

    companion object {
        private val SUMMARY = mapOf(
            2 to "Title", 3 to "Subject", 4 to "Author", 5 to "Keywords", 6 to "Comments", 7 to "Template", 8 to "Last saved by",
            9 to "Revision", 10 to "Editing time", 11 to "Printed", 12 to "Created", 13 to "Saved", 14 to "Pages", 15 to "Words",
            16 to "Characters", 18 to "Application", 19 to "Security",
        )
        private val DOCUMENT = mapOf(2 to "Category", 5 to "Lines", 6 to "Paragraphs", 7 to "Slides", 8 to "Notes", 14 to "Manager", 15 to "Company")

        /** Throws when it is not a file of this kind. */
        fun read(bytes: ByteArray): FileReport = OldOfficeReader(bytes).read()
    }
}
