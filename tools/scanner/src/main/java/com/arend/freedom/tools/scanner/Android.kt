package com.arend.freedom.tools.scanner

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** A folder picked with Android's file picker (works on any drive, any Android version). */
class DocNode(
    private val cr: ContentResolver,
    private val tree: Uri,
    val docId: String,
    override val name: String,
    private val mime: String,
    override val size: Long,
    override val path: String,
) : Node {
    override val isDirectory: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    override fun children(): List<Node> {
        val list = mutableListOf<Node>()
        val q = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        cr.query(
            q,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(1) ?: continue
                list += DocNode(cr, tree, c.getString(0), n, c.getString(2).orEmpty(), if (c.isNull(3)) 0 else c.getLong(3), "$path/$n")
            }
        }
        return list
    }

    override fun open(): InputStream = cr.openInputStream(uri) ?: error("cannot open $name")

    fun delete(): Boolean = runCatching { DocumentsContract.deleteDocument(cr, uri) }.getOrDefault(false)

    companion object {
        fun root(cr: ContentResolver, tree: Uri, label: String): DocNode {
            val id = DocumentsContract.getTreeDocumentId(tree)
            return DocNode(cr, tree, id, label, DocumentsContract.Document.MIME_TYPE_DIR, 0, label)
        }

        /** Folders on SD cards and USB drives have ids like "1A2B-3C4D:…"; internal ones "primary:…". */
        fun isRemovable(tree: Uri): Boolean =
            tree.authority == "com.android.externalstorage.documents" &&
                !DocumentsContract.getTreeDocumentId(tree).startsWith("primary")
    }
}

/** Something the user can scan. */
data class Target(val label: String, val removable: Boolean, val root: () -> Node)

object Targets {
    /** Internal storage plus every mounted SD card / USB drive Android exposes. */
    fun list(context: Context, internalLabel: String): List<Target> {
        val out = mutableListOf(Target(internalLabel, false) { FileNode(Environment.getExternalStorageDirectory()) })
        val sm = context.getSystemService(StorageManager::class.java)
        val volumes = runCatching { sm.storageVolumes }.getOrDefault(emptyList())
        File("/storage").listFiles().orEmpty()
            .filter { it.name != "emulated" && it.name != "self" && it.isDirectory && it.canRead() }
            .forEach { dir ->
                val label = volumes.firstOrNull { it.uuid == dir.name }?.getDescription(context) ?: dir.name
                out += Target(label, true) { FileNode(dir) }
            }
        return out
    }
}

/** Reads an APK's permissions with Android's own parser and applies [Rules.checkApk]. */
class ApkInspector(private val context: Context) {
    fun inspect(node: Node): List<Finding> {
        val file = when (node) {
            is FileNode -> node.file
            else -> {
                if (node.size > 150L * 1024 * 1024) return emptyList()
                File(context.cacheDir, "inspect.apk").also { f -> node.open().use { i -> f.outputStream().use { i.copyTo(it) } } }
            }
        }
        try {
            @Suppress("DEPRECATION")
            val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
            val info = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: return emptyList()
            val perms = info.requestedPermissions?.toSet().orEmpty()
            val accessibility = info.services.orEmpty().any { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }
            val admin = info.receivers.orEmpty().any { it.permission == "android.permission.BIND_DEVICE_ADMIN" }
            return Rules.checkApk(perms, accessibility, admin)
        } finally {
            if (node !is FileNode) file.delete()
        }
    }
}

/** Downloads signature lists and merges them into the app's private database. */
object SignatureUpdater {
    fun malwareBazaarRecent(key: String) = "https://mb-api.abuse.ch/v2/files/exports/${key.trim()}/recent.csv"

    fun download(url: String): LongArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 120_000
            setRequestProperty("User-Agent", "FreedomScan/1 (Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return conn.inputStream.use(Signatures::extract)
        } finally {
            conn.disconnect()
        }
    }

    /** Lists the user dropped in Freedom/scanner/signatures (.txt, .csv or .zip). */
    fun localLists(dir: File): LongArray =
        dir.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("txt", "csv", "zip") }.orEmpty()
            .map { f -> runCatching { f.inputStream().use(Signatures::extract) }.getOrDefault(LongArray(0)) }
            .fold(LongArray(0)) { acc, a -> acc + a }
}
