package com.arend.freedom.tools.apkanalyzer

/**
 * Builds the commands the optional Termux backend runs to decompile an APK, kept pure (no Android)
 * so they are unit-tested. The native analysis ([ApkAnalyzer]) never unpacks code; Termux does the
 * heavy lifting with real reverse-engineering tools:
 *
 *  - **jadx** turns the APK's Dalvik bytecode back into readable **Java** — impossible in plain
 *    Kotlin on the phone.
 *  - **apktool** decodes the **real** AndroidManifest.xml and every resource, and disassembles the
 *    code to **smali**, exposing attributes the platform's own parser hides.
 *
 * The APK is written into the shared Freedom folder first (see [ApkAnalyzer.shareForTermux]) so
 * Termux can read it at the same absolute path.
 */
object Decompiler {
    enum class Tool(val pkg: String, val binary: String) {
        JADX("jadx", "jadx"),
        APKTOOL("apktool", "apktool"),
    }

    /** jadx → Java. Output and a log go under [outDir]; the summary counts the .java files. */
    fun jadxCommand(apkPath: String, outDir: String): String {
        val out = q(outDir)
        val apk = q(apkPath)
        return buildString {
            append("out=$out; apk=$apk; ")
            append("""rm -rf "${'$'}out"; mkdir -p "${'$'}out"; """)
            append("""jadx --no-debug-info -d "${'$'}out" "${'$'}apk" > "${'$'}out/jadx.log" 2>&1 || true; """)
            append("""echo "== jadx =="; """)
            append("""echo "Java files: ${'$'}(find "${'$'}out" -name '*.java' 2>/dev/null | wc -l)"; """)
            append("""echo "Output folder: ${'$'}out"; """)
            append("""echo "-- jadx log (tail) --"; tail -n 25 "${'$'}out/jadx.log" 2>/dev/null""")
        }
    }

    /** apktool → smali + decoded resources. The summary shows the real decoded manifest. */
    fun apktoolCommand(apkPath: String, outDir: String): String {
        val out = q(outDir)
        val apk = q(apkPath)
        return buildString {
            append("out=$out; apk=$apk; ")
            append("""rm -rf "${'$'}out"; mkdir -p "${'$'}(dirname "${'$'}out")"; """)
            append("""apktool d -f -o "${'$'}out" "${'$'}apk" > "${'$'}out.log" 2>&1 || cat "${'$'}out.log"; """)
            append("""echo "== apktool =="; """)
            append("""echo "Smali files: ${'$'}(find "${'$'}out" -name '*.smali' 2>/dev/null | wc -l)"; """)
            append("""echo "Output folder: ${'$'}out"; """)
            append("""echo "-- AndroidManifest.xml --"; sed -n '1,80p' "${'$'}out/AndroidManifest.xml" 2>/dev/null""")
        }
    }

    /** `diff -rq` between two already-decoded folders; capped so a huge diff can't flood the screen. */
    fun diffCommand(dirA: String, dirB: String): String =
        """echo "== diff =="; diff -rq ${q(dirA)} ${q(dirB)} 2>/dev/null | head -n 200; echo "-- end of diff --""""

    /**
     * Decodes both APKs with apktool and diffs the two trees — the changed smali and resources
     * between two versions — all in one Termux run so it is a single foreground task.
     */
    fun diffApksCommand(apkA: String, apkB: String, dirA: String, dirB: String): String {
        val a = q(apkA); val b = q(apkB); val da = q(dirA); val db = q(dirB)
        return buildString {
            append("da=$da; db=$db; ")
            append("""rm -rf "${'$'}da" "${'$'}db"; """)
            append("""apktool d -f -o "${'$'}da" $a > /dev/null 2>&1 || true; """)
            append("""apktool d -f -o "${'$'}db" $b > /dev/null 2>&1 || true; """)
            append("""echo "== diff =="; diff -rq "${'$'}da" "${'$'}db" 2>/dev/null | head -n 300; echo "-- end of diff --"""")
        }
    }

    /** Single-quotes a value for bash (wraps and escapes embedded quotes). */
    private fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
