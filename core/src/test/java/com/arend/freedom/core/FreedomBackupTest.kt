package com.arend.freedom.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FreedomBackupTest {
    private fun root() = Files.createTempDirectory("freedom").toFile().apply {
        File(this, "config").mkdirs(); File(this, "config/theme").writeText("ocean")
        File(this, "config/desktop.json").writeText("{}")
        File(this, "themes/mine").mkdirs(); File(this, "themes/mine/theme.json").writeText("{}")
        File(this, "wallpapers").mkdirs(); File(this, "wallpapers/a.png").writeText("img")
        File(this, "home").mkdirs(); File(this, "home/secret.txt").writeText("x")
    }

    @Test fun backupAndRestoreRoundTrip() {
        val src = root()
        val zip = FreedomBackup.create(src, includeWallpapers = false, now = Date(0))
        assertEquals(listOf(zip), FreedomBackup.list(src))

        val dst = Files.createTempDirectory("restore").toFile()
        File(dst, "config").mkdirs(); File(dst, "config/keep").writeText("1")
        assertEquals(3, FreedomBackup.restore(zip, dst))
        assertEquals("ocean", File(dst, "config/theme").readText())
        assertTrue(File(dst, "themes/mine/theme.json").exists())
        assertTrue(File(dst, "config/keep").exists())
        assertFalse(File(dst, "wallpapers/a.png").exists())
        assertFalse(File(dst, "home/secret.txt").exists())

        val withWp = FreedomBackup.create(src, includeWallpapers = true, now = Date(1000))
        assertEquals(4, FreedomBackup.restore(withWp, dst))
    }

    @Test fun restoreIgnoresPathsOutsideAllowedFolders() {
        val dst = Files.createTempDirectory("restore").toFile()
        val zip = File(dst.parentFile, "evil-${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(zip)).use { z ->
            listOf("../escape.txt", "config/../../escape2.txt", "home/x", "config/ok").forEach {
                z.putNextEntry(ZipEntry(it)); z.write("x".toByteArray()); z.closeEntry()
            }
        }
        assertEquals(1, FreedomBackup.restore(zip, dst))
        assertTrue(File(dst, "config/ok").exists())
        assertFalse(File(dst.parentFile, "escape.txt").exists())
        assertFalse(File(dst, "home/x").exists())
        zip.delete()
    }
}
