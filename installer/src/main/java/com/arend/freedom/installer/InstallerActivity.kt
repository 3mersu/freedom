package com.arend.freedom.installer

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.Catalog
import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.PackageInstall
import androidx.compose.runtime.remember
import com.arend.freedom.core.ui.ToolField
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Wizard steps, in order. */
private enum class Step { WELCOME, LICENSE, PERMISSIONS, APPS, THEME, INSTALL, DONE }

private enum class Status { WAITING, DOWNLOADING, CONFIRM, DONE, FAILED }

/** Install profiles the user picks on the apps step. */
private enum class Profile { MINIMAL, COMPLETE, CUSTOM }

class InstallerActivity : ComponentActivity() {

    private var step by mutableStateOf(Step.WELCOME)
    private var language by mutableStateOf("en")
    private var licenseAccepted by mutableStateOf(false)
    private var hasStorage by mutableStateOf(false)
    private var canInstall by mutableStateOf(false)
    private var catalog by mutableStateOf<List<CatalogApp>?>(null)
    private var catalogError by mutableStateOf(false)
    private var catalogErrorDetail by mutableStateOf("")
    private var failedCatalogs by mutableStateOf(0)
    private var catalogsOpen by mutableStateOf(false)
    private var profile by mutableStateOf(Profile.CUSTOM)
    private val sizes = mutableStateMapOf<String, Long>()
    private val selected = mutableStateMapOf<String, Boolean>()
    private val status = mutableStateMapOf<String, Status>()
    private var theme by mutableStateOf(FreedomThemes.Eagle)
    private var installing by mutableStateOf(false)

