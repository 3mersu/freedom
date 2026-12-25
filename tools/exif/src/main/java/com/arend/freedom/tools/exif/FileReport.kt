package com.arend.freedom.tools.exif

import java.util.Locale

/** What matters most in an investigation, in the order it is shown. */
enum class Fact {
    TITLE, SUBJECT, KEYWORDS, AUTHOR, LAST_AUTHOR, COMPANY,
    TAKEN, CREATED, MODIFIED, PRINTED, GPS_TIME,
    CAMERA, LENS, SERIAL, SOFTWARE, EXPOSURE,
    ALBUM, DURATION, PAGES, REVISIONS, TEMPLATE,
    COPYRIGHT, DESCRIPTION, COMMENT,
}

data class Position(val latitude: Double, val longitude: Double, val altitude: String?, val direction: String?) {
    /** Decimal degrees, the format every map accepts. */
    val coordinates: String get() = "%.6f, %.6f".format(Locale.ROOT, latitude, longitude)

    companion object {
        private val ISO_6709 = Regex("""^([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)?""")

        /** Null when the place is impossible, or 0,0: what devices without a fix write. */
        fun of(latitude: Double, longitude: Double, altitude: String? = null, direction: String? = null): Position? =
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || (latitude == 0.0 && longitude == 0.0)) null
            else Position(latitude, longitude, altitude, direction)

        /** Videos write "-22.9519-043.2105+710.000/". */
        fun parse(iso6709: String): Position? {
            val (lat, lon, alt) = ISO_6709.find(iso6709)?.destructured ?: return null
            return of(lat.toDouble(), lon.toDouble(), alt.toDoubleOrNull()?.let { "%.0f m".format(Locale.ROOT, it) })
        }
    }
}

data class TagGroup(val name: String, val tags: List<Pair<String, String>>)

/** Everything found inside one file. The readers that build it are plain Kotlin, unit tested without a device. */
data class FileReport(
    val facts: Map<Fact, String> = emptyMap(),
    val position: Position? = null,
    val groups: List<TagGroup> = emptyList(),
) {
    /** Adds what [other] found; on the same fact, this report wins. */
    operator fun plus(other: FileReport) =
        FileReport(other.facts + facts, position ?: other.position, groups + other.groups)

    companion object {
        fun factsOf(vararg facts: Pair<Fact, String?>): Map<Fact, String> =
            buildMap { facts.forEach { (k, v) -> v?.clean()?.let { put(k, it) } } }
    }
}

/** Some tags carry whole embedded files (e.g. depth maps in XMP); nobody reads those here. */
const val MAX_VALUE = 400

/** One printable line, or null when nothing is left. */
internal fun String.clean(): String? = take(MAX_VALUE * 4).map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
    .let { if (it.length > MAX_VALUE) it.take(MAX_VALUE) + "…" else it }
    .ifEmpty { null }

/** Label and value columns. */
fun table(rows: List<Pair<String, String>>): String {
    val width = (rows.maxOfOrNull { it.first.length } ?: 0) + 2
    return rows.joinToString("\n") { (label, value) -> label.padEnd(width) + value }
}
