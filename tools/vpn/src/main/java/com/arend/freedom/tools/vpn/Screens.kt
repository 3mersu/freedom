package com.arend.freedom.tools.vpn

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard
import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Failure
import com.arend.freedom.tools.vpn.engine.VpnException
import java.net.Inet4Address
import kotlinx.coroutines.delay

private val Good = Color(0xFF3DDC84)
private val Danger = Color(0xFFFF5A5A)
private val Warning = Color(0xFFFFB020)

/** What an open row of the list is asking. */
private enum class Asking { LOGIN, REMOVE }

@Composable
internal fun VpnScreen(
    status: VpnStatus,
    log: List<String>,
    profiles: List<SavedProfile>?,
    imported: ImportResult?,
    onImport: () -> Unit,
    onConnect: (name: String, credentials: Credentials?, remember: Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onRemove: (String) -> Unit,
    savedLogin: (String) -> Credentials?,
) {
    var asking by rememberSaveable { mutableStateOf<Asking?>(null) }
    var askingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var showLog by rememberSaveable { mutableStateOf(false) }
    val active = status.phase == Phase.CONNECTING || status.phase == Phase.CONNECTED || status.phase == Phase.WAITING

    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "vpn") {
        StatusCard(status)
        if (active) ToolButtons { ToolButton(stringResource(if (status.phase == Phase.CONNECTED) R.string.disconnect else R.string.cancel), onClick = onDisconnect) }

        ToolLabel(stringResource(R.string.profiles))
        when (imported) {
            is ImportResult.Done -> Note(stringResource(R.string.imported, imported.name), color = Good)
            is ImportResult.Refused -> Note(stringResource(R.string.not_imported, explain(imported.error)), color = Danger)
            null -> Unit
        }
        if (profiles?.isEmpty() == true) Note(stringResource(R.string.empty))
        profiles?.forEach { p ->
            key(p.name) {
                val question = asking.takeIf { askingFor == p.name }
                ProfileRow(
                    p, inUse = active && status.profile == p.name,
                    onConnect = {
                        if (p.needsPassword) { askingFor = p.name; asking = Asking.LOGIN } else { asking = null; onConnect(p.name, null, false) }
                    },
                    onRemove = { askingFor = p.name; asking = Asking.REMOVE },
                )
                when (question) {
                    Asking.LOGIN -> LoginCard(
                        remember(p.name) { savedLogin(p.name) },
                        onCancel = { asking = null },
                        onConnect = { c, keep -> asking = null; onConnect(p.name, c, keep) },
                    )
                    Asking.REMOVE -> Card(Danger) {
                        Note(stringResource(R.string.remove_question, p.name))
                        ToolButtons {
                            ToolButton(stringResource(R.string.remove)) { asking = null; onRemove(p.name) }
                            ToolButton(stringResource(R.string.cancel), primary = false) { asking = null }
                        }
                    }
                    null -> Unit
                }
            }
        }
        ToolButtons { ToolButton(stringResource(R.string.import_file), primary = profiles?.isEmpty() == true, onClick = onImport) }
        Note(stringResource(R.string.tryhackme), small = true)

        if (log.isNotEmpty()) {
            ToolLabel(stringResource(R.string.log))
            ToolButtons { ToolButton(stringResource(if (showLog) R.string.hide else R.string.show), primary = false) { showLog = !showLog } }
            if (showLog) {
                ToolOutput(log.joinToString("\n"))
                Note(stringResource(R.string.copy_note), small = true)
            }
        }
    }
}

