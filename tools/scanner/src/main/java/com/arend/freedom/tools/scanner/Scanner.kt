package com.arend.freedom.tools.scanner

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** A file or folder to scan: a real path, or a document picked through Android's file picker. */
interface Node {
    val name: String
    /** Shown to the user and written in reports. */
    val path: String
    val isDirectory: Boolean
    val size: Long
    fun children(): List<Node>
    fun open(): InputStream
}

class FileNode(val file: File) : Node {
    override val name: String get() = file.name
    override val path: String get() = file.path
    override val isDirectory: Boolean get() = file.isDirectory
    override val size: Long get() = file.length()
    override fun children(): List<Node> = file.listFiles()?.map(::FileNode).orEmpty()
    override fun open(): InputStream = file.inputStream()
}

data class Detection(val node: Node, val findings: List<Finding>) {
    val severity: Severity get() = findings.minOf { it.severity } // HIGH is first in the enum
}

/** Totals while a scan runs. */
class ScanStats {
    @Volatile var files = 0
    @Volatile var bytes = 0L
    @Volatile var skipped = 0
    @Volatile var current = ""
}

/**
 * Walks a tree and checks every file against the known-malware hashes and [Rules].
 * Bounded for old phones: files over [maxHashBytes] are not hashed, Android's private
 * app folders and the quarantine are skipped.
 */
class Scanner(
    private val signatures: Signatures,
    private val onRemovable: Boolean,
    /** Optional APK analysis (needs Android's PackageManager); null in tests. */
    private val apkCheck: ((Node) -> List<Finding>)? = null,
    private val maxHashBytes: Long = 64L * 1024 * 1024,
    private val maxDepth: Int = 24,
) {
    @Volatile var cancelled = false
    val stats = ScanStats()

    fun scan(root: Node, onDetection: (Detection) -> Unit) = walk(root, 0, true, onDetection)

    private fun walk(dir: Node, depth: Int, isRoot: Boolean, onDetection: (Detection) -> Unit) {
        if (cancelled || depth > maxDepth) return
        val children = runCatching { dir.children() }.getOrDefault(emptyList()).sortedBy { it.name }
        val names = children.map { it.name }.toSet()
        for (child in children) {
            if (cancelled) return
            if (child.isDirectory) {
                if (skipDir(child, isRoot)) continue
                walk(child, depth + 1, false, onDetection)
            } else {
                runCatching { checkFile(child, isRoot, names) }
                    .onSuccess { if (it.isNotEmpty()) onDetection(Detection(child, it)) }
                    .onFailure { stats.skipped++ }
            }
        }
    }

    private fun skipDir(d: Node, parentIsRoot: Boolean): Boolean {
        val n = d.name
        return n == QUARANTINE_DIR || (n == "Android" && parentIsRoot) ||
            d.path.endsWith("/Android/data") || d.path.endsWith("/Android/obb")
    }

    /** All findings for one file. */
    fun checkFile(node: Node, atRoot: Boolean, siblings: Set<String>): List<Finding> {
        stats.current = node.path
        val size = node.size
        val lower = node.name.lowercase()
        val ext = lower.substringAfterLast('.', "")
        val headLimit = if (ext in setOf("doc", "dot", "xls", "xlt", "ppt", "pot")) 2 * 1024 * 1024 else 4096
        val findings = mutableListOf<Finding>()
        val head: ByteArray
        // One pass: hash the whole file and keep its first bytes.
        node.open().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val headBuf = ByteArray(minOf(headLimit.toLong(), size.coerceAtLeast(0)).toInt())
            var headLen = 0
            val buf = ByteArray(64 * 1024)
            var total = 0L
            val hash = size in 1..maxHashBytes
            while (true) {
                if (cancelled) return emptyList()
                val r = input.read(buf)
                if (r < 0) break
                if (headLen < headBuf.size) {
                    val n = minOf(r, headBuf.size - headLen)
                    System.arraycopy(buf, 0, headBuf, headLen, n)
                    headLen += n
                }
                total += r
                if (hash) md.update(buf, 0, r) else if (headLen >= headBuf.size) break
            }
            head = headBuf.copyOf(headLen)
            stats.bytes += total
            if (hash && signatures.contains(md.digest())) findings += Finding(Severity.HIGH, "known_malware")
        }
        val isZip = head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3
        val entries = if (isZip && size <= 512L * 1024 * 1024) zipNames(node) else emptyList()
        findings += Rules.check(FileFacts(node.name, size, head, atRoot && onRemovable, onRemovable, siblings, entries))
        if (ext == "apk" || "classes.dex" in entries) apkCheck?.let { findings += runCatching { it(node) }.getOrDefault(emptyList()) }
        stats.files++
        return findings.distinctBy { it.code }
    }

    private fun zipNames(node: Node): List<String> = runCatching {
        ZipInputStream(node.open()).use { z ->
            val names = mutableListOf<String>()
            while (names.size < 5000) { val e = z.nextEntry ?: break; names += e.name }
            names
        }
    }.getOrDefault(emptyList())

    companion object {
        const val QUARANTINE_DIR = ".freedom-quarantine"
    }
}
