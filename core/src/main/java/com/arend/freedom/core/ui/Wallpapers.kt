package com.arend.freedom.core.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.arend.freedom.core.theme.FreedomColors

/**
 * Freedom's default wallpapers. They ship as compressed images bundled in the app
 * (core/assets/wallpapers), so they render without any storage permission and are the
 * same on every device. Stored in config as "builtin:<id>".
 */
object BuiltinWallpapers {
    const val PREFIX = "builtin:"

    /** The default set — one per theme accent. The eagle is Freedom's default face. */
    val ids = listOf(
        "eagle-cyan", "circuit-blue", "grid-green", "code-red", "waves-amber", "lines-violet", "rings-mono",
    )
    const val DEFAULT = "eagle-cyan"

    /** "builtin:grid-green" → "grid-green"; null when the value is not a built-in wallpaper. */
    fun idOf(configValue: String?): String? =
        configValue?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf { it in ids }

    fun assetPath(id: String) = "wallpapers/freedom-$id.webp"
}

/**
 * Draws a built-in wallpaper from the bundled image. [targetHeightPx] lets callers decode a
 * smaller bitmap for thumbnails (0 = full size, for the home screen).
 */
@Composable
fun BuiltinWallpaper(id: String, c: FreedomColors, modifier: Modifier = Modifier, targetHeightPx: Int = 0) {
    val context = LocalContext.current
    val bitmap = remember(id, targetHeightPx) {
        decodeAsset(context, BuiltinWallpapers.assetPath(id), targetHeightPx)
            ?: decodeAsset(context, BuiltinWallpapers.assetPath(BuiltinWallpapers.DEFAULT), targetHeightPx)
    }
    Box(modifier.fillMaxSize().background(c.background)) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Decodes a bundled image, sampling down when [targetHeightPx] > 0 to save memory. */
private fun decodeAsset(context: Context, path: String, targetHeightPx: Int): ImageBitmap? = runCatching {
    val assets = context.assets
    val bitmap = if (targetHeightPx <= 0) {
        assets.open(path).use { BitmapFactory.decodeStream(it) }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= targetHeightPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
    }
    bitmap?.asImageBitmap()
}.getOrNull()
