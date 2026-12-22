package com.arend.freedom.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.FreedomApps
import com.arend.freedom.core.FreedomBackup
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.FreedomPerformance
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.BuiltinWallpaper
import com.arend.freedom.core.ui.BuiltinWallpapers
import androidx.compose.ui.draw.clip
import java.io.File

private enum class Screen { MAIN, THEME, WALLPAPER, LANGUAGE, APPS, ABOUT, BACKUP }

class SettingsActivity : ComponentActivity() {

    private var colors by mutableStateOf<FreedomColors>(FreedomThemes.Eagle)
    private var hasStorage by mutableStateOf(false)
    /** Shared settings usable (directly or through the launcher): no storage permission needed. */
    private var configOk by mutableStateOf(false)
    private var screen by mutableStateOf(Screen.MAIN)
    private var liteMode by mutableStateOf("auto")
    private var lockOn by mutableStateOf(false)
    private var runningOn by mutableStateOf(false)
    private var appliedLanguage = FreedomLocale.SYSTEM

    override fun attachBaseContext(newBase: Context) {
        appliedLanguage = FreedomLocale.current()
        super.attachBaseContext(FreedomLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersive()
        savedInstanceState?.getString("screen")?.let { screen = Screen.valueOf(it) }
        // Opened from the launcher's search straight on a section (theme, wallpaper…).
        if (savedInstanceState == null) {
            intent?.getStringExtra(com.arend.freedom.core.FreedomContract.EXTRA_SETTINGS_SCREEN)?.let { name ->
                Screen.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { screen = it }
            }
        }
        setContent {
            FreedomTheme(colors) {
                BackHandler(enabled = screen != Screen.MAIN) { screen = Screen.MAIN }
                Column(Modifier.fillMaxSize().background(colors.background)) {
                    when (screen) {
                        Screen.MAIN -> MainScreen()
                        Screen.THEME -> ThemeScreen()
                        Screen.WALLPAPER -> WallpaperScreen()
                        Screen.LANGUAGE -> LanguageScreen()
                        Screen.APPS -> AppsScreen()
                        Screen.ABOUT -> AboutScreen()
                        Screen.BACKUP -> BackupScreen()
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", screen.name)
    }

    override fun onResume() {
        super.onResume()
        if (FreedomLocale.current() != appliedLanguage) { recreate(); return }
        enterImmersive()
        hasStorage = FreedomStorage.hasAccess()
        configOk = FreedomStorage.canUseConfig()
        FreedomStorage.ensureLayout()
        colors = FreedomThemes.active()
        liteMode = FreedomPerformance.mode()
        lockOn = FreedomStorage.readConfig("lockscreen") == "on"
        runningOn = FreedomStorage.readConfig("taskbar_running") == "on"
    }

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    // ---------------- screens ----------------

    @Composable
    private fun MainScreen() {
        Header(stringResource(R.string.app_name), onBack = null)
        LazyColumn {
            section(R.string.appearance)
            item { Entry(stringResource(R.string.theme), colors.name) { screen = Screen.THEME } }
            item {
                val wp = FreedomStorage.readConfig("wallpaper")
                Entry(
                    stringResource(R.string.wallpaper),
                    BuiltinWallpapers.idOf(wp)?.let { wallpaperName(it) } ?: wp ?: stringResource(R.string.wallpaper_default),
                ) { screen = Screen.WALLPAPER }
            }
            item {
                Entry(stringResource(R.string.language), languageLabel(FreedomLocale.current())) {
                    screen = Screen.LANGUAGE
                }
            }
            item {
                Entry(stringResource(R.string.menu_apps), stringResource(R.string.menu_apps_summary)) {
                    screen = Screen.APPS
                }
            }
            item {
                val mode = liteMode
                Entry(stringResource(R.string.lite_mode), stringResource(when (mode) {
                    "on" -> R.string.lite_on
                    "off" -> R.string.lite_off
                    else -> R.string.lite_auto
                })) {
                    if (!configOk) return@Entry
                    val nextMode = when (mode) { "auto" -> "on"; "on" -> "off"; else -> null }
                    FreedomPerformance.setLite(nextMode)
                    liteMode = FreedomPerformance.mode()
                }
            }
            item {
                Entry(stringResource(R.string.lock_screen), stringResource(if (lockOn) R.string.lock_on else R.string.off)) {
                    if (FreedomStorage.writeConfig("lockscreen", if (lockOn) "off" else "on")) lockOn = !lockOn
                }
            }
            item {
                Entry(stringResource(R.string.taskbar_running), stringResource(if (runningOn) R.string.taskbar_running_on else R.string.taskbar_running_off)) {
                    if (FreedomStorage.writeConfig("taskbar_running", if (runningOn) "off" else "on")) runningOn = !runningOn
                }
            }
            section(R.string.system)
            item {
                Entry(
                    stringResource(R.string.storage_access),
                    stringResource(if (hasStorage) R.string.granted else R.string.not_granted),
                ) { FreedomStorage.requestAccess(this@SettingsActivity) }
            }
            item {
                Entry(stringResource(R.string.default_home), stringResource(R.string.default_home_summary)) {
                    open(Intent(Settings.ACTION_HOME_SETTINGS))
                }
            }
            item { Entry(stringResource(R.string.android_settings), null) { open(Intent(Settings.ACTION_SETTINGS)) } }
            item {
                Entry(stringResource(R.string.updates), stringResource(R.string.updates_summary)) {
                    val updater = Intent().setClassName(UPDATER_PKG, "$UPDATER_PKG.UpdaterActivity")
                        .putExtra(FreedomContract.EXTRA_STORE_MY_APPS, true)
                    val installer = Intent().setClassName(INSTALLER_PKG, "$INSTALLER_PKG.InstallerActivity")
                        .putExtra("com.arend.freedom.installer.UPDATES", true)
                    runCatching { startActivity(updater) }
                        .recoverCatching { startActivity(installer) }
                        .onFailure { open(Intent(Intent.ACTION_VIEW, Uri.parse("$SOURCE_URL/releases/tag/nightly"))) }
                }
            }
            item { Entry(stringResource(R.string.backup), stringResource(R.string.backup_summary)) { screen = Screen.BACKUP } }
            item { Entry(stringResource(R.string.about), null) { screen = Screen.ABOUT } }
            item {
                Entry(stringResource(R.string.exit), stringResource(R.string.exit_summary)) {
                    open(Intent(Settings.ACTION_HOME_SETTINGS))
                }
            }
        }
    }

    @Composable
    private fun ThemeScreen() {
        Header(stringResource(R.string.theme)) { screen = Screen.MAIN }
        LazyColumn {
            items(FreedomThemes.available()) { name ->
                val t = remember(name) { FreedomThemes.load(name) }
                Row(
                    Modifier.fillMaxWidth().clickable { select(name) }.padding(16.dp, 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.border(1.dp, t.textDim, RoundedCornerShape(4.dp)).padding(4.dp)) {
                        listOf(t.background, t.surface, t.accent, t.text).forEach {
                            Box(Modifier.size(18.dp).background(it))
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(name, color = colors.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    RadioButton(
                        selected = name == colors.name,
                        onClick = { select(name) },
                        colors = RadioButtonDefaults.colors(selectedColor = colors.accent),
                    )
                }
            }
        }
    }

    private fun select(theme: String) {
        FreedomThemes.setActive(theme)
        colors = FreedomThemes.load(theme)
    }

    @Composable
    private fun WallpaperScreen() {
        val context = LocalContext.current
        var current by remember { mutableStateOf(FreedomStorage.readConfig("wallpaper")) }
        var files by remember { mutableStateOf(wallpaperFiles()) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) importWallpaper(context, uri)?.let {
                current = it
                files = wallpaperFiles()
            }
        }
        Header(stringResource(R.string.wallpaper)) { screen = Screen.MAIN }
        // No "system" vs "user" split: the wallpaper list is simply whatever is in Freedom/wallpapers.
        // Listing that folder needs storage access, so ask for it instead of looking empty.
        LazyColumn {
            if (!hasStorage) {
                item {
                    Column(Modifier.padding(16.dp, 8.dp)) {
                        Text(stringResource(R.string.wallpaper_need_storage), color = colors.textDim)
                        Spacer(Modifier.height(8.dp))
                        ToolButton(stringResource(R.string.not_granted)) { FreedomStorage.requestAccess(this@SettingsActivity) }
                    }
                }
            } else {
                item {
                    Entry(stringResource(R.string.wallpaper_import), stringResource(R.string.wallpaper_hint)) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
                if (files.isEmpty()) item {
                    Text(
                        stringResource(R.string.wallpaper_empty),
                        color = colors.textDim,
                        modifier = Modifier.padding(16.dp, 8.dp),
                    )
                }
                items(files, key = { it.name }) { f ->
                    WallpaperRow(f, f.name, current == f.name) {
                        FreedomStorage.writeConfig("wallpaper", f.name)
                        current = f.name
                    }
                }
            }
        }
    }

    @Composable
    private fun wallpaperName(id: String): String = stringResource(
        when (id) {
            "eagle-cyan" -> R.string.wp_eagle
            "circuit-blue" -> R.string.wp_circuit
            "grid-green" -> R.string.wp_grid
            "code-red" -> R.string.wp_code
            "waves-amber" -> R.string.wp_waves
            "lines-violet" -> R.string.wp_lines
            "rings-mono" -> R.string.wp_rings
            else -> R.string.wallpaper_default
        },
    )

    @Composable
    private fun WallpaperRow(file: File?, label: String, selected: Boolean, builtin: String? = null, onClick: () -> Unit) {
        val thumb: ImageBitmap? = remember(file?.path) {
            file?.let {
                runCatching {
                    FreedomPerformance.decodeSampled(it.path, 160, 240)?.asImageBitmap()
                }.getOrNull()
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(56.dp, 84.dp).background(colors.surface, RoundedCornerShape(4.dp))) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (builtin != null) {
                    BuiltinWallpaper(builtin, colors, Modifier.clip(RoundedCornerShape(4.dp)), targetHeightPx = 240)
                }
            }
            Spacer(Modifier.width(16.dp))
            Text(label, color = colors.text, modifier = Modifier.weight(1f))
            RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
        }
    }

    private fun wallpaperFiles(): List<File> =
        FreedomStorage.wallpapers.listFiles { f ->
            f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp")
        }?.sortedBy { it.name.lowercase() }.orEmpty()

    /** Copies a picked image into Freedom/wallpapers and makes it the current wallpaper. */
    private fun importWallpaper(context: Context, uri: Uri): String? = runCatching {
        FreedomStorage.ensureLayout()
        val ext = when (context.contentResolver.getType(uri)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val name = "wallpaper_${System.currentTimeMillis()}.$ext"
        context.contentResolver.openInputStream(uri)!!.use { input ->
            File(FreedomStorage.wallpapers, name).outputStream().use { input.copyTo(it) }
        }
        FreedomStorage.writeConfig("wallpaper", name)
        name
    }.getOrNull()

    @Composable
    private fun LanguageScreen() {
        Header(stringResource(R.string.language)) { screen = Screen.MAIN }
        val current = FreedomLocale.current()
        FreedomLocale.supported.forEach { lang ->
            Row(
                Modifier.fillMaxWidth().clickable { setLanguage(lang) }.padding(16.dp, 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(languageLabel(lang), color = colors.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                RadioButton(
                    selected = lang == current,
                    onClick = { setLanguage(lang) },
                    colors = RadioButtonDefaults.colors(selectedColor = colors.accent),
                )
            }
        }
        if (!configOk) {
            Text(stringResource(R.string.no_storage_feature), color = colors.textDim, modifier = Modifier.padding(16.dp))
        }
    }

    private fun setLanguage(lang: String) {
        if (!configOk) return
        FreedomLocale.set(lang)
        recreate()
    }

    @Composable
    private fun languageLabel(lang: String): String = stringResource(
        when (lang) {
            "en" -> R.string.lang_en
            "pt" -> R.string.lang_pt
            else -> R.string.lang_system
        },
    )

    @Composable
    private fun AppsScreen() {
        val context = LocalContext.current
        var apps by remember { mutableStateOf(installable(context)) }
        Header(stringResource(R.string.menu_apps)) { screen = Screen.MAIN }
        LazyColumn {
            items(apps, key = { it.packageName }) { app ->
                val toggle = { added: Boolean ->
                    FreedomApps.setExtra(context, app.packageName, added)
                    apps = installable(context)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { toggle(!app.isExtra) }.padding(16.dp, 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = remember(app.packageName) { app.icon.toBitmap(96, 96).asImageBitmap() }
                    Image(icon, null, Modifier.size(32.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = colors.text, fontSize = 15.sp)
                        Text(app.packageName, color = colors.textDim, fontSize = 11.sp, fontFamily = TerminalFont)
                    }
                    Checkbox(
                        checked = app.isExtra,
                        onCheckedChange = { toggle(it) },
                        colors = CheckboxDefaults.colors(checkedColor = colors.accent, uncheckedColor = colors.textDim),
                    )
                }
            }
        }
    }

    private fun installable(context: Context): List<FreedomApp> =
        FreedomApps.allInstalled(context).filter { !it.packageName.startsWith(FreedomContract.AUTO_PREFIX) }

    /** Backups of Freedom/config, themes and (optionally) wallpapers in Freedom/backups. */
    @Composable
    private fun BackupScreen() {
        val c = LocalFreedomColors.current
        var withWallpapers by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var backups by remember { mutableStateOf(if (hasStorage) FreedomBackup.list(FreedomStorage.root) else emptyList()) }
        var confirm by remember { mutableStateOf<File?>(null) }
        val created = stringResource(R.string.backup_created)
        val restored = stringResource(R.string.backup_restored)
        val failed = stringResource(R.string.backup_failed)

        fun work(task: () -> String) {
            busy = true
            Thread {
                val text = runCatching(task).getOrElse { failed + " (" + (it.message ?: it.javaClass.simpleName) + ")" }
                runOnUiThread {
                    message = text
                    busy = false
                    backups = FreedomBackup.list(FreedomStorage.root)
                    colors = FreedomThemes.active()
                    lockOn = FreedomStorage.readConfig("lockscreen") == "on"
                    runningOn = FreedomStorage.readConfig("taskbar_running") == "on"
                    liteMode = FreedomPerformance.mode()
                    // A restored backup may bring another language.
                    if (FreedomLocale.current() != appliedLanguage) recreate()
                }
            }.start()
        }

        Header(stringResource(R.string.backup)) { screen = Screen.MAIN }
        if (!hasStorage) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.no_storage_feature), color = c.textDim)
                ToolButton(stringResource(R.string.not_granted)) { FreedomStorage.requestAccess(this@SettingsActivity) }
            }
            return
        }
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            item {
                Text(stringResource(R.string.backup_explain), color = c.textDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                ToolCheck(stringResource(R.string.backup_wallpapers), withWallpapers) { withWallpapers = it }
                ToolButton(stringResource(R.string.backup_create), enabled = !busy) {
                    work { val f = FreedomBackup.create(FreedomStorage.root, withWallpapers); created.format(f.name) }
                }
                message?.let { Text(it, color = c.accent, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp)) }
                Text(
                    stringResource(R.string.backup_list),
                    color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                if (backups.isEmpty()) Text(stringResource(R.string.backup_none), color = c.textDim, fontSize = 13.sp)
            }
            items(backups, key = { it.path }) { f ->
                Column(Modifier.fillMaxWidth().clickable(enabled = !busy) { confirm = f }.padding(vertical = 10.dp)) {
                    Text(f.name, color = c.text, fontFamily = TerminalFont, fontSize = 14.sp)
                    Text(Formatter.formatShortFileSize(this@SettingsActivity, f.length()), color = c.textDim, fontSize = 12.sp)
                }
            }
        }
        confirm?.let { f ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text(stringResource(R.string.backup_restore_title)) },
                text = { Text(stringResource(R.string.backup_restore_message, f.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = null
                        work { restored.format(FreedomBackup.restore(f, FreedomStorage.root)) }
                    }) { Text(stringResource(R.string.backup_restore), color = c.accent) }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.back), color = c.textDim) } },
                containerColor = c.surface,
                titleContentColor = c.accent,
            )
        }
    }

    @Composable
    private fun AboutScreen() {
        val context = LocalContext.current
        var taps by remember { mutableIntStateOf(0) }
        var showEgg by remember { mutableStateOf(false) }
        val version = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        }
        val storage = remember {
            val stat = StatFs(Environment.getDataDirectory().path)
            "${Formatter.formatFileSize(context, stat.availableBytes)} / ${Formatter.formatFileSize(context, stat.totalBytes)}"
        }
        val freedomApps = remember { FreedomApps.query(context).count { it.isOfficial } }

        Header(stringResource(R.string.about)) { screen = Screen.MAIN }
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = androidx.compose.ui.res.painterResource(com.arend.freedom.core.R.drawable.ic_freedom_eagle),
                contentDescription = null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(colors.accent),
                modifier = Modifier.size(96.dp),
            )
            Text("FREEDOM", color = colors.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold,
                fontSize = 22.sp, letterSpacing = 8.sp)
        }
        LazyColumn {
            item {
                // Easter egg: tap the version number five times.
                Entry(stringResource(R.string.freedom_version), version) {
                    taps++
                    if (taps >= 5) { taps = 0; showEgg = true }
                }
            }
            item { Entry(stringResource(R.string.android_version), "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", null) }
            item { Entry(stringResource(R.string.device), "${Build.MANUFACTURER} ${Build.MODEL}", null) }
            item { Entry(stringResource(R.string.storage_free), storage, null) }
            item { Entry(stringResource(R.string.freedom_apps), freedomApps.toString(), null) }
            item { Entry(stringResource(R.string.license), "GPL-3.0", null) }
            item {
                Entry(stringResource(R.string.source), SOURCE_URL) {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
                }
            }
            item {
                Entry(stringResource(R.string.instagram), INSTAGRAM_HANDLE) {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse(INSTAGRAM_URL)))
                }
            }
        }
        if (showEgg) {
            AlertDialog(
                onDismissRequest = { showEgg = false },
                confirmButton = {
                    TextButton(onClick = { showEgg = false }) { Text(stringResource(R.string.ok), color = colors.accent) }
                },
                title = { Text(stringResource(R.string.easter_title), fontFamily = TerminalFont) },
                text = { Text(stringResource(R.string.easter_quote), fontFamily = TerminalFont) },
                containerColor = colors.surface,
                titleContentColor = colors.accent,
                textContentColor = colors.text,
            )
        }
    }

    // ---------------- building blocks ----------------

    @Composable
    private fun Header(title: String, onBack: (() -> Unit)?) {
        Row(
            Modifier.fillMaxWidth().background(colors.panel).padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Text("‹", color = colors.accent, fontSize = 26.sp,
                    modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 10.dp))
            } else Spacer(Modifier.width(10.dp))
            Text(title, color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }

    private fun LazyListScope.section(titleRes: Int) = item {
        Text(stringResource(titleRes), color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
    }

    @Composable
    private fun Entry(title: String, summary: String?, onClick: (() -> Unit)?) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, color = colors.text, fontSize = 16.sp)
            if (summary != null) Text(summary, color = colors.textDim, fontSize = 13.sp)
        }
    }

    private companion object {
        const val SOURCE_URL = "https://github.com/3mersu/freedom"
        const val INSTAGRAM_HANDLE = "@elliot.alderson.404"
        const val INSTAGRAM_URL = "https://instagram.com/elliot.alderson.404"
        const val INSTALLER_PKG = "com.arend.freedom.installer"
        const val UPDATER_PKG = "com.arend.freedom.updater"
    }
}
