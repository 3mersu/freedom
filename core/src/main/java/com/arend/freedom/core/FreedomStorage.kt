package com.arend.freedom.core

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/**
 * Shared Freedom folder in internal storage (/storage/emulated/0/Freedom).
 *
 * ```
 * Freedom/
 *   home/         terminal home (~)
 *   themes/       one folder per theme, each with theme.json
 *   wallpapers/   images; the launcher uses wallpapers/current.* if present
 *   config/       small text settings shared by every app
 * ```
 *
 * Everything here is plain files so users can customize Freedom with any file manager.
 */
object FreedomStorage {

    val root: File get() = File(Environment.getExternalStorageDirectory(), "Freedom")
    val home: File get() = File(root, "home")
    val themes: File get() = File(root, "themes")
    val wallpapers: File get() = File(root, "wallpapers")
    val config: File get() = File(root, "config")

    /** Set once per process by [FreedomInit]. */
    internal var appContext: Context? = null

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            // Android 7-10: the classic runtime storage permission.
            val ctx = appContext ?: return false
            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** Asks for storage access: "All files access" screen on Android 11+, the classic dialog before. */
    fun requestAccess(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { activity.startActivity(requestAccessIntent(activity)) }
        } else {
            activity.requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_CODE,
            )
        }
    }

    const val REQUEST_CODE = 0xF4EE

    /** Intent that opens the "All files access" screen for this app. */
    fun requestAccessIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }

    /** Creates the folder layout if we have access. Safe to call often. */
    fun ensureLayout(): Boolean {
        if (!hasAccess()) return false
        return listOf(root, home, themes, wallpapers, config).all { it.isDirectory || it.mkdirs() }
    }

    fun readConfig(key: String): String? =
        File(config, key).takeIf { it.isFile }?.readText()?.trim()

    fun writeConfig(key: String, value: String) {
        if (ensureLayout()) File(config, key).writeText(value)
    }

    /** Current wallpaper file chosen by the user, if any. */
    fun currentWallpaper(): File? {
        if (!hasAccess()) return null
        val name = readConfig("wallpaper")
        if (name != null) File(wallpapers, name).takeIf { it.isFile }?.let { return it }
        return wallpapers.listFiles { f -> f.name.startsWith("current.") }?.firstOrNull()
    }
}
