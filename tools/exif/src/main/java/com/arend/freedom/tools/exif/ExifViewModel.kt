package com.arend.freedom.tools.exif

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

data class PhotoFile(val name: String, val size: Long, val type: String?, val sha256: String)

/** [file] is null when the photo could not be opened; [report] when it is not a supported image. */
data class Photo(val file: PhotoFile?, val report: PhotoReport?, val preview: Bitmap?, val width: Int, val height: Int)

data class ExifState(
    val uris: List<Uri> = emptyList(),
    val index: Int = 0,
    val photo: Photo? = null,
    /** False when Android may be hiding the GPS position from this app. */
    val canSeeLocation: Boolean = true,
) {
    val loading: Boolean get() = uris.isNotEmpty() && photo == null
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

    /** Reads the current photo again, e.g. after the location permission was granted. */
    fun load() {
        val uri = _state.value.run { uris.getOrNull(index) } ?: return
        job?.cancel()
        _state.update { it.copy(photo = null, canSeeLocation = canSeeLocation()) }
        job = viewModelScope.launch {
            val photo = runInterruptible(Dispatchers.IO) { read(uri) }
            ensureActive()
            _state.update { it.copy(photo = photo) }
        }
    }

    private fun canSeeLocation() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        getApplication<Application>().checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    private fun read(uri: Uri): Photo {
        val file = attempt { describe(uri) }
        val report = if (file == null) null else attempt { openOriginal(uri).use { PhotoReport.read(it.buffered()) } }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (file != null) attempt { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        val preview = if (bounds.outWidth > 0) attempt { preview(uri, bounds) } else null
        return Photo(file, report, preview, bounds.outWidth, bounds.outHeight)
    }

    /** Photos come from anywhere and may be broken or hostile: a bad one must not close the app. */
    private fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: InterruptedException) {
        throw e // Another photo was chosen meanwhile.
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    /** The untouched file, with its GPS position, when Android lets us; otherwise what the picker gives. */
    private fun openOriginal(uri: Uri): InputStream {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canSeeLocation()) {
            attempt {
                val media = if (uri.authority == MediaStore.AUTHORITY) uri else MediaStore.getMediaUri(getApplication(), uri)
                media?.let { resolver.openInputStream(MediaStore.setRequireOriginal(it)) }
            }?.let { return it }
        }
        return checkNotNull(resolver.openInputStream(uri))
    }

    private fun describe(uri: Uri): PhotoFile {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        openOriginal(uri).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                size += n
            }
        }
        val name = attempt {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }
        return PhotoFile(
            name ?: uri.lastPathSegment.orEmpty(), size, attempt { resolver.getType(uri) },
            digest.digest().joinToString("") { "%02x".format(it) },
        )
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
    }
}
