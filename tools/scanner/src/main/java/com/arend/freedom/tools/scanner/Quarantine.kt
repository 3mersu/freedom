package com.arend.freedom.tools.scanner

import org.json.JSONObject
import java.io.File

/**
 * Moves a flagged file to Freedom/.freedom-quarantine, renamed so nothing opens or runs it by
 * accident, with a small .json note of where it came from so it can be put back.
 */
class Quarantine(val dir: File) {

    class Item(val file: File, val originalPath: String, val reasons: String)

    fun put(file: File, reasons: String): Item {
        dir.mkdirs()
        val target = File(dir, "${System.currentTimeMillis()}-${file.name}.quarantined")
        if (!file.renameTo(target)) {
            file.copyTo(target, overwrite = false)
            if (!file.delete()) { target.delete(); error("cannot move ${file.path}") }
        }
        File(target.path + ".json").writeText(JSONObject().put("path", file.path).put("reasons", reasons).toString())
        return Item(target, file.path, reasons)
    }

    fun list(): List<Item> = dir.listFiles { f -> f.name.endsWith(".quarantined") }.orEmpty()
        .sortedByDescending { it.lastModified() }
        .map { f ->
            val meta = runCatching { JSONObject(File(f.path + ".json").readText()) }.getOrNull()
            Item(f, meta?.optString("path").orEmpty(), meta?.optString("reasons").orEmpty())
        }

    /** Puts a file back where it was; false if something is already there. */
    fun restore(item: Item): Boolean {
        val original = File(item.originalPath)
        if (item.originalPath.isBlank() || original.exists()) return false
        original.parentFile?.mkdirs()
        val ok = item.file.renameTo(original) || runCatching { item.file.copyTo(original); item.file.delete() }.getOrDefault(false)
        if (ok) File(item.file.path + ".json").delete()
        return ok
    }

    fun delete(item: Item): Boolean {
        File(item.file.path + ".json").delete()
        return item.file.delete()
    }
}
