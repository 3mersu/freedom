package com.arend.freedom.tools.exif

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** HEIC files put together by hand, in the layouts that phones write. */
class HeifExifTest {
    private fun bytes(vararg parts: Any): ByteArray = ByteArrayOutputStream().also { out ->
        parts.forEach { p ->
            out.write(
                when (p) {
                    is ByteArray -> p
                    is String -> p.toByteArray(Charsets.ISO_8859_1)
                    is Short -> ByteBuffer.allocate(2).putShort(p).array()
                    is Int -> ByteBuffer.allocate(4).putInt(p).array()
                    else -> error("$p")
                },
            )
        }
    }.toByteArray()

    private fun box(type: String, vararg parts: Any): ByteArray = bytes(*parts).let { bytes(it.size + 8, type, it) }

    /** The EXIF block of the JPEG used in the other tests, without its "Exif\0\0" mark. */
    private val tiff: ByteArray by lazy {
        val jpeg = javaClass.getResourceAsStream("/gps.jpg")!!.readBytes()
        val at = String(jpeg, Charsets.ISO_8859_1).indexOf("Exif\u0000\u0000")
        val length = (jpeg[at - 2].toInt() and 0xFF shl 8) + (jpeg[at - 1].toInt() and 0xFF)
        jpeg.copyOfRange(at + 6, at - 2 + length)
    }

    private val image = ByteArray(500) { 7 }

    private fun meta(imageAt: Int, exifAt: Int, exifSize: Int, method: Int = 0, idat: ByteArray? = null) = box(
        "meta", 0,
        box("hdlr", 0, 0, "pict", 0, 0, 0, "\u0000"),
        box("pitm", 0, 1.toShort()),
        box(
            "iinf", 0, 2.toShort(),
            box("infe", 0x02000000, 1.toShort(), 0.toShort(), "hvc1", "\u0000"),
            box("infe", 0x02000000, 2.toShort(), 0.toShort(), "Exif", "\u0000"),
        ),
        box(
            "iloc", 0x01000000, "\u0044\u0000", 2.toShort(),
            1.toShort(), 0.toShort(), 0.toShort(), 1.toShort(), imageAt, image.size,
            2.toShort(), method.toShort(), 0.toShort(), 1.toShort(), exifAt, exifSize,
        ),
        box("iprp", box("ipco", box("ispe", 0, 4080, 3060))),
        idat?.let { box("idat", it) } ?: ByteArray(0),
    )

    private val ftyp = box("ftyp", "heic", 0, "mif1heic")
    private fun exifItem(mark: String = "") = bytes(mark.length, mark, tiff)

    private fun check(heic: ByteArray) {
        val report = PhotoReader.read(heic)
        assertEquals("-22.951900, -43.210500", report.position?.coordinates)
        assertEquals("Canon EOS R6", report.facts[Fact.CAMERA])
        assertEquals(1, report.groups.count { it.name == "GPS" })
    }

    /** Samsung: the image data comes first and the index of the file last. */
    private fun samsung(exif: ByteArray = exifItem("Exif\u0000\u0000")): ByteArray {
        val at = ftyp.size + 8
        return bytes(ftyp, box("mdat", image, exif), meta(at, at + image.size, exif.size))
    }

    @Test
    fun readsExifWhenTheIndexComesLast() = check(samsung())

    @Test
    fun readsExifStoredBeforeTheImage() {
        val exif = exifItem()
        val at = ftyp.size + 8
        check(bytes(ftyp, box("mdat", exif, image), meta(at + exif.size, at, exif.size)))
    }

    @Test
    fun readsExifWhenTheIndexComesFirst() {
        val exif = exifItem("Exif\u0000\u0000")
        val at = ftyp.size + meta(0, 0, exif.size).size + 8
        check(bytes(ftyp, meta(at, at + image.size, exif.size), box("mdat", image, exif)))
    }

    @Test
    fun readsExifInsideTheIndex() {
        val exif = exifItem()
        check(bytes(ftyp, box("mdat", image), meta(ftyp.size + 8, 0, exif.size, method = 1, idat = exif)))
    }

    /** Larger than any stream buffer: this is what failed on phones when the photo was read as a stream. */
    @Test
    fun readsExifOfLargePhotos() = check(bytes(samsung(), box("free", ByteArray(200_000))))

    /**
     * A Galaxy photo: 48 tiles, the grid that joins them (kept in "idat"), a thumbnail and the EXIF, with
     * numbers from 10000 on, a 64-bit "mdat" and the index at the end.
     */
    private fun galaxy(listed: Boolean = true): ByteArray {
        val tile = ByteArray(580) { 7 }
        val exif = exifItem("Exif\u0000\u0000")
        val data = bytes(*Array(49) { tile }, exif)
        val start = ftyp.size + 16
        val ids = (10000..10050).toList()
        fun infe(id: Int) = box("infe", 0x02000000, id.toShort(), 0.toShort(), if (id == 10048) "grid" else if (id == 10050) "Exif" else "hvc1", "\u0000")
        fun iloc(id: Int) = when (id) {
            10048 -> bytes(id.toShort(), 1.toShort(), 0.toShort(), 1.toShort(), 0, 8)
            10050 -> bytes(id.toShort(), 0.toShort(), 0.toShort(), 1.toShort(), start + 49 * tile.size, exif.size)
            else -> bytes(id.toShort(), 0.toShort(), 0.toShort(), 1.toShort(), start + (if (id > 10048) 48 else id - 10000) * tile.size, tile.size)
        }
        val index = box(
            "meta", 0,
            box("hdlr", 0, 0, "pict", 0, 0, 0, "\u0000"),
            box("pitm", 0, 10048.toShort()),
            box("iloc", 0x01000000, "\u0044\u0000", ids.size.toShort(), *ids.map(::iloc).toTypedArray()),
            ids.filter { listed || it != 10049 }.let { box("iinf", 0, it.size.toShort(), *it.map(::infe).toTypedArray()) },
            box("iprp", box("ipco", box("ispe", 0, 4080, 3060), box("irot", "\u0002"), box("colr", "nclx", ByteArray(7)))),
            box("idat", 0x00000507, 0x0FF00BF4),
        )
        return bytes(ftyp, 1, "mdat", 0, data.size + 16, data, index)
    }

    @Test
    fun readsGalaxyPhotos() = check(galaxy())

    @Test
    fun readsPhotosTheLibraryRejects() = check(galaxy(listed = false))

    @Test
    fun survivesDamagedFiles() {
        val heic = samsung()
        for (size in heic.indices step 3) HeifExif.addTo(com.drew.metadata.Metadata(), heic.copyOf(size))
        for (i in heic.size - 260 until heic.size) HeifExif.addTo(com.drew.metadata.Metadata(), heic.copyOf().also { it[i] = -1 })
        assertNull(PhotoReader.read(bytes(ftyp, box("mdat", image))).position)
        assertNotNull(PhotoReader.read(heic).position)
    }
}
