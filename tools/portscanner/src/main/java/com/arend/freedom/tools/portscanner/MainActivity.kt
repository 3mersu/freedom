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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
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
 * The sockets live in [PortScanner] and the scan in [ScanViewModel]; this file is only the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val scan: ScanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val focus = LocalFocusManager.current
        val state by scan.state.collectAsState()

        var host by rememberSaveable { mutableStateOf("") }
        var protocol by rememberSaveable { mutableStateOf(Protocol.TCP) }
        var portText by rememberSaveable { mutableStateOf(Ports.FIRST_1000) }
        var concurrency by rememberSaveable { mutableFloatStateOf(100f) }
        var timeout by rememberSaveable { mutableFloatStateOf(800f) }

        val target = Ports.cleanHost(host)
        val ports = remember(portText) { Ports.parse(portText) }
        val sliderColors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent)

        LaunchedEffect(state.running) {
            val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (state.running) window.addFlags(flag) else window.clearFlags(flag)
        }

        fun choose(p: Protocol) {
            if (portText == Ports.common(protocol)) portText = Ports.common(p)
            protocol = p
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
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

            ToolLabel(stringResource(R.string.concurrency, concurrency.roundToInt()))
            Slider(concurrency, { concurrency = it }, valueRange = 10f..200f, steps = 18, colors = sliderColors)
            ToolLabel(stringResource(R.string.timeout, timeout.roundToInt()))
            Slider(timeout, { timeout = it }, valueRange = 200f..3000f, steps = 27, colors = sliderColors)

            ToolButtons {
                ToolButton(stringResource(R.string.start), enabled = !state.running && target.isNotEmpty() && ports != null) {
                    focus.clearFocus()
                    ports?.let { scan.start(target, it, protocol, concurrency.roundToInt(), timeout.roundToInt()) }
                }
                ToolButton(stringResource(R.string.stop), primary = false, enabled = state.running) { scan.stop() }
            }

            if (state.phase != Phase.IDLE) ScanReport(state)
            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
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
    }
}
