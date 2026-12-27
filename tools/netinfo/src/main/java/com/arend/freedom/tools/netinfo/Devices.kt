package com.arend.freedom.tools.netinfo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.copyToClipboard

private const val NICKNAME_MAX = 40

/** Not a theme color: it has to stand out from the accent, whatever the theme. */
private val Warning = Color(0xFFFFB020)

@Composable
internal fun DeviceList(
    devices: List<Device>,
    networks: List<NetworkDetails>,
    makers: Makers?,
    nicknames: Map<String, String>,
    onRename: (List<String>, String) -> Unit,
) {
    val context = LocalContext.current
    val own = networks.flatMap { it.ipv4 }.map { it.substringBefore('/') }.toSet()
    val gateways = networks.flatMap { it.gateways }.toSet()
    val thisDevice = stringResource(R.string.this_device)
    fun isOwn(d: Device) = Subnet.text(d.ip) in own
    fun nickname(d: Device) = nicknames.nicknameOf(d.identities(isOwn(d)))
    fun role(d: Device) = when (Subnet.text(d.ip)) {
        in own -> thisDevice
        in gateways -> "gateway"
        else -> null
    }

    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    devices.forEach { d ->
        key(d.ip) { DeviceRow(d, nickname(d), role(d), d.mac?.let { makers?.of(it) }) { open = d.ip } }
    }
    ToolButtons {
        ToolButton(stringResource(R.string.copy_list), primary = false) {
            copyToClipboard(
                context,
                devices.joinToString("\n") { d ->
                    listOfNotNull(Subnet.text(d.ip), d.mac, nickname(d), d.name, d.mac?.let { makers?.of(it) }, role(d))
                        .joinToString(" · ")
                },
            )
        }
    }
    devices.firstOrNull { it.ip == open }?.let { d ->
        DeviceDialog(
            d, nickname(d), d.identities(isOwn(d)), d.mac?.let { makers?.of(it) },
            onDismiss = { open = null },
            onRename = { onRename(d.identities(isOwn(d)), it); open = null },
        )
    }
}

@Composable
private fun DeviceRow(d: Device, nickname: String?, role: String?, maker: String?, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val title = nickname ?: d.name
    Row(
        Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                listOfNotNull(title ?: stringResource(R.string.no_name).takeIf { role == null }, role).joinToString(" · "),
                color = if (title == null && role == null) c.textDim else c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
            if (nickname != null && d.name != null) Text(d.name, color = c.textDim, fontSize = 12.sp)
            Text(
                listOfNotNull(Subnet.text(d.ip), d.mac).joinToString(" · "),
                color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp,
            )
            if (maker != null) Text(maker, color = c.textDim, fontSize = 12.sp)
            if (d.randomMac) Text(
                stringResource(R.string.random_mac),
                color = Warning, fontWeight = FontWeight.Bold, fontSize = 10.sp,
                modifier = Modifier.padding(top = 2.dp).border(1.dp, Warning, RoundedCornerShape(4.dp)).padding(6.dp, 1.dp),
            )
        }
        Text(
            d.ms?.let { "$it ms" } ?: "—",
            color = if (d.ms == null) c.textDim else c.accent,
            fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        )
    }
}

@Composable
private fun DeviceDialog(
    d: Device,
    nickname: String?,
    identities: List<String>,
    maker: String?,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    val c = LocalFreedomColors.current
    var typed by rememberSaveable { mutableStateOf(nickname.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(nickname ?: d.name ?: Subnet.text(d.ip)) },
        text = { DeviceDetails(d, identities, maker, typed) { typed = it } },
        confirmButton = {
            if (identities.isNotEmpty()) TextButton(onClick = { onRename(typed) }) {
                Text(stringResource(R.string.save), color = c.accent)
            }
        },
        dismissButton = {
            Row {
                if (nickname != null) TextButton(onClick = { onRename("") }) {
                    Text(stringResource(R.string.remove), color = c.textDim)
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = c.text) }
            }
        },
        containerColor = c.background,
        titleContentColor = c.text,
    )
}

@Composable
internal fun DeviceDetails(d: Device, identities: List<String>, maker: String?, typed: String, onType: (String) -> Unit) {
    val c = LocalFreedomColors.current
    val key = identities.firstOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (key != null) {
            ToolLabel(stringResource(R.string.nickname))
            ToolField(typed, { onType(it.take(NICKNAME_MAX)) }, d.name ?: maker.orEmpty())
        }
        Text(
            when {
                key == null -> stringResource(R.string.nickname_none)
                key == "own" -> stringResource(R.string.nickname_own)
                key.startsWith("name:") -> stringResource(R.string.nickname_by_name, d.name.orEmpty())
                d.randomMac -> stringResource(R.string.nickname_by_random)
                else -> stringResource(R.string.nickname_by_mac)
            },
            color = c.textDim, fontSize = 12.sp,
        )
        ToolOutput(
            table(
                listOfNotNull(
                    "IP" to listOf(Subnet.text(d.ip)),
                    d.name?.let { stringResource(R.string.name) to listOf(it) },
                    d.mac?.let { "MAC" to listOf(it) },
                    d.mac?.let {
                        stringResource(R.string.mac_type) to
                            listOf(stringResource(if (d.randomMac) R.string.mac_random else R.string.mac_fixed))
                    },
                    d.mac?.takeIf { !d.randomMac }?.let {
                        stringResource(R.string.maker) to listOf(maker ?: stringResource(R.string.unknown))
                    },
                    stringResource(R.string.answer) to
                        listOf(d.ms?.let { "$it ms" } ?: stringResource(R.string.no_ping)),
                ),
            ),
        )
        if (d.randomMac) Text(stringResource(R.string.random_note), color = c.textDim, fontSize = 12.sp)
    }
}
