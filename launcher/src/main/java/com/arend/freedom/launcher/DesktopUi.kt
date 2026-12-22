package com.arend.freedom.launcher

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.ToolField
import kotlin.math.abs
import kotlin.math.roundToInt

private val CellHeight = 96.dp

/** Everything between the status bar and the taskbar: widgets, then the icon grid. Scrolls when it does not fit. */
@Composable
fun DesktopArea(
    desktop: Desktop,
    apps: Map<String, FreedomApp>,
    folder: DesktopFolder,
    onChange: (Desktop) -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onCapacity: (Int) -> Unit,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var widgetsHeight by remember { mutableStateOf(0) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val left = maxHeight - with(density) { widgetsHeight.toDp() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.onSizeChanged { widgetsHeight = it.height }) { DesktopWidgets(desktop, onChange) }
            DesktopGrid(desktop, apps, folder, left.coerceAtLeast(CellHeight), onChange, onLaunch, onCapacity, onOpenIntent, onWidgets)
        }
    }
}

/**
 * Desktop grid: tap to open, long-press and drag to move. Dropping an app on another app makes
 * a folder; dropping it on a folder puts it inside. Long-press without moving opens the item menu.
 */
@Composable
private fun DesktopGrid(
    desktop: Desktop,
    apps: Map<String, FreedomApp>,
    folder: DesktopFolder,
    minHeight: Dp,
    onChange: (Desktop) -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onCapacity: (Int) -> Unit,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val files = rememberFileActions(folder, desktop, onChange)
    var desktopMenu by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val folderName = stringResource(R.string.folder_new)
    var dragging by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var menuFor by remember { mutableStateOf<DesktopItem?>(null) }
    var openFolder by remember { mutableStateOf<Int?>(null) }

    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val cols = if (maxWidth > 600.dp) 6 else 4
        val cellW = maxWidth / cols
        // Fill the screen, or grow (and scroll) when there are items further down.
        val lastRow = (desktop.items.maxOfOrNull { it.cell } ?: 0) / cols
        val rows = maxOf((minHeight / CellHeight).toInt(), lastRow + 1)
        // One spare row, so there is always room to add an app.
        LaunchedEffect(cols, rows) { onCapacity(cols * (rows + 1)) }
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { CellHeight.toPx() }

        Box(
            Modifier.fillMaxWidth().height(maxOf(minHeight, CellHeight * rows)).pointerInput(desktop, cols) {
                detectTapGestures(onLongPress = { p ->
                    val cell = (p.y / cellHpx).toInt() * cols + (p.x / cellWpx).toInt().coerceIn(0, cols - 1)
                    if (desktop.at(cell) == null) desktopMenu = true
                })
            },
        )
        desktop.items.forEach { item ->
            val col = item.cell % cols
            val row = item.cell / cols
            val isDragged = dragging == item.cell
            val base = IntOffset((col * cellWpx).roundToInt(), (row * cellHpx).roundToInt())
            Box(
                Modifier
                    .offset {
                        if (isDragged) base + IntOffset(dragOffset.x.roundToInt(), dragOffset.y.roundToInt()) else base
                    }
                    .size(cellW, CellHeight)
                    .zIndex(if (isDragged) 1f else 0f)
                    .scale(if (isDragged) 1.12f else 1f)
                    // Outside the drag detector, which then sees the release first: a long press must
                    // open the menu, never the item.
                    .clickable {
                        when (item) {
                            is DesktopItem.App -> apps[item.pkg]?.let(onLaunch)
                            is DesktopItem.Folder -> openFolder = item.cell
                            is DesktopItem.Entry -> folder.files[item.name]?.let { onOpenIntent(desktopFileIntent(context, it)) }
                        }
                    }
                    .pointerInput(item.cell, desktop) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = item.cell; dragOffset = Offset.Zero },
                            onDrag = { change, amount -> change.consume(); dragOffset += amount },
                            onDragEnd = {
                                val moved = abs(dragOffset.x) > cellWpx / 3 || abs(dragOffset.y) > cellHpx / 3
                                if (!moved) {
                                    menuFor = item
                                } else {
                                    val tc = ((col * cellWpx + dragOffset.x + cellWpx / 2) / cellWpx).toInt().coerceIn(0, cols - 1)
                                    val tr = ((row * cellHpx + dragOffset.y + cellHpx / 2) / cellHpx).toInt().coerceIn(0, rows - 1)
                                    val to = tr * cols + tc
                                    val moving = (item as? DesktopItem.Entry)?.let { folder.files[it.name] }
                                    val target = (desktop.at(to) as? DesktopItem.Entry)?.let { folder.files[it.name] }
                                    if (moving != null && target != null && moving != target && target.isDirectory) {
                                        files.moveInto(moving, target)
                                    } else {
                                        onChange(desktop.drop(item.cell, to, folderName))
                                    }
                                }
                                dragging = null
                                dragOffset = Offset.Zero
                            },
                            onDragCancel = { dragging = null; dragOffset = Offset.Zero },
                        )
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                when (item) {
                    is DesktopItem.App -> apps[item.pkg]?.let { DesktopIcon(it.label) { AppIcon(it.icon, Modifier.size(44.dp)) } }
                    is DesktopItem.Folder -> DesktopIcon(item.name) { FolderIcon(item.pkgs.mapNotNull { apps[it] }) }
                    is DesktopItem.Entry -> folder.files[item.name]?.let { f -> DesktopIcon(item.name) { FileIcon(f) } }
                }
            }
        }
    }

    if (desktopMenu) {
        DesktopMenu(folder, files, onOpenIntent, onWidgets, onDismiss = { desktopMenu = false })
    }
    menuFor?.let { item ->
        if (item is DesktopItem.Entry) {
            val file = folder.files[item.name]
            if (file == null) menuFor = null
            else FileMenu(file, files, onOpen = { onOpenIntent(desktopFileIntent(context, file)) }, onDismiss = { menuFor = null })
        } else ItemMenu(item, desktop, apps, onChange = onChange, onDismiss = { menuFor = null })
    }
    openFolder?.let { cell ->
        val folder = desktop.at(cell) as? DesktopItem.Folder
        if (folder == null) openFolder = null
        else FolderDialog(folder, apps, onLaunch = { openFolder = null; onLaunch(it) },
            onRemove = { pkg -> onChange(desktop.removeFromFolder(cell, pkg)) },
            onDismiss = { openFolder = null })
    }
}

