package com.arend.freedom.launcher

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.ToolField
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CellHeight = 96.dp
private val GridPadding = 4.dp

/** Holding a dragged icon this close to the side of the screen turns the page. */
private val EdgeWidth = 28.dp
private const val EDGE_HOLD_MS = 700L

/**
 * The icon being dragged. It is drawn over the pages instead of inside one, so it stays under
 * the finger while they turn. Positions are relative to the desktop area.
 */
private class DesktopDrag {
    var item by mutableStateOf<DesktopItem?>(null)
        private set
    private var start = Offset.Zero
    private var touch = Offset.Zero
    var moved by mutableStateOf(Offset.Zero)

    /** Top left corner of the icon, and the finger over it. */
    val position get() = start + moved
    val finger get() = position + touch

    var area: LayoutCoordinates? = null
    val grids = arrayOfNulls<LayoutCoordinates>(Desktop.PAGES)
    val rows = IntArray(Desktop.PAGES) { 1 }

    /** [corner] is where the icon is in the grid of its page, [touch] where the finger is in the icon. */
    fun begin(item: DesktopItem, corner: Offset, touch: Offset) {
        val area = area ?: return
        val grid = grids[item.page] ?: return
        start = area.localPositionOf(grid, corner)
        this.touch = touch
        moved = Offset.Zero
        this.item = item
    }

    /** How far down the grid of [page] a height of the area is; pages scroll on their own. */
    fun yInGrid(page: Int, y: Float): Float {
        val area = area ?: return y
        return grids[page]?.localPositionOf(area, Offset(0f, y))?.y ?: y
    }

    fun end() {
        item = null
        moved = Offset.Zero
    }
}

/**
 * Everything between the status bar and the taskbar: the desktop pages, side by side. Swipe to
 * change page; a dragged icon held at the side of the screen turns the page with it.
 */
@Composable
fun DesktopArea(
    desktop: Desktop,
    pager: PagerState,
    apps: Map<String, FreedomApp>,
    folder: DesktopFolder,
    onChange: (Desktop) -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onCapacity: (Int) -> Unit,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val drag = remember { DesktopDrag() }
    BoxWithConstraints(modifier.fillMaxWidth().onGloballyPositioned { drag.area = it }) {
        val cols = if (maxWidth > 600.dp) 6 else 4
        val width = constraints.maxWidth.toFloat()
        val edgePx = with(LocalDensity.current) { EdgeWidth.toPx() }
        val edge by remember(width, edgePx) {
            derivedStateOf {
                when {
                    drag.item == null || drag.moved.getDistance() < edgePx -> 0
                    drag.finger.x < edgePx -> -1
                    drag.finger.x > width - edgePx -> 1
                    else -> 0
                }
            }
        }
        LaunchedEffect(edge) {
            while (edge != 0) {
                delay(EDGE_HOLD_MS)
                val next = pager.targetPage + edge
                if (next !in 0 until Desktop.PAGES) break
                // Its own coroutine: leaving the edge must not stop the page halfway.
                scope.launch { pager.animateScrollToPage(next) }
            }
        }

        HorizontalPager(
            pager,
            Modifier.fillMaxSize(),
            // Keeps every page alive: the one a drag started on must go on receiving the finger.
            beyondViewportPageCount = Desktop.PAGES - 1,
            userScrollEnabled = drag.item == null,
        ) { page ->
            DesktopPage(page, desktop, pager, cols, drag, apps, folder, onChange, onLaunch, onCapacity, onOpenIntent, onWidgets)
        }
        PageDots(pager, Modifier.align(Alignment.BottomCenter))
        drag.item?.let { item ->
            Box(
                Modifier
                    .offset { drag.position.round() }
                    .size((maxWidth - GridPadding * 2) / cols, CellHeight)
                    .scale(1.12f),
                contentAlignment = Alignment.TopCenter,
            ) { ItemIcon(item, apps, folder) }
        }
    }
}

/** Which page is showing. Sits in the empty strip under the last row of icons. */
@Composable
private fun PageDots(pager: PagerState, modifier: Modifier = Modifier) {
    val c = LocalFreedomColors.current
    val label = stringResource(R.string.desktop_page, pager.currentPage + 1, Desktop.PAGES)
    Row(
        modifier
            .padding(bottom = 4.dp)
            .background(c.background.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(Desktop.PAGES) { page ->
            Box(Modifier.size(6.dp).background(if (page == pager.currentPage) c.accent else c.text.copy(alpha = 0.4f), CircleShape))
        }
    }
}

/** One page: its widgets, then its icon grid. Scrolls when it does not fit. */
@Composable
private fun DesktopPage(
    page: Int,
    desktop: Desktop,
    pager: PagerState,
    cols: Int,
    drag: DesktopDrag,
    apps: Map<String, FreedomApp>,
    folder: DesktopFolder,
    onChange: (Desktop) -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onCapacity: (Int) -> Unit,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
) {
    val density = LocalDensity.current
    var widgetsHeight by remember { mutableStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val left = maxHeight - with(density) { widgetsHeight.toDp() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.onSizeChanged { widgetsHeight = it.height }) { DesktopWidgets(desktop, page, onChange) }
            DesktopGrid(page, desktop, pager, cols, drag, apps, folder, left.coerceAtLeast(CellHeight), onChange, onLaunch, onCapacity, onOpenIntent, onWidgets)
        }
    }
}

/**
 * Icon grid of a page: tap to open, long-press and drag to move. Dropping an app on another app
 * makes a folder; dropping it on a folder puts it inside. Long-press without moving opens the item menu.
 */
