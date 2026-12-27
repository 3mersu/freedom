package com.arend.freedom.tools.bluetooth

import androidx.compose.foundation.background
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
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen

@Composable
internal fun ListScreen(
    scan: ScanState,
    names: Names?,
    need: Need,
    onScan: () -> Unit,
    onRefresh: () -> Unit,
    onStop: () -> Unit,
    onFix: () -> Unit,
    onOpen: (String) -> Unit,
) {
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "bluetooth") {
        NeedCard(need, onFix)
        if (need != Need.BLUETOOTH) {
            ToolButtons {
                if (scan.running) ToolButton(stringResource(R.string.refresh), onClick = onRefresh)
                else ToolButton(stringResource(R.string.scan), onClick = onScan)
                ToolButton(stringResource(R.string.stop), primary = false, enabled = scan.running, onClick = onStop)
            }
        }
        if (scan.running) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(), color = LocalFreedomColors.current.accent, trackColor = LocalFreedomColors.current.surface,
            )
        }
        if (scan.running || scan.devices.isNotEmpty()) {
            Status(pluralStringResource(if (scan.running) R.plurals.scanning else R.plurals.stopped, scan.devices.size, scan.devices.size))
        }
        when (scan.bleError) {
            null -> if (scan.bleWaiting) Note(stringResource(R.string.ble_waiting))
            ScanState.NO_BLE -> Note(stringResource(R.string.no_ble))
            else -> Note(stringResource(R.string.ble_failed, scan.bleError))
        }
        if (scan.classicFailed) Note(stringResource(R.string.classic_failed))

        scan.devices.forEach { device ->
            key(device.mac) { DeviceRow(device, names, scan.now, scan.running) { onOpen(device.mac) } }
        }
        Note(stringResource(R.string.disclaimer), small = true)
    }
}

@Composable
private fun NeedCard(need: Need, onFix: () -> Unit) {
    val (text, button) = when (need) {
        Need.NOTHING -> return
        Need.BLUETOOTH -> R.string.no_bluetooth to null
        Need.PERMISSION -> R.string.need_permission to R.string.allow
        Need.PERMISSION_IN_SETTINGS -> R.string.need_permission_settings to R.string.open_settings
        Need.TURN_ON -> R.string.need_bluetooth_on to R.string.turn_on
        Need.LOCATION_ON -> R.string.need_location_on to R.string.open_settings
    }
    Note(stringResource(text))
    if (button != null) ToolButtons { ToolButton(stringResource(button), primary = false, onClick = onFix) }
}

@Composable
private fun DeviceRow(d: Nearby, names: Names?, now: Long, live: Boolean, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val stale = live && now - d.lastSeen > Nearby.STALE_MS
    Row(
        Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                d.name ?: stringResource(R.string.no_name),
                color = if (d.name == null || stale) c.textDim else c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
            Text("${d.mac} · ${kind(d.kind)}", color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp)
            val maker = names?.maker(d)
            val company = names?.let { companies(d, it) }?.firstOrNull()
            when {
                maker != null -> Text(maker, color = c.textDim, fontSize = 12.sp)
                company != null -> Text(stringResource(R.string.announces, company), color = c.textDim, fontSize = 12.sp)
            }
            if (stale) Text(stringResource(R.string.heard_ago, (now - d.lastSeen) / 1000), color = c.textDim, fontSize = 12.sp)
        }
        Text(
            d.rssi?.let { "$it dBm" } ?: "—",
            color = if (stale) c.textDim else c.accent, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 14.sp,
        )
    }
}

@Composable
internal fun DeviceScreen(d: Nearby, names: Names?, now: Long, live: Boolean, onBack: () -> Unit) {
    val c = LocalFreedomColors.current
    ToolScreen(d.name ?: stringResource(R.string.no_name), d.mac, helpId = "bluetooth") {
        ToolButtons { ToolButton(stringResource(R.string.back), primary = false, onClick = onBack) }

        ToolLabel(stringResource(R.string.signal))
        Text(
            d.rssi?.let { "$it dBm" } ?: "—",
            color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 28.sp,
        )
        LinearProgressIndicator(
            progress = { strength(d.rssi) }, modifier = Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface,
        )
        Note(
            if (live) stringResource(R.string.heard_live, (now - d.lastSeen).coerceAtLeast(0) / 1000, d.count)
            else stringResource(R.string.heard_total, d.count),
        )

        ToolLabel(stringResource(R.string.device))
        val fields = d.advert?.let(Advert::parse).orEmpty()
        ToolOutput(
            table(
                listOf(
                    stringResource(R.string.name) to d.name,
                    "MAC" to d.mac,
                    stringResource(R.string.address) to d.addressKind(names?.maker(d.mac) != null)?.let { address(it) },
                    stringResource(R.string.type) to kind(d.kind),
                    stringResource(R.string.maker_mac) to (names?.maker(d) ?: stringResource(R.string.unknown)),
                    stringResource(R.string.maker_announced) to names?.let { companies(d, it) }?.joinToString()?.ifEmpty { null },
                    stringResource(R.string.device_class) to d.deviceClass?.let { "${majorClass(it)} (0x%06X)".format(it) },
                    stringResource(R.string.paired) to stringResource(if (d.paired) R.string.yes else R.string.no),
                ),
            ),
        )
        when (names?.let { d.addressKind(it.maker(d.mac) != null) }) {
            AddressKind.STATIC, AddressKind.RESOLVABLE, AddressKind.NON_RESOLVABLE -> Note(stringResource(R.string.random_note))
            else -> Unit
        }

        ToolLabel(stringResource(R.string.services))
        if (d.services.isEmpty()) Note(stringResource(R.string.no_services))
        else ToolOutput(d.services.sorted().joinToString("\n") { named(it, names) })

        if (d.advert != null) {
            ToolLabel(stringResource(R.string.advertisement))
            val rows = radio(d.radio) + fields.filterNot(Advert::isServiceList).flatMap { describe(it, names) }
            if (rows.isNotEmpty()) ToolOutput(table(rows))
            ToolLabel(stringResource(R.string.raw, d.advert.size))
            ToolOutput(d.advert.toList().chunked(8).joinToString("\n") { it.toByteArray().hex() }.ifEmpty { "—" })
        }
        Note(stringResource(R.string.copy_note), small = true)
    }
}

