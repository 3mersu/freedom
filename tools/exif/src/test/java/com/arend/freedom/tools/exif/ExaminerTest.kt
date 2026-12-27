package com.arend.freedom.tools.exif

import com.drew.metadata.Metadata
import com.drew.metadata.gif.GifControlDirectory
import com.drew.metadata.gif.GifImageDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExaminerTest {
    private fun latin1(s: String) = s.toByteArray(Charsets.ISO_8859_1)
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private fun examine(bytes: ByteArray) = Examiner.examine(bytes, FileKind.detect(bytes.copyOf(minOf(bytes.size, FileKind.HEAD))))
    private fun FileReport.group(name: String) = groups.first { it.name == name }.tags.toMap()

    @Test
    fun findsThePhotoInsideAPdf() {
        val r = examine(latin1("%PDF-1.4\n4 0 obj << /Author (Ana) >> endobj trailer << /Info 4 0 R >>\nstream\n") + resource("gps.jpg"))!!
        assertEquals("Ana", r.facts[Fact.AUTHOR])
        assertEquals("-22.951900, -43.210500", r.position?.coordinates)
        assertEquals("Canon EOS R6", r.facts[Fact.CAMERA])
    }

    @Test
    fun findsExifInUnknownFormats() {
        val r = examine(byteArrayOf(1, 2, 3, 0, 5) + ByteArray(3000) + resource("gps.jpg"))!!
        assertEquals("Canon EOS R6", r.facts[Fact.CAMERA])
        assertEquals("FreedomTest", r.group("XMP")["xmp:CreatorTool"])
    }

    @Test
    fun keepsGoingWhenAReaderFails() {
        // Says it is an old Word file, but there is nothing after the signature except a photo.
        val r = Examiner.examine(latin1("\u00D0\u00CF\u0011\u00E0\u00A1\u00B1\u001A\u00E1") + ByteArray(600) + resource("gps.jpg"), FileKind.OLE)!!
        assertTrue("Office 97-2003" in r.group("Could not read"))
        assertEquals("Canon EOS R6", r.facts[Fact.CAMERA])
    }

    @Test
    fun hasNothingToSayAboutNoise() = assertNull(examine(ByteArray(5000) { (it * 31 % 251).toByte() }))

    @Test
    fun survivesCutFiles() {
        for (name in listOf("gps.jpg", "old-word.doc")) {
            val whole = resource(name)
            for (size in whole.indices step 97) examine(whole.copyOf(size))
        }
        FileKind.entries.forEach { kind -> listOf(0, 1, 5, 200).forEach { Examiner.examine(ByteArray(it), kind) } }
    }

    @Test
    fun readsOldWordFiles() {
        val r = examine(resource("old-word.doc"))!!
        assertEquals("Relatório", r.facts[Fact.TITLE])
        assertEquals("Ana Lima", r.facts[Fact.AUTHOR])
        assertEquals("João", r.facts[Fact.LAST_AUTHOR])
        assertEquals("2024-05-01 12:30:00 UTC", r.facts[Fact.CREATED])
    }

    @Test
    fun readsRtf() {
        val r = examine(latin1("""{\rtf1{\info{\title Relat\'f3rio}{\author Ana \u321? \{x\}}{\operator Jo\'e3o}{\creatim\yr2024\mo5\dy1\hr12\min30}{\printim\yr0}}}"""))!!
        assertEquals("Relatório", r.facts[Fact.TITLE])
        assertEquals("Ana Ł {x}", r.facts[Fact.AUTHOR])
        assertEquals("João", r.facts[Fact.LAST_AUTHOR])
        assertEquals("2024-05-01 12:30", r.facts[Fact.CREATED])
        assertNull(r.facts[Fact.PRINTED])
    }

    @Test
    fun readsWebPagesAndText() {
        val page = examine("<!DOCTYPE html><html><head><title>Olá</title><meta content='Ana' name=\"author\"><meta name=\"generator\" content=\"WordPress 6\"></head></html>".toByteArray())!!
        assertEquals("Olá", page.facts[Fact.TITLE])
        assertEquals("Ana", page.facts[Fact.AUTHOR])
        assertEquals("WordPress 6", page.facts[Fact.SOFTWARE])
        val text = examine("olá\r\nmundo".toByteArray())!!.group("Text")
        assertEquals("UTF-8", text["Encoding"])
        assertEquals("2", text["Lines"])
        assertEquals("Windows (CRLF)", text["Line ends"])
    }

    @Test
    fun readsGzipNames() {
        val r = examine(byteArrayOf(0x1F, 0x8B.toByte(), 8, 8, 0x68, 0x35, 0x32, 0x66, 0, 3) + latin1("backup.sql\u0000"))!!
        assertEquals("backup.sql", r.facts[Fact.TITLE])
        assertEquals("2024-05-01 12:28:24 UTC", r.facts[Fact.MODIFIED])
    }

    @Test
    fun readsMatroska() {
        val info = latin1("\u007B\u00A9\u0085Teste\u0057\u0041\u0083OBS") + byteArrayOf(0x44, 0x61, 0x88.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val body = latin1("\u0015\u0049\u00A9\u0066") + (0x80 or info.size).toByte() + info
        val r = examine(latin1("\u001A\u0045\u00DF\u00A3\u0080\u0018\u0053\u0080\u0067") + (0x80 or body.size).toByte() + body)!!
        assertEquals("Teste", r.facts[Fact.TITLE])
        assertEquals("OBS", r.facts[Fact.SOFTWARE])
        assertEquals("2001-01-01 00:00:00 UTC", r.facts[Fact.CREATED])
    }

    @Test
    fun sumsUpGifFrames() {
        val metadata = Metadata()
        repeat(9) {
            metadata.addDirectory(GifControlDirectory().apply { setInt(GifControlDirectory.TAG_DELAY, 10) })
            metadata.addDirectory(GifImageDirectory().apply { setInt(GifImageDirectory.TAG_WIDTH, 560) })
        }
        val groups = PhotoReader.of(metadata).groups
        assertEquals(1, groups.size)
        assertEquals(mapOf("Frames" to "9", "Duration" to "0.90 s", "Frames per second" to "10.0"), groups.single().tags.toMap())
    }
}