@Composable
private fun DesktopGrid(
    page: Int,
    desktop: Desktop,
    pager: PagerState,
    cols: Int,
    drag: DesktopDrag,
    apps: Map<String, FreedomApp>,
    folder: DesktopFolder,
    minHeight: Dp,
    onChange: (Desktop) -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onCapacity: (Int) -> Unit,
    onOpenIntent: (Intent) -> Unit,
    onWidgets: () -> Unit,
) {
    val context = LocalContext.current
    val files = rememberFileActions(folder, desktop, page, onChange)
    var desktopMenu by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val folderName = stringResource(R.string.folder_new)
    var menuFor by remember { mutableStateOf<DesktopItem?>(null) }
    var openFolder by remember { mutableStateOf<Int?>(null) }
    val items = remember(desktop, page) { desktop.items.filter { it.page == page } }

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = GridPadding).onGloballyPositioned { drag.grids[page] = it }) {
        val cellW = maxWidth / cols
        // Fill the screen, or grow (and scroll) when there are items further down.
        val lastRow = (items.maxOfOrNull { it.cell } ?: 0) / cols
        val rows = maxOf((minHeight / CellHeight).toInt(), lastRow + 1)
        SideEffect { drag.rows[page] = rows }
        // One spare row, so there is always room to add an app.
        val showing = pager.currentPage == page
        LaunchedEffect(cols, rows, showing) { if (showing) onCapacity(cols * (rows + 1)) }
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { CellHeight.toPx() }
        val paddingPx = with(density) { GridPadding.toPx() }

        Box(
            Modifier.fillMaxWidth().height(maxOf(minHeight, CellHeight * rows)).pointerInput(desktop, cols) {
                detectTapGestures(onLongPress = { p ->
                    val cell = (p.y / cellHpx).toInt() * cols + (p.x / cellWpx).toInt().coerceIn(0, cols - 1)
                    if (desktop.at(cell, page) == null) desktopMenu = true
                })
            },
        )
        items.forEach { item ->
            val corner = Offset(item.cell % cols * cellWpx, item.cell / cols * cellHpx)
            Box(
                Modifier
                    .offset { corner.round() }
                    .size(cellW, CellHeight)
                    // The dragged icon is drawn by DesktopArea, over the pages.
                    .alpha(if (drag.item == item) 0f else 1f)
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
                            onDragStart = { drag.begin(item, corner, it) },
                            onDrag = { change, amount -> change.consume(); drag.moved += amount },
                            onDragEnd = {
                                val toPage = pager.targetPage
                                val moved = toPage != page || abs(drag.moved.x) > cellWpx / 3 || abs(drag.moved.y) > cellHpx / 3
                                if (!moved) {
                                    menuFor = item
                                } else {
                                    val center = drag.position + Offset(cellWpx / 2, cellHpx / 2)
                                    val tc = ((center.x - paddingPx) / cellWpx).toInt().coerceIn(0, cols - 1)
                                    val tr = (drag.yInGrid(toPage, center.y) / cellHpx).toInt().coerceIn(0, drag.rows[toPage] - 1)
                                    val to = tr * cols + tc
                                    val moving = (item as? DesktopItem.Entry)?.let { folder.files[it.name] }
                                    val target = (desktop.at(to, toPage) as? DesktopItem.Entry)?.let { folder.files[it.name] }
                                    if (moving != null && target != null && moving != target && target.isDirectory) {
                                        files.moveInto(moving, target)
                                    } else {
                                        onChange(desktop.drop(item.cell, to, folderName, page, toPage))
                                    }
                                }
                                drag.end()
                            },
                            onDragCancel = { drag.end() },
                        )
                    },
                contentAlignment = Alignment.TopCenter,
            ) { ItemIcon(item, apps, folder) }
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
        val folder = desktop.at(cell, page) as? DesktopItem.Folder
        if (folder == null) openFolder = null
        else FolderDialog(folder, apps, onLaunch = { openFolder = null; onLaunch(it) },
            onRemove = { pkg -> onChange(desktop.removeFromFolder(cell, pkg, page)) },
            onDismiss = { openFolder = null })
    }
}

@Composable
private fun ItemIcon(item: DesktopItem, apps: Map<String, FreedomApp>, folder: DesktopFolder) {
    when (item) {
        is DesktopItem.App -> apps[item.pkg]?.let { DesktopIcon(it.label) { AppIcon(it.icon, Modifier.size(44.dp)) } }
        is DesktopItem.Folder -> DesktopIcon(item.name) { FolderIcon(item.pkgs.mapNotNull { apps[it] }) }
        is DesktopItem.Entry -> folder.files[item.name]?.let { f -> DesktopIcon(item.name) { FileIcon(f) } }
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
                            MenuLine(stringResource(R.string.desktop_remove)) { onChange(desktop.removeAt(item.cell, item.page)); onDismiss() }
                        }
                        is DesktopItem.Folder -> {
                            MenuLine(stringResource(R.string.folder_rename)) { renaming = true }
                            MenuLine(stringResource(R.string.folder_remove)) { onChange(desktop.removeAt(item.cell, item.page)); onDismiss() }
                        }
                        is DesktopItem.Entry -> Unit // has its own menu: FileMenu
                    }
                }
            }
        },
        confirmButton = {
            if (renaming) TextButton(onClick = {
                if (name.isNotBlank()) onChange(desktop.renameFolder(item.cell, name.trim(), item.page))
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

/** Long-press on an app in the menu or the taskbar: add it to a desktop page or pin it to the taskbar. */
@Composable
fun AppOptionsDialog(
    app: FreedomApp,
    desktop: Desktop,
    page: Int,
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
                    MenuLine(stringResource(R.string.add_desktop)) { onChange(desktop.add(app.key, capacity, page)); onDismiss() }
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
