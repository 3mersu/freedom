package com.arend.freedom.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup of the Freedom folder's settings as a plain .zip in Freedom/backups:
 * config/ (theme, desktop, widgets, menu apps, language…), themes/ and, optionally,
 * wallpapers/. The terminal home is personal data and is left out.
 * No Android dependency, so it is unit-tested.
 */
object FreedomBackup {
    const val DIR = "backups"
    private val PARTS = listOf("config", "themes")
    private const val WALLPAPERS = "wallpapers"
    private const val MAX_ENTRY = 64L * 1024 * 1024

    fun folder(root: File) = File(root, DIR)

    /** Backups found in Freedom/backups, newest first. */
    fun list(root: File): List<File> =
        folder(root).listFiles { f -> f.isFile && f.name.endsWith(".zip") }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Writes a new backup and returns it. */
    fun create(root: File, includeWallpapers: Boolean, now: Date = Date()): File {
        val dir = folder(root).apply { mkdirs() }
        val name = "freedom-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now) + ".zip"
        val out = File(dir, name)
        val parts = PARTS + if (includeWallpapers) listOf(WALLPAPERS) else emptyList()
        ZipOutputStream(FileOutputStream(out)).use { zip ->
            parts.map { File(root, it) }.filter { it.isDirectory }.forEach { base ->
                base.walkTopDown().filter { it.isFile }.forEach { f ->
                    zip.putNextEntry(ZipEntry(base.name + "/" + f.relativeTo(base).invariantSeparatorsPath))
                    FileInputStream(f).use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return out
    }

    /**
     * Restores [zip] into [root], overwriting files with the same name and keeping the others.
     * Only config/, themes/ and wallpapers/ are written; anything else in the zip, or any
     * path that tries to leave those folders, is ignored. Returns how many files were restored.
     */
    fun restore(zip: File, root: File): Int {
        val rootPath = root.canonicalFile
        val allowed = (PARTS + WALLPAPERS).map { File(rootPath, it).canonicalPath + File.separator }
        var count = 0
        ZipInputStream(FileInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.isDirectory) continue
                val target = File(rootPath, entry.name).canonicalFile
                if (allowed.none { target.path.startsWith(it) }) continue
                target.parentFile?.mkdirs()
                val tmp = File(target.path + ".restore")
                var size = 0L
                var tooBig = false
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > MAX_ENTRY) { tooBig = true; break }
                        out.write(buf, 0, n)
                    }
                }
                if (tooBig || !(tmp.renameTo(target) || run { tmp.copyTo(target, true); true })) {
                    tmp.delete(); continue
                }
                tmp.delete()
                count++
            }
        }
        return count
    }
}
