package com.arend.freedom.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arend.freedom.core.Catalog
import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.FreedomCategory
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.labelRes
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Tab { STORE, MINE }

private val ErrorRed = Color(0xFFFF5A5A)

/**
 * The Freedom store: browse the official and community catalogs by category, and update or
 * uninstall what is on the phone. It never needs the all-files permission (only the internet),
 * so it fits the Minimal profile. The first-run wizard stays in the Installer.
 *
 * The package and class keep the "updater" name so existing installs receive it as an update.
 */
class UpdaterActivity : FreedomActivity() {

    private val model: StoreModel by viewModels()
    private var language = "en"
    private var tab by mutableStateOf(Tab.STORE)
    private var query by mutableStateOf("")
    private var category by mutableStateOf<FreedomCategory?>(null)

    /** Package of the app whose page is open. */
    private var openApp by mutableStateOf<String?>(null)

    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = model.refreshInstalled()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        language = if (FreedomLocale.current() == "pt") "pt" else "en"
        if (savedInstanceState == null) handle(intent)
        else {
            tab = Tab.entries[savedInstanceState.getInt("tab")]
            openApp = savedInstanceState.getString("app")
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        setFreedomContent { Screen() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (!intent.getBooleanExtra(FreedomContract.EXTRA_STORE_MY_APPS, false)) return
        tab = Tab.MINE
        openApp = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab.ordinal)
        outState.putString("app", openApp)
    }

    override fun onResume() {
        super.onResume()
        model.refreshInstalled()
    }

    override fun onDestroy() {
        unregisterReceiver(packageChanges)
        super.onDestroy()
    }

