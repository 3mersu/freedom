package com.arend.freedom.tools.exif

import com.arend.freedom.tools.exif.FileReport.Companion.factsOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Text files: plain, HTML, SVG and RTF. */
object TextReader {
    /** The information of a page or drawing is at its start. */
    private const val MAX_HEAD = 512 * 1024

    fun read(bytes: ByteArray): FileReport {
        val (encoding, charset) = when {
            starts(bytes, 0xEF, 0xBB, 0xBF) -> "UTF-8 (BOM)" to Charsets.UTF_8
            starts(bytes, 0xFF, 0xFE) -> "UTF-16LE" to Charsets.UTF_16LE
            starts(bytes, 0xFE, 0xFF) -> "UTF-16BE" to Charsets.UTF_16BE
            bytes.all { it >= 0 } -> "ASCII" to Charsets.UTF_8
            isUtf8(bytes) -> "UTF-8" to Charsets.UTF_8
            else -> "Windows/Latin" to Charsets.ISO_8859_1
        }
        val head = String(bytes, 0, minOf(bytes.size, MAX_HEAD), charset)
        val lines = bytes.count { it.toInt() == '\n'.code }
        val text = TagGroup(
            "Text",
            listOf(
                "Encoding" to encoding,
                "Lines" to (if (bytes.isEmpty() || bytes.last().toInt() == '\n'.code) lines else lines + 1).toString(),
                "Line ends" to if (lines == 0) "none" else if ("\r\n" in head) "Windows (CRLF)" else "Unix (LF)",
            ),
        )
        val markup = head.contains("<html", true) || head.contains("<!doctype html", true) || head.contains("<svg", true)
        if (!markup) return FileReport(groups = listOf(text))

        val meta = Regex("""<meta\s[^>]{0,2000}>""", RegexOption.IGNORE_CASE).findAll(head).take(100).mapNotNull { tag ->
            val name = attribute(tag.value, "name") ?: attribute(tag.value, "property") ?: attribute(tag.value, "http-equiv")
            val content = attribute(tag.value, "content")?.clean()
            if (name != null && content != null) name to content else null
        }.toList()
        val title = Regex("""<title[^>]*>([^<]{1,2000})</title>""", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
        fun meta(name: String) = meta.firstOrNull { it.first.equals(name, true) }?.second
        // Drawing programs sign their files in a comment, and SVG keeps its author in Dublin Core tags.
        val comment = Regex("""<!--([^>]{1,2000})-->""").find(head)?.groupValues?.get(1)?.clean()
        val creator = Regex("""<dc:creator>.{0,300}?<dc:title>([^<]+)</dc:title>""", RegexOption.DOT_MATCHES_ALL).find(head)?.groupValues?.get(1)
        return FileReport(
            facts = factsOf(
                Fact.TITLE to title, Fact.AUTHOR to (meta("author") ?: creator), Fact.SOFTWARE to meta("generator"),
                Fact.DESCRIPTION to meta("description"), Fact.KEYWORDS to meta("keywords"), Fact.COMMENT to comment,
            ),
            groups = listOf(text, TagGroup("Meta", meta)).filter { it.tags.isNotEmpty() },
        )
    }

    private fun attribute(tag: String, name: String): String? =
        Regex("""\s$name\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE).find(tag)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    fun readRtf(bytes: ByteArray): FileReport {
        val s = String(bytes, 0, minOf(bytes.size, MAX_HEAD), Charsets.ISO_8859_1)
        val from = s.indexOf("{\\info")
        val info = if (from < 0) "" else s.substring(from, minOf(s.length, from + 32 * 1024))
        fun text(name: String) = Regex("""\{(?:\\\*)?\\$name\s((?:\\.|[^{}\\])*)\}""").find(info)?.groupValues?.get(1)?.let(::plain)?.clean()
        fun number(group: String, name: String) = Regex("""\\$name(\d+)""").find(group)?.groupValues?.get(1)?.toInt() ?: 0
        fun date(name: String) = Regex("""\{\\$name([^}]*)\}""").find(info)?.groupValues?.get(1)?.takeIf { number(it, "yr") > 0 }?.let {
            "%04d-%02d-%02d %02d:%02d".format(Locale.ROOT, number(it, "yr"), number(it, "mo"), number(it, "dy"), number(it, "hr"), number(it, "min"))
        }
        val facts = factsOf(
            Fact.TITLE to text("title"), Fact.SUBJECT to text("subject"), Fact.AUTHOR to text("author"), Fact.LAST_AUTHOR to text("operator"),
            Fact.COMPANY to text("company"), Fact.KEYWORDS to text("keywords"), Fact.COMMENT to text("doccomm"),
            Fact.CREATED to date("creatim"), Fact.MODIFIED to date("revtim"), Fact.PRINTED to date("printim"),
            Fact.SOFTWARE to Regex("""\{\\\*\\generator\s([^{}]*)\}""").find(s)?.groupValues?.get(1)?.trimEnd(';'),
        )
        return FileReport(facts = facts)
    }

    /** "\'e9" is a byte and "\u233?" a character, followed by what old programs show instead. */
    private fun plain(rtf: String): String = rtf
        .replace(Regex("""\\u(-?\d+) ?(?:\\'[0-9a-fA-F]{2}|\?)?""")) { (it.groupValues[1].toInt() and 0xFFFF).toChar().toString() }
        .replace(Regex("""\\'([0-9a-fA-F]{2})""")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace(Regex("""\\([\\{}])"""), "$1")

    private fun starts(b: ByteArray, vararg mark: Int) = b.size >= mark.size && mark.indices.all { b[it].toInt() and 0xFF == mark[it] }

    private fun isUtf8(bytes: ByteArray) = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
        true
    } catch (_: CharacterCodingException) {
        false
    }
}

/** The few facts that programs and compressed files carry in their header. */
object BinaryReader {
    fun gzip(bytes: ByteArray): FileReport {
        val flags = bytes[3].toInt()
        val time = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4).toLong() and 0xFFFFFFFFL
        var at = 10
        if (flags and 4 != 0) at += 2 + (bytes[10].toInt() and 0xFF) + (bytes[11].toInt() and 0xFF shl 8)
        fun text(): String? {
            val end = (at until bytes.size).firstOrNull { bytes[it].toInt() == 0 } ?: return null
            return String(bytes, at, end - at, Charsets.ISO_8859_1).also { at = end + 1 }
        }
        val name = if (flags and 8 != 0) text() else null
        val comment = if (flags and 16 != 0) text() else null
        return FileReport(factsOf(Fact.TITLE to name, Fact.MODIFIED to date(time), Fact.COMMENT to comment))
    }

    fun exe(bytes: ByteArray): FileReport {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val pe = b.getInt(0x3C)
        if (b.getInt(pe) != 0x4550) return FileReport(groups = listOf(TagGroup("EXE", listOf("Format" to "DOS"))))
        val machine = when (b.getShort(pe + 4).toInt() and 0xFFFF) { 0x14C -> "x86 (32-bit)"; 0x8664 -> "x86-64"; 0xAA64 -> "ARM64"; else -> "other" }
        val kind = if (b.getShort(pe + 22).toInt() and 0x2000 != 0) "DLL" else "EXE"
        val signed = b.getInt(pe + 24 + (if (b.getShort(pe + 24).toInt() == 0x20B) 112 else 96) + 4 * 8 + 4) != 0
        return FileReport(
            // Some compilers write a fixed or random number here.
            factsOf(Fact.CREATED to date(b.getInt(pe + 8).toLong() and 0xFFFFFFFFL)),
            groups = listOf(TagGroup("EXE", listOf("Format" to kind, "Processor" to machine, "Digital signature" to if (signed) "yes" else "no"))),
        )
    }

    private fun date(seconds: Long): String? = if (seconds == 0L) null else
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(seconds * 1000))
}

