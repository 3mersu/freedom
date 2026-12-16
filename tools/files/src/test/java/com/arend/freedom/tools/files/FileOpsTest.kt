package com.arend.freedom.tools.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileOpsTest {
    private lateinit var root: File

    @Before fun setUp() { root = Files.createTempDirectory("files").toFile().canonicalFile }

    @Test fun listsFoldersFirstAndHidesDotFiles() {
        File(root, "b.txt").writeText("x"); File(root, "A").mkdir(); File(root, ".h").writeText("")
        assertEquals(listOf("A", "b.txt"), FileOps.list(root, false).map { it.name })
        assertEquals(3, FileOps.list(root, true).size)
    }

    @Test fun uniqueNames() {
        File(root, "a.txt").writeText("1")
        assertEquals("a (1).txt", FileOps.uniqueTarget(root, "a.txt").name)
        File(root, "dir").mkdir()
        assertEquals("dir (1)", FileOps.uniqueTarget(root, "dir").name)
    }

    @Test fun copyAndMove() {
        val src = File(root, "src").apply { mkdir() }
        File(src, "f.txt").writeText("hi")
        val dst = File(root, "dst").apply { mkdir() }
        val copied = FileOps.copy(src, dst)
        assertEquals("hi", File(copied, "f.txt").readText())
        val moved = FileOps.move(File(src, "f.txt"), dst)
        assertEquals(File(dst, "f.txt"), moved)
        assertFalse(File(src, "f.txt").exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesCopyIntoItself() {
        val d = File(root, "d").apply { mkdir() }
        FileOps.copy(d, File(d, "sub").apply { mkdir() })
    }

    @Test fun renameValidates() {
        val f = File(root, "x.txt").apply { writeText("") }
        assertEquals("y.txt", FileOps.rename(f, "y.txt").name)
        assertFalse(FileOps.isValidName("a/b"))
        assertFalse(FileOps.isValidName(".."))
    }

    @Test fun sizesAndText() {
        assertEquals("512 B", FileOps.humanSize(512))
        assertTrue(FileOps.humanSize(1536).matches(Regex("1[.,]5 KB")))
        assertTrue(FileOps.isText(File(root, "a.md")))
        assertFalse(FileOps.isText(File(root, "a.png")))
    }
}
