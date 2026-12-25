package com.arend.freedom.tools.exif

import com.arend.freedom.tools.exif.FileReport.Companion.factsOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** ZIP files and the documents that are ZIPs inside: Word, Excel, PowerPoint, LibreOffice and EPUB. */
object ZipReader {
    private const val MAX_XML = 2 * 1024 * 1024
    private const val MAX_LISTED = 200

    private class Listed(val name: String, val size: Long, val time: Long)

    fun read(input: InputStream): FileReport {
        val files = mutableListOf<Listed>()
        val parts = linkedMapOf<String, List<Pair<String, String>>>()
        var total = 0
        var newest = 0L
        var problem: String? = null
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (Thread.interrupted()) throw InterruptedException()
                    if (!entry.isDirectory) {
                        total++
                        if (isMetadata(entry.name)) {
                            zip.readAtMost(MAX_XML)?.let { xml -> runCatching { properties(xml) }.getOrNull() }
                                ?.takeIf { it.isNotEmpty() }?.let { parts[entry.name] = it }
                        }
                        zip.closeEntry() // Only now the size is always known.
                        if (entry.time > newest) newest = entry.time
                        if (files.size < MAX_LISTED) files += Listed(entry.name, entry.size, entry.time)
                    }
                }
            }
        } catch (e: IOException) {
            // Encrypted or damaged: keep what was read so far.
            problem = e.message ?: e.javaClass.simpleName
        }
        if (total == 0 && problem == null) problem = "empty"

        val summary = listOfNotNull(
            "Files" to "$total${if (problem != null) "+" else ""}",
            time(newest)?.let { "Newest file" to it },
            problem?.clean()?.let { "Stopped at" to it },
        )
        val listing = files.map { it.name to listOfNotNull(it.size.takeIf { n -> n >= 0 }?.let { n -> "$n B" }, time(it.time)).joinToString("  ") }
        return FileReport(
            facts = facts(parts),
            groups = parts.map { (name, tags) -> TagGroup(name, tags) } + TagGroup("ZIP", summary) +
                listOf(TagGroup("ZIP files", listing)).filter { it.tags.isNotEmpty() },
        )
    }

    private fun isMetadata(name: String) =
        name == "meta.xml" || (name.startsWith("docProps/") && name.endsWith(".xml")) || name.endsWith(".opf")

    private fun facts(parts: Map<String, List<Pair<String, String>>>): Map<Fact, String> {
        val all = parts.values.flatten()
        fun tag(vararg names: String) = names.firstNotNullOfOrNull { name -> all.firstOrNull { it.first == name }?.second }
        // In LibreOffice files dc:creator is who saved last; the author is meta:initial-creator.
        val openDocument = "meta.xml" in parts
        return factsOf(
            Fact.TITLE to tag("dc:title"),
            Fact.SUBJECT to tag("dc:subject"),
            Fact.KEYWORDS to tag("cp:keywords", "meta:keyword"),
            Fact.AUTHOR to if (openDocument) tag("meta:initial-creator") else tag("dc:creator"),
            Fact.LAST_AUTHOR to if (openDocument) tag("dc:creator") else tag("cp:lastModifiedBy"),
            Fact.COMPANY to tag("Company", "dc:publisher"),
            Fact.CREATED to tag("dcterms:created", "meta:creation-date"),
            Fact.MODIFIED to (tag("dcterms:modified") ?: if (openDocument) tag("dc:date") else null),
            Fact.PRINTED to tag("cp:lastPrinted", "meta:print-date"),
            Fact.SOFTWARE to (listOfNotNull(tag("Application"), tag("AppVersion")).joinToString(" ").ifEmpty { null } ?: tag("meta:generator")),
            Fact.PAGES to tag("Pages", "Slides", "meta:page-count"),
            Fact.REVISIONS to tag("cp:revision", "meta:editing-cycles"),
            Fact.TEMPLATE to tag("Template"),
            Fact.DESCRIPTION to tag("dc:description"),
        )
    }

    /** Every element with a text of its own, plus the attributes that hold statistics. */
    internal fun properties(xml: ByteArray): List<Pair<String, String>> {
        // These files never declare entities; one that does wants to read other files or fill the memory.
        val plain = String(xml, Charsets.ISO_8859_1).replace("\u0000", "")
        require("<!DOCTYPE" !in plain && "<!ENTITY" !in plain) { "Unexpected declaration" }
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml)).documentElement
        val result = mutableListOf<Pair<String, String>>()
        fun visit(e: Element, depth: Int) {
            val children = (0 until e.childNodes.length).map(e.childNodes::item)
            val elements = children.filterIsInstance<Element>()
            if (elements.isEmpty()) {
                // Custom properties and LibreOffice's own fields carry their name in an attribute.
                val name = listOf("name", "meta:name").map(e::getAttribute).firstOrNull { it.isNotEmpty() }
                    ?: (e.parentNode as? Element)?.getAttribute("name")?.takeIf { it.isNotEmpty() } ?: e.nodeName
                children.filter { it.nodeType == Node.TEXT_NODE || it.nodeType == Node.CDATA_SECTION_NODE }
                    .joinToString("") { it.nodeValue.orEmpty() }.clean()?.let { result += name to it }
            }
            if (e.nodeName == "meta:document-statistic") {
                (0 until e.attributes.length).map(e.attributes::item).forEach { a -> a.nodeValue.clean()?.let { result += a.nodeName to it } }
            }
            if (depth < 12) elements.forEach { visit(it, depth + 1) }
        }
        // An EPUB's list of files follows its metadata and says nothing about it.
        val top = (0 until root.childNodes.length).map(root.childNodes::item).filterIsInstance<Element>()
        visit(top.firstOrNull { it.nodeName.substringAfter(':') == "metadata" } ?: root, 0)
        return result
    }

    /** Null when it is larger than [limit]: a real one is a few KB. */
    private fun InputStream.readAtMost(limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) return null
        }
    }

    /** ZIP dates have no time zone and start in 1980, which is also what "no date" looks like. */
    private fun time(millis: Long): String? =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(millis)).takeIf { millis > 0 && it >= "1980-01-02" }
}
