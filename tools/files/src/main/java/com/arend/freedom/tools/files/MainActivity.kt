package com.arend.freedom.tools.files

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arend.freedom.core.FileOps
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val EDITOR_PKG = "com.arend.freedom.tools.editor"
private const val FIND_PKG = "com.arend.freedom.tools.find"
private const val AUTHORITY = "com.arend.freedom.tools.files.provider"

/** Dialogs the screen can show. */
private sealed interface Dialog {
    data class Actions(val file: File) : Dialog
    data class Name(val title: Int, val initial: String, val onOk: (String) -> Unit) : Dialog
    data class ConfirmDelete(val file: File) : Dialog
}

class MainActivity : FreedomActivity() {

    private var dir by mutableStateOf(FreedomStorage.root)
    private var entries by mutableStateOf<List<File>>(emptyList())
    private var hasAccess by mutableStateOf(false)
    private var showHidden by mutableStateOf(false)
    private var clipboard by mutableStateOf<Pair<List<File>, Boolean>?>(null) // files, isCut
    private var dialog by mutableStateOf<Dialog?>(null)
    private var message by mutableStateOf("")

    private val storageRoot: File get() = Environment.getExternalStorageDirectory()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dir = savedInstanceState?.getString("dir")?.let(::File)
            ?: intent?.getStringExtra(com.arend.freedom.core.FreedomContract.EXTRA_FILES_PATH)?.let(::File)?.takeIf { it.isDirectory }
            ?: FreedomStorage.home.takeIf { it.isDirectory } ?: storageRoot
        setFreedomContent { Screen() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("dir", dir.path)
    }

    override fun onResume() {
        super.onResume()
        hasAccess = FreedomStorage.hasAccess()
        FreedomStorage.ensureLayout()
        refresh()
    }

    private fun refresh() {
        entries = if (hasAccess) runCatching { FileOps.list(dir, showHidden) }.getOrDefault(emptyList()) else emptyList()
    }

    private fun go(to: File) {
        if (!to.isDirectory || !to.canRead()) return
        dir = to
        message = ""
        refresh()
    }

    /** Runs a file operation, shows the error if it fails, then reloads the folder. */
    private fun op(block: () -> Unit) {
        runCatching(block).onFailure { message = getString(R.string.failed) + ": " + (it.message ?: "") }
        refresh()
    }

    private fun uriFor(f: File) = FileProvider.getUriForFile(this, AUTHORITY, f)

    private fun mime(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
            ?: if (FileOps.isText(f)) "text/plain" else "*/*"

    private fun openFile(f: File) {
        if (FileOps.isText(f) && openInEditor(f)) return
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(f), mime(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(Intent.createChooser(intent, f.name)) }
            .onFailure { message = getString(R.string.no_app) }
    }

    private fun findHere() {
        val intent = Intent().setClassName(FIND_PKG, "$FIND_PKG.MainActivity")
            .putExtra(com.arend.freedom.core.FreedomContract.EXTRA_FIND_PATH, dir.path)
        runCatching { startActivity(intent) }.onFailure { message = getString(R.string.no_app) }
    }

    private fun openInEditor(f: File): Boolean = runCatching {
        startActivity(
            Intent().setClassName(EDITOR_PKG, "$EDITOR_PKG.MainActivity")
                .putExtra("com.arend.freedom.editor.PATH", f.path),
        )
    }.isSuccess

    private fun share(f: File) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mime(f))
            .putExtra(Intent.EXTRA_STREAM, uriFor(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(Intent.createChooser(intent, f.name)) }
    }

    // ---------------- UI ----------------

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        BackHandler(enabled = dir.parentFile != null && dir.path != storageRoot.path) { dir.parentFile?.let(::go) }

