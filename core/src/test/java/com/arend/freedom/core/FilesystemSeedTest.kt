package com.arend.freedom.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FilesystemSeedTest {

    private fun tempDir(): File = File.createTempFile("fsseed", "dir").let { it.delete(); it.mkdirs(); it }

    private fun zipOf(dir: File, vararg entries: Pair<String, String>): File {
        val zip = File(dir, "bundle.zip")
        ZipOutputStream(zip.outputStream()).use { zos ->
            entries.forEach { (name, body) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(body.toByteArray())
                zos.closeEntry()
            }
        }
        return zip
    }

    @Test fun extractsFilesAndSkipsExisting() {
        val work = tempDir()
        val dest = File(work, "dest").apply { mkdirs() }
        // A file the user already has must be preserved.
        File(dest, "Freedom/webapps/a").mkdirs()
        File(dest, "Freedom/webapps/a/package.info").writeText("name=Mine\n")

        val zip = zipOf(
            work,
            "Freedom/webapps/a/package.info" to "name=Default\n",
            "Freedom/webapps/b/package.info" to "name=New\n",
            "Freedom/wallpapers/w.png" to "img",
        )
        val written = FilesystemSeed.extract(zip, dest)

        assertEquals(2, written) // b + wallpaper; "a" was kept
        assertEquals("name=Mine\n", File(dest, "Freedom/webapps/a/package.info").readText())
        assertEquals("name=New\n", File(dest, "Freedom/webapps/b/package.info").readText())
        assertTrue(File(dest, "Freedom/wallpapers/w.png").isFile)
    }

    @Test fun ignoresZipSlip() {
        val work = tempDir()
        val dest = File(work, "dest").apply { mkdirs() }
        val zip = zipOf(work, "../escaped.txt" to "evil", "Freedom/ok.txt" to "ok")
        FilesystemSeed.extract(zip, dest)
        assertFalse(File(work, "escaped.txt").exists())
        assertTrue(File(dest, "Freedom/ok.txt").isFile)
    }
}
