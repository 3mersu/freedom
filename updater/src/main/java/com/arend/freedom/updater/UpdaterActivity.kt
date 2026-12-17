package com.arend.freedom.updater

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import com.arend.freedom.core.Catalog
import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.PackageInstall
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class Status { IDLE, DOWNLOADING, CONFIRM, DONE, FAILED }

/**
 * The small, always-present half of the installer: it fetches the catalogs and keeps the
 * installed Freedom apps up to date. It never needs the all-files permission (only the
 * internet), so it fits the Minimal profile. The first-run wizard stays in the Installer.
 */
class UpdaterActivity : ComponentActivity() {

    private var colors by mutableStateOf<FreedomColors>(FreedomThemes.Eagle)
    private var language = "en"
    private var catalog by mutableStateOf<List<CatalogApp>?>(null)
    private var error by mutableStateOf<String?>(null)
    private var failedCatalogs by mutableStateOf(0)
    private var loading by mutableStateOf(false)
    private var working by mutableStateOf(false)
    private val status = mutableStateMapOf<String, Status>()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(FreedomLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersive()
        colors = FreedomThemes.active()
        language = if (FreedomLocale.current() == "pt") "pt" else "en"
        setContent { FreedomTheme(colors) { Screen() } }
    }

    private fun installedVersion(pkg: String): Long = runCatching {
        val info = packageManager.getPackageInfo(pkg, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(-1L)

    private fun stateOf(app: CatalogApp) = Catalog.state(app, installedVersion(app.packageName))

    private suspend fun load() {
        loading = true
        error = null
        val fetched = withContext(Dispatchers.IO) {
            runCatching { Catalog.fetchAll(Catalog.parseUrls(FreedomStorage.readConfig(Catalog.CATALOGS_KEY))) }
        }
        loading = false
        fetched.onSuccess { catalog = it.apps; failedCatalogs = it.failedCatalogs }
            .onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    private fun apply(apps: List<CatalogApp>) {
        if (working || apps.isEmpty()) return
        working = true
        MainScope().launch {
            for (app in apps) {
                status[app.id] = Status.DOWNLOADING
                val apk = withContext(Dispatchers.IO) {
                    runCatching {
                        val f = File(cacheDir, "${app.id}.apk")
                        Catalog.get(app.apkUrl).let { conn ->
                            try { conn.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } } } finally { conn.disconnect() }
                        }
                        f
                    }.getOrNull()
                }
                if (apk == null) { status[app.id] = Status.FAILED; continue }
                val result = runCatching {
                    PackageInstall.install(this@UpdaterActivity, apk) { confirm ->
                        status[app.id] = Status.CONFIRM
                        runCatching { startActivity(confirm) }
                    }
                }.getOrElse { PackageInstall.Result.Failure(it.message ?: "error") }
                apk.delete()
                status[app.id] = if (result is PackageInstall.Result.Success) Status.DONE else Status.FAILED
            }
            working = false
        }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        LaunchedEffect(Unit) { if (catalog == null) load() }
        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            val apps = catalog
            when {
                loading && apps == null -> Body(stringResource(R.string.checking))
                error != null && apps == null -> {
                    Body(stringResource(R.string.error, error ?: ""))
                    ToolButton(stringResource(R.string.retry)) { MainScope().launch { load() } }
                }
                apps != null -> {
                    val updates = apps.filter { stateOf(it) == Catalog.State.UPDATE }
                    val installable = apps.filter { stateOf(it) == Catalog.State.NOT_INSTALLED }

                    if (updates.isEmpty() && !working) Text(stringResource(R.string.up_to_date), color = c.accent, fontWeight = FontWeight.Bold)

                    if (updates.isNotEmpty()) {
                        ToolLabel(stringResource(R.string.updates_label, updates.size))
                        ToolButton(stringResource(if (working) R.string.updating else R.string.update_all), enabled = !working) { apply(updates) }
                        updates.forEach { AppRow(it, stringResource(R.string.update_one)) }
                    }

                    if (installable.isNotEmpty()) {
                        ToolLabel(stringResource(R.string.installable_label))
                        installable.forEach { AppRow(it, stringResource(R.string.install_one), muted = it.isCommunity) }
                    }

                    if (failedCatalogs > 0) Text(stringResource(R.string.catalogs_failed, failedCatalogs), color = c.textDim, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    ToolButton(stringResource(R.string.refresh), primary = false, enabled = !loading && !working) {
                        status.clear(); MainScope().launch { load() }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppRow(app: CatalogApp, action: String, muted: Boolean = false) {
        val c = LocalFreedomColors.current
        val s = status[app.id] ?: Status.IDLE
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(app.name(language), color = c.text, fontWeight = FontWeight.Bold)
                val sub = buildString {
                    append(app.description(language))
                    app.source?.let { append("  ·  "); append(stringResource(R.string.from_source, it)) }
                }
                if (sub.isNotBlank()) Text(sub, color = c.textDim, fontSize = 12.sp)
            }
            when (s) {
                Status.IDLE -> ToolButton(action, primary = !muted) { apply(listOf(app)) }
                Status.DONE -> Text("✓", color = c.accent, fontFamily = TerminalFont, fontWeight = FontWeight.Bold)
                Status.FAILED -> Text(stringResource(R.string.failed), color = Color(0xFFFF5A5A), fontFamily = TerminalFont, fontSize = 13.sp)
                else -> Text(stringResource(if (s == Status.CONFIRM) R.string.confirm else R.string.working), color = c.textDim, fontFamily = TerminalFont, fontSize = 13.sp)
            }
        }
    }

    @Composable
    private fun Body(text: String) = Text(text, color = LocalFreedomColors.current.textDim, fontSize = 15.sp)
}
