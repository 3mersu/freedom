package com.arend.freedom.tools.scanner

/** How worrying a finding is. */
enum class Severity { HIGH, MEDIUM, LOW }

/** Why a file was flagged. [code] is stable (used in reports and tests), [detail] is extra text. */
data class Finding(val severity: Severity, val code: String, val detail: String = "")

/** What the rules know about one file, gathered by the scanner. */
class FileFacts(
    val name: String,
    val size: Long,
    /** First bytes of the file (up to 4 KB). */
    val head: ByteArray,
    /** True when the file is directly at the root of a removable drive. */
    val atDriveRoot: Boolean,
    val onRemovable: Boolean,
    /** Names of the other entries in the same folder. */
    val siblings: Set<String>,
    /** Entry names when the file is a zip-based document (docx, xlsm, apk…), else empty. */
    val zipEntries: List<String> = emptyList(),
    val hidden: Boolean = name.startsWith("."),
)

/**
 * Heuristics for "potential" malware: patterns that real threats use and normal files rarely do.
 * They raise suspicion, not certainty; the app says so to the user.
 */
object Rules {
    private val WINDOWS_EXEC = setOf("exe", "scr", "pif", "com", "bat", "cmd", "vbs", "vbe", "js", "jse", "wsf", "wsh", "hta", "ps1", "msi", "jar", "lnk", "cpl", "dll")
    private val DOCUMENT_LIKE = setOf(
        "jpg", "jpeg", "png", "gif", "bmp", "webp", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt",
        "rtf", "mp3", "mp4", "avi", "mkv", "wav", "zip", "rar", "7z", "odt", "csv", "html", "htm",
    )
    private val MACRO_EXT = setOf("docm", "dotm", "xlsm", "xltm", "xlam", "pptm", "potm", "ppam")
    private val OLE_EXT = setOf("doc", "dot", "xls", "xlt", "ppt", "pot")

    fun check(f: FileFacts): List<Finding> {
        val out = mutableListOf<Finding>()
        val lower = f.name.lowercase()
        val ext = lower.substringAfterLast('.', "")
        val parts = lower.split('.')
        val h = f.head

        if (isEicar(h)) out += Finding(Severity.HIGH, "eicar")

        // Windows program hidden behind a harmless-looking name.
        if (h.startsWith(0x4D, 0x5A) && ext in DOCUMENT_LIKE) out += Finding(Severity.HIGH, "disguised_exe", ext)

        // "photo.jpg.exe": the real extension hides after a fake one.
        if (parts.size >= 3 && ext in WINDOWS_EXEC && parts[parts.size - 2] in DOCUMENT_LIKE) {
            out += Finding(Severity.HIGH, "double_extension", parts.takeLast(2).joinToString("."))
        }
        // Right-to-left override character used to reverse how a name is shown ("gpj.exe").
        if (f.name.contains('\u202E')) out += Finding(Severity.HIGH, "rtlo_name")

        // Classic USB worm: autorun.inf that launches a program.
        if (lower == "autorun.inf" && (f.atDriveRoot || f.onRemovable)) {
            val text = String(h, Charsets.ISO_8859_1).lowercase()
            out += if ("open=" in text || "shellexecute=" in text || "shell\\" in text) Finding(Severity.HIGH, "autorun_exec")
            else Finding(Severity.MEDIUM, "autorun")
        }

        // Shortcut worm: "Photos.lnk" next to a hidden "Photos" folder, or a shortcut at a drive root.
        if (ext == "lnk" && f.onRemovable) {
            val base = f.name.dropLast(4)
            if (base in f.siblings || ".$base" in f.siblings) out += Finding(Severity.HIGH, "shortcut_worm")
            else if (f.atDriveRoot) out += Finding(Severity.MEDIUM, "root_shortcut")
        }

        // Programs or scripts at the root of a USB drive, especially hidden ones.
        if (f.onRemovable && f.atDriveRoot && ext in WINDOWS_EXEC && ext != "lnk") {
            out += Finding(if (f.hidden) Severity.HIGH else Severity.MEDIUM, "root_program", ext)
        }

        // Office macros: the usual way documents carry malware.
        if (ext in MACRO_EXT || f.zipEntries.any { it.endsWith("vbaProject.bin", ignoreCase = true) }) {
            out += Finding(Severity.MEDIUM, "office_macro")
        } else if (ext in OLE_EXT && h.startsWith(0xD0, 0xCF, 0x11, 0xE0) && containsAscii(h, "_VBA_PROJECT")) {
            out += Finding(Severity.MEDIUM, "office_macro")
        }

        // Native Linux/Android programs lying around in user folders.
        if (h.startsWith(0x7F, 0x45, 0x4C, 0x46) && ext != "so") out += Finding(Severity.LOW, "elf_binary")

        // APK disguised as something else.
        if (ext != "apk" && ext != "xapk" && ext != "apks" && f.zipEntries.contains("AndroidManifest.xml") && f.zipEntries.contains("classes.dex")) {
            out += Finding(Severity.HIGH, "disguised_apk", ext)
        }
        return out.distinctBy { it.code }
    }

    /** Risky permission sets used by Android banking trojans, spyware and SMS fraud. */
    fun checkApk(permissions: Set<String>, hasAccessibilityService: Boolean, isDeviceAdmin: Boolean): List<Finding> {
        val p = permissions.map { it.substringAfterLast('.') }.toSet()
        val out = mutableListOf<Finding>()
        val sms = "SEND_SMS" in p && ("RECEIVE_SMS" in p || "READ_SMS" in p)
        val overlay = "SYSTEM_ALERT_WINDOW" in p
        val installs = "REQUEST_INSTALL_PACKAGES" in p
        if (hasAccessibilityService && (overlay || sms)) out += Finding(Severity.HIGH, "apk_accessibility_abuse")
        else if (hasAccessibilityService) out += Finding(Severity.MEDIUM, "apk_accessibility")
        if (sms) out += Finding(Severity.MEDIUM, "apk_sms")
        if (isDeviceAdmin) out += Finding(Severity.MEDIUM, "apk_device_admin")
        if (installs && overlay) out += Finding(Severity.MEDIUM, "apk_dropper")
        val spy = listOf("RECORD_AUDIO", "READ_CALL_LOG", "READ_CONTACTS", "ACCESS_FINE_LOCATION", "CAMERA").count { it in p }
        if (spy >= 4 && ("RECEIVE_BOOT_COMPLETED" in p)) out += Finding(Severity.LOW, "apk_spy_like")
        return out
    }

    private const val EICAR = "X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!\$H+H*"

    private fun isEicar(h: ByteArray) = h.size >= 68 && String(h, 0, minOf(h.size, 128), Charsets.ISO_8859_1).startsWith(EICAR)

    private fun ByteArray.startsWith(vararg b: Int) = size >= b.size && b.indices.all { this[it] == b[it].toByte() }

    private fun containsAscii(h: ByteArray, s: String): Boolean {
        val needle = s.toByteArray(Charsets.US_ASCII)
        val wide = ByteArray(needle.size * 2) { if (it % 2 == 0) needle[it / 2] else 0 }
        return indexOf(h, needle) >= 0 || indexOf(h, wide) >= 0
    }

    private fun indexOf(h: ByteArray, n: ByteArray): Int {
        outer@ for (i in 0..h.size - n.size) {
            for (j in n.indices) if (h[i + j] != n[j]) continue@outer
            return i
        }
        return -1
    }
}
