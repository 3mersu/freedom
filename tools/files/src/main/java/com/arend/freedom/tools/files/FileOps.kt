package com.arend.freedom.tools.files

import java.io.File
import java.text.DecimalFormat

/** File operations without Android dependencies (unit-tested). */
object FileOps {

    fun list(dir: File, showHidden: Boolean): List<File> =
        (dir.listFiles()?.toList() ?: emptyList())
            .filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))

    /** A file name is valid when it is non-blank, not "." or "..", and has no slash or NUL. */
    fun isValidName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\u0000' !in name

    /** "a.txt" in a folder that already has it becomes "a (1).txt", "a (2).txt"… */
    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if ('.' in name && !name.startsWith(".")) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (f.exists()) f = File(dir, "$base (${i++})$ext")
        return f
    }

    /** True when [child] is [parent] or inside it (copying a folder into itself must be refused). */
    fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath
        val p = parent.canonicalPath
        return c == p || c.startsWith("$p/")
    }

    fun copy(src: File, destDir: File): File {
        require(!(src.isDirectory && isInside(destDir, src))) { "cannot copy a folder into itself" }
        val target = uniqueTarget(destDir, src.name)
        if (src.isDirectory) src.copyRecursively(target) else src.copyTo(target)
        return target
    }

    fun move(src: File, destDir: File): File {
        require(!(src.isDirectory && isInside(destDir, src))) { "cannot move a folder into itself" }
        if (src.parentFile?.canonicalPath == destDir.canonicalPath) return src
        val target = uniqueTarget(destDir, src.name)
        if (!src.renameTo(target)) {
            if (src.isDirectory) src.copyRecursively(target) else src.copyTo(target)
            src.deleteRecursively()
        }
        return target
    }

    fun rename(src: File, newName: String): File {
        require(isValidName(newName)) { "invalid name" }
        val target = File(src.parentFile, newName)
        require(!target.exists()) { "exists" }
        check(src.renameTo(target)) { "rename failed" }
        return target
    }

    fun delete(f: File): Boolean = if (f.isDirectory) f.deleteRecursively() else f.delete()

    fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var v = bytes / 1024.0
        var u = 0
        while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
        return DecimalFormat("#,##0.#").format(v) + " " + units[u]
    }

    private val textExtensions = setOf(
        "txt", "md", "log", "csv", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "sh",
        "c", "h", "cpp", "yml", "yaml", "ini", "conf", "cfg", "properties", "toml", "sql", "lst",
    )

    fun isText(f: File): Boolean = f.extension.lowercase() in textExtensions || (f.extension.isEmpty() && f.length() < 64 * 1024)
}