    /** Android asks for confirmation before removing anything. */
    private fun uninstall(packageName: String) {
        runCatching { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))) }
    }

    private fun open(app: InstalledApp) {
        runCatching { startActivity(app.launch) }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val apps = model.catalog.orEmpty()
        val storeList = rememberLazyListState()
        val mineList = rememberLazyListState()
        Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
            Column(Modifier.fillMaxWidth().background(c.panel).padding(16.dp, 12.dp)) {
                Text(stringResource(R.string.app_name), color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.subtitle), color = c.textDim, fontSize = 12.sp)
            }
            val shown = openApp
            val catalogApp = apps.firstOrNull { it.packageName == shown }
            val installedApp = model.installed[shown]
            if (shown != null && (catalogApp != null || installedApp != null)) {
                BackHandler { openApp = null }
                AppPage(shown, catalogApp, installedApp)
            } else {
                BackHandler(enabled = tab == Tab.MINE) { tab = Tab.STORE }
                val updates = model.updates.size
                Row(Modifier.fillMaxWidth().background(c.panel)) {
                    TabButton(stringResource(R.string.tab_store), tab == Tab.STORE) { tab = Tab.STORE }
                    TabButton(
                        if (updates > 0) stringResource(R.string.tab_mine_count, updates) else stringResource(R.string.tab_mine),
                        tab == Tab.MINE,
                    ) { tab = Tab.MINE }
                }
                if (tab == Tab.STORE) StoreTab(apps, storeList) else MyAppsTab(apps, mineList)
            }
        }
    }

    @Composable
    private fun RowScope.TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Column(Modifier.weight(1f).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                color = if (selected) c.accent else c.textDim,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) c.accent else Color.Transparent))
        }
    }

    // ---- store ----

    @Composable
    private fun StoreTab(apps: List<CatalogApp>, list: LazyListState) {
        if (model.catalog == null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { LoadState() }
            return
        }
        val categories = remember(apps) { Store.categories(apps) }
        // A reload can take the chosen category away.
        val chosen = category?.takeIf { it in categories }
        val sections = remember(apps, query, chosen) { Store.sections(apps, query, chosen, language) }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp)) {
                ToolField(query, { query = it }, stringResource(R.string.search), imeAction = ImeAction.Search)
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp, 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(stringResource(R.string.all), chosen == null) { category = null }
                categories.forEach { cat ->
                    Chip(stringResource(cat.labelRes()), chosen == cat) { category = if (chosen == cat) null else cat }
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (sections.isEmpty()) item { Body(stringResource(R.string.nothing_found)) }
                sections.forEach { section ->
                    item(section.category.id) {
                        Box(Modifier.padding(top = 8.dp)) { ToolLabel(stringResource(section.category.labelRes())) }
                    }
                    items(section.apps, key = { it.packageName }) { StoreRow(it) }
                }
                item("footer") { Footer() }
            }
        }
    }

    @Composable
    private fun StoreRow(app: CatalogApp) {
        val installedApp = model.installed[app.packageName]
        val description = app.description(language)
        AppCard(
            app.packageName, app.name(language), installedApp, app,
            subtitle = app.source?.let { stringResource(R.string.from_source, it) + (if (description.isBlank()) "" else " · $description") }
                ?: description,
        ) { MainAction(app, installedApp) }
    }

    // ---- my apps ----

    @Composable
    private fun MyAppsTab(apps: List<CatalogApp>, list: LazyListState) {
        val byPackage = remember(apps) { apps.associateBy { it.packageName } }
        val updates = model.updates
        val updating = updates.map { it.packageName }.toSet()
        val rest = model.installed.values.filter { it.packageName !in updating }
            .sortedBy { (byPackage[it.packageName]?.name(language) ?: it.label).lowercase() }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.catalog == null) {
                item("state") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LoadState()
                        if (model.error != null) Body(stringResource(R.string.offline_mine))
                    }
                }
            } else if (updates.isEmpty()) {
                item("current") {
                    Text(stringResource(R.string.up_to_date), color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold)
                }
            }
            if (updates.isNotEmpty()) {
                item("updates") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { ToolLabel(stringResource(R.string.updates_label, updates.size)) }
                        ToolButton(
                            stringResource(R.string.update_all),
                            enabled = updates.any { !model.isBusy(it.packageName) },
                        ) { model.install(updates) }
                    }
                }
                items(updates, key = { it.packageName }) { app -> MineRow(app, model.installed[app.packageName]) }
            }
            if (rest.isNotEmpty()) {
                item("installed") {
                    Box(Modifier.padding(top = 8.dp)) { ToolLabel(stringResource(R.string.installed_label, rest.size)) }
                }
                items(rest, key = { it.packageName }) { app -> MineRow(byPackage[app.packageName], app) }
            } else if (updates.isEmpty() && !model.loading) {
                item("none") { Body(stringResource(R.string.none_installed)) }
            }
            if (model.catalog != null) item("footer") { Footer() }
        }
    }

    @Composable
    private fun MineRow(app: CatalogApp?, installedApp: InstalledApp?) {
        val pkg = installedApp?.packageName ?: app?.packageName ?: return
        AppCard(pkg, app?.name(language) ?: installedApp?.label ?: pkg, installedApp, app, installedApp?.versionName.orEmpty()) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (app != null && (model.isBusy(pkg) || model.stateOf(app) == Catalog.State.UPDATE)) MainAction(app, installedApp)
                if (!model.isBusy(pkg)) UninstallAction(pkg, app)
            }
        }
    }

    // ---- app page ----

    @Composable
    private fun AppPage(pkg: String, app: CatalogApp?, installedApp: InstalledApp?) {
        val c = LocalFreedomColors.current
        val name = app?.name(language) ?: installedApp?.label ?: pkg
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "‹ " + stringResource(R.string.back),
                color = c.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.clickable { openApp = null }.padding(end = 16.dp, top = 4.dp, bottom = 4.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, name, installedApp, app, 72.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(name, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(app?.source?.let { stringResource(R.string.from_source, it) } ?: pkg, color = c.textDim, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (app != null) MainAction(app, installedApp)
                else if (installedApp?.launch != null) ActionButton(stringResource(R.string.open), primary = false) { open(installedApp) }
                if (installedApp != null && !model.isBusy(pkg)) UninstallAction(pkg, app)
            }
            (model.jobs[pkg] as? Job.Failed)?.let { Text(stringResource(R.string.failed, it.message), color = ErrorRed, fontSize = 13.sp) }
            app?.description(language)?.takeIf { it.isNotBlank() }?.let { Text(it, color = c.text, fontSize = 15.sp) }
            if (app?.isCommunity == true) Body(stringResource(R.string.community_note))
            if (installedApp != null && Store.isSystem(pkg, app, packageName)) Body(stringResource(R.string.system_note))

            Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(6.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (app != null) {
                    Detail(R.string.category, stringResource(FreedomCategory.fromId(app.category).labelRes()))
                    val size by produceState<Long?>(null, app.apkUrl) { value = withContext(Dispatchers.IO) { Catalog.sizeOf(app.apkUrl) } }
                    Detail(R.string.size, size.let { if (it == null) "…" else if (it < 0) "?" else stringResource(R.string.size_mb, it / 1_000_000.0) })
                    if (app.version > 0) Detail(R.string.version_available, "build ${app.version}")
                    Detail(R.string.source, app.source ?: stringResource(R.string.official))
                }
                if (installedApp != null) Detail(R.string.version_installed, "${installedApp.versionName} (build ${installedApp.versionCode})")
                Detail(R.string.package_name, pkg)
            }
        }
    }

    @Composable
    private fun Detail(label: Int, value: String) {
        val c = LocalFreedomColors.current
        Row {
            Text(stringResource(label), color = c.textDim, fontSize = 13.sp, modifier = Modifier.width(130.dp))
            Text(value, color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }
    }

    // ---- pieces ----

    /** Install, update or open, or how the current job is going. */
    @Composable
    private fun MainAction(app: CatalogApp, installedApp: InstalledApp?) {
        when (val job = model.jobs[app.packageName]) {
            Job.Queued -> Progress(stringResource(R.string.queued))
            Job.Installing -> Progress(stringResource(R.string.installing))
            is Job.Downloading -> Progress(
                job.percent?.takeIf { it >= 0 }?.let { stringResource(R.string.downloading_percent, it) } ?: stringResource(R.string.downloading),
            )
            is Job.Confirm -> ActionButton(stringResource(R.string.confirm)) { model.openConfirmation(job.intent) }
            is Job.Failed -> ActionButton(stringResource(R.string.retry)) { model.install(listOf(app)) }
            null -> when (model.stateOf(app)) {
                Catalog.State.NOT_INSTALLED -> ActionButton(stringResource(R.string.install)) { model.install(listOf(app)) }
                Catalog.State.UPDATE -> ActionButton(stringResource(R.string.update)) { model.install(listOf(app)) }
                Catalog.State.CURRENT ->
                    if (installedApp?.launch != null) ActionButton(stringResource(R.string.open), primary = false) { open(installedApp) }
                    else Progress(stringResource(R.string.installed))
            }
        }
    }

    @Composable
    private fun UninstallAction(pkg: String, app: CatalogApp?) {
        if (Store.isSystem(pkg, app, packageName)) Progress(stringResource(R.string.system_app))
        else ActionButton(stringResource(R.string.uninstall), primary = false) { uninstall(pkg) }
    }

    /** Like ToolButton, but compact enough to leave room for the text of a card. */
    @Composable
    private fun ActionButton(label: String, primary: Boolean = true, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        val shape = RoundedCornerShape(4.dp)
        Text(
            label,
            color = if (primary) c.background else c.text,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .background(if (primary) c.accent else Color.Transparent)
                .border(1.dp, c.accent, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }

    @Composable
    private fun Progress(text: String) =
        Text(text, color = LocalFreedomColors.current.textDim, fontFamily = TerminalFont, fontSize = 12.sp)

    @Composable
    private fun AppCard(
        pkg: String,
        name: String,
        installedApp: InstalledApp?,
        app: CatalogApp?,
        subtitle: String,
        action: @Composable () -> Unit,
    ) {
        val c = LocalFreedomColors.current
        Row(
            Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(6.dp)).clickable { openApp = pkg }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(pkg, name, installedApp, app, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = c.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val failed = model.jobs[pkg] as? Job.Failed
                val text = failed?.let { stringResource(R.string.failed, it.message) } ?: subtitle
                if (text.isNotBlank()) {
                    Text(
                        text, color = if (failed != null) ErrorRed else c.textDim,
                        fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            action()
        }
    }

    @Composable
    private fun AppIcon(pkg: String, name: String, installedApp: InstalledApp?, app: CatalogApp?, size: Dp) {
        val c = LocalFreedomColors.current
        val context = LocalContext.current.applicationContext
        val icon by produceState<Bitmap?>(null, pkg, installedApp?.versionCode, app?.iconUrl) {
            value = withContext(Dispatchers.IO) { StoreIcons.load(context, pkg, installedApp?.versionCode, app?.iconUrl) }
        }
        val shape = RoundedCornerShape(size / 5)
        when (val bitmap = icon) {
            null -> Box(Modifier.size(size).background(c.panel, shape).border(1.dp, c.accent.copy(alpha = 0.4f), shape), Alignment.Center) {
                Text(name.take(1).uppercase(), color = c.accent, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
            }
            else -> Image(bitmap.asImageBitmap(), null, Modifier.size(size).clip(shape))
        }
    }

    @Composable
    private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        val shape = RoundedCornerShape(50)
        Text(
            label,
            color = if (selected) c.background else c.text,
            fontSize = 13.sp,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .background(if (selected) c.accent else c.surface)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }

    @Composable
    private fun LoadState() {
        val error = model.error
        if (error == null) Body(stringResource(R.string.checking))
        else {
            Body(stringResource(R.string.error, error))
            ToolButton(stringResource(R.string.retry)) { model.reload() }
        }
    }

    @Composable
    private fun Footer() {
        val c = LocalFreedomColors.current
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            model.error?.let { Text(stringResource(R.string.error, it), color = ErrorRed, fontSize = 12.sp) }
            if (model.failedCatalogs > 0) {
                Text(stringResource(R.string.catalogs_failed, model.failedCatalogs), color = c.textDim, fontSize = 12.sp)
            }
            ToolButton(stringResource(if (model.loading) R.string.checking else R.string.refresh), enabled = !model.loading, primary = false) {
                model.reload()
            }
        }
    }

    @Composable
    private fun Body(text: String) = Text(text, color = LocalFreedomColors.current.textDim, fontSize = 14.sp)
}
