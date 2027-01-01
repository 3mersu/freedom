package com.arend.freedom.tools.apkanalyzer

import org.junit.Assert.assertTrue
import org.junit.Test

class DecompilerTest {

    @Test fun jadxCommandRunsJadxAndQuotesPaths() {
        val cmd = Decompiler.jadxCommand("/sdcard/Freedom/home/apkanalyzer/my app.apk", "/sdcard/out dir")
        assertTrue(cmd.contains("jadx --no-debug-info"))
        assertTrue(cmd.contains("'/sdcard/Freedom/home/apkanalyzer/my app.apk'"))
        assertTrue(cmd.contains("'/sdcard/out dir'"))
        assertTrue(cmd.contains("Java files:"))
    }

    @Test fun apktoolCommandDecodesAndShowsManifest() {
        val cmd = Decompiler.apktoolCommand("/sdcard/a.apk", "/sdcard/a-apktool")
        assertTrue(cmd.contains("apktool d -f -o"))
        assertTrue(cmd.contains("AndroidManifest.xml"))
        assertTrue(cmd.contains("Smali files:"))
    }

    @Test fun diffApksCommandDecodesBothAndDiffs() {
        val cmd = Decompiler.diffApksCommand("/a.apk", "/b.apk", "/a-out", "/b-out")
        assertTrue(cmd.contains("apktool d -f -o"))
        assertTrue(cmd.contains("diff -rq"))
        assertTrue(cmd.contains("'/a.apk'"))
        assertTrue(cmd.contains("'/b.apk'"))
    }

    @Test fun singleQuotesInPathsAreEscaped() {
        // A quote in the path must be escaped so it cannot break out of the bash quoting.
        val cmd = Decompiler.apktoolCommand("/it's.apk", "/out")
        assertTrue(cmd.contains("""'/it'\''s.apk'"""))
    }
}