    // ---- language: kept in the installer's own preferences until the Freedom folder exists ----

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("installer", MODE_PRIVATE)
        val lang = prefs.getString("language", null)
            ?: if (Locale.getDefault().language == "pt") "pt" else "en"
        language = lang
        val config = Configuration(newBase.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private fun chooseLanguage(lang: String) {
        if (lang == language) return
        getSharedPreferences("installer", MODE_PRIVATE).edit().putString("language", lang).apply()
        recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersive()
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_UPDATES, false)) {
            // Opened from Settings > Check for updates: the license was accepted at install time.
            licenseAccepted = true
            step = Step.PERMISSIONS
        }
        savedInstanceState?.let {
            step = Step.valueOf(it.getString("step", Step.WELCOME.name))
            licenseAccepted = it.getBoolean("license")
            theme = FreedomThemes.load(it.getString("theme", FreedomThemes.Eagle.name))
        }
        setContent {
            FreedomTheme(theme) {
                BackHandler(enabled = step.ordinal in 1..Step.THEME.ordinal) { step = Step.entries[step.ordinal - 1] }
                Wizard()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("step", (if (step == Step.INSTALL) Step.THEME else step).name)
        outState.putBoolean("license", licenseAccepted)
        outState.putString("theme", theme.name)
    }

    override fun onResume() {
        super.onResume()
        enterImmersive()
        hasStorage = FreedomStorage.hasAccess()
        canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
    }

    /** Installed versionCode, or -1 when the app is not installed. */
    private fun installedVersion(pkg: String): Long = runCatching {
        val info = packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(-1L)

    private fun stateOf(app: CatalogApp) = Catalog.state(app, installedVersion(app.packageName))

    private fun open(intent: Intent) = runCatching { startActivity(intent) }

    // ---------------- UI ----------------

    @Composable
    private fun Wizard() {
        val c = theme
        Column(Modifier.fillMaxSize().background(c.background)) {
            // Header: eagle + step progress, like a classic Linux installer.
            Row(
                Modifier.fillMaxWidth().background(c.panel).padding(16.dp, 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painterResource(com.arend.freedom.core.R.drawable.ic_freedom_eagle),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(c.accent),
                    modifier = Modifier.size(30.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("FREEDOM", color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Text(stepTitle(step), color = c.textDim, fontSize = 12.sp)
                }
                Text("${step.ordinal + 1}/${Step.entries.size}", color = c.textDim, fontFamily = TerminalFont)
            }
            LinearProgressIndicator(
                progress = { (step.ordinal + 1f) / Step.entries.size },
                modifier = Modifier.fillMaxWidth(),
                color = c.accent,
                trackColor = c.surface,
            )
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (step) {
                    Step.WELCOME -> WelcomeStep()
                    Step.LICENSE -> LicenseStep()
                    Step.PERMISSIONS -> PermissionsStep()
                    Step.APPS -> AppsStep()
                    Step.THEME -> ThemeStep()
                    Step.INSTALL -> InstallStep()
                    Step.DONE -> DoneStep()
                }
            }
            NavBar()
        }
    }

    @Composable
    private fun stepTitle(s: Step) = stringResource(
        when (s) {
            Step.WELCOME -> R.string.step_welcome
            Step.LICENSE -> R.string.step_license
            Step.PERMISSIONS -> R.string.step_permissions
            Step.APPS -> R.string.step_apps
            Step.THEME -> R.string.step_theme
            Step.INSTALL -> R.string.step_install
            Step.DONE -> R.string.step_done
        },
    )

    @Composable
    private fun NavBar() {
        val c = theme
        val canNext = when (step) {
            Step.WELCOME -> true
            Step.LICENSE -> licenseAccepted
            Step.PERMISSIONS -> hasStorage && canInstall
            Step.APPS -> catalog != null && selected.any { it.value } && enoughSpace()
            Step.THEME -> true
            Step.INSTALL -> !installing && status.values.any { it == Status.FAILED }
            Step.DONE -> false
        }
        if (step == Step.DONE) return
        Row(
            Modifier.fillMaxWidth().background(c.panel).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step.ordinal in 1..Step.THEME.ordinal) {
                NavButton(stringResource(R.string.back), enabled = true, primary = false) {
                    step = Step.entries[step.ordinal - 1]
                }
            }
            Spacer(Modifier.weight(1f))
            val label = when (step) {
                Step.THEME -> stringResource(R.string.install)
                Step.INSTALL -> stringResource(R.string.retry)
                else -> stringResource(R.string.next)
            }
            NavButton(label, enabled = canNext, primary = true) { next() }
        }
    }

    private fun next() {
        when (step) {
            Step.PERMISSIONS -> {
                FreedomStorage.ensureLayout()
                FreedomLocale.set(language) // every Freedom app now follows the installer's language
            }
            Step.THEME -> FreedomThemes.setActive(theme.name)
            else -> Unit
        }
        if (step == Step.INSTALL) startInstall() else step = Step.entries[step.ordinal + 1]
    }

    @Composable
    private fun NavButton(label: String, enabled: Boolean, primary: Boolean, onClick: () -> Unit) {
        val c = theme
        val bg = if (primary && enabled) c.accent else Color.Transparent
        val fg = when {
            !enabled -> c.textDim.copy(alpha = 0.5f)
            primary -> c.background
            else -> c.text
        }
        Text(
            label,
            color = fg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(bg, RoundedCornerShape(4.dp))
                .border(1.dp, if (enabled) c.accent else c.textDim.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }

    // ---- steps ----

    @Composable
    private fun ColumnScope.WelcomeStep() {
        val c = theme
        Title(stringResource(R.string.welcome_title))
        Body(stringResource(R.string.welcome_text))
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.choose_language), color = c.accent, fontWeight = FontWeight.Bold)
        listOf("en" to "English", "pt" to "Português").forEach { (code, label) ->
            ChoiceRow(label, selected = language == code) { chooseLanguage(code) }
        }
    }

    @Composable
    private fun ColumnScope.LicenseStep() {
        val c = theme
        Title("GNU GPL v3.0")
        Box(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).padding(14.dp)) {
            Text(stringResource(R.string.license_text), color = c.text, fontSize = 14.sp)
        }
        CheckRow(stringResource(R.string.license_accept), checked = licenseAccepted, enabled = true) {
            licenseAccepted = it
        }
    }

    @Composable
    private fun ColumnScope.PermissionsStep() {
        PermissionRow(
            stringResource(R.string.perm_storage),
            stringResource(R.string.perm_storage_text),
            hasStorage,
        ) { FreedomStorage.requestAccess(this@InstallerActivity) }
        PermissionRow(
            stringResource(R.string.perm_install),
            stringResource(R.string.perm_install_text),
            canInstall,
        ) {
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
    }

    @Composable
    private fun PermissionRow(title: String, text: String, granted: Boolean, onGrant: () -> Unit) {
        val c = theme
        Row(
            Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = c.text, fontWeight = FontWeight.Bold)
                Text(text, color = c.textDim, fontSize = 13.sp)
            }
            Spacer(Modifier.width(12.dp))
            if (granted) Text("✓ " + stringResource(R.string.perm_ok), color = c.accent, fontWeight = FontWeight.Bold)
            else NavButton(stringResource(R.string.perm_grant), enabled = true, primary = true, onClick = onGrant)
        }
    }

