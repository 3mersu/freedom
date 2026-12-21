package com.arend.freedom.installer

import com.arend.freedom.core.FreedomBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SystemResetTest {
    private fun root() = Files.createTempDirectory("freedom").toFile().apply {
        listOf("config", "themes/mine", "wallpapers", "home").forEach { File(this, it).mkdirs() }
        File(this, "config/theme").writeText("Ocean")
        File(this, "config/webapps.json").writeText("[]")
        File(this, "themes/mine/theme.json").writeText("{}")
        File(this, "wallpapers/a.png").writeText("img")
        File(this, "home/notes.txt").writeText("x")
    }

    @Test fun clearsOnlyConfigAndTheBackupBringsItBack() {
        val root = root()
        val backup = SystemReset.restoreDefaults(root)!!
        assertEquals(0, File(root, "config").list()!!.size)
        listOf("themes/mine/theme.json", "wallpapers/a.png", "home/notes.txt").forEach {
            assertTrue(it, File(root, it).isFile)
        }
        FreedomBackup.restore(backup, root)
        assertEquals("Ocean", File(root, "config/theme").readText())
        assertEquals("[]", File(root, "config/webapps.json").readText())
    }

    @Test fun nothingToClearMakesNoBackup() {
        val root = Files.createTempDirectory("freedom").toFile()
        assertNull(SystemReset.restoreDefaults(root))
        assertEquals(emptyList<File>(), FreedomBackup.list(root))
    }

    @Test fun failedBackupKeepsTheSettings() {
        val root = root()
        File(root, FreedomBackup.DIR).writeText("a file where the backups folder should be")
        assertThrows(Exception::class.java) { SystemReset.restoreDefaults(root) }
        assertEquals("Ocean", File(root, "config/theme").readText())
    }
}