@Composable
private fun DesktopIcon(label: String, icon: @Composable () -> Unit) {
    val c = LocalFreedomColors.current
    Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Text(
            label,
            color = c.text,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp)
                .background(c.background.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                .padding(horizontal = 3.dp),
        )
    }
}

/** Folder icon: up to four mini icons in a rounded square. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FolderIcon(apps: List<FreedomApp>) {
    val c = LocalFreedomColors.current
    FlowRow(
        Modifier.size(44.dp).background(c.surface.copy(alpha = 0.85f), RoundedCornerShape(10.dp)).padding(4.dp),
        maxItemsInEachRow = 2,
    ) {
        apps.take(4).forEach { AppIcon(it.icon, Modifier.size(18.dp).padding(1.dp)) }
    }
}

@Composable
private fun ItemMenu(
    item: DesktopItem,
    desktop: Desktop,
    apps: Map<String, FreedomApp>,
    onChange: (Desktop) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    var renaming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf((item as? DesktopItem.Folder)?.name.orEmpty()) }
    val title = when (item) {
        is DesktopItem.App -> apps[item.pkg]?.label ?: item.pkg
        is DesktopItem.Folder -> item.name
        is DesktopItem.Entry -> item.name
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (renaming) {
                    ToolField(name, { name = it }, stringResource(R.string.folder_new))
                } else {
                    when (item) {
                        is DesktopItem.App -> {
                            val pinned = item.pkg in desktop.pinned
                            MenuLine(stringResource(if (pinned) R.string.unpin_taskbar else R.string.pin_taskbar)) {
                                onChange(if (pinned) desktop.unpin(item.pkg) else desktop.pin(item.pkg)); onDismiss()
                            }
                            MenuLine(stringResource(R.string.desktop_remove)) { onChange(desktop.removeAt(item.cell)); onDismiss() }
                        }
                        is DesktopItem.Folder -> {
                            MenuLine(stringResource(R.string.folder_rename)) { renaming = true }
                            MenuLine(stringResource(R.string.folder_remove)) { onChange(desktop.removeAt(item.cell)); onDismiss() }
                        }
                        is DesktopItem.Entry -> Unit // has its own menu: FileMenu
                    }
                }
            }
        },
        confirmButton = {
            if (renaming) TextButton(onClick = {
                if (name.isNotBlank()) onChange(desktop.renameFolder(item.cell, name.trim()))
                onDismiss()
            }) { Text(stringResource(R.string.done), color = c.accent) }
        },
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FolderDialog(
    folder: DesktopItem.Folder,
    apps: Map<String, FreedomApp>,
    onLaunch: (FreedomApp) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    var confirm by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(folder.name) },
        text = {
            Column {
                FlowRow(maxItemsInEachRow = 4) {
                    folder.pkgs.mapNotNull { apps[it] }.forEach { app ->
                        Column(
                            Modifier.width(68.dp).combinedClickable(
                                onClick = { onLaunch(app) },
                                onLongClick = { confirm = app.key },
                            ).padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AppIcon(app.icon, Modifier.size(40.dp).alpha(if (confirm == app.key) 0.4f else 1f))
                            Text(app.label, color = c.text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                confirm?.let { pkg ->
                    MenuLine(stringResource(R.string.remove_from_folder) + ": " + (apps[pkg]?.label ?: pkg)) {
                        onRemove(pkg); confirm = null
                    }
                }
            }
        },
        confirmButton = {},
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}

/** Long-press on an app in the menu or the taskbar: add it to the desktop or pin it to the taskbar. */
@Composable
fun AppOptionsDialog(
    app: FreedomApp,
    desktop: Desktop,
    capacity: Int,
    onChange: (Desktop) -> Unit,
    onEditWebApp: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column {
                if (!desktop.contains(app.key)) {
                    MenuLine(stringResource(R.string.add_desktop)) { onChange(desktop.add(app.key, capacity)); onDismiss() }
                }
                val pinned = app.key in desktop.pinned
                MenuLine(stringResource(if (pinned) R.string.unpin_taskbar else R.string.pin_taskbar)) {
                    onChange(if (pinned) desktop.unpin(app.key) else desktop.pin(app.key)); onDismiss()
                }
                onEditWebApp?.let { edit -> MenuLine(stringResource(R.string.webapp_edit)) { onDismiss(); edit() } }
            }
        },
        confirmButton = {},
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}

@Composable
internal fun MenuLine(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = LocalFreedomColors.current.text,
        fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
    )
}
