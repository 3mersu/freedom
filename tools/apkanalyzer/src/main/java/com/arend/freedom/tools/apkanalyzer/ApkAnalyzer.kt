package com.arend.freedom.tools.apkanalyzer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.tools.apkanalyzer.Hashing.toHex
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/**
 * The native (Kotlin, no root, no Termux) static analysis. It copies the picked APK to the cache,
 * reads it with Android's own package parser plus a plain zip reader, and hands the raw material to
 * the pure analyzers in [Analysis.kt]. Everything here is offline.
 */
object ApkAnalyzer {
    /** Entries whose bytes are worth scanning for strings/URLs/secrets. */
    private fun scannable(name: String): Boolean =
        name == "AndroidManifest.xml" || name == "resources.arsc" ||
            (name.startsWith("classes") && name.endsWith(".dex")) ||
            name.startsWith("assets/") ||
            name.endsWith(".properties") || name.endsWith(".json") || name.endsWith(".txt") ||
            name.endsWith(".js") || name.endsWith(".html") || name.endsWith(".xml")

    private const val MAX_ENTRY_BYTES = 12_000_000          // per entry: skip giant blobs
    private const val MAX_STRINGS = 200_000                 // overall cap on collected strings

    /** Copies [uri] to a private cache file so Android and the zip reader can both open it by path. */
    fun copyToCache(context: Context, uri: Uri): File? = runCatching {
        val copy = File.createTempFile("analyzed", ".apk", context.cacheDir)
        context.contentResolver.openInputStream(uri)!!.use { input ->
            copy.outputStream().use { input.copyTo(it) }
        }
        copy
    }.getOrNull()

    /** Copies an installed app's base APK ([path]) into the cache, so we never touch the original. */
    fun copyPathToCache(context: Context, path: String): File? = runCatching {
        val copy = File.createTempFile("analyzed", ".apk", context.cacheDir)
        File(path).inputStream().use { input -> copy.outputStream().use { input.copyTo(it) } }
        copy
    }.getOrNull()

    /**
     * Writes the APK into the shared Freedom folder so the Termux backend can read it at the same
     * absolute path. Returns that path, or null when Freedom has no storage access yet.
     */
    fun shareForTermux(file: File, name: String): String? {
        if (!FreedomStorage.hasAccess()) return null
        val dir = File(FreedomStorage.home, "apkanalyzer").apply { mkdirs() }
        val safe = name.substringAfterLast('/').ifBlank { "app.apk" }.let { if (it.endsWith(".apk")) it else "$it.apk" }
        val dest = File(dir, safe)
        return runCatching { file.copyTo(dest, overwrite = true); dest.path }.getOrNull()
    }

    /** Where the Termux decompiler should drop its output, next to the shared APK. */
    fun termuxOutputDir(apkPath: String, suffix: String): String {
        val f = File(apkPath)
        return File(f.parentFile, f.nameWithoutExtension + suffix).path
    }

