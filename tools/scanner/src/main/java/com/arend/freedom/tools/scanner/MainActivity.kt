package com.arend.freedom.tools.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import kotlinx.coroutines.delay
import java.io.File
import java.util.Date

private enum class Page { HOME, SCAN, RESULTS, QUARANTINE, SIGNATURES }

class MainActivity : FreedomActivity() {

    private val prefs by lazy { getSharedPreferences("scanner", Context.MODE_PRIVATE) }
    private val sigFile by lazy { File(filesDir, "signatures.bin") }
    private val quarantine by lazy { Quarantine(File(FreedomStorage.root, Scanner.QUARANTINE_DIR)) }
    private val signaturesDir get() = File(FreedomStorage.root, "scanner/signatures")
    private val reportsDir get() = File(FreedomStorage.root, "scanner/reports")

    private var page by mutableStateOf(Page.HOME)
    private var signatures by mutableStateOf(Signatures.builtIn)
    private var hasStorage by mutableStateOf(false)
    private var targets by mutableStateOf<List<Target>>(emptyList())
    private var scanner by mutableStateOf<Scanner?>(null)
    private var scannedLabel by mutableStateOf("")
    private val detections = mutableStateListOf<Detection>()
    private var summary by mutableStateOf("")
    private var reportPath by mutableStateOf("")
    private var updating by mutableStateOf(false)
    private var updateMessage by mutableStateOf("")
    private var confirmDelete by mutableStateOf<Detection?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread { val s = Signatures.load(sigFile); runOnUiThread { signatures = s } }.start()
        setFreedomContent {
            BackHandler(enabled = page != Page.HOME && page != Page.SCAN) { page = Page.HOME }
            when (page) {
                Page.HOME -> Home()
                Page.SCAN -> Scanning()
                Page.RESULTS -> Results()
                Page.QUARANTINE -> QuarantinePage()
                Page.SIGNATURES -> SignaturesPage()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasStorage = FreedomStorage.hasAccess()
        targets = Targets.list(this, getString(R.string.internal_storage))
    }

    override fun onDestroy() {
        scanner?.cancelled = true
        super.onDestroy()
    }

    // ---------------- scanning ----------------

    private fun start(label: String, removable: Boolean, root: () -> Node) {
        val s = Scanner(signatures, removable, apkCheck = ApkInspector(this)::inspect)
        scanner = s
        scannedLabel = label
        detections.clear()
        reportPath = ""
        page = Page.SCAN
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()
        Thread {
            val error = runCatching { s.scan(root()) { d -> runOnUiThread { detections += d } } }.exceptionOrNull()
            val secs = (System.currentTimeMillis() - started) / 1000
            runOnUiThread {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                summary = when {
                    error != null -> getString(R.string.scan_error, error.message ?: error.javaClass.simpleName)
                    s.cancelled -> getString(R.string.scan_cancelled, s.stats.files)
                    else -> getString(R.string.scan_done, s.stats.files, Formatter.formatShortFileSize(this, s.stats.bytes), secs)
                }
                reportPath = writeReport(label, s)
                page = Page.RESULTS
            }
        }.start()
    }

    private fun writeReport(label: String, s: Scanner): String = runCatching {
        if (!hasStorage) return ""
        reportsDir.mkdirs()
        val now = Date()
        val f = File(reportsDir, "scan-" + DateFormat.format("yyyyMMdd-HHmmss", now) + ".txt")
        f.writeText(buildString {
            appendLine("Freedom Scan — ${DateFormat.format("yyyy-MM-dd HH:mm", now)}")
            appendLine("Target: $label")
            appendLine("Files: ${s.stats.files}, unreadable: ${s.stats.skipped}, signatures: ${signatures.size}")
            appendLine()
            if (detections.isEmpty()) appendLine("Nothing found.")
            detections.sortedBy { it.severity }.forEach { d ->
                appendLine("[${d.severity}] ${d.node.path}")
                d.findings.forEach { appendLine("    - ${reason(it)}") }
            }
        })
        f.path
    }.getOrDefault("")

    // ---------------- signatures ----------------

    private fun updateSignatures(urls: List<String>) {
        updating = true
        updateMessage = ""
        Thread {
            val msgs = mutableListOf<String>()
            var merged = signatures
            val before = merged.size
            urls.forEach { url ->
                runCatching { SignatureUpdater.download(url) }
                    .onSuccess { merged = merged.merge(it) }
                    .onFailure { msgs += getString(R.string.update_failed, it.message ?: it.javaClass.simpleName) }
            }
            if (hasStorage) merged = merged.merge(SignatureUpdater.localLists(signaturesDir))
            runCatching { merged.save(sigFile) }
            prefs.edit().putLong("updated", System.currentTimeMillis()).apply()
            msgs.add(0, getString(R.string.update_done, merged.size - before, merged.size))
            runOnUiThread {
                signatures = merged
                updating = false
                updateMessage = msgs.joinToString("\n")
            }
        }.start()
    }

    // ---------------- texts ----------------

    private fun reason(f: Finding): String {
        val res = when (f.code) {
            "known_malware" -> R.string.r_known_malware
            "eicar" -> R.string.r_eicar
            "disguised_exe" -> R.string.r_disguised_exe
            "double_extension" -> R.string.r_double_extension
            "rtlo_name" -> R.string.r_rtlo_name
            "autorun_exec" -> R.string.r_autorun_exec
            "autorun" -> R.string.r_autorun
            "shortcut_worm" -> R.string.r_shortcut_worm
            "root_shortcut" -> R.string.r_root_shortcut
            "root_program" -> R.string.r_root_program
            "office_macro" -> R.string.r_office_macro
            "elf_binary" -> R.string.r_elf_binary
            "disguised_apk" -> R.string.r_disguised_apk
            "apk_accessibility_abuse" -> R.string.r_apk_accessibility_abuse
            "apk_accessibility" -> R.string.r_apk_accessibility
            "apk_sms" -> R.string.r_apk_sms
            "apk_device_admin" -> R.string.r_apk_device_admin
            "apk_dropper" -> R.string.r_apk_dropper
            "apk_spy_like" -> R.string.r_apk_spy_like
            else -> return f.code
        }
        return getString(res, f.detail)
    }

    private fun severityLabel(s: Severity) = getString(
        when (s) {
            Severity.HIGH -> R.string.sev_high
            Severity.MEDIUM -> R.string.sev_medium
            Severity.LOW -> R.string.sev_low
        },
    )

    // ---------------- pages ----------------

    @Composable
    private fun Home() {
        val c = LocalFreedomColors.current
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                val label = uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null } ?: getString(R.string.chosen_folder)
                start(label, DocNode.isRemovable(uri)) { DocNode.root(contentResolver, uri, label) }
            }
        }
        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            ToolLabel(stringResource(R.string.what_to_scan))
            if (!hasStorage) {
                Text(stringResource(R.string.need_storage), color = c.textDim, fontSize = 13.sp)
                ToolButton(stringResource(R.string.allow_storage)) { FreedomStorage.requestAccess(this@MainActivity) }
            } else {
                targets.forEach { t ->
                    ToolButton((if (t.removable) "⏏ " else "") + t.label) { start(t.label, t.removable, t.root) }
                }
                if (targets.none { it.removable }) Text(stringResource(R.string.no_usb), color = c.textDim, fontSize = 12.sp)
            }
            ToolButton(stringResource(R.string.choose_folder), primary = false) { picker.launch(null) }

            ToolLabel(stringResource(R.string.signatures))
            val updated = prefs.getLong("updated", 0)
            Text(
                stringResource(R.string.signatures_count, signatures.size) + " · " +
                    if (updated > 0) DateFormat.getDateFormat(this@MainActivity).format(Date(updated)) else stringResource(R.string.never_updated),
                color = c.text, fontFamily = TerminalFont, fontSize = 13.sp,
            )
            ToolButtons {
                ToolButton(stringResource(R.string.manage_signatures), primary = false) { page = Page.SIGNATURES }
                ToolButton(stringResource(R.string.quarantine), primary = false) { page = Page.QUARANTINE }
            }
            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }

    @Composable
    private fun Scanning() {
        val c = LocalFreedomColors.current
        val s = scanner ?: return
        // Stats change on the scan thread: redraw a few times a second.
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(s) { while (true) { delay(300); tick++ } }
        ToolScreen(stringResource(R.string.scanning, scannedLabel)) {
            Text(
                stringResource(R.string.files_scanned, s.stats.files + tick * 0, Formatter.formatShortFileSize(this@MainActivity, s.stats.bytes)),
                color = c.text, fontFamily = TerminalFont,
            )
            Text(s.stats.current, color = c.textDim, fontSize = 12.sp, maxLines = 2)
            Text(stringResource(R.string.found_so_far, detections.size), color = if (detections.isEmpty()) c.text else c.accent)
            ToolButton(stringResource(R.string.cancel), primary = false) { s.cancelled = true }
            Text(stringResource(R.string.keep_open), color = c.textDim, fontSize = 12.sp)
        }
    }

    @Composable
    private fun Results() {
        val c = LocalFreedomColors.current
        ToolScreen(stringResource(R.string.results), scannedLabel) {
            Text(summary, color = c.text)
            if (reportPath.isNotEmpty()) Text(stringResource(R.string.report_saved, reportPath), color = c.textDim, fontSize = 12.sp)
            if (detections.isEmpty()) {
                Text(stringResource(R.string.nothing_found), color = c.accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
            }
            detections.sortedBy { it.severity }.take(300).forEach { d -> DetectionCard(d) }
            ToolButton(stringResource(R.string.back_home)) { page = Page.HOME }
        }
        confirmDelete?.let { d ->
            AlertDialog(
                onDismissRequest = { confirmDelete = null },
                title = { Text(stringResource(R.string.delete_title)) },
                text = { Text(stringResource(R.string.delete_message, d.node.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        val ok = when (val n = d.node) {
                            is FileNode -> n.file.delete()
                            is DocNode -> n.delete()
                            else -> false
                        }
                        if (ok) detections.remove(d)
                        confirmDelete = null
                    }) { Text(stringResource(R.string.delete), color = c.accent, fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel), color = c.textDim) } },
                containerColor = c.surface,
                titleContentColor = c.accent,
            )
        }
    }

    @Composable
    private fun DetectionCard(d: Detection) {
        val c = LocalFreedomColors.current
        val color = when (d.severity) {
            Severity.HIGH -> Color(0xFFFF5A5A)
            Severity.MEDIUM -> Color(0xFFFFB020)
            Severity.LOW -> c.textDim
        }
        Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp)
                .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                .background(c.surface.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                .padding(10.dp),
        ) {
            Text(severityLabel(d.severity) + " · " + d.node.name, color = color, fontWeight = FontWeight.Bold)
            Text(d.node.path, color = c.textDim, fontSize = 11.sp)
            d.findings.forEach { Text("• " + reason(it), color = c.text, fontSize = 13.sp) }
            ToolButtons {
                val node = d.node
                if (node is FileNode && hasStorage) {
                    ToolButton(stringResource(R.string.quarantine_action)) {
                        if (runCatching { quarantine.put(node.file, d.findings.joinToString { it.code }) }.isSuccess) detections.remove(d)
                    }
                }
                ToolButton(stringResource(R.string.delete), primary = false) { confirmDelete = d }
                ToolButton(stringResource(R.string.ignore), primary = false) { detections.remove(d) }
            }
        }
    }

    @Composable
    private fun QuarantinePage() {
        val c = LocalFreedomColors.current
        var items by remember { mutableStateOf(if (hasStorage) quarantine.list() else emptyList()) }
        ToolScreen(stringResource(R.string.quarantine), stringResource(R.string.quarantine_explain)) {
            if (items.isEmpty()) Text(stringResource(R.string.quarantine_empty), color = c.textDim)
            items.forEach { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(item.originalPath.substringAfterLast('/'), color = c.text, fontWeight = FontWeight.Bold)
                    Text(item.originalPath, color = c.textDim, fontSize = 11.sp)
                    ToolButtons {
                        ToolButton(stringResource(R.string.restore), primary = false) { if (quarantine.restore(item)) items = quarantine.list() }
                        ToolButton(stringResource(R.string.delete), primary = false) { quarantine.delete(item); items = quarantine.list() }
                    }
                }
            }
            ToolButton(stringResource(R.string.back_home)) { page = Page.HOME }
        }
    }

    @Composable
    private fun SignaturesPage() {
        val c = LocalFreedomColors.current
        var key by remember { mutableStateOf(prefs.getString("mb_key", "").orEmpty()) }
        var custom by remember { mutableStateOf(prefs.getString("custom_url", "").orEmpty()) }
        ToolScreen(stringResource(R.string.signatures), stringResource(R.string.signatures_count, signatures.size)) {
            ToolLabel("MalwareBazaar (abuse.ch)")
            Text(stringResource(R.string.mb_explain), color = c.textDim, fontSize = 12.sp)
            ToolField(key, { key = it.trim() }, "Auth-Key")
            ToolLabel(stringResource(R.string.custom_list))
            Text(stringResource(R.string.custom_explain), color = c.textDim, fontSize = 12.sp)
            ToolField(custom, { custom = it.trim() }, "https://…")
            Text(stringResource(R.string.local_explain, signaturesDir.path), color = c.textDim, fontSize = 12.sp)
            ToolButton(stringResource(if (updating) R.string.updating else R.string.update_now), enabled = !updating) {
                prefs.edit().putString("mb_key", key).putString("custom_url", custom).apply()
                if (hasStorage) signaturesDir.mkdirs()
                val urls = listOfNotNull(
                    key.takeIf { it.isNotBlank() }?.let(SignatureUpdater::malwareBazaarRecent),
                    custom.takeIf { it.startsWith("https://") },
                )
                updateSignatures(urls)
            }
            if (updateMessage.isNotEmpty()) Text(updateMessage, color = c.accent, fontSize = 13.sp)
            ToolButton(stringResource(R.string.back_home), primary = false) { page = Page.HOME }
        }
    }
}
