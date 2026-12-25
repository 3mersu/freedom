package com.arend.freedom.tools.exif

import com.arend.freedom.tools.exif.FileReport.Companion.factsOf
import com.drew.metadata.Metadata
import com.drew.metadata.xmp.XmpDirectory
import com.drew.metadata.xmp.XmpReader
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * The document information, XMP and structure of a PDF. It looks for the objects it needs instead of
 * following the cross-reference table, so damaged files work too.
 */
class PdfReader private constructor(private val bytes: ByteArray) {
    /** One char per byte, so positions in the text are positions in the file. */
    private val text = String(bytes, Charsets.ISO_8859_1)

    /** Objects inside compressed streams (PDF 1.5+), with the place of their stream in the file. */
    private val packed: Map<Int, Pair<Int, String>> by lazy(::unpack)

    private fun read(): FileReport {
        val header = text.indexOf("%PDF-")
        require(header in 0..FileKind.HEAD) { "Not a PDF" }
        val encrypted = Regex("""/Encrypt\s*(\d+\s+\d+\s+R|<<)""").containsMatchIn(text)
        // The strings of an encrypted file are unreadable without its key.
        val info = if (encrypted) emptyMap() else info()
        val xmp = xmp()
        fun xmp(vararg names: String) = names.firstNotNullOfOrNull { name -> xmp[name] ?: xmp["$name[1]"] }

        val structure = listOfNotNull(
            "Version" to text.substring(header + 5, minOf(header + 8, text.length)),
            pages()?.let { "Pages" to it.toString() },
            "Encrypted" to if (encrypted) "yes" else "no",
            // Every save that keeps the old content adds another end mark.
            "Saved versions" to count("%%EOF").toString(),
            "JavaScript" to if (has("/JavaScript")) "yes" else "no",
            "Embedded files" to if (has("/EmbeddedFile")) "yes" else "no",
        )
        return FileReport(
            facts = factsOf(
                Fact.TITLE to (info["Title"] ?: xmp("dc:title")),
                Fact.SUBJECT to (info["Subject"] ?: xmp("dc:description")),
                Fact.KEYWORDS to (info["Keywords"] ?: xmp("pdf:Keywords")),
                Fact.AUTHOR to (info["Author"] ?: xmp("dc:creator")),
                Fact.COMPANY to info["Company"],
                Fact.CREATED to (info["CreationDate"]?.let(::formatDate) ?: xmp("xmp:CreateDate")),
                Fact.MODIFIED to (info["ModDate"]?.let(::formatDate) ?: xmp("xmp:ModifyDate")),
                Fact.SOFTWARE to listOfNotNull(info["Creator"] ?: xmp("xmp:CreatorTool"), info["Producer"] ?: xmp("pdf:Producer"))
                    .mapNotNull { it.clean() }.distinct().joinToString(" · "),
                Fact.PAGES to pages()?.toString(),
            ),
            groups = listOf(
                TagGroup("PDF", structure),
                TagGroup("PDF Info", info.mapNotNull { (k, v) -> v.clean()?.let { k to it } }),
                TagGroup("XMP", xmp.toList().sortedBy { it.first }),
            ).filter { it.tags.isNotEmpty() },
        )
    }

    private fun count(mark: String): Int = generateSequence(text.indexOf(mark)) { text.indexOf(mark, it + 1) }
        .takeWhile { it >= 0 }.count()

    private fun has(name: String) = name in text || packed.values.any { name in it.second }

