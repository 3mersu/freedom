package com.arend.freedom.tools.exif

/** How a file is examined. */
enum class Reader { PHOTO, MEDIA, PDF, ZIP, OLD_OFFICE, RTF, TEXT, GZIP, EXE, NONE }

/**
 * What a file really is, from its first bytes: the name and the type a phone reports only follow the
 * extension, which anyone can change.
 */
enum class FileKind(val label: String, val reader: Reader, vararg val extensions: String) {
    JPEG("JPEG", Reader.PHOTO, "jpg", "jpeg", "jpe", "jfif"),
    PNG("PNG", Reader.PHOTO, "png", "apng"),
    GIF("GIF", Reader.PHOTO, "gif"),
    WEBP("WebP", Reader.PHOTO, "webp"),
    HEIF("HEIF/AVIF", Reader.PHOTO, "heic", "heif", "hif", "avif"),
    TIFF("TIFF/RAW", Reader.PHOTO, "tif", "tiff", "dng", "nef", "cr2", "arw", "orf", "rw2", "pef", "srw", "nrw"),
    BMP("BMP", Reader.PHOTO, "bmp", "dib"),
    PSD("Photoshop", Reader.PHOTO, "psd", "psb"),
    MP4("MP4/QuickTime", Reader.MEDIA, "mp4", "m4v", "m4a", "m4b", "mov", "3gp", "3g2", "qt"),
    MATROSKA("Matroska/WebM", Reader.MEDIA, "mkv", "webm", "mka"),
    AVI("AVI", Reader.MEDIA, "avi"),
    WAV("WAV", Reader.MEDIA, "wav"),
    MP3("MP3", Reader.MEDIA, "mp3"),
    AAC("AAC", Reader.MEDIA, "aac"),
    OGG("Ogg", Reader.MEDIA, "ogg", "oga", "ogv", "opus"),
    FLAC("FLAC", Reader.MEDIA, "flac"),
    ASF("Windows Media", Reader.MEDIA, "wma", "wmv", "asf"),
    AIFF("AIFF", Reader.MEDIA, "aif", "aiff", "aifc"),
    MIDI("MIDI", Reader.MEDIA, "mid", "midi"),
    FLV("Flash Video", Reader.MEDIA, "flv"),
    MPEG("MPEG", Reader.MEDIA, "mpg", "mpeg", "vob"),
    AMR("AMR", Reader.MEDIA, "amr"),
    PDF("PDF", Reader.PDF, "pdf"),
    ZIP(
        "ZIP", Reader.ZIP, "zip", "docx", "docm", "dotx", "xlsx", "xlsm", "xltx", "pptx", "pptm", "ppsx", "odt", "ods",
        "odp", "odg", "epub", "apk", "apks", "xapk", "aab", "jar", "aar", "kmz", "cbz", "ipa", "xpi", "whl", "3mf",
    ),
    OLE("Office 97-2003", Reader.OLD_OFFICE, "doc", "xls", "xlt", "ppt", "pps", "msg", "msi"),
    RTF("RTF", Reader.RTF, "rtf"),
    RAR("RAR", Reader.NONE, "rar", "cbr"),
    SEVEN_ZIP("7-Zip", Reader.NONE, "7z"),
    GZIP("GZIP", Reader.GZIP, "gz", "tgz"),
    BZIP2("BZIP2", Reader.NONE, "bz2", "tbz2"),
    XZ("XZ", Reader.NONE, "xz", "txz"),
    SQLITE("SQLite", Reader.NONE, "sqlite", "sqlite3", "db3"),
    ELF("ELF (Linux/Android)", Reader.NONE, "so", "elf"),
    EXE("Windows EXE/DLL", Reader.EXE, "exe", "dll", "sys", "scr"),
    DEX("Android DEX", Reader.NONE, "dex"),
    TEXT("Text", Reader.TEXT),
    ;

