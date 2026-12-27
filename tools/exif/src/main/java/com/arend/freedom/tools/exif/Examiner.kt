package com.arend.freedom.tools.exif

import com.drew.lang.ByteArrayReader
import com.drew.metadata.Metadata
import com.drew.metadata.exif.ExifDirectoryBase
import com.drew.metadata.exif.ExifReader
import com.drew.metadata.xmp.XmpReader

/** Runs [block]; a broken or hostile file must not close the app, so what goes wrong is handed to [onFailure]. */
internal inline fun <T> attempt(onFailure: (Throwable) -> Unit = {}, block: () -> T): T? = try {
    block()
} catch (e: InterruptedException) {
    throw e // Another file was chosen meanwhile.
} catch (e: Exception) {
    onFailure(e)
    null
} catch (e: OutOfMemoryError) {
    onFailure(e)
    null
} catch (e: StackOverflowError) {
    onFailure(e)
    null
} catch (e: LinkageError) {
    onFailure(e) // A library that needs something this Android does not have.
    null
}

/**
 * Examines the content of a file of any type: the reader made for its format first, and then a search
 * for EXIF and XMP anywhere in it, so a reader that fails or does not exist does not hide them.
 */
object Examiner {
    /** Files up to this size are examined in memory, which is what lets every part of them be reached. */
    const val MAX_IN_MEMORY = 64L * 1024 * 1024

    /** Null when there is nothing to tell. */
    fun examine(bytes: ByteArray, kind: FileKind?): FileReport? {
        val problems = mutableListOf<Pair<String, String>>()
        fun failed(what: String) = { e: Throwable -> problems += what to listOfNotNull(e.javaClass.simpleName, e.message).joinToString(": ").take(MAX_VALUE); Unit }

        var report = FileReport()
        val own = attempt(failed(kind?.label ?: "File")) {
            when (kind?.reader) {
                Reader.PHOTO -> PhotoReader.read(bytes, failed(kind.label))
                // Android itself reads most of these; see MediaReader.
                Reader.MEDIA -> if (kind == FileKind.MATROSKA) MatroskaReader.read(bytes) else attempt { PhotoReader.read(bytes) }
                Reader.PDF -> PdfReader.read(bytes)
                Reader.ZIP -> ZipReader.read(bytes.inputStream())
                Reader.OLD_OFFICE -> OldOfficeReader.read(bytes)
                Reader.TEXT -> TextReader.read(bytes)
                Reader.RTF -> TextReader.readRtf(bytes)
                Reader.GZIP -> BinaryReader.gzip(bytes)
                Reader.EXE -> BinaryReader.exe(bytes)
                Reader.NONE -> null
                // Some photo formats have no known signature (e.g. a few RAW ones).
                null -> attempt { PhotoReader.read(bytes) }
            }
        }
        if (own != null) report += own
        // Everything inside a ZIP is compressed, so there is nothing to find there.
        if (kind != FileKind.ZIP && !report.hasExif) attempt(failed("EXIF")) { report += embedded(bytes, report) }
        if (problems.isNotEmpty()) report += FileReport(groups = listOf(TagGroup("Could not read", problems)))
        return report.takeIf { it != FileReport() }
    }

    private val FileReport.hasExif get() = groups.any { it.name.startsWith("Exif") }

    /** EXIF blocks and XMP packets wherever they are, such as those of the photos inside a PDF. */
    internal fun embedded(bytes: ByteArray, known: FileReport = FileReport()): FileReport {
        val metadata = Metadata()
        var found = 0
        var at = 0
        while (at < bytes.size - 16 && found < MAX_EMBEDDED) {
            if (at and 0xFFFFF == 0 && Thread.interrupted()) throw InterruptedException()
            if (isTiff(bytes, at)) {
                val candidate = Metadata()
                attempt { ExifReader().extract(ByteArrayReader(bytes.copyOfRange(at, minOf(bytes.size, at + MAX_EXIF))), candidate) }
                val directories = candidate.getDirectoriesOfType(ExifDirectoryBase::class.java)
                if (directories.any { d -> IDENTIFYING.any(d::containsTag) }) {
                    candidate.directories.forEach { metadata.addDirectory(it) }
                    found++
                }
            }
            at++
        }
        if (known.groups.none { it.name == "XMP" }) {
            val start = indexOf(bytes, "<x:xmpmeta", 0)
            val end = if (start < 0) -1 else indexOf(bytes, "</x:xmpmeta>", start)
            if (end > 0) attempt { XmpReader().extract(bytes.copyOfRange(start, end + 12), metadata) }
        }
        return PhotoReader.of(metadata)
    }

    /** A TIFF header whose first list of tags is close and has a believable size. */
    private fun isTiff(b: ByteArray, at: Int): Boolean {
        val first = b[at].toInt()
        if ((first != 'M'.code && first != 'I'.code) || b[at + 1].toInt() != first) return false
        val big = first == 'M'.code
        fun u(i: Int) = b[at + i].toInt() and 0xFF
        if (if (big) u(2) != 0 || u(3) != 42 else u(2) != 42 || u(3) != 0) return false
        val list = if (big) (u(4) shl 24) or (u(5) shl 16) or (u(6) shl 8) or u(7) else (u(7) shl 24) or (u(6) shl 16) or (u(5) shl 8) or u(4)
        if (list !in 8..0xFFFF || at + list + 2 > b.size) return false
        return (if (big) (u(list) shl 8) or u(list + 1) else (u(list + 1) shl 8) or u(list)) in 1..200
    }

    private fun indexOf(b: ByteArray, text: String, from: Int): Int =
        (from..b.size - text.length).firstOrNull { i -> text.indices.all { b[i + it].toInt() == text[it].code } } ?: -1

    private const val MAX_EMBEDDED = 8
    private const val MAX_EXIF = 1024 * 1024
    private val IDENTIFYING = listOf(
        ExifDirectoryBase.TAG_MAKE, ExifDirectoryBase.TAG_MODEL, ExifDirectoryBase.TAG_SOFTWARE, ExifDirectoryBase.TAG_DATETIME,
        ExifDirectoryBase.TAG_DATETIME_ORIGINAL, ExifDirectoryBase.TAG_ARTIST, ExifDirectoryBase.TAG_IMAGE_DESCRIPTION,
    )
}
