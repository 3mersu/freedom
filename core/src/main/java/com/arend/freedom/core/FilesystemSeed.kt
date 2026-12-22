package com.arend.freedom.core

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The default Freedom folder (web apps, wallpapers, …) that ships with the system. Two language
 * builds are published next to the app catalogs on the GitHub "nightly" release; the installer
 * downloads the one for the chosen language and extracts it into the Freedom folder.
 *
 * Extraction never overwrites a file the user already has, so re-running the installer keeps any
 * web apps or wallpapers they changed.
 */
object FilesystemSeed {

    fun urlFor(language: String): String {
        val lang = if (language == "pt") "pt" else "en"
        return "https://github.com/3mersu/freedom/releases/download/nightly/freedom-fs-$lang.zip"
    }

    /**
     * Downloads the language bundle and extracts it into external storage. The archive holds a
     * top-level `Freedom/` folder, so it lands at /storage/emulated/0/Freedom. Call off the main
     * thread. Returns true when at least one file was written.
     */
    fun seed(context: Context, language: String): Boolean {
        if (!FreedomStorage.hasAccess()) return false
        if (!FreedomStorage.ensureLayout()) return false
        val zip = File(context.cacheDir, "freedom-fs.zip")
        val ok = runCatching {
            Catalog.get(urlFor(language)).let { conn ->
                try { conn.inputStream.use { input -> zip.outputStream().use { input.copyTo(it) } } }
                finally { conn.disconnect() }
            }
        }.isSuccess
        if (!ok) { zip.delete(); return false }
        val written = runCatching { extract(zip, externalRoot()) }.getOrDefault(0)
        zip.delete()
        return written > 0
    }

    /** External storage root (parent of the Freedom folder), where `Freedom/...` entries land. */
    private fun externalRoot(): File = FreedomStorage.root.parentFile ?: FreedomStorage.root

    /**
     * Extracts [zip] under [dest], skipping any entry whose target already exists. Entries that try
     * to climb out of [dest] (zip-slip) are ignored. Returns how many files were written.
     */
    internal fun extract(zip: File, dest: File): Int {
        val root = dest.canonicalFile
        var written = 0
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val target = File(root, entry.name).canonicalFile
                val inside = target.path == root.path || target.path.startsWith(root.path + File.separator)
                if (inside) {
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zis.copyTo(it) }
                        written++
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return written
    }
}
