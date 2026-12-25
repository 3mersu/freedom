package com.arend.freedom.tools.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoReaderTest {
    private fun open(name: String) =
        PhotoReader.read(checkNotNull(javaClass.getResourceAsStream("/$name")) { name })

    @Test
    fun readsPositionWithHemispheres() {
        val at = checkNotNull(open("gps.jpg").position)
        assertEquals("-22.951900, -43.210500", at.coordinates)
        assertTrue(at.altitude, at.altitude!!.startsWith("710"))
    }

    @Test
    fun summarizesThePhoto() {
        val facts = open("gps.jpg").facts
        assertEquals("2024-05-01 12:30:00 -03:00", facts[Fact.TAKEN])
        assertEquals("2024-05-02 08:00:00", facts[Fact.MODIFIED])
        assertEquals("2024-05-01 15:30:00 UTC", facts[Fact.GPS_TIME])
        assertEquals("Canon EOS R6", facts[Fact.CAMERA])
        assertEquals("012345678901", facts[Fact.SERIAL])
        assertEquals("GIMP 2.10", facts[Fact.SOFTWARE])
        assertEquals("Ana", facts[Fact.AUTHOR])
        assertTrue(facts[Fact.EXPOSURE], "ISO 100" in facts[Fact.EXPOSURE]!!)
        assertNull(facts[Fact.LENS])
    }

    @Test
    fun listsXmpProperties() {
        val tags = open("gps.jpg").groups.flatMap { it.tags }.toMap()
        assertEquals("FreedomTest", tags["xmp:CreatorTool"])
    }

    @Test
    fun photoWithoutMetadataHasNoFacts() {
        val report = open("plain.png")
        assertNull(report.position)
        assertTrue(report.facts.isEmpty())
    }

    @Test
    fun rejectsFilesThatAreNotImages() {
        assertThrows(Exception::class.java) { PhotoReader.read("just some text, not a photo".byteInputStream()) }
    }

    @Test
    fun joinsMakeAndModel() {
        assertEquals("samsung SM-S918B", PhotoReader.camera("samsung", "SM-S918B"))
        assertEquals("Canon", PhotoReader.camera("Canon", null))
        assertNull(PhotoReader.camera(null, null))
    }

    @Test
    fun ignoresUnsetDates() {
        assertNull(PhotoReader.formatDate("0000:00:00 00:00:00"))
        assertNull(PhotoReader.formatDate("    :  :     :  :  "))
    }

    @Test
    fun cleansAndCutsValues() {
        assertNull("\u0000 ".clean())
        assertEquals(MAX_VALUE + 1, "x".repeat(5000).clean()!!.length)
    }
}