    private fun pages(): Int? {
        val pages = Regex("""/Type\s*/Pages\b""")
        val inFile = pages.findAll(text).map { match ->
            val start = text.lastIndexOf(" obj", match.range.first).coerceAtLeast(0)
            val end = text.indexOf("endobj", match.range.first).let { if (it < 0) text.length else it }
            text.substring(start, minOf(end, start + MAX_OBJECT))
        }
        val roots = (inFile + packed.values.map { it.second }.filter { pages.containsMatchIn(it) }).filter { "/Parent" !in it }
        return roots.mapNotNull { Regex("""/Count\s+(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }.lastOrNull()
    }

    private fun info(): Map<String, String> {
        // The last one is the current one.
        val ref = Regex("""/Info\s+(\d+)\s+(\d+)\s+R""").findAll(text).lastOrNull() ?: return emptyMap()
        val body = body(ref.groupValues[1].toInt()) ?: return emptyMap()
        return dictionary(body)
    }

    /** The newest content of object [number], or null. */
    private fun body(number: Int): String? {
        val inStream = packed[number]
        val at = Regex("""(?<!\d)$number\s+\d+\s+obj\b""").findAll(text).lastOrNull()
        if (at == null || (inStream != null && inStream.first > at.range.first)) return inStream?.second
        val start = at.range.last + 1
        return text.substring(start, minOf(start + MAX_OBJECT, text.length))
    }

    /** The text values of the first dictionary in [s]. */
    private fun dictionary(s: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var i = s.indexOf("<<").also { if (it < 0) return result } + 2
        var key: String? = null
        while (i < s.length) {
            when {
                s[i] == '/' -> {
                    val end = (i + 1 until s.length).firstOrNull { s[it].isWhitespace() || s[it] in "/<>()[]" } ?: s.length
                    val name = s.substring(i + 1, end)
                    // A name after a name is a value, such as /Trapped /False.
                    if (key == null) key = name else { result[key] = name; key = null }
                    i = end
                }
                s[i] == '(' || (s[i] == '<' && s.getOrNull(i + 1) != '<') -> {
                    val (value, end) = string(s, i)
                    if (key != null) result[key] = value
                    key = null
                    i = end
                }
                s.startsWith(">>", i) -> return result
                s[i].isDigit() && key != null -> {
                    val ref = Regex("""(\d+)\s+\d+\s+R""").matchAt(s, i)
                    val target = ref?.let { body(it.groupValues[1].toInt()) }?.trimStart()
                    if (target != null && (target.startsWith("(") || target.startsWith("<"))) result[key] = string(target, 0).first
                    key = null
                    i = ref?.range?.last?.plus(1) ?: (i + 1)
                }
                else -> i++
            }
        }
        return result
    }

    /** Reads the "(text)" or "<hex>" string at [from]; returns it with the position after it. */
    private fun string(s: String, from: Int): Pair<String, Int> {
        val out = ByteArrayOutputStream()
        var i = from + 1
        if (s[from] == '<') {
            val end = s.indexOf('>', i).let { if (it < 0) s.length else it }
            s.substring(i, end).filter { it.digitToIntOrNull(16) != null }.chunked(2).forEach { out.write(it.padEnd(2, '0').toInt(16)) }
            return decode(out.toByteArray()) to end + 1
        }
        var depth = 1
        while (i < s.length) {
            val ch = s[i++]
            when (ch) {
                '(' -> depth++
                ')' -> if (--depth == 0) break
                '\\' -> {
                    val e = s.getOrNull(i++) ?: break
                    when (e) {
                        'n' -> out.write('\n'.code)
                        'r' -> out.write('\r'.code)
                        't' -> out.write('\t'.code)
                        'b' -> out.write('\b'.code)
                        'f' -> out.write(0x0C)
                        '\r' -> if (s.getOrNull(i) == '\n') i++
                        '\n' -> Unit
                        in '0'..'7' -> {
                            var n = e.digitToInt()
                            repeat(2) { if (s.getOrNull(i) in '0'..'7') n = n * 8 + s[i++].digitToInt() }
                            out.write(n)
                        }
                        else -> out.write(e.code)
                    }
                    continue
                }
            }
            out.write(ch.code)
        }
        return decode(out.toByteArray()) to i
    }

    private fun decode(b: ByteArray): String {
        fun starts(vararg mark: Int) = b.size >= mark.size && mark.indices.all { b[it].toInt() and 0xFF == mark[it] }
        return when {
            starts(0xFE, 0xFF) -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            starts(0xFF, 0xFE) -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            starts(0xEF, 0xBB, 0xBF) -> String(b, 3, b.size - 3, Charsets.UTF_8)
            else -> String(b, Charsets.ISO_8859_1)
        }
    }

    private fun unpack(): Map<Int, Pair<Int, String>> {
        val result = hashMapOf<Int, Pair<Int, String>>()
        var budget = MAX_UNPACKED
        for (match in Regex("""/Type\s*/ObjStm\b""").findAll(text)) {
            if (budget <= 0) break
            val at = match.range.first
            val start = text.indexOf("stream", at).let { if (it < 0) return result else it + 6 }
            val head = text.substring(text.lastIndexOf(" obj", at).coerceAtLeast(0), start)
            val first = Regex("""/First\s+(\d+)""").find(head)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val data = start + if (text.startsWith("\r\n", start)) 2 else 1
            val content = if ("FlateDecode" in head) inflate(data, budget) else text.substring(minOf(data, text.length), text.indexOf("endstream", start).coerceAtLeast(minOf(data, text.length)))
            budget -= content.length
            if (first > content.length) continue
            // "number offset number offset …", then the objects.
            val index = content.substring(0, first).trim().split(Regex("""\s+""")).mapNotNull { it.toIntOrNull() }.chunked(2).filter { it.size == 2 }
            index.forEachIndexed { i, (number, offset) ->
                val from = first + offset
                val to = index.getOrNull(i + 1)?.let { first + it[1] } ?: content.length
                if (from in 0..to && to <= content.length) result[number] = at to content.substring(from, to)
            }
        }
        return result
    }

    private fun inflate(from: Int, limit: Int): String {
        val inflater = Inflater()
        val out = ByteArrayOutputStream()
        try {
            inflater.setInput(bytes, minOf(from, bytes.size), (bytes.size - from).coerceAtLeast(0))
            val buffer = ByteArray(16 * 1024)
            while (!inflater.finished() && out.size() < limit) {
                val n = inflater.inflate(buffer)
                if (n == 0) break
                out.write(buffer, 0, n)
            }
        } catch (_: java.util.zip.DataFormatException) {
            // A damaged stream still gives what came before the damage.
        } finally {
            inflater.end()
        }
        return String(out.toByteArray(), Charsets.ISO_8859_1)
    }

    /** Usually stored uncompressed on purpose, so that any program can find it. */
    private fun xmp(): Map<String, String> {
        val start = text.lastIndexOf("<x:xmpmeta")
        val end = text.indexOf("</x:xmpmeta>", start.coerceAtLeast(0))
        if (start < 0 || end < 0) return emptyMap()
        val metadata = Metadata()
        XmpReader().extract(bytes.copyOfRange(start, end + "</x:xmpmeta>".length), metadata)
        return metadata.getDirectoriesOfType(XmpDirectory::class.java).flatMap { it.xmpProperties.entries }
            .mapNotNull { (k, v) -> v?.clean()?.let { k to it } }.toMap()
    }

    companion object {
        /** The whole file has to fit in memory. */
        const val MAX_SIZE = 48L * 1024 * 1024
        private const val MAX_UNPACKED = 16 * 1024 * 1024
        private const val MAX_OBJECT = 64 * 1024

        /** Throws when it is not a PDF. */
        fun read(bytes: ByteArray): FileReport = PdfReader(bytes).read()

        /** "D:20240501123000-03'00'" becomes "2024-05-01 12:30:00 -03:00". */
        internal fun formatDate(raw: String): String {
            val m = Regex("""^(?:D:)?(\d{4})(\d\d)(\d\d)(?:(\d\d)(\d\d)(\d\d)?)?(?:(Z)|([+-]\d\d)'?(\d\d)?)?""").find(raw) ?: return raw
            val (y, mo, d, h, mi, s, utc, zh, zm) = m.destructured
            return buildString {
                append("$y-$mo-$d")
                if (h.isNotEmpty()) append(" $h:$mi:${s.ifEmpty { "00" }}")
                if (utc.isNotEmpty()) append(" UTC") else if (zh.isNotEmpty()) append(" $zh:${zm.ifEmpty { "00" }}")
            }
        }
    }
}
