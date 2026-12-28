package com.arend.freedom.launcher

import android.graphics.drawable.Drawable
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.core.graphics.drawable.toBitmap
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.FreedomCategory
import com.arend.freedom.core.FreedomPerformance
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.labelRes
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.BuiltinWallpaper
import com.arend.freedom.core.ui.BuiltinWallpapers
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    apps: List<FreedomApp>,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    hasStorage: Boolean,
    refreshKey: Int,
    isDefaultHome: Boolean,
    themeName: String,
    onLaunch: (FreedomApp) -> Unit,
    onRequestStorage: () -> Unit,
    onRequestDefault: () -> Unit,
    onNextTheme: () -> Unit,
    onAndroidSettings: () -> Unit,
    onExit: () -> Unit,
    onAddApps: () -> Unit,
    onAddWebApp: () -> Unit = {},
    onEditWebApp: (FreedomApp) -> Unit = {},
    lite: Boolean = false,
    running: List<FreedomApp> = emptyList(),
    onCloseRunning: (FreedomApp) -> Unit = {},
    desktop: Desktop = Desktop(),
    onDesktopChange: (Desktop) -> Unit = {},
    desktopFolder: DesktopFolder,
    onCapacity: (Int) -> Unit = {},
    capacity: Int = 16,
    /** Goes up when the Home button is pressed on the desktop: back to the first page. */
    homePresses: Int = 0,
    onOpenIntent: (android.content.Intent) -> Unit = {},
) {
    val byPkg = remember(apps) { apps.associateBy { it.key } }
    var optionsFor by remember { mutableStateOf<FreedomApp?>(null) }
    var widgetsOpen by remember { mutableStateOf(false) }
    val pager = rememberPagerState { Desktop.PAGES }
    LaunchedEffect(homePresses) { if (homePresses > 0) pager.animateScrollToPage(0) }
    val c = LocalFreedomColors.current
    Box(Modifier.fillMaxSize().background(c.background)) {
        Wallpaper(hasStorage, refreshKey)

        Column(Modifier.fillMaxSize()) {
            StatusBar()
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isDefaultHome) {
                    Notice(
                        title = stringResource(R.string.set_default_title),
                        message = stringResource(R.string.set_default_message),
                        action = stringResource(R.string.set_default_action),
                        onAction = onRequestDefault,
                    )
                }
                if (!hasStorage) {
                    Notice(
                        title = stringResource(com.arend.freedom.core.R.string.freedom_storage_title),
                        message = stringResource(com.arend.freedom.core.R.string.freedom_storage_message),
                        action = stringResource(com.arend.freedom.core.R.string.freedom_allow),
                        onAction = onRequestStorage,
                    )
                }
            }
            DesktopArea(
                desktop = desktop,
                pager = pager,
                apps = byPkg,
                folder = desktopFolder,
                onChange = onDesktopChange,
                onLaunch = onLaunch,
                onCapacity = onCapacity,
                onOpenIntent = onOpenIntent,
                onWidgets = { widgetsOpen = true },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.height(TaskbarHeight))
        }

        AnimatedVisibility(
            visible = menuOpen,
            // Lite mode (older phones): the menu just appears, no animation.
            enter = if (lite) EnterTransition.None else fadeIn() + slideInVertically { it / 8 },
            exit = if (lite) ExitTransition.None else fadeOut() + slideOutVertically { it / 8 },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = TaskbarHeight)
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable { onMenuOpenChange(false) },
                contentAlignment = Alignment.BottomStart,
            ) {
                AppMenu(
                    apps = apps,
                    themeName = themeName,
                    onLaunch = onLaunch,
                    onNextTheme = onNextTheme,
                    onAndroidSettings = onAndroidSettings,
                    onExit = onExit,
                    onAddApps = onAddApps,
                    onAddWebApp = { onMenuOpenChange(false); onAddWebApp() },
                    onAppOptions = { optionsFor = it },
                    onWidgets = { onMenuOpenChange(false); widgetsOpen = true },
                    onTarget = { target ->
                        onMenuOpenChange(false)
                        when (target) {
                            is SearchTarget.Open -> onOpenIntent(target.intent)
                            SearchTarget.Widgets -> widgetsOpen = true
                            SearchTarget.AddApps -> onAddApps()
                            SearchTarget.AndroidSettings -> onAndroidSettings()
                        }
                    },
                )
            }
        }

        Taskbar(
            pinned = desktop.pinned.mapNotNull { byPkg[it] },
            running = running,
            menuOpen = menuOpen,
            onMenu = { onMenuOpenChange(!menuOpen) },
            onLaunch = onLaunch,
            onOptions = { optionsFor = it },
            onClose = onCloseRunning,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        optionsFor?.let { app ->
            AppOptionsDialog(
                app, desktop, pager.currentPage, capacity, onDesktopChange,
                onEditWebApp = { onMenuOpenChange(false); onEditWebApp(app) }.takeIf { app.category == FreedomCategory.WEBAPPS },
                onDismiss = { optionsFor = null },
            )
        }
        if (widgetsOpen) WidgetsDialog(desktop, pager.currentPage, onDesktopChange, onDismiss = { widgetsOpen = false })
    }
}

