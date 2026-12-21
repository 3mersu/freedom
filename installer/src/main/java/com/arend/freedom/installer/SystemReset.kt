package com.arend.freedom.installer

import com.arend.freedom.core.FreedomBackup
import java.io.File
import java.io.IOException

/**
 * "Restore defaults": puts the shared settings back to how a fresh install leaves them.
 * Only Freedom/config is cleared, and always after a backup that Settings > Backup can restore.
 * Themes, wallpapers and the terminal home are the user's own files and stay.
 */
object SystemReset {
    /** Returns the backup, or null when there was nothing to clear. Throws, clearing nothing, if the backup fails. */
    fun restoreDefaults(root: File): File? {
        val files = File(root, "config").listFiles().orEmpty()
        if (files.isEmpty()) return null
        val backup = FreedomBackup.create(root, includeWallpapers = false)
        files.forEach { if (!it.deleteRecursively()) throw IOException("could not delete ${it.name}") }
        return backup
    }
}
