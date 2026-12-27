package com.arend.freedom.tools.exif

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

data class FileDetails(
    val name: String,
    val size: Long,
    /** What the app that gave the file says it is. */
    val type: String?,
    /** What the content says it is, or null when it is not a known format. */
    val kind: FileKind?,
    /** Milliseconds, or null when unknown. */
    val modified: Long?,
    val md5: String,
    val sha1: String,
    val sha256: String,
) {
    val disguised: Boolean get() = FileKind.disguised(name, kind)
    val tooLarge: Boolean get() = kind == FileKind.PDF && size > PdfReader.MAX_SIZE
}

/** [file] is null when the file could not be opened; [report] when its format has nothing else to read. */
data class Examined(
    val file: FileDetails?, val report: FileReport?, val preview: Bitmap?, val width: Int, val height: Int,
    /** False when the GPS position may have been removed before the file got here. */
    val untouched: Boolean = false,
)

data class ExifState(
    val uris: List<Uri> = emptyList(),
    val index: Int = 0,
    val examined: Examined? = null,
    /** False when Android may be hiding the GPS position from this app. */
    val canSeeLocation: Boolean = true,
) {
    val loading: Boolean get() = uris.isNotEmpty() && examined == null
}

class ExifViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(ExifState())
    val state = _state.asStateFlow()

    private val resolver = app.contentResolver
    private var job: Job? = null

    fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.value = ExifState(uris)
        load()
    }

    fun show(index: Int) {
        if (index !in _state.value.uris.indices) return
        _state.update { it.copy(index = index) }
        load()
    }

    /** Reads the current file again, e.g. after the location permission was granted. */
    fun load() {
        val uri = _state.value.run { uris.getOrNull(index) } ?: return
        job?.cancel()
        _state.update { it.copy(examined = null, canSeeLocation = canSeeLocation()) }
        job = viewModelScope.launch {
            val examined = runInterruptible(Dispatchers.IO) { read(uri) }
            ensureActive()
            _state.update { it.copy(examined = examined) }
        }
    }

    private fun canSeeLocation() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        getApplication<Application>().checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    private fun read(uri: Uri): Examined {
        val file = attempt { describe(uri) } ?: return Examined(null, null, null, 0, 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        attempt { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        val preview = if (bounds.outWidth > 0) attempt { preview(uri, bounds) } else null
        return Examined(file, report(uri, file), preview, bounds.outWidth, bounds.outHeight, untouched(uri))
    }

    private fun report(uri: Uri, file: FileDetails): FileReport? = when (file.kind?.reader) {
        Reader.PHOTO -> photo(uri, file.size)
        Reader.MEDIA -> {
            val media = attempt { openOriginal(uri).use(MediaReader::read) }
            val tags = photo(uri, file.size)
            if (media != null && tags != null) media + tags else media ?: tags
        }
        Reader.PDF -> if (file.tooLarge) null else attempt { PdfReader.read(openOriginal(uri).use { it.createInputStream().readBytes() }) }
        Reader.ZIP -> attempt { openOriginal(uri).use { ZipReader.read(it.createInputStream().buffered()) } }
        // Some photo formats have no known signature (e.g. a few RAW ones).
        null -> photo(uri, file.size)
        Reader.NONE -> null
    }

    private fun photo(uri: Uri, size: Long): FileReport? = attempt {
        openOriginal(uri).use {
            val input = it.createInputStream()
            if (size <= MAX_IN_MEMORY) PhotoReader.read(input.readBytes()) else PhotoReader.read(input.buffered())
        }
    }

    /** Files come from anywhere and may be broken or hostile: a bad one must not close the app. */
    private fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: InterruptedException) {
        throw e // Another file was chosen meanwhile.
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    /** The untouched file, with its GPS position, when Android lets us; otherwise what the picker gives. */
    private fun openOriginal(uri: Uri): AssetFileDescriptor =
        original(uri) ?: checkNotNull(resolver.openAssetFileDescriptor(uri, "r"))

    private fun original(uri: Uri): AssetFileDescriptor? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !canSeeLocation()) return null
        return attempt {
            val media = if (uri.authority == MediaStore.AUTHORITY) uri else MediaStore.getMediaUri(getApplication(), uri)
            media?.let { resolver.openAssetFileDescriptor(MediaStore.setRequireOriginal(it), "r") }
        }
    }

    private fun untouched(uri: Uri): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || original(uri)?.use { true } == true

    private fun describe(uri: Uri): FileDetails {
        val digests = listOf("MD5", "SHA-1", "SHA-256").map(MessageDigest::getInstance)
        val head = ByteArrayOutputStream()
        var size = 0L
        openOriginal(uri).use { source ->
            val input = source.createInputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                val n = input.read(buffer)
                if (n < 0) break
                digests.forEach { it.update(buffer, 0, n) }
                if (head.size() < FileKind.HEAD) head.write(buffer, 0, minOf(n, FileKind.HEAD - head.size()))
                size += n
            }
        }
        val (md5, sha1, sha256) = digests.map { d -> d.digest().joinToString("") { "%02x".format(it) } }
        return FileDetails(
            name = column(uri, OpenableColumns.DISPLAY_NAME) { getString(it) } ?: uri.lastPathSegment.orEmpty(),
            size = size,
            type = attempt { resolver.getType(uri) },
            kind = FileKind.detect(head.toByteArray()),
            modified = (
                column(uri, DocumentsContract.Document.COLUMN_LAST_MODIFIED) { getLong(it) }
                    ?: column(uri, MediaStore.MediaColumns.DATE_MODIFIED) { getLong(it) * 1000 }
                )?.takeIf { it > 0 },
            md5 = md5, sha1 = sha1, sha256 = sha256,
        )
    }

    /** One value about the file; each app that gives files knows different columns. */
    private fun <T> column(uri: Uri, name: String, read: Cursor.(Int) -> T?): T? = attempt {
        resolver.query(uri, arrayOf(name), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(name)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.read(index) else null
        }
    }

    private fun preview(uri: Uri, bounds: BitmapFactory.Options): Bitmap? {
        val sample = (maxOf(bounds.outWidth, bounds.outHeight) / PREVIEW_PX).coerceAtLeast(1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Also turns the photo upright, following its orientation tag.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, _, _ ->
                decoder.setTargetSampleSize(sample)
            }
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private companion object {
        const val PREVIEW_PX = 800
        const val MAX_IN_MEMORY = 64L * 1024 * 1024
    }
}
