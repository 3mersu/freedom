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
 *   Desktop/      files and folders shown on the launcher's desktop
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
    /** The desktop lives inside home (Freedom/home/Desktop), next to the terminal's files. */
    val desktop: File get() = File(home, "Desktop")
    val themes: File get() = File(root, "themes")
    val wallpapers: File get() = File(root, "wallpapers")
    val config: File get() = File(root, "config")
    val webapps: File get() = File(root, "webapps")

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
        return runCatching { listOf(root, home, desktop, themes, wallpapers, config, webapps).all { it.isDirectory || it.mkdirs() } }
            .getOrDefault(false)
    }

    /**
     * One-time move of the desktop from the old place (Freedom/Desktop) to the new one
     * (Freedom/home/Desktop). Existing files in the new place are kept. Safe to call often.
     */
    fun migrateDesktop() {
        if (!hasAccess()) return
        val old = File(root, "Desktop")
        if (!old.isDirectory || old.canonicalFile == desktop.canonicalFile) return
        runCatching {
            desktop.mkdirs()
            old.listFiles()?.forEach { src ->
                val dst = File(desktop, src.name)
                if (!dst.exists()) {
                    if (!src.renameTo(dst)) { src.copyRecursively(dst, overwrite = false); src.deleteRecursively() }
                }
            }
            if (old.listFiles()?.isEmpty() != false) old.delete()
        }
    }

    /**
     * Reads a shared setting. Never throws. Apps without storage access read it through the
     * Freedom launcher (see [FreedomConfigProvider]), so only the launcher needs that permission.
     */
    fun readConfig(key: String): String? =
        if (hasAccess()) readConfigDirect(key) else ConfigBridge.get(key)

    /** Writes a shared setting. Returns false (and never throws) when it could not be saved. */
    fun writeConfig(key: String, value: String): Boolean =
        if (hasAccess()) writeConfigDirect(key, value) else ConfigBridge.put(key, value)

    /** True when shared settings can be read and saved, directly or through the launcher. */
    fun canUseConfig(): Boolean = hasAccess() || ConfigBridge.available()

    internal fun readConfigDirect(key: String): String? {
        if (!isSafeName(key)) return null
        return runCatching { File(config, key).takeIf { it.isFile }?.readText()?.trim() }.getOrNull()
    }

    internal fun writeConfigDirect(key: String, value: String): Boolean =
        isSafeName(key) && ensureLayout() && runCatching { File(config, key).writeText(value) }.isSuccess

    /** Custom theme names (folders with theme.json) and their JSON, directly or via the launcher. */
    fun customThemes(): List<String> =
        if (hasAccess()) customThemesDirect() else ConfigBridge.themes()

    fun themeJson(name: String): String? =
        if (hasAccess()) themeJsonDirect(name) else ConfigBridge.theme(name)

    internal fun customThemesDirect(): List<String> = runCatching {
        themes.listFiles { f -> File(f, "theme.json").isFile }?.map { it.name }.orEmpty()
    }.getOrDefault(emptyList())

    internal fun themeJsonDirect(name: String): String? {
        if (!isSafeName(name)) return null
        return runCatching { File(themes, "$name/theme.json").takeIf { it.isFile }?.readText() }.getOrNull()
    }

    /** Keys and theme names are plain file names: no path tricks through the bridge. */
    internal fun isSafeName(n: String) =
        n.isNotBlank() && n.length <= 64 && n != "." && n != ".." && n.all { it.isLetterOrDigit() || it in "._-" }

    /** Current wallpaper file chosen by the user, if any. */
    fun currentWallpaper(): File? {
        if (!hasAccess()) return null
        return runCatching {
            readConfig("wallpaper")?.takeIf { !it.startsWith("builtin:") }
                ?.let { name -> File(wallpapers, name).takeIf { it.isFile } }
                ?: wallpapers.listFiles { f -> f.name.startsWith("current.") }?.firstOrNull()
        }.getOrNull()
    }
}