    @Composable
    private fun ColumnScope.AppsStep() {
        val c = theme
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { if (catalog == null) loadCatalog() }
        val apps = catalog
        when {
            catalogError -> {
                Body(
                    if (catalogErrorDetail.contains("HTTP 404")) stringResource(R.string.catalog_not_found)
                    else stringResource(R.string.catalog_error) + "\n" + catalogErrorDetail,
                )
                NavButton(stringResource(R.string.retry), enabled = true, primary = true) {
                    scope.launch { loadCatalog() }
                }
            }
            apps == null -> Body(stringResource(R.string.loading_catalog))
            else -> {
                ProfileChips()
                apps.filter { !it.isCommunity }.forEach { AppRow(it) }
                val community = apps.filter { it.isCommunity }
                if (community.isNotEmpty()) {
                    Text(stringResource(R.string.community_apps), color = c.accent, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp))
                    Text(stringResource(R.string.community_warning), color = c.textDim, fontSize = 12.sp)
                    community.forEach { AppRow(it) }
                }
                if (failedCatalogs > 0) Text(stringResource(R.string.catalogs_failed, failedCatalogs), color = c.textDim, fontSize = 12.sp)
                Text(
                    stringResource(R.string.manage_catalogs),
                    color = c.accent,
                    modifier = Modifier.padding(vertical = 8.dp).clickable { catalogsOpen = true },
                )
                if (catalogsOpen) CatalogsDialog { catalog = null; scope.launch { loadCatalog() } }
                if (apps.all { stateOf(it) == Catalog.State.CURRENT }) Body(stringResource(R.string.all_current))
                Spacer(Modifier.height(8.dp))
                val needed = neededBytes()
                Text(stringResource(R.string.space_needed, Formatter.formatShortFileSize(this@InstallerActivity, needed)),
                    color = c.text, fontFamily = TerminalFont)
                Text(stringResource(R.string.space_free, Formatter.formatShortFileSize(this@InstallerActivity, freeBytes())),
                    color = c.text, fontFamily = TerminalFont)
                if (!enoughSpace()) Text(stringResource(R.string.space_not_enough), color = Color(0xFFFF5A5A))
            }
        }
    }

    @Composable
    private fun AppRow(app: CatalogApp) {
        val size = sizes[app.id]
        val state = stateOf(app)
        val tags = listOfNotNull(
            if (app.required) stringResource(R.string.required) else null,
            app.source?.let { stringResource(R.string.from_source, it) },
            when (state) {
                Catalog.State.UPDATE -> stringResource(R.string.update_available)
                Catalog.State.CURRENT -> stringResource(R.string.installed)
                Catalog.State.NOT_INSTALLED -> null
            },
            when {
                size == null -> "…"
                size < 0 -> stringResource(R.string.size_unknown)
                else -> Formatter.formatShortFileSize(this@InstallerActivity, size)
            },
        ).joinToString(" · ")
        CheckRow(
            label = app.name(language),
            checked = selected[app.id] == true,
            // A required app can only be left out when it is already installed.
            enabled = !app.required || state != Catalog.State.NOT_INSTALLED,
            detail = app.description(language) + "\n" + tags,
        ) { selected[app.id] = it; profile = Profile.CUSTOM }
    }

    @Composable
    private fun ColumnScope.ProfileChips() {
        val c = theme
        Text(stringResource(R.string.install_profile), color = c.accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Profile.entries.forEach { p ->
                val on = profile == p
                Text(
                    stringResource(profileLabel(p)),
                    color = if (on) c.background else c.accent,
                    fontFamily = TerminalFont,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .background(if (on) c.accent else Color.Transparent, RoundedCornerShape(4.dp))
                        .border(1.dp, c.accent, RoundedCornerShape(4.dp))
                        .clickable { applyProfile(p) }
                        .padding(vertical = 10.dp),
                )
            }
        }
        Text(stringResource(profileHint(profile)), color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    }

    private fun profileLabel(p: Profile) = when (p) {
        Profile.MINIMAL -> R.string.profile_minimal
        Profile.COMPLETE -> R.string.profile_complete
        Profile.CUSTOM -> R.string.profile_custom
    }

    private fun profileHint(p: Profile) = when (p) {
        Profile.MINIMAL -> R.string.profile_minimal_hint
        Profile.COMPLETE -> R.string.profile_complete_hint
        Profile.CUSTOM -> R.string.profile_custom_hint
    }

    /** Sets the app selection for a profile. Official apps only; a required app that is not yet
     * installed stays selected whatever the profile. */
    private fun applyProfile(p: Profile) {
        profile = p
        val apps = catalog ?: return
        apps.forEach { app ->
            val official = !app.isCommunity
            val state = stateOf(app)
            val base = when (p) {
                Profile.MINIMAL -> official && (app.essential || app.required) && state != Catalog.State.CURRENT
                Profile.COMPLETE -> official && state != Catalog.State.CURRENT
                Profile.CUSTOM -> if (app.isCommunity) state == Catalog.State.UPDATE else state != Catalog.State.CURRENT
            }
            selected[app.id] = base || (app.required && state == Catalog.State.NOT_INSTALLED)
        }
    }

    /** Add or remove community catalogs (saved in Freedom/config/catalogs). */
    @Composable
    private fun CatalogsDialog(onChanged: () -> Unit) {
        val c = theme
        var urls by remember { mutableStateOf(Catalog.parseUrls(FreedomStorage.readConfig(Catalog.CATALOGS_KEY))) }
        var input by remember { mutableStateOf("") }
        var changed by remember { mutableStateOf(false) }
        fun save(list: List<String>) {
            urls = list
            changed = true
            FreedomStorage.writeConfig(Catalog.CATALOGS_KEY, list.joinToString("\n"))
        }
        AlertDialog(
            onDismissRequest = { catalogsOpen = false; if (changed) onChanged() },
            title = { Text(stringResource(R.string.manage_catalogs)) },
            text = {
                Column {
                    Text(stringResource(R.string.catalogs_explain), color = c.textDim, fontSize = 12.sp)
                    urls.forEach { url ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(url, color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text("✕", color = c.accent, modifier = Modifier.clickable { save(urls - url) }.padding(8.dp))
                        }
                    }
                    ToolField(input, { input = it.trim() }, "https://…/index.json")
                    val ok = Catalog.isValidUrl(input) && input !in urls && urls.size < Catalog.MAX_CATALOGS
                    TextButton(onClick = { save(urls + input); input = "" }, enabled = ok) {
                        Text(stringResource(R.string.add_catalog), color = if (ok) c.accent else c.textDim)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { catalogsOpen = false; if (changed) onChanged() }) {
                    Text(stringResource(R.string.ok), color = c.accent)
                }
            },
            containerColor = c.surface,
            titleContentColor = c.accent,
        )
    }

    private suspend fun loadCatalog() {
        catalogError = false
        val fetched = withContext(Dispatchers.IO) {
            runCatching { Catalog.fetchAll(Catalog.parseUrls(FreedomStorage.readConfig(Catalog.CATALOGS_KEY))) }
        }
        failedCatalogs = fetched.getOrNull()?.failedCatalogs ?: 0
        val apps = fetched.getOrNull()?.apps
        if (apps == null) {
            catalogErrorDetail = fetched.exceptionOrNull()?.message.orEmpty()
            catalogError = true
            return
        }
        // Pre-select what is missing or outdated; apps already up to date are left alone.
        // Community apps are never pre-selected for a first install: the user picks them.
        apps.forEach { app ->
            val state = stateOf(app)
            selected.putIfAbsent(app.id, if (app.isCommunity) state == Catalog.State.UPDATE else state != Catalog.State.CURRENT)
        }
        catalog = apps
        apps.forEach { app ->
            sizes[app.id] = withContext(Dispatchers.IO) { Catalog.sizeOf(app.apkUrl) }
        }
    }

    /** Download size + installed size (an installed APK takes roughly twice its download). */
    private fun neededBytes(): Long = catalog.orEmpty()
        .filter { selected[it.id] == true }
        .sumOf { (sizes[it.id] ?: 0L).coerceAtLeast(0L) * 3 }

    private fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    private fun enoughSpace() = neededBytes() <= freeBytes()

    @Composable
    private fun ColumnScope.ThemeStep() {
        FreedomThemes.builtIns.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clickable { theme = t }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Swatch(t)
                Spacer(Modifier.width(14.dp))
                Text(t.name, color = theme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                RadioButton(t.name == theme.name, { theme = t }, colors = RadioButtonDefaults.colors(selectedColor = theme.accent))
            }
        }
    }

    @Composable
    private fun Swatch(t: FreedomColors) {
        Row(Modifier.border(1.dp, t.textDim, RoundedCornerShape(4.dp)).padding(4.dp)) {
            listOf(t.background, t.surface, t.accent, t.text).forEach { Box(Modifier.size(20.dp).background(it)) }
        }
    }

    @Composable
    private fun ColumnScope.InstallStep() {
        val c = theme
        LaunchedEffect(Unit) { if (status.isEmpty()) startInstall() }
        Body(stringResource(R.string.install_confirm_hint))
        catalog.orEmpty().filter { selected[it.id] == true }.forEach { app ->
            val s = status[app.id] ?: Status.WAITING
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(app.name(language), color = c.text, modifier = Modifier.weight(1f))
                Text(
                    stringResource(
                        when (s) {
                            Status.WAITING -> R.string.status_waiting
                            Status.DOWNLOADING -> R.string.status_downloading
                            Status.CONFIRM -> R.string.status_confirm
                            Status.DONE -> R.string.status_done
                            Status.FAILED -> R.string.status_failed
                        },
                    ),
                    color = when (s) {
                        Status.DONE -> c.accent
                        Status.FAILED -> Color(0xFFFF5A5A)
                        else -> c.textDim
                    },
                    fontFamily = TerminalFont,
                )
            }
        }
        if (!installing && status.values.any { it == Status.FAILED }) Body(stringResource(R.string.some_failed))
    }

    private fun startInstall() {
        if (installing) return
        step = Step.INSTALL
        installing = true
        val apps = catalog.orEmpty().filter { selected[it.id] == true && status[it.id] != Status.DONE }
            // Install the launcher last, so the home-screen prompt comes after everything else.
            .sortedBy { it.packageName == FreedomContract.PKG_LAUNCHER }
        val scope = kotlinx.coroutines.MainScope()
        scope.launch {
            for (app in apps) {
                status[app.id] = Status.DOWNLOADING
                val apk = withContext(Dispatchers.IO) {
                    runCatching {
                        val f = File(cacheDir, "${app.id}.apk")
                        Catalog.get(app.apkUrl).let { conn ->
                            try { conn.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } } }
                            finally { conn.disconnect() }
                        }
                        f
                    }.getOrNull()
                }
                if (apk == null) { status[app.id] = Status.FAILED; continue }
                val result = runCatching {
                    PackageInstall.install(this@InstallerActivity, apk) { confirm ->
                        status[app.id] = Status.CONFIRM
                        open(confirm)
                    }
                }.getOrElse { PackageInstall.Result.Failure(it.message ?: "error") }
                apk.delete()
                status[app.id] = if (result is PackageInstall.Result.Success) Status.DONE else Status.FAILED
            }
            installing = false
            if (status.values.all { it == Status.DONE }) step = Step.DONE
        }
    }

    @Composable
    private fun ColumnScope.DoneStep() {
        Title(stringResource(R.string.done_title))
        Body(stringResource(R.string.done_text))
        Spacer(Modifier.height(8.dp))
        NavButton(stringResource(R.string.set_home), enabled = true, primary = true) {
            open(Intent(Settings.ACTION_HOME_SETTINGS))
        }
        NavButton(stringResource(R.string.open_freedom), enabled = true, primary = false) {
            packageManager.getLaunchIntentForPackage(FreedomContract.PKG_LAUNCHER)?.let { open(it) }
            finish()
        }
        Spacer(Modifier.height(16.dp))
        Body(stringResource(R.string.remove_installer_hint))
        Spacer(Modifier.height(4.dp))
        NavButton(stringResource(R.string.remove_installer), enabled = true, primary = false) {
            runCatching {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
            }
        }
    }

    // ---- small building blocks ----

    @Composable
    private fun Title(text: String) =
        Text(text, color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)

    @Composable
    private fun Body(text: String) = Text(text, color = theme.textDim, fontSize = 15.sp)

    @Composable
    private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = theme.accent))
            Text(label, color = theme.text, fontSize = 16.sp)
        }
    }

    @Composable
    private fun CheckRow(
        label: String,
        checked: Boolean,
        enabled: Boolean,
        detail: String? = null,
        onChange: (Boolean) -> Unit,
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = if (enabled) onChange else null,
                enabled = enabled,
                colors = CheckboxDefaults.colors(
                    checkedColor = theme.accent,
                    uncheckedColor = theme.textDim,
                    disabledCheckedColor = theme.accent.copy(alpha = 0.5f),
                ),
            )
            Column {
                Text(label, color = theme.text, fontSize = 16.sp)
                if (detail != null) Text(detail, color = theme.textDim, fontSize = 12.sp)
            }
        }
    }

    companion object {
        /** Start at the app list to install updates (used by Settings). */
        const val EXTRA_UPDATES = "com.arend.freedom.installer.UPDATES"
    }
}
