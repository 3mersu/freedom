package com.arend.freedom.tools.editor

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolField
import java.io.File

/** Where the open document lives: a content URI (file picker) or a plain path (Freedom terminal). */
private sealed interface Source {
    data class Content(val uri: Uri) : Source
    data class Path(val file: File) : Source
}

class MainActivity : FreedomActivity() {

    private var value by mutableStateOf(TextFieldValue(""))
    private var savedText by mutableStateOf("")
    private var source by mutableStateOf<Source?>(null)
    private var name by mutableStateOf("")
    private var message by mutableStateOf("")
    private var pendingAfterDiscard by mutableStateOf<(() -> Unit)?>(null)

    private val dirty get() = value.text != savedText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        name = getString(R.string.untitled)
        if (savedInstanceState == null) openFrom(intent)
        setFreedomContent { Editor() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        guard { openFrom(intent) }
    }

    /** Runs [action] now, or after asking when there are unsaved changes. */
    private fun guard(action: () -> Unit) {
        if (dirty) pendingAfterDiscard = action else action()
    }

    private fun openFrom(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_PATH)?.let { openFile(File(it)); return }
        intent.data?.let { uri ->
            if (uri.scheme == "file") uri.path?.let { openFile(File(it)) } else openUri(uri)
        }
    }

    private fun load(text: String, src: Source?, displayName: String) {
        value = TextFieldValue(text)
        savedText = text
        source = src
        name = displayName
        message = ""
    }

    private fun openFile(file: File) {
        when {
            !file.exists() -> load("", Source.Path(file), file.name) // new file, created on save
            file.length() > TextOps.MAX_BYTES -> message = getString(R.string.too_large)
            else -> runCatching { file.readText() }
                .onSuccess { load(it, Source.Path(file), file.name) }
                .onFailure {
                    message = getString(R.string.open_failed)
                    if (!FreedomStorage.hasAccess()) FreedomStorage.requestAccess(this)
                }
        }
    }

    private fun openUri(uri: Uri) {
        runCatching {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L
            } ?: -1L
            if (size > TextOps.MAX_BYTES) { message = getString(R.string.too_large); return }
            val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            load(text, Source.Content(uri), queryName(uri))
        }.onFailure { message = getString(R.string.open_failed) }
    }

    private fun queryName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: TextOps.displayName(uri.lastPathSegment.orEmpty())

    /** Saves to the current source. Returns false when there is none (caller then asks "Save as"). */
    private fun save(): Boolean {
        val src = source ?: return false
        val text = value.text
        val ok = runCatching {
            when (src) {
                is Source.Path -> { src.file.parentFile?.mkdirs(); src.file.writeText(text) }
                is Source.Content -> contentResolver.openOutputStream(src.uri, "wt")!!.use { it.write(text.toByteArray()) }
            }
        }.isSuccess
        if (ok) { savedText = text; message = getString(R.string.saved) } else message = getString(R.string.save_failed)
        return true
    }

    @Composable
    private fun Editor() {
        val c = LocalFreedomColors.current
        var finding by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }

        val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openUri(uri)
        }
        val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) { source = Source.Content(uri); name = queryName(uri); save() }
        }

        BackHandler(enabled = dirty) { pendingAfterDiscard = { finish() } }

        Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
            // Toolbar
            Row(
                Modifier.fillMaxWidth().background(c.panel).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(
                        (if (dirty) "● " else "") + name,
                        color = c.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1,
                    )
                    Text(
                        message.ifEmpty {
                            stringResource(R.string.stats, TextOps.lineCount(value.text), value.text.length)
                        },
                        color = c.textDim, fontSize = 11.sp, maxLines = 1,
                    )
                }
                Action(stringResource(R.string.new_file)) { guard { load("", null, getString(R.string.untitled)) } }
                Action(stringResource(R.string.open)) { guard { openLauncher.launch(arrayOf("text/*", "application/json", "application/xml")) } }
                Action(stringResource(R.string.save)) { if (!save()) saveAsLauncher.launch(name) }
                Action(stringResource(R.string.save_as)) { saveAsLauncher.launch(name) }
                Action(stringResource(R.string.find)) { finding = !finding }
            }
            if (finding) {
                Row(Modifier.fillMaxWidth().background(c.surface).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolField(query, { query = it }, stringResource(R.string.find_hint), modifier = Modifier.weight(1f))
                    Spacer(Modifier.padding(4.dp))
                    Action(stringResource(R.string.next)) {
                        val i = TextOps.findNext(value.text, query, value.selection.end)
                        if (i >= 0) value = value.copy(selection = TextRange(i, i + query.length))
                        else message = getString(R.string.not_found)
                    }
                }
            }
            // Text area
            BasicTextField(
                value = value,
                onValueChange = { value = it; if (message.isNotEmpty()) message = "" },
                textStyle = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 14.sp),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        }

        pendingAfterDiscard?.let { action ->
            AlertDialog(
                onDismissRequest = { pendingAfterDiscard = null },
                title = { Text(stringResource(R.string.discard_title)) },
                text = { Text(stringResource(R.string.discard_text)) },
                confirmButton = {
                    TextButton(onClick = { pendingAfterDiscard = null; savedText = value.text; action() }) {
                        Text(stringResource(R.string.discard), color = c.accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingAfterDiscard = null }) { Text(stringResource(R.string.cancel), color = c.text) }
                },
                containerColor = c.surface,
                titleContentColor = c.text,
                textContentColor = c.textDim,
            )
        }
    }

    @Composable
    private fun Action(label: String, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Text(
            label,
            color = c.accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        )
    }

    companion object {
        /** Absolute file path to open (used by the Freedom terminal's `edit` command). */
        const val EXTRA_PATH = "com.arend.freedom.editor.PATH"
    }
}