    fun analyze(context: Context, file: File, displayName: String): ApkReport? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, archiveFlags()) ?: return null
        val app = info.applicationInfo?.apply { sourceDir = file.path; publicSourceDir = file.path }

        val names = mutableListOf<String>()
        val strings = LinkedHashSet<String>()
        var fileCount = 0
        var dexCount = 0
        val metaInf = mutableListOf<String>()

        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                fileCount++
                names.add(e.name)
                if (e.name.startsWith("classes") && e.name.endsWith(".dex")) dexCount++
                if (e.name.startsWith("META-INF/")) metaInf.add(e.name)
                if (strings.size < MAX_STRINGS && scannable(e.name) && e.size in 1..MAX_ENTRY_BYTES) {
                    val bytes = zip.getInputStream(e).use { it.readBytes() }
                    for (s in Strings.extract(bytes)) {
                        strings.add(s)
                        if (strings.size >= MAX_STRINGS) break
                    }
                }
            }
        }

        val version = PackageInfoCompat.getLongVersionCode(info)
        return ApkReport(
            fileName = displayName,
            sizeBytes = file.length(),
            sha256 = sha256OfFile(file),
            packageName = info.packageName ?: "?",
            label = app?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() && it != info.packageName },
            versionName = info.versionName,
            versionCode = version,
            minSdk = app?.minSdkVersion ?: 0,
            targetSdk = app?.targetSdkVersion ?: 0,
            debuggable = app != null && (app.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            allowBackup = app != null && (app.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0,
            cleartextByDefault = (app?.targetSdkVersion ?: 0) < Build.VERSION_CODES.P,
            permissions = Permissions.classify(info.requestedPermissions?.toList().orEmpty()),
            exportedComponents = exported(info),
            signingSchemes = Signing.schemes(metaInf, readSigningBlockIds(file)),
            certificates = certificates(info),
            abis = Abi.group(names),
            fileCount = fileCount,
            dexCount = dexCount,
            urls = Findings.urls(strings),
            ips = Findings.ips(strings),
            secrets = Findings.secrets(strings),
        )
    }

    private fun archiveFlags(): Int {
        val base = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
        val signing = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        return base or signing
    }

    private fun exported(info: PackageInfo): List<Component> {
        fun pick(items: Array<out ComponentInfo>?, type: String) =
            items.orEmpty().filter { it.exported }.map { Component(type, it.name.substringAfterLast('.')) }
        return pick(info.activities, "Activity") + pick(info.services, "Service") +
            pick(info.receivers, "Receiver") + pick(info.providers, "Provider")
    }

    private fun certificates(info: PackageInfo): List<Certificate> {
        val signatures: Array<out Signature> = when {
            Build.VERSION.SDK_INT >= 28 -> info.signingInfo?.let {
                if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
            }.orEmpty()
            else -> @Suppress("DEPRECATION") info.signatures.orEmpty()
        }
        val cf = runCatching { CertificateFactory.getInstance("X.509") }.getOrNull() ?: return emptyList()
        return signatures.mapNotNull { sig ->
            runCatching {
                val cert = cf.generateCertificate(sig.toByteArray().inputStream()) as X509Certificate
                val fp = MessageDigest.getInstance("SHA-256").digest(cert.encoded).toHex()
                Certificate(subject = cert.subjectDN.name, sha256 = fp)
            }.getOrNull()
        }.distinctBy { it.sha256 }
    }

    private fun sha256OfFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    /**
     * Reads the IDs inside the APK Signing Block (v2/v3), or an empty list when there is none. The
     * block sits just before the zip central directory and ends with the magic "APK Sig Block 42".
     */
    private fun readSigningBlockIds(file: File): List<Long> = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val cdOffset = centralDirectoryOffset(raf) ?: return@use emptyList<Long>()
            if (cdOffset < 32) return@use emptyList<Long>()
            raf.seek(cdOffset - 16)
            val magic = ByteArray(16).also { raf.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "APK Sig Block 42") return@use emptyList<Long>()
            raf.seek(cdOffset - 24)
            val trailingSize = readLongLE(raf)
            val blockStart = cdOffset - trailingSize - 8
            if (blockStart < 0) return@use emptyList<Long>()
            val ids = mutableListOf<Long>()
            var pos = blockStart + 8
            val pairsEnd = cdOffset - 24
            while (pos + 12 <= pairsEnd) {
                raf.seek(pos)
                val pairLen = readLongLE(raf)
                if (pairLen < 4 || pos + 8 + pairLen > cdOffset) break
                val id = readIntLE(raf).toLong() and 0xFFFFFFFFL
                ids.add(id)
                pos += 8 + pairLen
            }
            ids
        }
    }.getOrDefault(emptyList())

    /** Finds the central-directory offset from the End Of Central Directory record. */
    private fun centralDirectoryOffset(raf: RandomAccessFile): Long? {
        val len = raf.length()
        val maxBack = minOf(len, 64L * 1024 + 22)
        val buf = ByteArray(maxBack.toInt())
        raf.seek(len - maxBack)
        raf.readFully(buf)
        // EOCD signature 0x06054b50, little-endian: 50 4b 05 06
        for (i in buf.size - 22 downTo 0) {
            if (buf[i] == 0x50.toByte() && buf[i + 1] == 0x4b.toByte() &&
                buf[i + 2] == 0x05.toByte() && buf[i + 3] == 0x06.toByte()
            ) {
                val off = i + 16
                return (buf[off].toLong() and 0xFF) or ((buf[off + 1].toLong() and 0xFF) shl 8) or
                    ((buf[off + 2].toLong() and 0xFF) shl 16) or ((buf[off + 3].toLong() and 0xFF) shl 24)
            }
        }
        return null
    }

    private fun readLongLE(raf: RandomAccessFile): Long {
        val b = ByteArray(8).also { raf.readFully(it) }
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[i].toLong() and 0xFF)
        return v
    }

    private fun readIntLE(raf: RandomAccessFile): Int {
        val b = ByteArray(4).also { raf.readFully(it) }
        return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or
            ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
    }
}
