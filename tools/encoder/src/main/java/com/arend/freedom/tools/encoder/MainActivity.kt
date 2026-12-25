package com.arend.freedom.tools.encoder

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard
import java.text.DateFormat
import java.util.Date

enum class Format(val label: String) { BASE64("Base64"), HEX("Hex"), URL("URL"), ROT("ROT13"), JWT("JWT") }

/**
 * What is on the screen. A ViewModel and not saved state: Android would write pasted tokens to
 * disk, and a long text would exceed the size limit of saved state and crash the app.
 */
class EncoderViewModel : ViewModel() {
    var format by mutableStateOf(Format.BASE64)
    var decoding by mutableStateOf(false)
    var input by mutableStateOf("")
    var urlSafe by mutableStateOf(false)
    var plusAsSpace by mutableStateOf(false)
    var shift by mutableStateOf("13")
}

class MainActivity : FreedomActivity() {
    private val model: EncoderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == Intent.ACTION_SEND) {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let {
                model.input = it.toString()
                model.decoding = true
            }
        }
        setFreedomContent { EncoderScreen(model) }
    }
}

/** The converted text, or the string resource that explains why there is none. */
private class Outcome(val value: Decoded?, val error: Int = 0)

private fun convert(m: EncoderViewModel): Outcome {
    fun decoded(bytes: ByteArray?, error: Int) = if (bytes == null) Outcome(null, error) else Outcome(Codecs.show(bytes))
    return when (m.format) {
        Format.BASE64 ->
            if (m.decoding) decoded(Codecs.fromBase64(m.input), R.string.bad_base64)
            else Outcome(Decoded(Codecs.toBase64(m.input, m.urlSafe)))
        Format.HEX ->
            if (m.decoding) decoded(Codecs.fromHex(m.input), R.string.bad_hex)
            else Outcome(Decoded(Codecs.toHex(m.input.encodeToByteArray())))
        Format.URL ->
            if (m.decoding) Outcome(Codecs.show(Codecs.fromUrl(m.input, m.plusAsSpace)))
            else Outcome(Decoded(Codecs.toUrl(m.input)))
        Format.ROT -> {
            val shift = m.shift.trim().toIntOrNull()?.takeIf { it in 1..25 }
            if (shift == null) Outcome(null, R.string.bad_shift)
            else Outcome(Decoded(Codecs.rot(m.input, if (m.decoding) -shift else shift)))
        }
        Format.JWT -> Outcome(null)
    }
}

@Composable
internal fun EncoderScreen(m: EncoderViewModel) {
    val jwt = m.format == Format.JWT
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Format.entries.forEach { f -> ToolButton(f.label, primary = m.format == f) { m.format = f } }
        }
        if (!jwt) {
            ToolButtons {
                ToolButton(stringResource(R.string.encode), primary = !m.decoding) { m.decoding = false }
                ToolButton(stringResource(R.string.decode), primary = m.decoding) { m.decoding = true }
            }
        }
        ToolLabel(stringResource(R.string.input))
        ToolField(m.input, { m.input = it }, stringResource(if (jwt) R.string.jwt_hint else R.string.input_hint), singleLine = false)
        when {
            m.format == Format.BASE64 && !m.decoding -> ToolCheck(stringResource(R.string.url_safe), m.urlSafe) { m.urlSafe = it }
            m.format == Format.URL && m.decoding -> ToolCheck(stringResource(R.string.plus_space), m.plusAsSpace) { m.plusAsSpace = it }
            m.format == Format.ROT -> {
                ToolLabel(stringResource(R.string.shift))
                ToolField(m.shift, { m.shift = it }, "13", number = true)
            }
        }
        if (m.input.isNotEmpty()) {
            if (jwt) JwtResult(m) else TextResult(m)
        }
    }
}

@Composable
private fun TextResult(m: EncoderViewModel) {
    val context = LocalContext.current
    val outcome = remember(m.format, m.decoding, m.input, m.urlSafe, m.plusAsSpace, m.shift) { convert(m) }
    val value = outcome.value
    if (value != null) {
        ToolLabel(stringResource(R.string.result))
        if (value.binary) Note(stringResource(R.string.binary))
        ToolOutput(value.text)
    } else Note(stringResource(outcome.error))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!value?.text.isNullOrEmpty()) {
            ToolButton(stringResource(R.string.copy)) { copyToClipboard(context, value.text) }
            ToolButton(stringResource(R.string.use_as_input), primary = false) { m.input = value.text }
        }
        ToolButton(stringResource(R.string.clear), primary = false) { m.input = "" }
    }
}

@Composable
private fun JwtResult(m: EncoderViewModel) {
    val token = remember(m.input) { Jwt.parse(m.input) }
    if (token == null) Note(stringResource(R.string.bad_jwt))
    else {
        ToolLabel(stringResource(R.string.header))
        ToolOutput(token.header)
        if (token.payload == null) Note(stringResource(R.string.encrypted))
        else {
            ToolLabel(stringResource(R.string.payload))
            ToolOutput(token.payload)
            if (token.issued != null || token.notBefore != null || token.expires != null) {
                ToolLabel(stringResource(R.string.dates))
                token.issued?.let { Note(stringResource(R.string.issued, date(it))) }
                token.notBefore?.let { Note(stringResource(R.string.not_before, date(it))) }
                token.expires?.let {
                    val expired = it <= System.currentTimeMillis() / 1000
                    Note(stringResource(if (expired) R.string.expired else R.string.expires, date(it)))
                }
            }
            ToolLabel(stringResource(R.string.signature))
            if (token.signature.isEmpty()) Note(stringResource(R.string.no_signature))
            else {
                ToolOutput(token.signature)
                Note(stringResource(R.string.not_verified))
            }
        }
    }
    ToolButtons { ToolButton(stringResource(R.string.clear), primary = false) { m.input = "" } }
}

@Composable
private fun Note(text: String) = Text(text, color = LocalFreedomColors.current.text, fontSize = 13.sp)

private fun date(seconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.LONG).format(Date(seconds * 1000))
