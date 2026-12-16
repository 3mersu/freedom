package com.arend.freedom.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Lets Freedom apps that have no storage access read and save shared settings through the
 * launcher (which has it). Declared only in the launcher's manifest and protected by a
 * signature permission, so only apps signed with the Freedom key can use it.
 */
class FreedomConfigProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val out = Bundle()
        when (method) {
            ConfigBridge.M_PING -> out.putBoolean("ok", FreedomStorage.hasAccess())
            ConfigBridge.M_GET -> out.putString("value", arg?.let(FreedomStorage::readConfigDirect))
            ConfigBridge.M_PUT -> out.putBoolean(
                "ok",
                arg != null && FreedomStorage.writeConfigDirect(arg, extras?.getString("value").orEmpty()),
            )
            ConfigBridge.M_THEMES -> out.putStringArrayList("names", ArrayList(FreedomStorage.customThemesDirect()))
            ConfigBridge.M_THEME -> out.putString("value", arg?.let(FreedomStorage::themeJsonDirect))
            else -> return null
        }
        return out
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/** Client side of [FreedomConfigProvider]. Every call is safe: failures return null/false. */
internal object ConfigBridge {
    const val AUTHORITY = "com.arend.freedom.config"
    const val M_PING = "ping"
    const val M_GET = "get"
    const val M_PUT = "put"
    const val M_THEMES = "themes"
    const val M_THEME = "theme"

    private val uri = Uri.parse("content://$AUTHORITY")

    private fun call(method: String, arg: String?, extras: Bundle? = null): Bundle? {
        val ctx = FreedomStorage.appContext ?: return null
        if (ctx.packageName == FreedomContract.PKG_LAUNCHER) return null // never call ourselves
        return runCatching { ctx.contentResolver.call(uri, method, arg, extras) }.getOrNull()
    }

    fun available(): Boolean = call(M_PING, null)?.getBoolean("ok") == true
    fun get(key: String): String? = call(M_GET, key)?.getString("value")
    fun put(key: String, value: String): Boolean =
        call(M_PUT, key, Bundle().apply { putString("value", value) })?.getBoolean("ok") == true
    fun themes(): List<String> = call(M_THEMES, null)?.getStringArrayList("names").orEmpty()
    fun theme(name: String): String? = call(M_THEME, name)?.getString("value")
}
