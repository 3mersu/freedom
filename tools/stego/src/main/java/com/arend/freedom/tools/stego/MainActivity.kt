package com.arend.freedom.tools.stego

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen

/**
 * Freedom "Steganography": hides a file or message inside a picture or WAV audio, and takes it out again.
 * Works offline. The state lives in [StegoViewModel]; this file is only the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val stego: StegoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) sharedFile(intent)?.let {
            stego.setExtracting(true)
            stego.openCarrier(it)
        }
        setFreedomContent {
            val state by stego.state.collectAsState()
            val pickCarrier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), stego::openCarrier)
            val pickSecret = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), stego::openSecret)
            val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"), stego::save)
            val saveWav = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-wav"), stego::save)
            // A generic type, so the file keeps the name and extension it was hidden with.
            val saveAny = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), stego::save)
            StegoScreen(
                state,
                onMode = stego::setExtracting,
                onPickCarrier = { pickCarrier.launch(arrayOf("image/*", "audio/*")) },
                onPickSecret = { pickSecret.launch(arrayOf("*/*")) },
                onEdit = stego::clearResult,
                onHide = stego::hide,
                onReveal = stego::reveal,
                onSave = {
                    val hidden = state.hidden
                    when {
                        hidden == null -> saveAny.launch(state.revealed?.secret?.name?.substringAfterLast('/')?.ifBlank { null } ?: "secret.txt")
                        hidden.audio -> saveWav.launch(hidden.name)
                        else -> savePng.launch(hidden.name)
                    }
                },
            )
        }
    }

    private fun sharedFile(intent: Intent): Uri? =
        if (intent.action != Intent.ACTION_SEND) null
        else IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.takeIf { it.scheme == "content" } // Never file://, which could point at this app's own files.
}

@Composable
internal fun StegoScreen(
    state: StegoState,
    onMode: (extracting: Boolean) -> Unit,
    onPickCarrier: () -> Unit,
    onPickSecret: () -> Unit,
    onEdit: () -> Unit,
    onHide: (message: String?, password: String) -> Unit,
    onReveal: (password: String) -> Unit,
    onSave: () -> Unit,
) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    // Not saveable on purpose: Android would write the password and message to disk.
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var hideFile by rememberSaveable { mutableStateOf(false) }
    val idle = !state.working

    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
        ToolButtons {
            ToolButton(stringResource(R.string.hide), enabled = idle, primary = !state.extracting) { onMode(false) }
            ToolButton(stringResource(R.string.extract), enabled = idle, primary = state.extracting) { onMode(true) }
        }

        ToolLabel(stringResource(if (state.extracting) R.string.carrier_extract else R.string.carrier_hide))
        ToolButtons { ToolButton(stringResource(R.string.pick_carrier), enabled = idle, primary = false, onClick = onPickCarrier) }
        state.carrier?.let { file ->
            file.preview?.let {
                Image(
                    it.asImageBitmap(), contentDescription = file.name,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                )
            }
            Text(file.name, color = c.text, fontSize = 13.sp)
            if (!state.extracting) {
                Text(stringResource(R.string.capacity, size(context, file.capacity)), color = c.textDim, fontSize = 12.sp)
            }
        }

        if (!state.extracting) {
            ToolLabel(stringResource(R.string.secret))
            ToolButtons {
                ToolButton(stringResource(R.string.message), enabled = idle, primary = !hideFile) { hideFile = false; onEdit() }
                ToolButton(stringResource(R.string.file), enabled = idle, primary = hideFile) { hideFile = true; onEdit() }
            }
            if (hideFile) {
                ToolButtons { ToolButton(stringResource(R.string.pick_file), enabled = idle, primary = false, onClick = onPickSecret) }
                state.secretFile?.let {
                    val size = it.size?.let { n -> " (${Formatter.formatFileSize(context, n)})" }.orEmpty()
                    Text(it.name + size, color = c.text, fontSize = 13.sp)
                }
            } else {
                ToolField(message, { if (idle) { message = it; onEdit() } }, stringResource(R.string.message_hint), singleLine = false)
            }
        }

        ToolLabel(stringResource(R.string.password))
        ToolField(password, { if (idle) { password = it; onEdit() } }, stringResource(R.string.password_hint), password = !showPassword)
        ToolCheck(stringResource(R.string.show_password), showPassword) { showPassword = it }

        ToolButtons {
            if (state.extracting) {
                ToolButton(stringResource(R.string.extract_now), enabled = idle && state.carrier != null && password.isNotEmpty()) {
                    onReveal(password)
                }
            } else {
                val ready = if (hideFile) state.secretFile != null else message.isNotEmpty()
                ToolButton(stringResource(R.string.hide_now), enabled = idle && ready && state.carrier != null && password.isNotEmpty()) {
                    onHide(if (hideFile) null else message, password)
                }
            }
        }

        if (state.working) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
        state.error?.let { Text(describe(context, it), color = c.text, fontSize = 13.sp) }

        state.revealed?.let {
            ToolLabel(it.secret.name ?: stringResource(R.string.message_found))
            if (it.text != null) ToolOutput(it.text)
            else Text(stringResource(R.string.file_found, size(context, it.secret.data.size)), color = c.text, fontSize = 13.sp)
        }
        if (state.hidden != null) Text(stringResource(R.string.hidden_done), color = c.text, fontSize = 13.sp)
        if (state.hidden != null || state.revealed != null) {
            ToolButtons { ToolButton(stringResource(R.string.save), enabled = idle, onClick = onSave) }
        }
        if (state.saved) Text(stringResource(R.string.saved), color = c.accent, fontSize = 13.sp)

        ToolLabel(stringResource(R.string.compatibility))
        Text(stringResource(R.string.compatibility_text), color = c.textDim, fontSize = 12.sp)
    }
}

private fun size(context: Context, bytes: Int) = Formatter.formatFileSize(context, bytes.toLong())

private fun describe(context: Context, e: StegoException): String = when (e.problem) {
    Problem.OPEN_FAILED -> context.getString(R.string.open_failed)
    Problem.UNSUPPORTED -> context.getString(R.string.unsupported)
    Problem.NOT_LOSSLESS -> context.getString(R.string.not_lossless)
    Problem.DAMAGED -> context.getString(R.string.damaged)
    Problem.NOTHING_FOUND -> context.getString(R.string.nothing_found)
    Problem.CARRIER_FULL -> context.getString(R.string.carrier_full, size(context, e.needed), size(context, e.available))
    Problem.SECRET_TOO_BIG -> context.getString(R.string.secret_too_big, size(context, Stego.MAX_SECRET))
    Problem.MEMORY -> context.getString(R.string.memory)
    Problem.SAVE_FAILED -> context.getString(R.string.save_failed)
}
