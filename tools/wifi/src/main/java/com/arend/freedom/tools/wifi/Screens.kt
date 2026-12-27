package com.arend.freedom.tools.wifi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

private val Danger = Color(0xFFFF5A5A)
private val Warning = Color(0xFFFFB020)

@Composable
internal fun ListScreen(
    scan: ScanState,
    makers: Makers?,
    need: Need,
    onScan: () -> Unit,
    onStop: () -> Unit,
    onFix: () -> Unit,
    onOpen: (String) -> Unit,
    onThrottling: () -> Unit,
) {
    var band by rememberSaveable { mutableStateOf<Band?>(null) }
    var security by rememberSaveable { mutableStateOf<SecurityFilter?>(null) }

    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "wifi") {
        NeedCard(need, onFix)
        if (need != Need.WIFI) {
            ToolButtons {
                ToolButton(stringResource(R.string.scan), enabled = !scan.running, onClick = onScan)
                ToolButton(stringResource(R.string.stop), primary = false, enabled = scan.running, onClick = onStop)
            }
        }
        if (scan.running) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(), color = LocalFreedomColors.current.accent, trackColor = LocalFreedomColors.current.surface,
            )
        }
        if (scan.running || scan.points.isNotEmpty()) {
            Status(pluralStringResource(if (scan.running) R.plurals.scanning else R.plurals.stopped, scan.points.size, scan.points.size))
        }
        if (scan.running) Pace(scan, onThrottling)

        if (scan.points.isNotEmpty()) {
            Chips {
                Chip(stringResource(R.string.all_bands), band == null) { band = null }
                // 60 GHz is rare: it only gets a filter when there is one around.
                Band.entries.filter { it != Band.GHZ_60 || it == band || scan.points.any { p -> p.band == it } }
                    .forEach { Chip(it.label, band == it) { band = it } }
            }
            Chips {
                Chip(stringResource(R.string.any_security), security == null) { security = null }
                SecurityFilter.entries.forEach { Chip(filterName(it), security == it) { security = it } }
            }
            Alert(scan.points)
        }

        val shown = scan.points.filter(band, security)
        if (shown.isEmpty() && scan.points.isNotEmpty()) Note(stringResource(R.string.none_match))
        shown.forEach { point ->
            key(point.bssid) {
                PointRow(point, makers?.of(point), scan.now, scan.running, point.bssid == scan.connected) { onOpen(point.bssid) }
            }
        }
        Note(stringResource(R.string.disclaimer), small = true)
    }
}

@Composable
private fun NeedCard(need: Need, onFix: () -> Unit) {
    val (text, button) = when (need) {
        Need.NOTHING -> return
        Need.WIFI -> R.string.no_wifi to null
        Need.PERMISSION -> R.string.need_permission to R.string.allow
        Need.PERMISSION_IN_SETTINGS -> R.string.need_permission_settings to R.string.open_settings
        Need.TURN_ON -> R.string.need_wifi_on to R.string.turn_on
        Need.LOCATION_ON -> R.string.need_location_on to R.string.open_settings
    }
    Note(stringResource(text))
    if (button != null) ToolButtons { ToolButton(stringResource(button), primary = false, onClick = onFix) }
}

/** When the signals update, and why not sooner. */
@Composable
private fun Pace(scan: ScanState, onThrottling: () -> Unit) {
    val seconds = ((scan.nextScan - scan.now + 999) / 1000).coerceAtLeast(0)
    when {
        scan.refused -> Note(stringResource(R.string.refused, seconds))
        scan.throttled -> Note(stringResource(R.string.throttled, seconds), Modifier.clickable(onClick = onThrottling))
    }
}