/** The information of Matroska and WebM videos, which Android plays but does not describe. */
object MatroskaReader {
    private const val SEGMENT = 0x18538067L
    private const val INFO = 0x1549A966L

    fun read(bytes: ByteArray): FileReport {
        val info = elements(bytes, 0, bytes.size).firstOrNull { it.id == SEGMENT }
            ?.let { segment -> elements(bytes, segment.start, segment.end).firstOrNull { it.id == INFO } } ?: return FileReport()
        val values = elements(bytes, info.start, info.end).associateBy { it.id }
        fun text(id: Long) = values[id]?.let { String(bytes, it.start, it.end - it.start, Charsets.UTF_8) }?.clean()
        // Nanoseconds from 2001.
        val date = values[0x4461L]?.takeIf { it.end - it.start == 8 }?.let { ByteBuffer.wrap(bytes).getLong(it.start) }?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(978_307_200_000 + it / 1_000_000))
        }
        val tags = listOfNotNull(
            text(0x7BA9L)?.let { "Title" to it }, date?.let { "Date" to it },
            text(0x4D80L)?.let { "Muxing app" to it }, text(0x5741L)?.let { "Writing app" to it },
        )
        return FileReport(
            factsOf(Fact.TITLE to text(0x7BA9L), Fact.CREATED to date, Fact.SOFTWARE to (text(0x5741L) ?: text(0x4D80L))),
            groups = if (tags.isEmpty()) emptyList() else listOf(TagGroup("Matroska", tags)),
        )
    }

    private class Element(val id: Long, val start: Int, val end: Int)

    /** Each one is a number, a size and the content; the first bits of a number tell how long it is. */
    private fun elements(b: ByteArray, from: Int, to: Int): Sequence<Element> = sequence {
        var at = from
        while (at < to) {
            val idSize = Integer.numberOfLeadingZeros(b[at].toInt() and 0xFF) - 23
            if (idSize > 4 || at + idSize >= to) break
            val id = (0 until idSize).fold(0L) { n, i -> (n shl 8) or (b[at + i].toLong() and 0xFF) }
            at += idSize
            val sizeSize = Integer.numberOfLeadingZeros(b[at].toInt() and 0xFF) - 23
            if (sizeSize > 8 || at + sizeSize > to) break
            val first = (b[at].toInt() and (0xFF shr sizeSize)).toLong()
            val size = (1 until sizeSize).fold(first) { n, i -> (n shl 8) or (b[at + i].toLong() and 0xFF) }
            at += sizeSize
            // All ones means "until the end", as in live recordings.
            val end = if (size == (1L shl (7 * sizeSize)) - 1 || size > to - at) to else at + size.toInt()
            yield(Element(id, at, end))
            at = end
        }
    }
}
