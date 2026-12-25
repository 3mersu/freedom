package com.arend.freedom.tools.exif

import android.content.res.AssetFileDescriptor
import android.media.MediaMetadataRetriever
import android.os.Build
import com.arend.freedom.tools.exif.FileReport.Companion.factsOf

/** Audio and video tags, read by Android itself. */
object MediaReader {
    private val KEYS = buildList {
        add("Title" to MediaMetadataRetriever.METADATA_KEY_TITLE)
        add("Artist" to MediaMetadataRetriever.METADATA_KEY_ARTIST)
        add("Album" to MediaMetadataRetriever.METADATA_KEY_ALBUM)
        add("Album artist" to MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
        add("Author" to MediaMetadataRetriever.METADATA_KEY_AUTHOR)
        add("Composer" to MediaMetadataRetriever.METADATA_KEY_COMPOSER)
        add("Writer" to MediaMetadataRetriever.METADATA_KEY_WRITER)
        add("Genre" to MediaMetadataRetriever.METADATA_KEY_GENRE)
        add("Year" to MediaMetadataRetriever.METADATA_KEY_YEAR)
        add("Date" to MediaMetadataRetriever.METADATA_KEY_DATE)
        add("Track" to MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
        add("Location" to MediaMetadataRetriever.METADATA_KEY_LOCATION)
        add("Type" to MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
        add("Duration (ms)" to MediaMetadataRetriever.METADATA_KEY_DURATION)
        add("Bitrate" to MediaMetadataRetriever.METADATA_KEY_BITRATE)
        add("Width" to MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        add("Height" to MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        add("Rotation" to MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
        add("Capture frame rate" to MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add("Sample rate" to MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
    }

    fun read(source: AssetFileDescriptor): FileReport {
        val retriever = MediaMetadataRetriever()
        try {
            if (source.declaredLength < 0) retriever.setDataSource(source.fileDescriptor)
            else retriever.setDataSource(source.fileDescriptor, source.startOffset, source.declaredLength)
            return of(KEYS.mapNotNull { (name, key) -> retriever.extractMetadata(key)?.clean()?.let { name to it } })
        } finally {
            retriever.release()
        }
    }

    internal fun of(tags: List<Pair<String, String>>): FileReport {
        val byName = tags.toMap()
        return FileReport(
            facts = factsOf(
                Fact.TITLE to byName["Title"],
                Fact.AUTHOR to (byName["Artist"] ?: byName["Author"] ?: byName["Album artist"]),
                Fact.ALBUM to byName["Album"],
                Fact.CREATED to byName["Date"]?.let(::formatDate),
                Fact.DURATION to byName["Duration (ms)"]?.toLongOrNull()?.let(::formatDuration),
            ),
            position = byName["Location"]?.let(Position::parse),
            groups = if (tags.isEmpty()) emptyList() else listOf(TagGroup("Media", tags)),
        )
    }

    /** "20240501T123000.000Z" becomes "2024-05-01 12:30:00 UTC"; 1904 is a video without a date. */
    internal fun formatDate(raw: String): String? {
        if (raw.startsWith("1904")) return null
        val m = Regex("""^(\d{4})(\d\d)(\d\d)T(\d\d)(\d\d)(\d\d)(?:\.\d+)?Z$""").find(raw) ?: return raw
        val (y, mo, d, h, mi, s) = m.destructured
        return "$y-$mo-$d $h:$mi:$s UTC"
    }

    internal fun formatDuration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}
