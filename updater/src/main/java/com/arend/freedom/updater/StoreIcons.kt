package com.arend.freedom.updater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import com.arend.freedom.core.Catalog
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** App icons: the installed app's own, or the catalog's PNG (kept in the cache for a week). */
object StoreIcons {
    private const val MAX_BYTES = 1024 * 1024
    private const val SIZE = 192
    private const val WEEK = 7L * 24 * 60 * 60 * 1000
    private val memory = LruCache<String, Bitmap>(80)

    /** Call from a background thread. Null when there is no usable icon. */
    fun load(context: Context, packageName: String, version: Long?, url: String?): Bitmap? {
        val key = if (version != null) "$packageName:$version" else url ?: return null
        memory.get(key)?.let { return it }
        val bitmap = runCatching {
            if (version != null) installed(context, packageName) else remote(context, key)
        }.getOrNull()
        return bitmap?.also { memory.put(key, it) }
    }

    private fun installed(context: Context, packageName: String): Bitmap {
        val icon = context.packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, SIZE, SIZE)
        icon.draw(Canvas(bitmap))
        return bitmap
    }

    private fun remote(context: Context, url: String): Bitmap? {
        val file = File(context.cacheDir, "icon-${url.hashCode().toUInt()}.png")
        val bytes = if (file.isFile && System.currentTimeMillis() - file.lastModified() < WEEK) file.readBytes()
        else {
            val conn = Catalog.get(url)
            val fresh = try { conn.inputStream.use { it.readAtMost(MAX_BYTES) } } finally { conn.disconnect() }
            fresh?.also { file.writeBytes(it) } ?: return null
        }
        // Read the size first: a small file can hold a huge picture.
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > SIZE * 2) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun InputStream.readAtMost(max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > max) return null
        }
    }
}