@Composable
private fun Wallpaper(hasStorage: Boolean, refreshKey: Int) {
    val c = LocalFreedomColors.current
    val file = remember(hasStorage, refreshKey) { FreedomStorage.currentWallpaper() }
    val metrics = LocalContext.current.resources.displayMetrics
    val bitmap = remember(file?.path, file?.lastModified()) {
        file?.let { f ->
            runCatching {
                FreedomPerformance.decodeSampled(f.path, metrics.widthPixels, metrics.heightPixels)?.asImageBitmap()
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
        // Freedom's own wallpapers, drawn in the theme's colors (default: the eagle).
        val id = remember(hasStorage, refreshKey) {
            BuiltinWallpapers.idOf(FreedomStorage.readConfig("wallpaper")) ?: BuiltinWallpapers.DEFAULT
        }
        BuiltinWallpaper(id, c, targetHeightPx = metrics.heightPixels)
    }
}

private val TaskbarHeight = 48.dp

/** Top status bar: Freedom's own clock, network and battery (Android's bar stays hidden). */
@Composable
private fun StatusBar() {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    var battery by remember { mutableStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    var network by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val bm = context.getSystemService(BatteryManager::class.java)
        while (true) {
            now = Date()
            battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            charging = bm?.isCharging == true
            network = networkLabel(context)
            delay(15_000)
        }
    }
    val locale = currentLocale()
    val time = remember(now, locale) { SimpleDateFormat("HH:mm", locale).format(now) }
    val date = remember(now, locale) { SimpleDateFormat("EEE dd MMM", locale).format(now) }
    val style = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 12.sp)
    Row(
        Modifier.fillMaxWidth().height(26.dp).background(c.panel).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, style = style.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.width(8.dp))
        Text(date, style = style.copy(color = c.textDim))
        Spacer(Modifier.weight(1f))
        if (network.isNotEmpty()) Text(network, style = style.copy(color = c.textDim))
        Spacer(Modifier.width(10.dp))
        if (battery >= 0) Text((if (charging) "⚡" else "") + "$battery%", style = style)
    }
}

private fun networkLabel(context: android.content.Context): String = runCatching {
    val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return ""
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "offline"
    when {
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
        else -> "net"
    }
}.getOrDefault("")