    companion object {
        /** Bytes [detect] needs from the start of the file. */
        const val HEAD = 1024

        fun detect(head: ByteArray): FileKind? {
            val s = String(head, Charsets.ISO_8859_1)
            fun at(offset: Int) = if (head.size > offset) head[offset].toInt() and 0xFF else -1
            return when {
                s.startsWith("\u00FF\u00D8\u00FF") -> JPEG
                s.startsWith("\u0089PNG\r\n") -> PNG
                s.startsWith("GIF87a") || s.startsWith("GIF89a") -> GIF
                s.startsWith("RIFF") -> when (s.drop(8).take(4)) {
                    "WEBP" -> WEBP
                    "WAVE" -> WAV
                    "AVI " -> AVI
                    else -> null
                }
                s.startsWith("ftyp", 4) -> if (s.drop(8).take(4) in HEIF_BRANDS) HEIF else MP4
                // Old QuickTime files have no "ftyp".
                s.startsWith("moov", 4) || s.startsWith("mdat", 4) -> MP4
                s.startsWith("II*\u0000") || s.startsWith("MM\u0000*") || s.startsWith("IIRO") || s.startsWith("IIU\u0000") -> TIFF
                s.startsWith("8BPS") -> PSD
                s.startsWith("BM") && s.length > 14 && s.startsWith("\u0000\u0000\u0000\u0000", 6) -> BMP
                s.startsWith("\u001A\u0045\u00DF\u00A3") -> MATROSKA
                s.startsWith("OggS") -> OGG
                s.startsWith("fLaC") -> FLAC
                s.startsWith("#!AMR") -> AMR
                s.startsWith("\u0030\u0026\u00B2\u0075\u008E\u0066\u00CF\u0011") -> ASF
                s.startsWith("FORM") && s.startsWith("AIF", 8) -> AIFF
                s.startsWith("MThd") -> MIDI
                s.startsWith("FLV\u0001") -> FLV
                s.startsWith("\u0000\u0000\u0001\u00BA") || s.startsWith("\u0000\u0000\u0001\u00B3") -> MPEG
                s.startsWith("ID3") -> MP3
                at(0) == 0xFF && at(1) and 0xF6 == 0xF0 -> AAC
                // MPEG sync, a valid version and layer III; 0xFF 0xFE is UTF-16 text instead.
                at(0) == 0xFF && at(1) and 0xE6 == 0xE2 && at(1) and 0x18 != 0x08 -> MP3
                "%PDF-" in s -> PDF // Readers accept some junk before it.
                s.startsWith("PK\u0003\u0004") || s.startsWith("PK\u0005\u0006") -> ZIP
                s.startsWith("\u00D0\u00CF\u0011\u00E0\u00A1\u00B1\u001A\u00E1") -> OLE
                s.startsWith("{\\rtf") -> RTF
                s.startsWith("Rar!\u001A\u0007") -> RAR
                s.startsWith("7z\u00BC\u00AF\u0027\u001C") -> SEVEN_ZIP
                s.startsWith("\u001F\u008B") -> GZIP
                s.startsWith("BZh") -> BZIP2
                s.startsWith("\u00FD7zXZ\u0000") -> XZ
                s.startsWith("SQLite format 3\u0000") -> SQLITE
                s.startsWith("\u007FELF") -> ELF
                s.startsWith("dex\n") -> DEX
                s.startsWith("MZ") && 0.toChar() in s -> EXE
                s.startsWith("\u00FF\u00FE") || s.startsWith("\u00FE\u00FF") -> TEXT // UTF-16
                s.isNotEmpty() && s.none { it.code < 9 || it.code in 14..26 || it.code in 28..31 } -> TEXT
                else -> null
            }
        }

        private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "heim", "heis", "mif1", "msf1", "avif", "avis")

        /** True when the extension belongs to another type than the content, e.g. a ZIP named .jpg. */
        fun disguised(name: String, kind: FileKind?): Boolean {
            val extension = name.substringAfterLast('.', "").lowercase()
            val claimed = entries.filter { extension in it.extensions }
            // An unknown content is only suspicious for formats that always start the same way.
            return if (kind == null) claimed.any { it != MP3 && it != MP4 && it != AAC } else claimed.isNotEmpty() && kind !in claimed
        }
    }
}
