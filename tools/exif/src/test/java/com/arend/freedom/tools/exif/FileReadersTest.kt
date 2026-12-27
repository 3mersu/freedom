package com.arend.freedom.tools.exif

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FileReadersTest {
    private fun latin1(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }

    private fun FileReport.group(name: String) = groups.first { it.name == name }.tags.toMap()

    // Real type

    @Test
    fun detectsTheRealType() {
        assertEquals(FileKind.JPEG, FileKind.detect(javaClass.getResourceAsStream("/gps.jpg")!!.readBytes().copyOf(FileKind.HEAD)))
        assertEquals(FileKind.PNG, FileKind.detect(javaClass.getResourceAsStream("/plain.png")!!.readBytes()))
        assertEquals(FileKind.ZIP, FileKind.detect(zip("a" to "b")))
        assertEquals(FileKind.HEIF, FileKind.detect(latin1("\u0000\u0000\u0000\u0018ftypheic")))
        assertEquals(FileKind.MP4, FileKind.detect(latin1("\u0000\u0000\u0000\u0018ftypisom")))
        assertEquals(FileKind.WAV, FileKind.detect(latin1("RIFF\u0001\u0002\u0003\u0004WAVE")))
        assertEquals(FileKind.MP3, FileKind.detect(latin1("\u00FF\u00FB\u0090\u0000")))
        assertEquals(FileKind.AAC, FileKind.detect(latin1("\u00FF\u00F1\u0050\u0080")))
        assertEquals(FileKind.TEXT, FileKind.detect("olá, mundo".toByteArray()))
        assertEquals(FileKind.TEXT, FileKind.detect(latin1("\u00FF\u00FEa\u0000")))
        assertEquals(FileKind.ASF, FileKind.detect(latin1("0&\u00B2u\u008Ef\u00CF\u0011")))
        assertNull(FileKind.detect(ByteArray(0)))
    }

    @Test
    fun warnsAboutDisguisedFiles() {
        assertTrue(FileKind.disguised("foto.jpg", FileKind.ZIP))
        assertTrue(FileKind.disguised("foto.JPG", FileKind.TEXT))
        assertTrue(FileKind.disguised("foto.jpg", null))
        assertFalse(FileKind.disguised("foto.jpg", FileKind.JPEG))
        assertFalse(FileKind.disguised("carta.docx", FileKind.ZIP))
        assertFalse(FileKind.disguised("notas.txt", FileKind.TEXT))
        assertFalse(FileKind.disguised("sem-extensao", FileKind.PDF))
    }

    // PDF

    @Test
    fun readsPdfInformation() {
        val r = PdfReader.read(latin1("""%PDF-1.4
1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
2 0 obj << /Type /Pages /Kids [3 0 R 9 0 R] /Count 7 >> endobj
3 0 obj << /Type /Pages /Parent 2 0 R /Count 3 >> endobj
4 0 obj << /Title (Plano \(final\) (v2)) /Author <FEFF0041006E00610020004C00FA> /Trapped /False
/Creator 5 0 R /Producer (Jo\343o) /CreationDate (D:20240501123000-03'00') /ModDate (D:20240502Z) >> endobj
5 0 obj (Writer) endobj
trailer << /Root 1 0 R /Info 4 0 R >>
%%EOF
%%EOF"""))
        assertEquals("Plano (final) (v2)", r.facts[Fact.TITLE])
        assertEquals("Ana Lú", r.facts[Fact.AUTHOR])
        assertEquals("Writer · João", r.facts[Fact.SOFTWARE])
        assertEquals("2024-05-01 12:30:00 -03:00", r.facts[Fact.CREATED])
        assertEquals("2024-05-02 UTC", r.facts[Fact.MODIFIED])
        assertEquals("7", r.facts[Fact.PAGES])
        assertEquals("1.4", r.group("PDF")["Version"])
        assertEquals("2", r.group("PDF")["Saved versions"])
        assertEquals("no", r.group("PDF")["Encrypted"])
        assertEquals("False", r.group("PDF Info")["Trapped"])
    }

    @Test
    fun readsCompressedPdfObjects() {
        val objects = "4 0 7 21 " + "<< /Author (Ana) >>  " + "<< /Type /Pages /Count 12 >>"
        val packed = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(latin1(objects)) } }.toByteArray()
        val pdf = latin1("%PDF-1.5\n9 0 obj << /Type /ObjStm /N 2 /First 9 /Filter /FlateDecode >> stream\r\n") + packed +
            latin1("\nendstream endobj\n10 0 obj << /Type /XRef /Info 4 0 R >> stream\n")
        val r = PdfReader.read(pdf)
        assertEquals("Ana", r.facts[Fact.AUTHOR])
        assertEquals("12", r.facts[Fact.PAGES])
    }

    @Test
    fun usesTheNewestPdfObject() {
        val r = PdfReader.read(latin1("%PDF-1.4\n4 0 obj << /Author (Old) >> endobj trailer << /Info 4 0 R >>\n14 0 obj << /Author (No) >> endobj\n4 0 obj << /Author (New) >> endobj"))
        assertEquals("New", r.facts[Fact.AUTHOR])
    }

    @Test
    fun doesNotShowEncryptedPdfText() {
        val r = PdfReader.read(latin1("%PDF-1.6\n4 0 obj << /Author (\u0001x\u0099) >> endobj trailer << /Info 4 0 R /Encrypt 5 0 R >>"))
        assertEquals("yes", r.group("PDF")["Encrypted"])
        assertNull(r.facts[Fact.AUTHOR])
    }

    @Test
    fun readsPdfXmp() {
        val r = PdfReader.read(latin1("""%PDF-1.7
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmp:CreatorTool="Word"><dc:creator><rdf:Seq><rdf:li>Ana</rdf:li></rdf:Seq></dc:creator></rdf:Description></rdf:RDF></x:xmpmeta>"""))
        assertEquals("Ana", r.facts[Fact.AUTHOR])
        assertEquals("Word", r.facts[Fact.SOFTWARE])
    }

    @Test
    fun survivesBrokenPdfs() {
        listOf(
            "%PDF-", "%PDF-1.4 /Info 4 0 R 4 0 obj << /Author (never closed", "%PDF-1.4 /Info 4 0 R 4 0 obj << /A <41",
            "%PDF-1.4 /Info 4 0 R 4 0 obj << /A 4 0 R /B \\", "%PDF-1.5 /Type /ObjStm /First 5 /FlateDecode stream", "%PDF-1.5 /Type /ObjStm",
            "%PDF-1.5 /Type /ObjStm /First 5 stream",
        ).forEach { PdfReader.read(latin1(it)) }
        assertThrows(IllegalArgumentException::class.java) { PdfReader.read(latin1("not a pdf")) }
    }

    // Documents

    @Test
    fun readsWordDocuments() {
        val r = ZipReader.read(zip(
            "word/document.xml" to "<w/>",
            "docProps/core.xml" to """<?xml version="1.0" encoding="UTF-8"?><cp:coreProperties xmlns:cp="c" xmlns:dc="d" xmlns:dcterms="t"><dc:title>Contrato</dc:title><dc:creator>Ana</dc:creator><cp:lastModifiedBy>João</cp:lastModifiedBy><cp:revision>4</cp:revision><dcterms:created>2024-05-01T12:30:00Z</dcterms:created></cp:coreProperties>""",
            "docProps/app.xml" to "<Properties><Application>Microsoft Office Word</Application><AppVersion>16.0000</AppVersion><Company>ACME</Company><Pages>3</Pages></Properties>",
            "docProps/custom.xml" to """<Properties xmlns:vt="v"><property name="Client"><vt:lpwstr>Beta</vt:lpwstr></property></Properties>""",
        ).inputStream())
        assertEquals("Ana", r.facts[Fact.AUTHOR])
        assertEquals("João", r.facts[Fact.LAST_AUTHOR])
        assertEquals("ACME", r.facts[Fact.COMPANY])
        assertEquals("Microsoft Office Word 16.0000", r.facts[Fact.SOFTWARE])
        assertEquals("2024-05-01T12:30:00Z", r.facts[Fact.CREATED])
        assertEquals("Beta", r.group("docProps/custom.xml")["Client"])
        assertEquals("4", r.group("ZIP")["Files"])
        assertTrue("word/document.xml" in r.group("ZIP files"))
    }

    @Test
    fun tellsLibreOfficeAuthorsApart() {
        val r = ZipReader.read(zip(
            "meta.xml" to """<office:document-meta xmlns:office="o" xmlns:meta="m" xmlns:dc="d"><office:meta><meta:initial-creator>Ana</meta:initial-creator><dc:creator>João</dc:creator><meta:document-statistic meta:page-count="2"/></office:meta></office:document-meta>""",
        ).inputStream())
        assertEquals("Ana", r.facts[Fact.AUTHOR])
        assertEquals("João", r.facts[Fact.LAST_AUTHOR])
        assertEquals("2", r.facts[Fact.PAGES])
    }

    @Test
    fun readsEpubMetadataOnly() {
        val r = ZipReader.read(zip(
            "OEBPS/content.opf" to """<package><metadata xmlns:dc="d"><dc:title>Livro</dc:title><dc:creator>Ana</dc:creator></metadata><manifest><item id="x">no</item></manifest></package>""",
        ).inputStream())
        assertEquals("Livro", r.facts[Fact.TITLE])
        assertEquals(2, r.groups.first { it.name == "OEBPS/content.opf" }.tags.size)
    }

    @Test
    fun ignoresXmlWithEntities() {
        val r = ZipReader.read(zip(
            "docProps/core.xml" to """<!DOCTYPE a [<!ENTITY x SYSTEM "file:///etc/passwd">]><a><dc:creator xmlns:dc="d">&x;</dc:creator></a>""",
        ).inputStream())
        assertTrue(r.facts.isEmpty())
    }

    @Test
    fun keepsWhatItReadFromADamagedZip() {
        val whole = zip("a.txt" to "x".repeat(100), "b.txt" to (1..5000).joinToString())
        val r = ZipReader.read(whole.copyOf(whole.size / 2).inputStream())
        assertTrue("a.txt" in r.group("ZIP files"))
        assertTrue("Stopped at" in r.group("ZIP"))
    }

    // Audio and video

    @Test
    fun readsVideoPlaceAndDates() {
        assertEquals("-22.951900, -43.210500", Position.parse("-22.9519-043.2105+710.000/")!!.coordinates)
        assertEquals("710 m", Position.parse("-22.9519-043.2105+710.000/")!!.altitude)
        assertNull(Position.parse("+00.0000+000.0000/"))
        assertNull(Position.parse("nowhere"))
        assertEquals("2024-05-01 12:30:00 UTC", MediaReader.formatDate("20240501T123000.000Z"))
        assertNull(MediaReader.formatDate("19040101T000000.000Z"))
        assertEquals("1:02:03", MediaReader.formatDuration(3_723_000))
        assertEquals("0:07", MediaReader.formatDuration(7_900))
    }
}