/** How many networks around are open or weak, and what that means. */
@Composable
private fun Alert(points: List<AccessPoint>) {
    val open = points.count { it.security.risk == Risk.OPEN }
    val weak = points.count { it.security.risk == Risk.WEAK }
    if (open + weak == 0) return
    val color = if (open > 0) Danger else Warning
    Column(
        Modifier.fillMaxWidth().border(1.dp, color, RoundedCornerShape(4.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (open > 0) {
            Text(pluralStringResource(R.plurals.open_count, open, open), color = Danger, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Note(stringResource(R.string.open_alert))
        }
        if (weak > 0) {
            Text(pluralStringResource(R.plurals.weak_count, weak, weak), color = Warning, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Note(stringResource(R.string.weak_alert))
        }
    }
}

@Composable
private fun PointRow(p: AccessPoint, maker: Maker?, now: Long, live: Boolean, connected: Boolean, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val stale = live && now - p.lastSeen > AccessPoint.STALE_MS
    Row(
        Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                p.ssid ?: stringResource(R.string.hidden),
                color = if (p.ssid == null || stale) c.textDim else c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
            Text(securityName(p.security), color = riskColor(p.security.risk) ?: c.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(p.bssid, color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp)
            if (maker != null) Text(makerName(maker), color = c.textDim, fontSize = 12.sp)
            Text(
                listOfNotNull(p.band?.label, p.channel?.let { stringResource(R.string.channel_n, it) }).joinToString(" · "),
                color = c.textDim, fontSize = 12.sp,
            )
            if (connected) Text(stringResource(R.string.connected), color = c.accent, fontSize = 12.sp)
            if (stale) Text(stringResource(R.string.heard_ago, (now - p.lastSeen) / 1000), color = c.textDim, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "${p.rssi} dBm",
                color = if (stale) c.textDim else c.accent, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
            Text(distanceName(p.distance), color = c.textDim, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun PointScreen(p: AccessPoint, makers: Makers?, scan: ScanState, onBack: () -> Unit) {
    val c = LocalFreedomColors.current
    val connected = p.bssid == scan.connected
    ToolScreen(p.ssid ?: stringResource(R.string.hidden), p.bssid, helpId = "wifi") {
        ToolButtons { ToolButton(stringResource(R.string.back), primary = false, onClick = onBack) }

        ToolLabel(stringResource(R.string.signal))
        Text("${p.rssi} dBm", color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 28.sp)
        LinearProgressIndicator(
            progress = { strength(p.rssi) }, modifier = Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface,
        )
        Note(
            when {
                !scan.running -> stringResource(R.string.stopped_reading)
                connected -> stringResource(R.string.connected_live)
                else -> stringResource(R.string.heard_ago, (scan.now - p.lastSeen).coerceAtLeast(0) / 1000)
            },
        )

        ToolLabel(stringResource(R.string.security))
        Text(securityName(p.security), color = riskColor(p.security.risk) ?: c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Note(stringResource(securityNote(p.security)))
        if (p.wps) Note(stringResource(R.string.wps_note))

        ToolLabel(stringResource(R.string.network))
        val maker = makers?.of(p)
        ToolOutput(
            table(
                listOf(
                    "SSID" to (p.ssid ?: stringResource(R.string.hidden)),
                    "BSSID" to p.bssid,
                    stringResource(R.string.maker) to (maker?.let { makerName(it) } ?: stringResource(R.string.unknown)),
                    stringResource(R.string.band) to p.band?.label,
                    stringResource(R.string.channel) to p.channel?.let { "$it (${p.frequency} MHz)" },
                    stringResource(R.string.width) to p.width?.let { "$it MHz" },
                    stringResource(R.string.standard) to p.generation?.let { "Wi-Fi $it" },
                    stringResource(R.string.distance) to distanceName(p.distance),
                    "WPS" to stringResource(if (p.wps) R.string.yes else R.string.no),
                ),
            ),
        )
        if (p.virtual) Note(stringResource(if (maker == null) R.string.virtual_note else R.string.virtual_guess_note))
        Note(stringResource(R.string.distance_note))

        ToolLabel(stringResource(R.string.raw))
        ToolOutput(p.capabilities.ifEmpty { "—" })
        Note(stringResource(R.string.copy_note), small = true)
    }
}

/** Nothing below -100 dBm, full from -40 dBm, which is about next to the router. */
private fun strength(rssi: Int) = ((rssi + 100) / 60f).coerceIn(0f, 1f)

private fun riskColor(risk: Risk) = when (risk) {
    Risk.OPEN -> Danger
    Risk.WEAK -> Warning
    Risk.NONE -> null
}

@Composable
private fun makerName(maker: Maker) = if (maker.guess) stringResource(R.string.maker_guess, maker.name) else maker.name

@Composable
private fun securityName(s: Security): String = when (s) {
    Security.OPEN -> stringResource(R.string.sec_open)
    Security.OWE_TRANSITION -> stringResource(R.string.sec_owe_transition)
    Security.WEP -> stringResource(R.string.sec_weak, "WEP")
    Security.WPA -> stringResource(R.string.sec_weak, "WPA")
    Security.WPA2_TKIP -> stringResource(R.string.sec_weak, "WPA2 TKIP")
    Security.WPA_WPA2 -> "WPA/WPA2"
    Security.WPA2 -> "WPA2"
    Security.WPA2_WPA3 -> "WPA2/WPA3"
    Security.WPA3 -> "WPA3"
    Security.OWE -> stringResource(R.string.sec_owe)
    Security.WPA2_ENTERPRISE -> stringResource(R.string.sec_enterprise, "WPA2")
    Security.WPA3_ENTERPRISE -> stringResource(R.string.sec_enterprise, "WPA3")
    Security.OTHER -> stringResource(R.string.sec_other)
}

private fun securityNote(s: Security) = when (s) {
    Security.OPEN -> R.string.note_open
    Security.OWE_TRANSITION -> R.string.note_owe_transition
    Security.WEP -> R.string.note_wep
    Security.WPA, Security.WPA2_TKIP -> R.string.note_tkip
    Security.WPA_WPA2 -> R.string.note_wpa_wpa2
    Security.WPA2 -> R.string.note_wpa2
    Security.WPA2_WPA3 -> R.string.note_wpa2_wpa3
    Security.WPA3 -> R.string.note_wpa3
    Security.OWE -> R.string.note_owe
    Security.WPA2_ENTERPRISE, Security.WPA3_ENTERPRISE -> R.string.note_enterprise
    Security.OTHER -> R.string.note_other
}

@Composable
private fun filterName(f: SecurityFilter) = when (f) {
    SecurityFilter.OPEN -> stringResource(R.string.filter_open)
    SecurityFilter.WEAK -> stringResource(R.string.filter_weak)
    SecurityFilter.WPA2 -> "WPA2"
    SecurityFilter.WPA3 -> "WPA3"
}

@Composable
private fun distanceName(d: Distance) = stringResource(
    when (d) {
        Distance.VERY_CLOSE -> R.string.very_close
        Distance.CLOSE -> R.string.close
        Distance.MEDIUM -> R.string.medium
        Distance.FAR -> R.string.far
    },
)

/** Label and value columns. Rows without a value are left out. */
private fun table(rows: List<Pair<String, String?>>): String {
    val known = rows.filter { it.second != null }
    val width = (known.maxOfOrNull { it.first.length } ?: 0) + 2
    return known.joinToString("\n") { (label, value) -> label.padEnd(width) + value }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    Text(
        label,
        color = if (selected) c.background else c.text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(if (selected) c.accent else Color.Transparent, RoundedCornerShape(4.dp))
            .border(1.dp, c.accent, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun Status(text: String) =
    Text(text, color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)

@Composable
private fun Note(text: String, modifier: Modifier = Modifier, small: Boolean = false) =
    Text(text, modifier, color = LocalFreedomColors.current.textDim, fontSize = if (small) 11.sp else 13.sp)