/**
 * Bottom taskbar: the apps button (eagle) and the favorite apps, plus the open ones when that
 * is turned on in Settings. Tap opens an app; long-press shows a favorite's options, or takes
 * an open app off the bar.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Taskbar(
    pinned: List<FreedomApp>,
    running: List<FreedomApp>,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onLaunch: (FreedomApp) -> Unit,
    onOptions: (FreedomApp) -> Unit,
    onClose: (FreedomApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalFreedomColors.current
    Row(
        modifier
            .fillMaxWidth()
            .height(TaskbarHeight)
            .background(c.panel)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(if (menuOpen) c.accent.copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(6.dp))
                .clickable(onClick = onMenu),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(com.arend.freedom.core.R.drawable.ic_freedom_eagle),
                contentDescription = "Menu",
                colorFilter = ColorFilter.tint(c.accent),
                modifier = Modifier.size(28.dp),
            )
        }
        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(c.textDim.copy(alpha = 0.4f)))
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val runningKeys = running.map { it.key }.toSet()
            // Favorites first (always there), then other open apps.
            val shown = pinned + running.filter { r -> pinned.none { it.key == r.key } }
            items(shown, key = { it.key }) { app ->
                val isPinned = pinned.any { it.key == app.key }
                Column(
                    Modifier
                        .size(40.dp)
                        .combinedClickable(
                            onClick = { onLaunch(app) },
                            onLongClick = { if (isPinned) onOptions(app) else onClose(app) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AppIcon(app.icon, Modifier.size(28.dp))
                    // Small line under the icon marks open apps, like desktop taskbars mark open windows.
                    Box(
                        Modifier.padding(top = 3.dp).width(14.dp).height(2.dp)
                            .background(if (app.key in runningKeys) c.accent else Color.Transparent),
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AppMenu(
    apps: List<FreedomApp>,
    themeName: String,
    onLaunch: (FreedomApp) -> Unit,
    onNextTheme: () -> Unit,
    onAndroidSettings: () -> Unit,
    onExit: () -> Unit,
    onAddApps: () -> Unit,
    onAppOptions: (FreedomApp) -> Unit = {},
    onWidgets: () -> Unit = {},
    onTarget: (SearchTarget) -> Unit = {},
    onAddWebApp: () -> Unit = {},
) {
    val c = LocalFreedomColors.current
    var query by remember { mutableStateOf("") }
    val searching = query.isNotBlank()
    // These two categories always show their header (even empty) so their "+" is reachable.
    val alwaysShown = setOf(FreedomCategory.WEBAPPS, FreedomCategory.ANDROID)
    // Browsing: apps by category. Searching: best matches first, then settings, files, terminal.
    val grouped = if (searching) {
        // Match the name, the package and any extra keywords (web-app tags, host).
        val ranked = apps.mapNotNull { app ->
            Search.scoreAny(query, app.label, listOf(app.packageName) + app.keywords)?.let { it to app }
        }.sortedByDescending { it.first }.map { it.second }
        if (ranked.isEmpty()) emptyList() else listOf(null to ranked)
    } else {
        FreedomCategory.entries.map { cat -> cat to apps.filter { it.category == cat } }
            .filter { it.second.isNotEmpty() || it.first in alwaysShown }
    }
    val results = rememberSearch(if (searching) query else "")

    Column(
        Modifier
            .padding(top = 30.dp, start = 6.dp, end = 6.dp, bottom = 6.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .background(c.surface.copy(alpha = 0.97f), RoundedCornerShape(6.dp))
            .border(1.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .clickable(enabled = false) {}
            .padding(10.dp),
    ) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 14.sp),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(c.background, RoundedCornerShape(4.dp))
                .padding(10.dp),
            decorationBox = { inner ->
                if (query.isEmpty()) Text(stringResource(R.string.menu_search), color = c.textDim, fontSize = 14.sp)
                inner()
            },
        )
        Spacer(Modifier.height(8.dp))
        if (grouped.isEmpty() && !searching) {
            Text(stringResource(R.string.menu_empty), color = c.textDim, modifier = Modifier.padding(12.dp))
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            grouped.forEach { (cat, list) ->
                item(key = "h_${cat?.id}") {
                    // The "+" lets the user add a web app or an Android app right from the drawer.
                    val onAdd: (() -> Unit)? = when (cat) {
                        FreedomCategory.WEBAPPS -> onAddWebApp
                        FreedomCategory.ANDROID -> onAddApps
                        else -> null
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(cat?.labelRes() ?: R.string.search_section_apps),
                            color = c.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                        if (onAdd != null) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                "+",
                                color = c.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                modifier = Modifier.clickable(onClick = onAdd).padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
                // Web apps all share the WebApp tool's package/activity, so key by position
                // within the category too — otherwise the LazyColumn gets duplicate keys and crashes.
                itemsIndexed(list, key = { i, app -> "${cat?.id}/$i/${app.packageName}" }) { _, app ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = { onLaunch(app) }, onLongClick = { onAppOptions(app) })
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(app.icon, Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(app.label, color = c.text, fontSize = 15.sp)
                    }
                }
            }
            if (searching) searchSections(query, results, onTarget)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.textDim.copy(alpha = 0.3f)))
        MenuAction(stringResource(R.string.menu_add_apps), onAddApps)
        MenuAction(stringResource(R.string.menu_widgets), onWidgets)
        MenuAction(stringResource(R.string.menu_theme, themeName), onNextTheme)
        MenuAction(stringResource(R.string.menu_android_settings), onAndroidSettings)
        MenuAction(stringResource(R.string.menu_exit), onExit)
    }
}

@Composable
private fun MenuAction(label: String, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    Text(
        label,
        color = c.text,
        fontSize = 14.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
    )
}

@Composable
private fun Notice(title: String, message: String, action: String, onAction: () -> Unit) {
    val c = LocalFreedomColors.current
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .background(c.surface.copy(alpha = 0.95f), RoundedCornerShape(6.dp))
            .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(12.dp),
    ) {
        Text(title, color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(message, color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        Text(
            action.uppercase(),
            color = c.accent,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.clickable(onClick = onAction).padding(vertical = 4.dp),
        )
    }
}

@Composable
internal fun AppIcon(drawable: Drawable, modifier: Modifier) {
    val bitmap = remember(drawable) { drawable.toBitmap(96, 96).asImageBitmap() }
    Image(bitmap, contentDescription = null, modifier = modifier)
}

/** The app's locale, read so Compose recomposes when it changes. */
@Composable
internal fun currentLocale(): Locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