/** Nothing below -100 dBm, full from -40 dBm, which is about touching the device. */
private fun strength(rssi: Int?) = if (rssi == null) 0f else ((rssi + 100) / 60f).coerceIn(0f, 1f)

/** Null for random addresses, even when the numbers happen to match somebody's prefix. */
private fun Names.maker(d: Nearby): String? = if (d.randomAddress == true) null else maker(d.mac)

/** Who defined the format of the data in the advertisement, usually the maker of the device or of its chip. */
private fun companies(d: Nearby, names: Names): List<String> = d.advert?.let(Advert::parse).orEmpty()
    .mapNotNull { Advert.manufacturer(it)?.first }.distinct().map { names.company(it) ?: "0x%04X".format(it) }

private fun named(uuid: String, names: Names?) = listOfNotNull(uuid, names?.service(uuid)).joinToString("  ")

@Composable
private fun kind(kind: Kind) = when (kind) {
    Kind.CLASSIC -> stringResource(R.string.classic)
    Kind.BLE -> "BLE"
    Kind.DUAL -> stringResource(R.string.dual)
    Kind.UNKNOWN -> stringResource(R.string.unknown)
}

@Composable
private fun address(kind: AddressKind) = stringResource(
    when (kind) {
        AddressKind.PUBLIC -> R.string.address_public
        AddressKind.STATIC -> R.string.address_static
        AddressKind.RESOLVABLE -> R.string.address_resolvable
        AddressKind.NON_RESOLVABLE -> R.string.address_non_resolvable
    },
)

/** The "major" part of the Class of Device. */
@Composable
private fun majorClass(value: Int) = stringResource(
    when (value shr 8 and 0x1F) {
        1 -> R.string.class_computer
        2 -> R.string.class_phone
        3 -> R.string.class_network
        4 -> R.string.class_audio_video
        5 -> R.string.class_peripheral
        6 -> R.string.class_imaging
        7 -> R.string.class_wearable
        8 -> R.string.class_toy
        9 -> R.string.class_health
        else -> R.string.class_other
    },
)

@Composable
private fun radio(r: Radio?): List<Pair<String, String?>> = if (r == null) emptyList() else listOf(
    stringResource(R.string.connectable) to r.connectable?.let { stringResource(if (it) R.string.yes else R.string.no) },
    "PHY" to listOfNotNull(r.primaryPhy, r.secondaryPhy).distinct().joinToString(" + ", transform = ::phy).ifEmpty { null },
    stringResource(R.string.tx_radio) to r.txPower?.let { "$it dBm" },
)

private fun phy(value: Int) = when (value) {
    1 -> "LE 1M"
    2 -> "LE 2M"
    3 -> "LE Coded"
    else -> "$value"
}

/** A field of the advertisement: what it means when that's known, and always the bytes of what isn't text. */
@Composable
private fun describe(field: AdField, names: Names?): List<Pair<String, String?>> {
    val hex = field.data.hex().ifEmpty { "—" }
    val company = Advert.manufacturer(field)
    val service = Advert.serviceData(field)
    return when {
        company != null -> {
            val (id, data) = company
            val beacon = Advert.iBeacon(id, data)
            listOf(
                stringResource(R.string.maker_data) to listOfNotNull("0x%04X".format(id), names?.company(id)).joinToString("  "),
                "" to data.hex().ifEmpty { "—" },
                "iBeacon" to beacon?.uuid,
                "" to beacon?.let { "major ${it.major} · minor ${it.minor} · ${it.powerAt1m} dBm @ 1 m" },
            )
        }
        service != null -> listOf(
            stringResource(R.string.service_data) to named(service.first, names),
            "" to service.second.hex().ifEmpty { "—" },
        )
        field.type == Advert.FULL_NAME -> listOf(stringResource(R.string.name) to Advert.text(field.data))
        field.type == Advert.SHORT_NAME -> listOf(stringResource(R.string.short_name) to Advert.text(field.data))
        field.type == Advert.URI -> listOf("URI" to hex)
        field.type == Advert.FLAGS -> listOf("Flags" to hex)
        field.type == Advert.APPEARANCE && field.data.size == 2 ->
            listOf(stringResource(R.string.appearance) to "0x%04X".format(field.data.u8(0) or (field.data.u8(1) shl 8)))
        field.type == Advert.TX_POWER && field.data.size == 1 -> listOf(stringResource(R.string.tx_power) to "${field.data[0]} dBm")
        else -> listOf(stringResource(R.string.field, "0x%02X".format(field.type)) to hex)
    }
}

/** Label and value columns. Rows without a value are left out. */
private fun table(rows: List<Pair<String, String?>>): String {
    val known = rows.filter { it.second != null }
    val width = (known.maxOfOrNull { it.first.length } ?: 0) + 2
    return known.joinToString("\n") { (label, value) -> label.padEnd(width) + value }
}

@Composable
private fun Status(text: String) =
    Text(text, color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)

@Composable
private fun Note(text: String, small: Boolean = false) =
    Text(text, color = LocalFreedomColors.current.textDim, fontSize = if (small) 11.sp else 13.sp)
