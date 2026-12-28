package com.arend.freedom.launcher

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arend.freedom.core.FileOps
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val AUTHORITY = "com.arend.freedom.launcher.files"

/** The real folder behind the desktop (Freedom/Desktop) and what is in it, by file name. */
class DesktopFolder(val dir: File) {
    var files by mutableStateOf<Map<String, File>>(emptyMap())
        private set

    /** False when the folder cannot be read (no storage access yet). */
    var available by mutableStateOf(false)
        private set

    fun reload() {
        // Null means "could not read", which must not look like "every file was deleted".
        val readable = runCatching { dir.listFiles() }.getOrNull() != null
        available = readable
        files = if (readable) FileOps.list(dir, showHidden = false).associateBy { it.name } else emptyMap()
    }

    /** New files go on [page]. */
    fun sync(desktop: Desktop, page: Int = 0): Desktop = if (available) desktop.syncFiles(files.keys.toList(), page) else desktop
}

/** File operations started from a desktop [page]: run off the main thread, then the grid is updated. */
class FileActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val folder: DesktopFolder,
    private val page: Int,
    private val desktop: () -> Desktop,
    private val onChange: (Desktop) -> Unit,
) {
    fun newFolder(name: String) = run {
        require(FileOps.isValidName(name))
        check(File(folder.dir, name).mkdir())
    }

    fun newFile(name: String) = run {
        require(FileOps.isValidName(name))
        check(File(folder.dir, name).createNewFile())
    }

    fun rename(file: File, name: String) {
        if (name == file.name) return
        run({ it.renameEntry(file.name, name) }) { FileOps.rename(file, name) }
    }

    fun moveInto(file: File, target: File) = run { FileOps.move(file, target) }

    fun delete(file: File) = run { check(FileOps.delete(file)) }

    private fun run(layout: (Desktop) -> Desktop = { it }, block: () -> Unit) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching(block).isSuccess }
            folder.reload()
            onChange(folder.sync(if (ok) layout(desktop()) else desktop(), page))
            if (!ok) Toast.makeText(context, R.string.file_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun rememberFileActions(folder: DesktopFolder, desktop: Desktop, page: Int, onChange: (Desktop) -> Unit): FileActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(desktop)
    val change by rememberUpdatedState(onChange)
    return remember(folder, context, page) { FileActions(context, scope, folder, page, { latest }, { change(it) }) }
}

/** Folders open in Files, text in the Editor, anything else in an app the user picks. */
fun desktopFileIntent(context: Context, f: File): Intent = when {
    f.isDirectory -> openFileIntent(f)
    FileOps.isText(f) -> Intent().setClassName(FreedomContract.PKG_EDITOR, "${FreedomContract.PKG_EDITOR}.MainActivity")
        .putExtra(FreedomContract.EXTRA_EDITOR_PATH, f.path)
    else -> {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        Intent.createChooser(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(FileProvider.getUriForFile(context, AUTHORITY, f), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            f.name,
        )
    }
}

/** A folder shape, or a sheet of paper with the file's extension, in the theme's colors. */
@Composable
internal fun FileIcon(file: File) {
    val c = LocalFreedomColors.current
    val isDir = remember(file) { file.isDirectory }
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(44.dp)) {
            val w = size.width
            val h = size.height
            val line = Stroke(1.5.dp.toPx())
            if (isDir) {
                val r = CornerRadius(w * 0.07f)
                drawRoundRect(c.accent.copy(alpha = 0.75f), Offset(w * 0.06f, h * 0.16f), Size(w * 0.42f, h * 0.3f), r)
                drawRoundRect(c.surface, Offset(w * 0.06f, h * 0.27f), Size(w * 0.88f, h * 0.57f), r)
                drawRoundRect(c.accent.copy(alpha = 0.35f), Offset(w * 0.06f, h * 0.27f), Size(w * 0.88f, h * 0.57f), r)
                drawRoundRect(c.accent, Offset(w * 0.06f, h * 0.27f), Size(w * 0.88f, h * 0.57f), r, line)
            } else {
                val fold = w * 0.22f
                val sheet = Path().apply {
                    moveTo(w * 0.17f, h * 0.05f)
                    lineTo(w * 0.83f - fold, h * 0.05f)
                    lineTo(w * 0.83f, h * 0.05f + fold)
                    lineTo(w * 0.83f, h * 0.95f)
                    lineTo(w * 0.17f, h * 0.95f)
                    close()
                }
                drawPath(sheet, c.surface.copy(alpha = 0.92f))
                drawPath(sheet, c.accent, style = line)
                drawLine(c.accent, Offset(w * 0.83f - fold, h * 0.05f), Offset(w * 0.83f - fold, h * 0.05f + fold), line.width)
                drawLine(c.accent, Offset(w * 0.83f - fold, h * 0.05f + fold), Offset(w * 0.83f, h * 0.05f + fold), line.width)
            }
        }
        if (!isDir) {
            Text(
                file.extension.take(4).uppercase(),
                color = c.text,
                fontFamily = TerminalFont,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                maxLines = 1,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/** Long-press on an empty spot of the desktop. */
@Composable
internal fun DesktopMenu(
    folder: DesktopFolder,
    files: FileActions,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    var creating by remember { mutableStateOf<Int?>(null) }
    when (val kind = creating) {
        null -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.desktop_title)) },
            text = {
                Column {
                    if (folder.available) {
                        MenuLine(stringResource(R.string.desktop_new_folder)) { creating = R.string.desktop_new_folder }
                        MenuLine(stringResource(R.string.desktop_new_file)) { creating = R.string.desktop_new_file }
                        MenuLine(stringResource(R.string.desktop_open_folder)) { onDismiss(); onOpenIntent(openFileIntent(folder.dir)) }
                    }
                    MenuLine(stringResource(R.string.menu_widgets)) { onDismiss(); onWidgets() }
                }
            },
            confirmButton = {},
            containerColor = c.surface,
            titleContentColor = c.accent,
        )
        else -> NameDialog(
            title = stringResource(kind),
            initial = if (kind == R.string.desktop_new_file) "notes.txt" else "",
            onOk = { if (kind == R.string.desktop_new_file) files.newFile(it) else files.newFolder(it) },
            onDismiss = onDismiss,
        )
    }
}

/** Long-press on a file or folder. */
@Composable
internal fun FileMenu(file: File, files: FileActions, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalFreedomColors.current
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    when {
        renaming -> NameDialog(stringResource(R.string.file_rename), file.name, { files.rename(file, it) }, onDismiss)
        deleting -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.file_delete_title, file.name)) },
            text = { Text(stringResource(R.string.file_delete_text)) },
            confirmButton = {
                TextButton(onClick = { files.delete(file); onDismiss() }) { Text(stringResource(R.string.file_delete), color = c.accent) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = c.text) } },
            containerColor = c.surface,
            titleContentColor = c.text,
            textContentColor = c.textDim,
        )
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(file.name, maxLines = 2) },
            text = {
                Column {
                    MenuLine(stringResource(R.string.file_open)) { onDismiss(); onOpen() }
                    MenuLine(stringResource(R.string.file_rename)) { renaming = true }
                    MenuLine(stringResource(R.string.file_delete)) { deleting = true }
                }
            },
            confirmButton = {},
            containerColor = c.surface,
            titleContentColor = c.accent,
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalFreedomColors.current
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { ToolField(name, { name = it }, stringResource(R.string.file_name_hint)) },
        confirmButton = {
            TextButton(onClick = { onOk(name.trim()); onDismiss() }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.done), color = c.accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = c.text) } },
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}