@Composable
private fun StatusCard(status: VpnStatus) {
    val c = LocalFreedomColors.current
    val (text, color) = when (status.phase) {
        Phase.OFF -> R.string.off to c.textDim
        Phase.CONNECTING -> R.string.connecting to c.accent
        Phase.CONNECTED -> R.string.connected to Good
        Phase.WAITING -> R.string.waiting to Warning
        Phase.FAILED -> R.string.failed to Danger
    }
    Card(color) {
        Text(stringResource(text), color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (status.profile != null) Note(status.profile)
        if (status.phase == Phase.CONNECTING) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
        if (status.error != null) Note(explain(status.error), color = c.text)
        if (status.phase == Phase.CONNECTED && status.config != null) Connected(status)
    }
}

@Composable
private fun Connected(status: VpnStatus) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    val config = status.config!!
    val ip = (config.addresses.firstOrNull { it.address is Inet4Address } ?: config.addresses.first()).address.hostAddress.orEmpty()
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }

    Note(stringResource(R.string.your_ip), small = true)
    Text(
        ip, color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 26.sp,
        modifier = Modifier.clickable { copyToClipboard(context, ip) },
    )
    Note(stringResource(R.string.ip_note), small = true)
    val seconds = ((now - status.since) / 1000).coerceAtLeast(0)
    val rows = listOf(
        stringResource(R.string.server) to status.server.orEmpty(),
        stringResource(R.string.cipher) to status.cipher.orEmpty(),
        stringResource(R.string.time) to "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60),
        // Reading the time makes these update every second too.
        stringResource(R.string.traffic) to "↓ ${Formatter.formatShortFileSize(context, VpnHub.received.get())}  ↑ ${Formatter.formatShortFileSize(context, VpnHub.sent.get())}",
        stringResource(R.string.networks) to if (config.everything) stringResource(R.string.everything) else config.routes.joinToString("\n") { it.toString() },
    )
    rows.forEach { (label, value) ->
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(0.3f), color = c.textDim, fontSize = 13.sp)
            Text(value, Modifier.weight(0.7f), color = c.text, fontFamily = TerminalFont, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ProfileRow(p: SavedProfile, inUse: Boolean, onConnect: () -> Unit, onRemove: () -> Unit) {
    val c = LocalFreedomColors.current
    Column(
        Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column {
            Text(p.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(p.server, color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (inUse) Text(stringResource(R.string.in_use), color = c.accent, fontSize = 13.sp) else {
                ToolButton(stringResource(R.string.connect), onClick = onConnect)
                ToolButton(stringResource(R.string.remove), primary = false, onClick = onRemove)
            }
        }
    }
}

@Composable
private fun LoginCard(saved: Credentials?, onCancel: () -> Unit, onConnect: (Credentials, Boolean) -> Unit) {
    // Not saved with the state of the screen, because Android writes that outside of the app.
    var user by remember { mutableStateOf(saved?.user.orEmpty()) }
    var password by remember { mutableStateOf(saved?.password.orEmpty()) }
    var keep by remember { mutableStateOf(saved != null) }
    Card(LocalFreedomColors.current.accent) {
        Note(stringResource(R.string.login_note))
        ToolField(user, { user = it }, stringResource(R.string.user))
        ToolField(password, { password = it }, stringResource(R.string.password), password = true)
        ToolCheck(stringResource(R.string.keep_login), keep) { keep = it }
        ToolButtons {
            ToolButton(stringResource(R.string.connect), enabled = user.isNotEmpty() && password.isNotEmpty()) { onConnect(Credentials(user, password), keep) }
            ToolButton(stringResource(R.string.cancel), primary = false, onClick = onCancel)
        }
    }
}

/** What went wrong and what to do, with the technical detail when there is one. */
@Composable
private fun explain(e: VpnException): String {
    val text = stringResource(
        when (e.failure) {
            Failure.BAD_FILE -> R.string.fail_file
            Failure.UNSUPPORTED -> R.string.fail_unsupported
            Failure.NO_ADDRESS -> R.string.fail_address
            Failure.NO_ANSWER -> R.string.fail_answer
            Failure.LOST -> R.string.fail_lost
            Failure.NETWORK -> R.string.fail_network
            Failure.TLS -> R.string.fail_tls
            Failure.SERVER_CERTIFICATE -> R.string.fail_certificate
            Failure.AUTH -> R.string.fail_auth
            Failure.SERVER_CLOSED -> R.string.fail_closed
            Failure.TUNNEL -> R.string.fail_tunnel
        },
    )
    return if (e.detail.isBlank()) text else "$text\n(${e.detail})"
}

@Composable
private fun Card(color: Color, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().border(1.dp, color, RoundedCornerShape(4.dp)).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) { content() }

@Composable
private fun Note(text: String, small: Boolean = false, color: Color = LocalFreedomColors.current.textDim) =
    Text(text, color = color, fontSize = if (small) 11.sp else 13.sp)
