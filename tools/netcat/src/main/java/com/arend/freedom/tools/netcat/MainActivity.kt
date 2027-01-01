package com.arend.freedom.tools.netcat

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen

/**
 * Freedom "Netcat" screen. The connection itself lives in [NetcatService] (a foreground service, so
 * it survives the app going to the background); this file only reads [NetcatHub] and sends through it.
 */
class MainActivity : FreedomActivity() {
    private var pending: (() -> Unit)? = null
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // The connection works without the notification too; either way, go ahead.
        pending?.invoke()
        pending = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    /** Ask for the notification permission (Android 13+) before starting, so the ongoing status shows. */
    private fun withNotification(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pending = action
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        val focus = LocalFocusManager.current
        val status by NetcatHub.status.collectAsState()
        val log by NetcatHub.log.collectAsState()

        var mode by rememberSaveable { mutableStateOf(Mode.LISTEN) }
        var protocol by rememberSaveable { mutableStateOf(Protocol.TCP) }
        var host by rememberSaveable { mutableStateOf("") }
        var listenPort by rememberSaveable { mutableStateOf(Net.DEFAULT_PORT) }
        var connectPort by rememberSaveable { mutableStateOf(Net.DEFAULT_PORT) }
        var ending by rememberSaveable { mutableStateOf(LineEnding.LF) }
        var toSend by rememberSaveable { mutableStateOf("") }

        val cleanHost = Net.cleanHost(host)
        val listenOk = Net.parsePort(listenPort) != null
        val connectOk = Net.parsePort(connectPort) != null && cleanHost.isNotEmpty()

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "netcat") {
            ToolLabel(stringResource(R.string.mode))
            ToolButtons {
                ToolButton(stringResource(R.string.mode_listen), primary = mode == Mode.LISTEN, enabled = !status.busy) { mode = Mode.LISTEN }
                ToolButton(stringResource(R.string.mode_connect), primary = mode == Mode.CONNECT, enabled = !status.busy) { mode = Mode.CONNECT }
            }

            if (mode == Mode.LISTEN) {
                ToolLabel(stringResource(R.string.listen_port))
                ToolField(listenPort, { listenPort = it }, Net.DEFAULT_PORT, number = true)
                if (!listenOk) Text(stringResource(R.string.port_invalid), color = c.textDim, fontSize = 12.sp)
                else Net.parsePort(listenPort)?.let { if (Net.isPrivileged(it)) Text(stringResource(R.string.privileged_hint), color = c.textDim, fontSize = 12.sp) }
                Text(stringResource(R.string.listen_hint), color = c.textDim, fontSize = 12.sp)

                ToolButtons {
                    ToolButton(stringResource(R.string.start), enabled = !status.busy && listenOk) {
                        focus.clearFocus()
                        Net.parsePort(listenPort)?.let { p -> withNotification { NetcatService.listen(context, p) } }
                    }
                    ToolButton(stringResource(R.string.stop), primary = false, enabled = status.busy) { NetcatService.stop(context) }
                }
            } else {
                ToolLabel(stringResource(R.string.protocol))
                ToolButtons {
                    Protocol.entries.forEach { p ->
                        ToolButton(p.name, primary = protocol == p, enabled = !status.busy) { protocol = p }
                    }
                }
                if (protocol == Protocol.UDP) Text(stringResource(R.string.udp_note), color = c.textDim, fontSize = 12.sp)

                ToolLabel(stringResource(R.string.host))
                ToolField(host, { host = it }, stringResource(R.string.host_hint))
                ToolLabel(stringResource(R.string.connect_port))
                ToolField(connectPort, { connectPort = it }, Net.DEFAULT_PORT, number = true)
                if (connectPort.isNotEmpty() && Net.parsePort(connectPort) == null) Text(stringResource(R.string.port_invalid), color = c.textDim, fontSize = 12.sp)

                ToolButtons {
                    ToolButton(stringResource(R.string.connect), enabled = !status.busy && connectOk) {
                        focus.clearFocus()
                        Net.parsePort(connectPort)?.let { p -> withNotification { NetcatService.connect(context, protocol, cleanHost, p) } }
                    }
                    ToolButton(stringResource(R.string.stop), primary = false, enabled = status.busy) { NetcatService.stop(context) }
                }
            }

            StatusLine(status)

            if (log.isNotEmpty()) {
                ToolLabel(stringResource(R.string.transcript))
                Transcript(log)
            }

            // Sending back: enabled once a peer is connected (reverse-shell commands, etc.).
            val connected = status.phase == Phase.CONNECTED
            ToolLabel(stringResource(R.string.send))
            ToolField(
                toSend, { toSend = it }, stringResource(R.string.send_hint),
                imeAction = ImeAction.Send,
                onImeAction = { if (connected && NetcatHub.send((toSend + ending.suffix).toByteArray())) toSend = "" },
            )
            ToolButtons {
                LineEnding.entries.forEach { e ->
                    ToolButton(stringResource(endingLabel(e)), primary = ending == e, enabled = connected) { ending = e }
                }
            }
            ToolButtons {
                ToolButton(stringResource(R.string.send), enabled = connected) {
                    if (NetcatHub.send((toSend + ending.suffix).toByteArray())) toSend = ""
                }
            }

            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }
    }

    @Composable
    private fun StatusLine(s: NetStatus) {
        val c = LocalFreedomColors.current
        if (s.phase == Phase.OFF) return
        val text = when (s.phase) {
            Phase.OFF -> ""
            Phase.CONNECTING -> if (s.mode == Mode.LISTEN) stringResource(R.string.status_starting) else stringResource(R.string.status_connecting, s.remoteHost, s.remotePort)
            Phase.LISTENING -> stringResource(R.string.status_listening, s.localPort)
            Phase.CONNECTED -> stringResource(R.string.status_connected, s.remoteHost, s.remotePort, NetcatHub.received.get(), NetcatHub.sent.get())
            Phase.CLOSED -> stringResource(R.string.status_closed)
            Phase.FAILED -> s.error ?: stringResource(R.string.status_failed)
        }
        val color = if (s.phase == Phase.FAILED) ERROR_COLOR else c.accent
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }

    @Composable
    private fun Transcript(lines: List<LogLine>) {
        val c = LocalFreedomColors.current
        val scroll = rememberScrollState()
        LaunchedEffect(lines.size) { scroll.scrollTo(scroll.maxValue) }
        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = 120.dp, max = 360.dp)
                .background(c.surface, RoundedCornerShape(4.dp))
                .verticalScroll(scroll)
                .padding(10.dp),
        ) {
            lines.forEach { line ->
                val (prefix, color) = when (line.dir) {
                    Dir.IN -> "< " to c.text
                    Dir.OUT -> "> " to c.accent
                    Dir.INFO -> "• " to c.textDim
                    Dir.ERROR -> "✗ " to ERROR_COLOR
                }
                Text(prefix + line.text, color = color, fontFamily = TerminalFont, fontSize = 12.sp)
            }
        }
    }

    private fun endingLabel(e: LineEnding): Int = when (e) {
        LineEnding.LF -> R.string.ending_lf
        LineEnding.CRLF -> R.string.ending_crlf
        LineEnding.NONE -> R.string.ending_none
    }

    private companion object {
        val ERROR_COLOR = Color(0xFFFF6B6B)
    }
}
