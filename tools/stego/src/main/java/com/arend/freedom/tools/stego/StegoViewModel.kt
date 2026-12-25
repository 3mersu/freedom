package com.arend.freedom.tools.stego

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A chosen file. [capacity] is how much it can hide, in bytes. */
data class CarrierFile(val uri: Uri, val name: String, val audio: Boolean, val capacity: Int, val preview: Bitmap?)

data class SecretFile(val uri: Uri, val name: String, val size: Long?)

/** A finished carrier, waiting in the cache to be saved. */
data class HiddenResult(val file: File, val name: String, val audio: Boolean)

/** [text] is set when the secret is readable text. */
class Revealed(val secret: Secret, val text: String?)

data class StegoState(
    val extracting: Boolean = false,
    val carrier: CarrierFile? = null,
    val secretFile: SecretFile? = null,
    val working: Boolean = false,
    val hidden: HiddenResult? = null,
    val revealed: Revealed? = null,
    val saved: Boolean = false,
    val error: StegoException? = null,
)

class StegoViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(StegoState())
    val state = _state.asStateFlow()

    private val resolver = app.contentResolver
    private val output = File(app.cacheDir, "stego-result")

    init {
        output.delete()
    }

    override fun onCleared() {
        output.delete()
    }

    fun setExtracting(extracting: Boolean) {
        if (!_state.value.working) _state.update { it.copy(extracting = extracting).withoutResult() }
    }

    /** Inputs changed, so what is on screen no longer matches them. */
    fun clearResult() = _state.update { it.withoutResult() }

    private fun StegoState.withoutResult() = copy(hidden = null, revealed = null, saved = false, error = null)

    fun openCarrier(uri: Uri?) {
        if (uri == null) return
        work({ copy(carrier = null) }) {
            val audio = Carrier.isWav(header(uri))
            val file = if (audio) {
                CarrierFile(uri, displayName(uri), true, Stego.capacity(readWav(uri).slots), null)
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw StegoException(Problem.UNSUPPORTED)
                val sample = (maxOf(bounds.outWidth, bounds.outHeight) / PREVIEW_PX).coerceAtLeast(1)
                val slots = PngCarrier.slots(bounds.outWidth, bounds.outHeight)
                CarrierFile(uri, displayName(uri), false, Stego.capacity(slots), decode(uri, sample))
            }
            ({ copy(carrier = file) })
        }
    }

    fun openSecret(uri: Uri?) {
        if (uri == null) return
        work({ copy(secretFile = null) }) {
            val size = query(uri, OpenableColumns.SIZE)?.toLongOrNull()
            val file = SecretFile(uri, displayName(uri), size)
            ({ copy(secretFile = file) })
        }
    }

    /** Hides [message], or the chosen file when it is null. */
    fun hide(message: String?, password: String) {
        val now = _state.value
        val target = now.carrier ?: return
        val source = now.secretFile
        if (message == null && source == null) return
        work {
            val secret = if (message != null) Secret(null, message.toByteArray()) else Secret(source!!.name, readSecret(source.uri))
            val carrier = if (target.audio) readWav(target.uri) else pixels(decode(target.uri, 1))
            Stego.hide(carrier, password, secret)
            try {
                output.outputStream().use(carrier::write)
            } catch (e: java.io.IOException) {
                output.delete()
                throw StegoException(Problem.SAVE_FAILED)
            }
            val name = target.name.substringBeforeLast('.').ifBlank { "freedom" } + if (target.audio) ".wav" else ".png"
            ({ copy(hidden = HiddenResult(output, name, target.audio)) })
        }
    }

    fun reveal(password: String) {
        val source = _state.value.carrier ?: return
        work {
            val carrier = when {
                source.audio -> readWav(source.uri)
                Carrier.isPng(header(source.uri)) -> open(source.uri).buffered().use(PngCarrier::read)
                else -> throw StegoException(Problem.NOT_LOSSLESS)
            }
            val secret = Stego.reveal(carrier, password)
            ({ copy(revealed = Revealed(secret, readableText(secret))) })
        }
    }

    /** Saves whatever is on screen: the finished carrier or the extracted secret. */
    fun save(to: Uri?) {
        val now = _state.value
        if (to == null || now.hidden == null && now.revealed == null) return
        _state.update { it.copy(working = true, saved = false, error = null) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(resolver.openOutputStream(to, "wt")).use { out ->
                        if (now.hidden != null) now.hidden.file.inputStream().use { it.copyTo(out) }
                        else out.write(now.revealed!!.secret.data)
                    }
                }.isSuccess
            }
            _state.update { it.copy(working = false, saved = ok, error = if (ok) null else StegoException(Problem.SAVE_FAILED)) }
        }
    }

    /** Runs one job at a time in the background. Files come from anywhere: a bad one must not close the app. */
    private fun work(before: StegoState.() -> StegoState = { this }, job: () -> (StegoState.() -> StegoState)) {
        if (_state.value.working) return
        _state.update { it.before().withoutResult().copy(working = true) }
        viewModelScope.launch {
            val change: StegoState.() -> StegoState = withContext(Dispatchers.IO) {
                try {
                    job()
                } catch (e: StegoException) {
                    ({ copy(error = e) })
                } catch (e: OutOfMemoryError) {
                    ({ copy(error = StegoException(Problem.MEMORY)) })
                } catch (e: Exception) {
                    ({ copy(error = StegoException(Problem.OPEN_FAILED)) })
                }
            }
            _state.update { it.change().copy(working = false) }
        }
    }

    private fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw StegoException(Problem.OPEN_FAILED)

    private fun header(uri: Uri): ByteArray = open(uri).use { input ->
        val bytes = ByteArray(Carrier.HEADER)
        var n = 0
        while (n < bytes.size) {
            val r = input.read(bytes, n, bytes.size - n)
            if (r < 0) break
            n += r
        }
        bytes.copyOf(n)
    }

    private fun readWav(uri: Uri) = WavCarrier.read(open(uri).use { it.readBytes() })

    private fun readSecret(uri: Uri): ByteArray = open(uri).use { input ->
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (data.size() + n > Stego.MAX_SECRET) throw StegoException(Problem.SECRET_TOO_BIG)
            data.write(buffer, 0, n)
        }
        data.toByteArray()
    }

    private fun displayName(uri: Uri): String =
        (query(uri, OpenableColumns.DISPLAY_NAME) ?: uri.lastPathSegment.orEmpty()).substringAfterLast('/')

    private fun query(uri: Uri, column: String): String? = runCatching {
        resolver.query(uri, arrayOf(column), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** The picture, upright: PNG has no orientation tag, so the pixels themselves are turned. */
    private fun decode(uri: Uri, sample: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, _, _ ->
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = open(uri).use { BitmapFactory.decodeStream(it, null, options) } ?: throw StegoException(Problem.UNSUPPORTED)
        val orientation = runCatching {
            open(uri).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1)
        val turn = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        return if (turn.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, false)
    }

    private fun pixels(bitmap: Bitmap): PngCarrier {
        val alpha = bitmap.hasAlpha()
        val width = bitmap.width
        val height = bitmap.height
        val size = width.toLong() * height * PngCarrier.channels(alpha)
        if (size > Int.MAX_VALUE - 16) throw StegoException(Problem.MEMORY)
        val bytes = ByteArray(size.toInt())
        val row = IntArray(width)
        var at = 0
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (color in row) {
                bytes[at++] = (color shr 16).toByte()
                bytes[at++] = (color shr 8).toByte()
                bytes[at++] = color.toByte()
                if (alpha) bytes[at++] = (color ushr 24).toByte()
            }
        }
        bitmap.recycle()
        return PngCarrier(width, height, alpha, bytes)
    }

    private companion object {
        const val PREVIEW_PX = 800
    }
}

/** The secret as text, when it is short, valid UTF-8 without control characters. */
internal fun readableText(secret: Secret): String? {
    if (secret.name != null && secret.data.size > 20_000) return null
    val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(secret.data)).toString() }.getOrNull()
    return text?.takeIf { secret.name == null || it.none { c -> c.isISOControl() && c !in "\n\r\t" } }
}
