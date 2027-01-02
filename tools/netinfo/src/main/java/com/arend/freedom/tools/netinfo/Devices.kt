package com.arend.freedom.tools.netinfo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val entries = remember(devices, networks, makers, nicknames) {
        val own = networks.flatMap { it.ipv4 }.map { it.substringBefore('/') }.toSet()
        val gateways = networks.flatMap { it.gateways }.toSet()
        devices.map { d ->
            val address = Subnet.text(d.ip)
            val isOwn = address in own
            Entry(d, nicknames.nicknameOf(d.identities(isOwn)), d.mac?.let { makers?.of(it) }, isOwn, address in gateways)
        }
    }
    val thisDevice = stringResource(R.string.this_device)
    fun role(e: Entry) = if (e.own) thisDevice else if (e.gateway) "gateway" else null

    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(emptyList<DeviceType>()) }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    val counts = entries.groupingBy { it.type }.eachCount()
    // A type that the latest search didn't find has no button to turn it off, so it doesn't count.
    val types = chosen.filter { it in counts }
    val shown = entries.filter { (types.isEmpty() || it.type in types) && it.matches(query) }

    ToolField(query, { query = it }, stringResource(R.string.find_hint), imeAction = ImeAction.Search, onImeAction = { focus.clearFocus() })
    TypeFilters(counts, types, onAll = { chosen = emptyList() }) { type ->
        chosen = if (type in types) types - type else types + type
    }
    if (shown.size < entries.size) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (shown.isEmpty()) stringResource(R.string.find_none)
            else stringResource(R.string.find_showing, shown.size, entries.size),
            color = c.textDim, fontSize = 12.sp, modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.find_clear),
            color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.clickable { query = ""; chosen = emptyList(); focus.clearFocus() }.padding(8.dp),
        )
    }

    shown.forEach { e -> key(e.device.ip) { DeviceRow(e, role(e)) { open = e.device.ip } } }
    if (shown.isNotEmpty()) ToolButtons {
        ToolButton(stringResource(R.string.copy_list), primary = false) {
            copyToClipboard(
                context,
                shown.joinToString("\n") { e ->
                    listOfNotNull(Subnet.text(e.device.ip), e.device.mac, e.nickname, e.device.name, e.maker, role(e))
                        .joinToString(" · ")
                },
            )
        }
    }
    entries.firstOrNull { it.device.ip == open }?.let { e ->
        DeviceDialog(
            e, e.device.identities(e.own),
            onDismiss = { open = null },
            onRename = { onRename(e.device.identities(e.own), it); open = null },
        )
    }
}

/** Only the types that were found, and only when there is something to tell apart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeFilters(counts: Map<DeviceType, Int>, chosen: List<DeviceType>, onAll: () -> Unit, onToggle: (DeviceType) -> Unit) {
    if (counts.size < 2) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip(stringResource(R.string.type_all), chosen.isEmpty(), onAll)
        // The most common first, and the unidentified ones at the end.
        counts.keys.sortedWith(compareBy({ it == DeviceType.UNKNOWN }, { -counts.getValue(it) }, { it.ordinal })).forEach { type ->
            Chip("${label(type)} ${counts[type]}", type in chosen) { onToggle(type) }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val shape = RoundedCornerShape(16.dp)
    Text(
        text,
        color = if (on) c.background else c.text, fontWeight = FontWeight.Bold, fontSize = 12.sp,
        modifier = Modifier
            .clip(shape)
            .background(if (on) c.accent else c.surface)
            .border(1.dp, if (on) c.accent else c.textDim.copy(alpha = 0.4f), shape)
            .selectable(on, onClick = onClick)
            .padding(12.dp, 6.dp),
    )
}

@Composable
private fun label(type: DeviceType) = stringResource(
    when (type) {
        DeviceType.PRINTER -> R.string.type_printer
        DeviceType.CAMERA -> R.string.type_camera
        DeviceType.TV -> R.string.type_tv
        DeviceType.COMPUTER -> R.string.type_computer
        DeviceType.SMART_HOME -> R.string.type_smart_home
        DeviceType.NETWORK -> R.string.type_network
        DeviceType.PHONE -> R.string.type_phone
        DeviceType.UNKNOWN -> R.string.type_unknown
    },
)

@Composable
private fun DeviceRow(e: Entry, role: String?, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val d = e.device
    val title = e.nickname ?: d.name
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
            if (e.nickname != null && d.name != null) Text(d.name, color = c.textDim, fontSize = 12.sp)
            Text(
                listOfNotNull(Subnet.text(d.ip), d.mac).joinToString(" · "),
                color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp,
            )
            val about = listOfNotNull(e.type.takeIf { it != DeviceType.UNKNOWN }?.let { label(it) }, e.maker)
            if (about.isNotEmpty()) Text(about.joinToString(" · "), color = c.textDim, fontSize = 12.sp)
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
    e: Entry,
    identities: List<String>,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    val c = LocalFreedomColors.current
    val d = e.device
    var typed by rememberSaveable { mutableStateOf(e.nickname.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.nickname ?: d.name ?: Subnet.text(d.ip)) },
        text = { DeviceDetails(e, identities, typed) { typed = it } },
        confirmButton = {
            if (identities.isNotEmpty()) TextButton(onClick = { onRename(typed) }) {
                Text(stringResource(R.string.save), color = c.accent)
            }
        },
        dismissButton = {
            Row {
                if (e.nickname != null) TextButton(onClick = { onRename("") }) {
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
private fun DeviceDetails(e: Entry, identities: List<String>, typed: String, onType: (String) -> Unit) {
    val c = LocalFreedomColors.current
    val d = e.device
    val key = identities.firstOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (key != null) {
            ToolLabel(stringResource(R.string.nickname))
            ToolField(typed, { onType(it.take(NICKNAME_MAX)) }, d.name ?: e.maker.orEmpty())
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
                    stringResource(R.string.type) to listOf(label(e.type)),
                    d.mac?.let { "MAC" to listOf(it) },
                    d.mac?.let {
                        stringResource(R.string.mac_type) to
                            listOf(stringResource(if (d.randomMac) R.string.mac_random else R.string.mac_fixed))
                    },
                    d.mac?.takeIf { !d.randomMac }?.let {
                        stringResource(R.string.maker) to listOf(e.maker ?: stringResource(R.string.unknown))
                    },
                    stringResource(R.string.answer) to
                        listOf(d.ms?.let { "$it ms" } ?: stringResource(R.string.no_ping)),
                ),
            ),
        )
        if (d.randomMac) Text(stringResource(R.string.random_note), color = c.textDim, fontSize = 12.sp)
    }
}