        Column(Modifier.fillMaxSize().background(c.background)) {
            // Header: current path + shortcuts
            Column(Modifier.fillMaxWidth().background(c.panel).padding(12.dp, 10.dp)) {
                Text(
                    dir.path.replaceFirst(storageRoot.path, "~sd"),
                    color = c.text, fontFamily = TerminalFont, fontSize = 13.sp, maxLines = 1,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Link(stringResource(R.string.home)) { go(FreedomStorage.home) }
                    Link(stringResource(R.string.desktop)) { go(FreedomStorage.desktop) }
                    Link(stringResource(R.string.storage)) { go(storageRoot) }
                    Link(stringResource(R.string.downloads)) {
                        go(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                    }
                    Link("↑ " + stringResource(R.string.up)) { dir.parentFile?.let(::go) }
                    Link("+ " + stringResource(R.string.new_folder)) {
                        dialog = Dialog.Name(R.string.new_folder, "") { name ->
                            op { require(FileOps.isValidName(name)); check(File(dir, name).mkdir()) }
                        }
                    }
                    Link("+ " + stringResource(R.string.new_file)) {
                        dialog = Dialog.Name(R.string.new_file, "notes.txt") { name ->
                            op { require(FileOps.isValidName(name)); check(File(dir, name).createNewFile()) }
                        }
                    }
                    Link("⌕ " + stringResource(R.string.find_here)) { findHere() }
                }
            }
            clipboard?.let { (files, _) ->
                Row(
                    Modifier.fillMaxWidth().background(c.surface).padding(12.dp, 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.clipboard, files.size), color = c.textDim, modifier = Modifier.weight(1f))
                    ToolButton(stringResource(R.string.paste)) { paste() }
                    Spacer(Modifier.width(8.dp))
                    ToolButton(stringResource(R.string.cancel), primary = false) { clipboard = null }
                }
            }
            if (message.isNotEmpty()) Text(message, color = c.accent, fontSize = 12.sp, modifier = Modifier.padding(12.dp, 6.dp))

            if (!hasAccess) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.no_access), color = c.text)
                    ToolButton(stringResource(R.string.allow)) { FreedomStorage.requestAccess(this@MainActivity) }
                }
                return@Column
            }
            ToolCheck(stringResource(R.string.hidden), showHidden) { showHidden = it; refresh() }
            if (entries.isEmpty()) Text(stringResource(R.string.empty), color = c.textDim, modifier = Modifier.padding(16.dp))
            LazyColumn(Modifier.weight(1f)) {
                items(entries, key = { it.path }) { f -> Entry(f) }
            }
        }
        DialogHost()
    }

    private fun paste() {
        val (files, cut) = clipboard ?: return
        op { files.forEach { if (cut) FileOps.move(it, dir) else FileOps.copy(it, dir) } }
        if (cut) clipboard = null
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Entry(f: File) {
        val c = LocalFreedomColors.current
        val info = remember(f.path, f.lastModified()) {
            val date = SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault()).format(Date(f.lastModified()))
            if (f.isDirectory) date else "${FileOps.humanSize(f.length())} · $date"
        }
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (f.isDirectory) go(f) else openFile(f) },
                    onLongClick = { dialog = Dialog.Actions(f) },
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (f.isDirectory) "▣" else "▤", color = if (f.isDirectory) c.accent else c.textDim, fontSize = 20.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, color = c.text, fontSize = 15.sp, maxLines = 1)
                Text(info, color = c.textDim, fontSize = 11.sp)
            }
        }
    }

    @Composable
    private fun DialogHost() {
        val c = LocalFreedomColors.current
        when (val d = dialog) {
            null -> Unit
            is Dialog.Actions -> AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(d.file.name, maxLines = 2) },
                text = {
                    Column {
                        val f = d.file
                        val actions = buildList {
                            if (!f.isDirectory) {
                                if (FileOps.isText(f)) add(R.string.edit to { openInEditor(f); Unit })
                                add(R.string.open_with to {
                                    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(f), mime(f))
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    runCatching { startActivity(Intent.createChooser(i, f.name)) }; Unit
                                })
                                add(R.string.share to { share(f) })
                            }
                            add(R.string.rename to {
                                dialog = Dialog.Name(R.string.rename, f.name) { n -> op { FileOps.rename(f, n) } }
                            })
                            add(R.string.copy to { clipboard = listOf(f) to false })
                            add(R.string.cut to { clipboard = listOf(f) to true })
                            add(R.string.delete to { dialog = Dialog.ConfirmDelete(f) })
                        }
                        actions.forEach { (label, action) ->
                            Text(
                                stringResource(label),
                                color = c.text,
                                fontSize = 16.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    dialog = null
                                    action()
                                }.padding(vertical = 10.dp),
                            )
                        }
                    }
                },
                confirmButton = {},
                containerColor = c.surface,
                titleContentColor = c.accent,
            )
            is Dialog.Name -> {
                var name by remember(d) { mutableStateOf(d.initial) }
                AlertDialog(
                    onDismissRequest = { dialog = null },
                    title = { Text(stringResource(d.title)) },
                    text = { ToolField(name, { name = it }, stringResource(R.string.name_hint)) },
                    confirmButton = {
                        TextButton(onClick = {
                            if (!FileOps.isValidName(name)) { message = getString(R.string.invalid_name) }
                            else d.onOk(name.trim())
                            dialog = null
                        }) { Text(stringResource(R.string.ok), color = c.accent) }
                    },
                    dismissButton = {
                        TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel), color = c.text) }
                    },
                    containerColor = c.surface,
                    titleContentColor = c.text,
                )
            }
            is Dialog.ConfirmDelete -> AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.delete_title, d.file.name)) },
                text = { Text(stringResource(R.string.delete_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = null
                        op { check(FileOps.delete(d.file)) }
                    }) { Text(stringResource(R.string.delete), color = c.accent, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel), color = c.text) }
                },
                containerColor = c.surface,
                titleContentColor = c.text,
                textContentColor = c.textDim,
            )
        }
    }

    @Composable
    private fun Link(label: String, onClick: () -> Unit) {
        Text(label, color = LocalFreedomColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp))
    }
}
