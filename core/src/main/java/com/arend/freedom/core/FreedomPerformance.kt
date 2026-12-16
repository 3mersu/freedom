package com.arend.freedom.core

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Freedom is often run on an older, secondary phone. "Lite mode" turns off animations and
 * other extras. It is on automatically on low-RAM devices; Freedom/config/lite = on|off overrides it.
 */
object FreedomPerformance {

    fun isLite(context: Context): Boolean = when (FreedomStorage.readConfig("lite")) {
        "on" -> true
        "off" -> false
        else -> isLowEnd(context)
    }

    fun setLite(mode: String?) {
        if (mode == null) runCatching { java.io.File(FreedomStorage.config, "lite").delete() }
        else FreedomStorage.writeConfig("lite", mode)
    }

    fun mode(): String = FreedomStorage.readConfig("lite") ?: "auto"

    fun isLowEnd(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return am.isLowRamDevice || info.totalMem < 3L * 1024 * 1024 * 1024 || am.memoryClass <= 192
    }

    /**
     * Decodes an image no larger than needed for the screen, so a 4000px photo used as a
     * wallpaper does not eat 50 MB of RAM on an old phone.
     */
    fun decodeSampled(path: String, maxWidth: Int, maxHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth && bounds.outHeight / (sample * 2) >= maxHeight) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565 // half the memory; wallpapers need no alpha
        })
    }
}
