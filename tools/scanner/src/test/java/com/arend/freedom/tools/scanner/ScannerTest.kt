package com.arend.freedom.tools.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ScannerTest {
    private val eicar = "X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!\$H+H*"

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hexOf(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun tmp() = Files.createTempDirectory("scan").toFile()

    private fun scan(root: File, sigs: Signatures = Signatures.builtIn, removable: Boolean = false): Map<String, Set<String>> {
        val out = mutableMapOf<String, Set<String>>()
        Scanner(sigs, removable).scan(FileNode(root)) { d -> out[d.node.name] = d.findings.map { it.code }.toSet() }
        return out
    }

    @Test fun eicarHashMatchesBuiltIn() {
        assertEquals(Signatures.EICAR_SHA256, hexOf(sha(eicar.toByteArray())))
        val root = tmp(); File(root, "test.com").writeText(eicar)
        val found = scan(root)["test.com"]!!
        assertTrue("known_malware" in found && "eicar" in found)
    }

    @Test fun extractsHashesFromCsvTextAndZip() {
        val bad = "hello malware".toByteArray()
        val h = hexOf(sha(bad))
        val csv = "# MalwareBazaar\n\"2026-01-01\",\"$h\",\"x\"\n${"a".repeat(64)}\nnot-a-hash ${"b".repeat(65)}\n"
        assertEquals(2, Signatures.extract(csv.byteInputStream()).size)
        val zipBytes = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { z -> z.putNextEntry(ZipEntry("full.csv")); z.write(csv.toByteArray()); z.closeEntry() }
        }.toByteArray()
        val sigs = Signatures(LongArray(0)).merge(Signatures.extract(zipBytes.inputStream()))
        assertEquals(2, sigs.size)
        assertTrue(sigs.contains(sha(bad)))
        assertFalse(sigs.contains(sha("clean".toByteArray())))

        val f = File(tmp(), "sigs.bin"); sigs.save(f)
        val loaded = Signatures.load(f)
        assertTrue(loaded.contains(sha(bad)) && loaded.contains(sha(eicar.toByteArray())))
    }

    @Test fun heuristicsFlagDisguisesAndUsbWorms() {
        val usb = tmp()
        File(usb, "autorun.inf").writeText("[autorun]\nopen=virus.exe\n")
        File(usb, "photo.jpg.exe").writeBytes(byteArrayOf(0x4D, 0x5A, 0, 0))
        File(usb, "invoice.pdf").writeBytes(byteArrayOf(0x4D, 0x5A, 1, 2))
        File(usb, ".Photos").mkdirs()
        File(usb, "Photos.lnk").writeBytes(ByteArray(10))
        File(usb, "notes.txt").writeText("hello")
        File(usb, "report.docm").writeText("x")
        File(usb, "music.mp3").writeBytes(apkLikeZip())
        val r = scan(usb, removable = true)
        assertTrue("autorun_exec" in r["autorun.inf"]!!)
        assertTrue("double_extension" in r["photo.jpg.exe"]!!)
        assertTrue("disguised_exe" in r["invoice.pdf"]!!)
        assertTrue("shortcut_worm" in r["Photos.lnk"]!!)
        assertTrue("office_macro" in r["report.docm"]!!)
        assertTrue("disguised_apk" in r["music.mp3"]!!)
        assertFalse("notes.txt" in r)
    }

    @Test fun cleanInternalFolderHasNoFindingsAndSkipsQuarantine() {
        val root = tmp()
        File(root, "docs").mkdirs(); File(root, "docs/a.txt").writeText("hi")
        File(root, "Photos.lnk").writeBytes(ByteArray(4)) // not removable: fine
        File(root, Scanner.QUARANTINE_DIR).mkdirs(); File(root, "${Scanner.QUARANTINE_DIR}/x.quarantined").writeText(eicar)
        assertTrue(scan(root).isEmpty())
    }

    @Test fun apkPermissionRules() {
        val codes = Rules.checkApk(setOf("android.permission.SYSTEM_ALERT_WINDOW", "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS"), true, false).map { it.code }
        assertTrue("apk_accessibility_abuse" in codes && "apk_sms" in codes)
        assertTrue(Rules.checkApk(setOf("android.permission.INTERNET"), false, false).isEmpty())
    }

    @Test fun quarantineMovesAndRestores() {
        val root = tmp()
        val f = File(root, "bad.exe").apply { writeText("x") }
        val q = Quarantine(File(root, Scanner.QUARANTINE_DIR))
        val item = q.put(f, "known_malware")
        assertFalse(f.exists())
        assertEquals(1, q.list().size)
        assertTrue(q.restore(q.list().single()))
        assertTrue(f.exists())
        assertTrue(q.list().isEmpty())
        assertEquals(f.path, item.originalPath)
    }

    private fun apkLikeZip(): ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z ->
            listOf("AndroidManifest.xml", "classes.dex").forEach { z.putNextEntry(ZipEntry(it)); z.write(1); z.closeEntry() }
        }
    }.toByteArray()
}
