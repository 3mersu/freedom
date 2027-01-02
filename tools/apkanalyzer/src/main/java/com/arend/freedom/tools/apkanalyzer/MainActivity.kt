package com.arend.freedom.tools.apkanalyzer

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.R as CoreR
import com.arend.freedom.core.termux.Termux
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.TermuxConsentDialog
import com.arend.freedom.core.ui.TermuxOption
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import java.util.Locale

/**
 * Freedom "APK Analyzer": inspects an APK without root and without installing it. The native
 * ([ApkAnalyzer]) analysis — manifest, signature, libraries, strings/secrets — always runs in
 * Kotlin. Turning on "Use Termux" adds real decompilation (jadx/apktool) and a version diff through
 * the shared Termux bridge. This file is the UI; the app joins the Freedom menu via the manifest.
 */
class MainActivity : FreedomActivity() {
    private val vm: AnalyzerViewModel by viewModels()
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    private enum class Dialog { NONE, INSTALLED, INSTALL_APP, INSTALL_PKG }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        val state by vm.state.collectAsState()
        val termux by vm.termux.collectAsState()
        val hasSecond by vm.hasSecond.collectAsState()
        val dx by DecompileHub.state.collectAsState()

        var useTermux by rememberSaveable { mutableStateOf(false) }
        var defaulted by rememberSaveable { mutableStateOf(false) }
        var dialog by remember { mutableStateOf(Dialog.NONE) }
        var secondName by rememberSaveable { mutableStateOf("") }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { vm.analyze(context, it, fileName(context, it)) }
        }
        val secondPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { secondName = fileName(context, it); vm.setSecond(context, it, secondName) }
        }

        LaunchedEffect(Unit) {
            if (!defaulted) { useTermux = Termux.isInstalled(context); defaulted = true }
        }
        LaunchedEffect(resumeTick, useTermux, termux.tool) { if (useTermux) vm.refreshTermux(context) }

        fun toggleTermux(want: Boolean) {
            if (!want) { useTermux = false; return }
            useTermux = true
            when {
                !Termux.isInstalled(context) -> dialog = Dialog.INSTALL_APP
                !Termux.hasPermission(context) -> Termux.requestPermission(this@MainActivity)
                else -> vm.refreshTermux(context)
            }
        }

        fun tryStart(result: StartResult) {
            // Storage is the only thing the user can fix here; the rest is handled in the flow.
            if (result == StartResult.NO_STORAGE) FreedomStorage.requestAccess(this@MainActivity)
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "apkanalyzer") {
            ToolButtons {
                ToolButton(stringResource(R.string.pick)) { picker.launch(APK_MIME) }
                ToolButton(stringResource(R.string.pick_installed), primary = false) { dialog = Dialog.INSTALLED }
            }

            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
            if (state.failed) Text(stringResource(R.string.open_failed), color = c.textDim, fontSize = 13.sp)

            state.report?.let { Report(it) }

            if (state.report != null) {
                TermuxOption(
                    checked = useTermux,
                    onCheckedChange = { toggleTermux(it) },
                    status = if (useTermux) termuxStatus(termux) else null,
                    isError = useTermux && termux.status in ERROR_STATES,
                    advantage = stringResource(R.string.dx_advantage),
                    enabled = !dx.running,
                )
                if (useTermux) TermuxSection(termux, dx, hasSecond, secondName,
                    onSetTool = { vm.setTool(context, it) },
                    onInstall = { dialog = Dialog.INSTALL_PKG },
                    onRequestApp = { dialog = Dialog.INSTALL_APP },
                    onOpenTermux = { Termux.open(context) },
                    onAllow = { Termux.requestPermission(this@MainActivity) },
                    onDecompile = { tryStart(vm.decompile(context)) },
                    onStop = { vm.stopDecompile(context) },
                    onPickSecond = { secondPicker.launch(APK_MIME) },
                    onDiff = { tryStart(vm.diff(context)) },
                )
            }

            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }

        when (dialog) {
            Dialog.INSTALLED -> InstalledDialog(
                onPick = { vm.analyzeInstalled(context, it); dialog = Dialog.NONE },
                onDismiss = { dialog = Dialog.NONE },
            )
            Dialog.INSTALL_APP -> TermuxConsentDialog(
                title = stringResource(CoreR.string.termux_app_title),
                message = stringResource(CoreR.string.termux_app_message, termux.tool.pkg),
                confirmLabel = stringResource(CoreR.string.termux_open_page),
                onConfirm = { Termux.openInstallPage(context); dialog = Dialog.NONE },
                onDismiss = { dialog = Dialog.NONE },
            )
            Dialog.INSTALL_PKG -> TermuxConsentDialog(
                title = stringResource(CoreR.string.termux_pkg_title, termux.tool.pkg),
                message = stringResource(CoreR.string.termux_pkg_message, termux.tool.pkg),
                confirmLabel = stringResource(CoreR.string.termux_install),
                onConfirm = { vm.installPackage(context); dialog = Dialog.NONE },
                onDismiss = { dialog = Dialog.NONE },
            )
            Dialog.NONE -> Unit
        }
    }

    // --- Native report ---------------------------------------------------------------------------

    @Composable
    private fun Report(r: ApkReport) {
        val c = LocalFreedomColors.current
        val context = LocalContext.current

        ToolLabel(stringResource(R.string.sec_overview))
        ToolOutput(
            buildString {
                r.label?.let { appendLine(it) }
                appendLine(stringResource(R.string.lbl_package) + ": " + r.packageName)
                appendLine(stringResource(R.string.lbl_version) + ": " + (r.versionName ?: "?") + " (" + r.versionCode + ")")
                appendLine(stringResource(R.string.lbl_sdk, r.minSdk, r.targetSdk))
                append(stringResource(R.string.lbl_size) + ": " + Formatter.formatShortFileSize(context, r.sizeBytes))
            },
        )
        ToolLabel(stringResource(R.string.lbl_sha))
        ToolOutput(r.sha256)

        // Security flags
        ToolLabel(stringResource(R.string.sec_flags))
        ToolOutput(
            buildString {
                appendLine(stringResource(R.string.flag_debuggable, yesNo(r.debuggable)))
                appendLine(stringResource(R.string.flag_allowbackup, yesNo(r.allowBackup)))
                append(stringResource(if (r.cleartextByDefault) R.string.flag_cleartext_default else R.string.flag_cleartext_blocked))
            },
        )
        if (r.debuggable) Text(stringResource(R.string.warn_debuggable), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)

        // Signature
        ToolLabel(stringResource(R.string.sec_signature))
        ToolOutput(
            buildString {
                append(if (r.signingSchemes.isEmpty()) stringResource(R.string.sign_none)
                else stringResource(R.string.sign_schemes, r.signingSchemes.joinToString(", ")))
                r.certificates.forEach {
                    appendLine()
                    appendLine(stringResource(R.string.lbl_cert) + ": " + it.subject)
                    append("SHA-256: " + it.sha256)
                }
            },
        )

        // Permissions
        ToolLabel(stringResource(R.string.sec_permissions, r.permissions.size))
        if (r.permissions.isEmpty()) {
            Text(stringResource(R.string.perms_none), color = c.textDim, fontSize = 12.sp)
        } else {
            val dangerous = r.dangerousPermissions
            val other = r.permissions.filter { !it.dangerous }
            ToolOutput(
                buildString {
                    if (dangerous.isNotEmpty()) {
                        appendLine("⚠ " + stringResource(R.string.perms_dangerous, dangerous.size))
                        dangerous.forEach { appendLine("  " + it.short) }
                    }
                    if (other.isNotEmpty()) {
                        appendLine(stringResource(R.string.perms_other) + ":")
                        append(other.joinToString("\n") { "  " + it.short })
                    }
                }.trimEnd(),
            )
        }

        // Exported components
        ToolLabel(stringResource(R.string.sec_exported, r.exportedComponents.size))
        if (r.exportedComponents.isEmpty()) Text(stringResource(R.string.exported_none), color = c.textDim, fontSize = 12.sp)
        else ToolOutput(r.exportedComponents.joinToString("\n") { it.type + "  " + it.name })

        // Native libs
        ToolLabel(stringResource(R.string.sec_abis))
        if (r.abis.isEmpty()) Text(stringResource(R.string.abis_none), color = c.textDim, fontSize = 12.sp)
        else ToolOutput(r.abis.joinToString("\n") { it.abi + " (" + it.libs.size + "): " + it.libs.joinToString(", ") })

        // Contents
        ToolLabel(stringResource(R.string.sec_contents))
        ToolOutput(stringResource(R.string.contents_summary, r.fileCount, r.dexCount))

        // Findings
        if (r.urls.isNotEmpty()) { ToolLabel(stringResource(R.string.sec_urls, r.urls.size)); ToolOutput(r.urls.joinToString("\n")) }
        if (r.ips.isNotEmpty()) { ToolLabel(stringResource(R.string.sec_ips, r.ips.size)); ToolOutput(r.ips.joinToString("\n")) }
        ToolLabel(stringResource(R.string.sec_secrets, r.secrets.size))
        if (r.secrets.isEmpty()) Text(stringResource(R.string.secrets_none), color = c.textDim, fontSize = 12.sp)
        else ToolOutput(r.secrets.joinToString("\n") { it.label + ": " + it.sample })
    }

    // --- Termux section --------------------------------------------------------------------------

    @Composable
    private fun TermuxSection(
        termux: TermuxUi,
        dx: DecompileState,
        hasSecond: Boolean,
        secondName: String,
        onSetTool: (Decompiler.Tool) -> Unit,
        onInstall: () -> Unit,
        onRequestApp: () -> Unit,
        onOpenTermux: () -> Unit,
        onAllow: () -> Unit,
        onDecompile: () -> Unit,
        onStop: () -> Unit,
        onPickSecond: () -> Unit,
        onDiff: () -> Unit,
    ) {
        val c = LocalFreedomColors.current
        ToolLabel(stringResource(R.string.dx_tool))
        ToolButtons {
            Decompiler.Tool.entries.forEach { t ->
                ToolButton(t.binary, primary = termux.tool == t, enabled = !dx.running) { onSetTool(t) }
            }
        }

        if (!dx.running) when (termux.status) {
            TermuxStatus.NEEDS_APP -> ToolButtons { ToolButton(stringResource(CoreR.string.termux_open_page)) { onRequestApp() } }
            TermuxStatus.NEEDS_PERMISSION -> ToolButtons { ToolButton(stringResource(CoreR.string.freedom_allow)) { onAllow() } }
            TermuxStatus.NEEDS_SETUP -> ToolButtons { ToolButton(stringResource(CoreR.string.termux_open_app)) { onOpenTermux() } }
            TermuxStatus.NEEDS_PKG -> ToolButtons { ToolButton(stringResource(CoreR.string.termux_install)) { onInstall() } }
            else -> Unit
        }

        ToolButtons {
            ToolButton(stringResource(R.string.dx_run), enabled = !dx.running && termux.status == TermuxStatus.READY) { onDecompile() }
            ToolButton(stringResource(R.string.stop), primary = false, enabled = dx.running) { onStop() }
        }

        // Version diff (apktool): pick a second APK, then diff both.
        ToolLabel(stringResource(R.string.sec_diff))
        ToolButtons {
            ToolButton(stringResource(R.string.diff_pick), primary = false, enabled = !dx.running) { onPickSecond() }
            ToolButton(stringResource(R.string.diff_run), enabled = !dx.running && hasSecond && termux.status == TermuxStatus.READY) { onDiff() }
        }
        if (hasSecond) Text(stringResource(R.string.diff_ready, secondName), color = c.textDim, fontSize = 12.sp)

        DecompileReport(dx)
        Text(stringResource(R.string.dx_out_hint), color = c.textDim, fontSize = 11.sp)
    }

    @Composable
    private fun DecompileReport(s: DecompileState) {
        val c = LocalFreedomColors.current
        val seconds = String.format(Locale.getDefault(), "%.1f", s.elapsedMs / 1000.0)
        when (s.phase) {
            DecompilePhase.RUNNING -> Text(stringResource(R.string.dx_running, s.label), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            DecompilePhase.DONE -> Text(stringResource(R.string.dx_done, s.label, seconds), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            DecompilePhase.STOPPED -> Text(stringResource(R.string.dx_stopped, seconds), color = c.accent, fontSize = 13.sp)
            DecompilePhase.FAILED -> Text(s.error ?: stringResource(R.string.dx_err_generic), color = c.textDim, fontSize = 13.sp)
            DecompilePhase.IDLE -> Unit
        }
        if (s.output.isNotEmpty()) { ToolLabel(stringResource(R.string.dx_output)); ToolOutput(s.output) }
    }

    // --- Installed apps picker -------------------------------------------------------------------

    @Composable
    private fun InstalledDialog(onPick: (InstalledApp) -> Unit, onDismiss: () -> Unit) {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
        LaunchedEffect(Unit) { apps = InstalledApps.list(context) }
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = c.panel,
            title = { Text(stringResource(R.string.installed_title), color = c.text, fontWeight = FontWeight.Bold) },
            text = {
                val list = apps
                if (list == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
                } else {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(list) { app ->
                            Column(Modifier.fillMaxWidth().clickable { onPick(app) }.padding(vertical = 8.dp)) {
                                Text(app.label, color = c.text, fontSize = 14.sp)
                                Text(app.packageName, color = c.textDim, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.termux_cancel), color = c.textDim) } },
        )
    }

    @Composable
    private fun termuxStatus(t: TermuxUi): String = when (t.status) {
        TermuxStatus.READY -> stringResource(CoreR.string.termux_ready, t.tool.binary)
        TermuxStatus.CHECKING -> stringResource(CoreR.string.termux_checking)
        TermuxStatus.INSTALLING -> stringResource(CoreR.string.termux_installing, t.tool.pkg)
        TermuxStatus.NEEDS_APP -> stringResource(CoreR.string.termux_needs_app)
        TermuxStatus.NEEDS_PERMISSION -> stringResource(CoreR.string.termux_needs_permission)
        TermuxStatus.NEEDS_SETUP -> stringResource(CoreR.string.termux_setup_needed)
        TermuxStatus.NEEDS_PKG -> stringResource(CoreR.string.termux_needs_pkg, t.tool.binary)
        TermuxStatus.UNKNOWN -> stringResource(CoreR.string.termux_checking)
    }

    @Composable
    private fun yesNo(value: Boolean): String = stringResource(if (value) R.string.yes else R.string.no)

    private fun fileName(context: Context, uri: Uri): String {
        val fromQuery = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        return (fromQuery ?: uri.lastPathSegment?.substringAfterLast('/'))?.takeIf { it.isNotBlank() } ?: "app.apk"
    }

    private companion object {
        val APK_MIME = arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
        val ERROR_STATES = setOf(
            TermuxStatus.NEEDS_APP, TermuxStatus.NEEDS_PERMISSION, TermuxStatus.NEEDS_SETUP, TermuxStatus.NEEDS_PKG,
        )
    }
}
