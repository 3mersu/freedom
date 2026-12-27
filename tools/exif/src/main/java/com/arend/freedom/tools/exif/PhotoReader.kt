package com.arend.freedom.tools.exif

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.Directory
import com.drew.metadata.Metadata
import com.drew.metadata.exif.ExifDirectoryBase
import com.drew.metadata.exif.GpsDirectory
import com.drew.metadata.jpeg.HuffmanTablesDirectory
import com.drew.metadata.xmp.XmpDirectory
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** EXIF, GPS, maker notes, IPTC, XMP and ICC of photos, and the tags of the media files the library knows. */
object PhotoReader {

    /** Throws when the file is not a supported image. */
    fun read(input: InputStream): FileReport = of(ImageMetadataReader.readMetadata(input))

    /**
     * Same, for a photo already in memory: the library has to go back in HEIC files, and
     * loses their EXIF when Android's stream does not let it.
     */
    fun read(bytes: ByteArray): FileReport {
        val metadata = ImageMetadataReader.readMetadata(bytes.inputStream())
        val hasExif = metadata.getDirectoriesOfType(ExifDirectoryBase::class.java).isNotEmpty()
        if (!hasExif && FileKind.detect(bytes.copyOf(minOf(bytes.size, FileKind.HEAD))) == FileKind.HEIF) {
            HeifExif.addTo(metadata, bytes)
        }
        return of(metadata)
    }

    fun of(metadata: Metadata): FileReport {
        val exif = metadata.getDirectoriesOfType(ExifDirectoryBase::class.java).filter { it !is GpsDirectory }
        // The thumbnail's own tags come after the photo's, so the first match is the photo's.
        fun text(tag: Int) = exif.firstNotNullOfOrNull { it.getString(tag)?.clean() }
        fun described(tag: Int) = exif.firstNotNullOfOrNull { it.getDescription(tag)?.clean() }
        fun date(tag: Int, offset: Int) = text(tag)?.let(::formatDate)?.let { listOfNotNull(it, text(offset)).joinToString(" ") }

        val gps = metadata.getDirectoriesOfType(GpsDirectory::class.java)
        val facts = FileReport.factsOf(
            Fact.TAKEN to (
                date(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, ExifDirectoryBase.TAG_TIME_ZONE_ORIGINAL)
                    ?: date(ExifDirectoryBase.TAG_DATETIME_DIGITIZED, ExifDirectoryBase.TAG_TIME_ZONE_DIGITIZED)
                ),
            Fact.MODIFIED to date(ExifDirectoryBase.TAG_DATETIME, ExifDirectoryBase.TAG_TIME_ZONE),
            Fact.GPS_TIME to gps.firstNotNullOfOrNull { it.gpsDate }?.let {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(it)
            },
            Fact.CAMERA to camera(text(ExifDirectoryBase.TAG_MAKE), text(ExifDirectoryBase.TAG_MODEL)),
            Fact.LENS to camera(text(ExifDirectoryBase.TAG_LENS_MAKE), text(ExifDirectoryBase.TAG_LENS_MODEL)),
            Fact.SERIAL to text(ExifDirectoryBase.TAG_BODY_SERIAL_NUMBER),
            Fact.SOFTWARE to text(ExifDirectoryBase.TAG_SOFTWARE),
            Fact.EXPOSURE to listOfNotNull(
                described(ExifDirectoryBase.TAG_EXPOSURE_TIME),
                described(ExifDirectoryBase.TAG_FNUMBER),
                text(ExifDirectoryBase.TAG_ISO_EQUIVALENT)?.let { "ISO $it" },
                described(ExifDirectoryBase.TAG_FOCAL_LENGTH),
            ).joinToString(" · "),
            Fact.AUTHOR to (text(ExifDirectoryBase.TAG_ARTIST) ?: described(ExifDirectoryBase.TAG_WIN_AUTHOR)),
            Fact.COPYRIGHT to text(ExifDirectoryBase.TAG_COPYRIGHT),
            Fact.DESCRIPTION to text(ExifDirectoryBase.TAG_IMAGE_DESCRIPTION),
            Fact.COMMENT to described(ExifDirectoryBase.TAG_USER_COMMENT),
        )
        return FileReport(
            facts = facts,
            position = gps.firstNotNullOfOrNull(::position),
            groups = metadata.directories
                .filter { it !is HuffmanTablesDirectory }
                .map { TagGroup(it.name, tags(it)) }
                .filter { it.tags.isNotEmpty() },
        )
    }

    private fun position(gps: GpsDirectory): Position? {
        val at = gps.geoLocation ?: return null
        return Position.of(
            at.latitude, at.longitude,
            gps.getDescription(GpsDirectory.TAG_ALTITUDE)?.clean(),
            gps.getDescription(GpsDirectory.TAG_IMG_DIRECTION)?.clean(),
        )
    }

    private fun tags(directory: Directory): List<Pair<String, String>> {
        val own = directory.tags.mapNotNull { tag -> tag.description?.clean()?.let { tag.tagName to it } }
        val xmp = (directory as? XmpDirectory)?.xmpProperties.orEmpty()
            .mapNotNull { (k, v) -> v?.clean()?.let { k to it } }.sortedBy { it.first }
        return own + xmp
    }

    /** "Canon" + "Canon EOS R6" is just "Canon EOS R6". */
    internal fun camera(make: String?, model: String?): String? = when {
        make == null || model == null -> model ?: make
        model.startsWith(make, ignoreCase = true) -> model
        else -> "$make $model"
    }

    /** EXIF writes "2024:05:01 12:30:00"; an unset clock is all zeros or blanks. */
    internal fun formatDate(raw: String): String? {
        if (raw.none { it in '1'..'9' }) return null
        return if (Regex("""\d{4}:\d\d:\d\d.*""").matches(raw)) raw.replaceFirst(":", "-").replaceFirst(":", "-") else raw
    }
}
