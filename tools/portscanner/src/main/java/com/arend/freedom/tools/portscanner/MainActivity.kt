package com.arend.freedom.tools.portscanner

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.R as CoreR
import com.arend.freedom.core.termux.Termux
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.TermuxConsentDialog
import com.arend.freedom.core.ui.TermuxOption
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Freedom "Port Scanner": finds open TCP/UDP ports on a host the user is allowed to test.
 * Two backends: the built-in Kotlin socket scanner ([PortScanner]/[ScanViewModel]) and, when the
 * "Use Termux" option is on, nmap through Termux ([Nmap]/[NmapScanService]). This file is the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val scan: ScanViewModel by viewModels()

    /** Bumped on each resume so the screen re-checks Termux after the user grants a permission etc. */
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    private enum class Dialog { NONE, INSTALL_APP, INSTALL_PKG }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        val focus = LocalFocusManager.current
        val state by scan.state.collectAsState()
        val termux by scan.termux.collectAsState()
        val nmap by NmapScanHub.state.collectAsState()

        var host by rememberSaveable { mutableStateOf("") }
        var protocol by rememberSaveable { mutableStateOf(Protocol.TCP) }
        var portText by rememberSaveable { mutableStateOf(Ports.FIRST_1000) }
        var concurrency by rememberSaveable { mutableFloatStateOf(100f) }
        var timeout by rememberSaveable { mutableFloatStateOf(800f) }
        // Requirement: when Termux is installed, the option starts ticked. Decided once.
        var useTermux by rememberSaveable { mutableStateOf(false) }
        var defaulted by rememberSaveable { mutableStateOf(false) }
        var dialog by remember { mutableStateOf(Dialog.NONE) }

        val target = Ports.cleanHost(host)
        val ports = remember(portText) { Ports.parse(portText) }
        val sliderColors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent)

        LaunchedEffect(Unit) {
            if (!defaulted) {
                useTermux = Termux.isInstalled(context)
                defaulted = true
            }
        }
        // Re-check the backend when the option is on, including after returning from a permission
        // prompt or from installing Termux.
        LaunchedEffect(resumeTick, useTermux) { if (useTermux) scan.refreshTermux(context) }

        val socketRunning = state.running
        val termuxRunning = nmap.running
        val running = if (useTermux) termuxRunning else socketRunning

        LaunchedEffect(socketRunning) {
            val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (socketRunning) window.addFlags(flag) else window.clearFlags(flag)
        }

        fun choose(p: Protocol) {
            if (portText == Ports.common(protocol)) portText = Ports.common(p)
            protocol = p
        }

        fun toggleTermux(want: Boolean) {
            if (!want) { useTermux = false; return }
            useTermux = true
            // Quick, synchronous checks so the first tap reacts at once; the package check is async.
            when {
                !Termux.isInstalled(context) -> dialog = Dialog.INSTALL_APP
                !Termux.hasPermission(context) -> Termux.requestPermission(this@MainActivity)
                else -> scan.refreshTermux(context)
            }
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "portscanner") {
            ToolLabel(stringResource(R.string.host))
            ToolField(host, { host = it }, stringResource(R.string.host_hint))

            ToolLabel(stringResource(R.string.protocol))
            ToolButtons {
                Protocol.entries.forEach { p ->
                    ToolButton(p.name, primary = protocol == p) { choose(p) }
                }
            }
            if (protocol == Protocol.UDP) Text(stringResource(R.string.udp_note), color = c.textDim, fontSize = 12.sp)

            ToolLabel(stringResource(R.string.ports))
            ToolField(portText, { portText = it }, "22,80,8000-8100")
            if (ports == null) Text(stringResource(R.string.ports_invalid), color = c.textDim, fontSize = 12.sp)
            ToolButtons {
                val common = Ports.common(protocol)
                ToolButton(stringResource(R.string.preset_common), primary = portText == common) { portText = common }
                ToolButton(Ports.FIRST_1000, primary = portText == Ports.FIRST_1000) { portText = Ports.FIRST_1000 }
                ToolButton(stringResource(R.string.preset_all), primary = portText == Ports.ALL) { portText = Ports.ALL }
            }

            TermuxOption(
                checked = useTermux,
                onCheckedChange = { toggleTermux(it) },
                status = if (useTermux) termuxStatus(termux.status) else null,
                isError = useTermux && termux.status in ERROR_STATES,
                advantage = stringResource(R.string.nmap_advantage),
                enabled = !running,
            )
            if (useTermux && !running) when (termux.status) {
                TermuxStatus.NEEDS_APP -> ToolButtons {
                    ToolButton(stringResource(CoreR.string.termux_open_page)) { dialog = Dialog.INSTALL_APP }
                }
                TermuxStatus.NEEDS_PERMISSION -> ToolButtons {
                    ToolButton(stringResource(CoreR.string.freedom_allow)) { Termux.requestPermission(this@MainActivity) }
                }
                TermuxStatus.NEEDS_SETUP -> ToolButtons {
                    ToolButton(stringResource(CoreR.string.termux_open_app)) { Termux.open(context) }
                }
                TermuxStatus.NEEDS_PKG -> ToolButtons {
                    ToolButton(stringResource(CoreR.string.termux_install)) { dialog = Dialog.INSTALL_PKG }
                }
                else -> Unit
            }

            // nmap picks its own timing/concurrency, so these only apply to the built-in scanner.
            if (!useTermux) {
                ToolLabel(stringResource(R.string.concurrency, concurrency.roundToInt()))
                Slider(concurrency, { concurrency = it }, valueRange = 10f..200f, steps = 18, colors = sliderColors)
                ToolLabel(stringResource(R.string.timeout, timeout.roundToInt()))
                Slider(timeout, { timeout = it }, valueRange = 200f..3000f, steps = 27, colors = sliderColors)
            }

            val canStart = !running && target.isNotEmpty() && ports != null &&
                (!useTermux || termux.status == TermuxStatus.READY)
            ToolButtons {
                ToolButton(stringResource(R.string.start), enabled = canStart) {
                    focus.clearFocus()
                    if (useTermux) scan.startNmap(context, target, portText, protocol)
                    else ports?.let { scan.start(target, it, protocol, concurrency.roundToInt(), timeout.roundToInt()) }
                }
                ToolButton(stringResource(R.string.stop), primary = false, enabled = running) {
                    if (useTermux) scan.stopNmap(context) else scan.stop()
                }
            }

            if (useTermux) {
                if (nmap.phase != NmapPhase.IDLE) NmapReport(nmap)
            } else {
                if (state.phase != Phase.IDLE) ScanReport(state)
            }
            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }

        when (dialog) {
            Dialog.INSTALL_APP -> TermuxConsentDialog(
                title = stringResource(CoreR.string.termux_app_title),
                message = stringResource(CoreR.string.termux_app_message, Nmap.PACKAGE),
                confirmLabel = stringResource(CoreR.string.termux_open_page),
                onConfirm = { Termux.openInstallPage(context); dialog = Dialog.NONE },
                onDismiss = { dialog = Dialog.NONE },
            )
            Dialog.INSTALL_PKG -> TermuxConsentDialog(
                title = stringResource(CoreR.string.termux_pkg_title, Nmap.PACKAGE),
                message = stringResource(CoreR.string.termux_pkg_message, Nmap.PACKAGE),
                confirmLabel = stringResource(CoreR.string.termux_install),
                onConfirm = { scan.installPackage(context); dialog = Dialog.NONE },
                onDismiss = { dialog = Dialog.NONE },
            )
            Dialog.NONE -> Unit
        }
    }

    @Composable
    private fun termuxStatus(status: TermuxStatus): String = when (status) {
        TermuxStatus.READY -> stringResource(CoreR.string.termux_ready, Nmap.BINARY)
        TermuxStatus.CHECKING -> stringResource(CoreR.string.termux_checking)
        TermuxStatus.INSTALLING -> stringResource(CoreR.string.termux_installing, Nmap.PACKAGE)
        TermuxStatus.NEEDS_APP -> stringResource(CoreR.string.termux_needs_app)
        TermuxStatus.NEEDS_PERMISSION -> stringResource(CoreR.string.termux_needs_permission)
        TermuxStatus.NEEDS_SETUP -> stringResource(CoreR.string.termux_setup_needed)
        TermuxStatus.NEEDS_PKG -> stringResource(CoreR.string.termux_needs_pkg, Nmap.BINARY)
        TermuxStatus.UNKNOWN -> stringResource(CoreR.string.termux_checking)
    }

    /** nmap report: the command, the open ports with service/version, and nmap's raw output. */
    @Composable
    private fun NmapReport(s: NmapState) {
        val c = LocalFreedomColors.current
        val seconds = String.format(Locale.getDefault(), "%.1f", s.elapsedMs / 1000.0)
        when (s.phase) {
            NmapPhase.RUNNING -> Text(stringResource(R.string.nmap_running, s.host), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            NmapPhase.DONE -> {
                val open = s.rows.count { it.open }
                Text(stringResource(R.string.nmap_done, seconds, open), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            NmapPhase.STOPPED -> Text(stringResource(R.string.nmap_stopped, seconds), color = c.accent, fontSize = 13.sp)
            NmapPhase.FAILED -> Text(s.error ?: stringResource(R.string.nmap_err_generic), color = c.textDim, fontSize = 13.sp)
            NmapPhase.IDLE -> Unit
        }

        val openRows = s.rows.filter { it.open }
        if (openRows.isNotEmpty()) {
            ToolLabel(stringResource(R.string.nmap_open_ports))
            ToolOutput(openRows.joinToString("\n") { "✓ " + it.display() })
        }
        if (s.output.isNotEmpty()) {
            ToolLabel(stringResource(R.string.nmap_output))
            ToolOutput(s.output)
        }
    }

    /** Live progress plus the log, newest line first. */
    @Composable
    private fun ScanReport(s: ScanState) {
        val c = LocalFreedomColors.current
        if (s.phase == Phase.RESOLVING) {
            Text(stringResource(R.string.resolving, s.host), color = c.accent, fontSize = 13.sp)
            return
        }
        if (s.ip.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { s.done.toFloat() / s.total },
                modifier = Modifier.fillMaxWidth(),
                color = c.accent,
                trackColor = c.surface,
            )
            Text(
                stringResource(R.string.progress, s.done, s.total, s.done * 100 / s.total, s.lastPort, s.open.size),
                color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            )
        }

        val unknown = stringResource(R.string.unknown_service)
        val lines = buildList {
            val seconds = String.format(Locale.getDefault(), "%.1f", s.elapsedMs / 1000.0)
            when (s.phase) {
                Phase.DONE -> add(stringResource(R.string.log_done, seconds, s.open.size, s.closed, s.noResponse))
                Phase.STOPPED -> add(stringResource(R.string.log_stopped, seconds, s.open.size, s.closed, s.noResponse))
                Phase.HOST_NOT_FOUND -> add(stringResource(R.string.error_host, s.host))
                else -> Unit
            }
            if (s.unreachable > 0) add(stringResource(R.string.log_unreachable, s.unreachable))
            for (port in s.open.takeLast(MAX_LINES).asReversed()) {
                val label = "$port/${s.protocol.name.lowercase()}".padEnd(9)
                add(stringResource(R.string.log_open, label, Ports.service(port, s.protocol) ?: unknown))
            }
            if (s.open.size > MAX_LINES) add(stringResource(R.string.log_more, s.open.size - MAX_LINES))
            if (s.ip.isNotEmpty()) {
                val name = if (s.host == s.ip) s.ip else "${s.host} (${s.ip})"
                add(stringResource(R.string.log_start, name, s.total, s.protocol.name))
            }
        }
        ToolLabel(stringResource(R.string.log))
        ToolOutput(lines.joinToString("\n"))
    }

    private companion object {
        /** Hosts that accept every port would otherwise fill the screen with thousands of lines. */
        const val MAX_LINES = 300

        val ERROR_STATES = setOf(
            TermuxStatus.NEEDS_APP, TermuxStatus.NEEDS_PERMISSION, TermuxStatus.NEEDS_SETUP, TermuxStatus.NEEDS_PKG,
        )
    }
}
