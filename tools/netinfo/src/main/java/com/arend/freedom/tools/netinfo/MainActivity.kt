package com.arend.freedom.tools.netinfo

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

/**
 * Freedom "Network Info": local and public IP, gateway, DNS and the devices on the local network.
 * The state lives in [NetInfoViewModel]; this file is only the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val info: NetInfoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val networks by info.networks.collectAsState()
            val public by info.public.collectAsState()
            val search by info.search.collectAsState()
            val makers by info.makers.collectAsState()
            val nicknames by info.nicknames.collectAsState()

            LaunchedEffect(search.running) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (search.running) window.addFlags(flag) else window.clearFlags(flag)
            }
            NetInfoScreen(
                networks.orEmpty(), public, search, makers, nicknames,
                onRefresh = info::refresh,
                onPublicIp = info::loadPublicIp,
                onSearch = info::startSearch,
                onStop = info::stopSearch,
                onRename = info::rename,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        info.refresh()
    }
}

@Composable
internal fun NetInfoScreen(
    networks: List<NetworkDetails>,
    public: PublicState,
    search: SearchState,
    makers: Makers?,
    nicknames: Map<String, String>,
    onRefresh: () -> Unit,
    onPublicIp: () -> Unit,
    onSearch: (Subnet) -> Unit,
    onStop: () -> Unit,
    onRename: (List<String>, String) -> Unit,
) {
    val c = LocalFreedomColors.current
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "netinfo") {
        if (networks.isEmpty()) Text(stringResource(R.string.no_network), color = c.textDim, fontSize = 13.sp)
        networks.forEach { NetworkCard(it) }
        ToolButtons { ToolButton(stringResource(R.string.refresh), primary = false, onClick = onRefresh) }

        PublicAddress(public, enabled = networks.isNotEmpty(), onPublicIp)
        HostSearch(networks, search, makers, nicknames, onSearch, onStop, onRename)
        Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
    }
}

/** Label and value columns; more values of the same kind go on their own lines. */
internal fun table(rows: List<Pair<String, List<String>>>): String {
    val width = rows.maxOf { it.first.length } + 2
    return rows.flatMap { (label, values) ->
        values.mapIndexed { i, value -> (if (i == 0) label else "").padEnd(width) + value }
    }.joinToString("\n")
}

@Composable
private fun NetworkCard(n: NetworkDetails) {
    val transport = stringResource(
        when (n.transport) {
            Transport.WIFI -> R.string.wifi
            Transport.MOBILE -> R.string.mobile
            Transport.ETHERNET -> R.string.ethernet
            Transport.VPN -> R.string.vpn
            Transport.OTHER -> R.string.other
        },
    )
    ToolLabel(stringResource(if (n.active) R.string.network_active else R.string.network, transport, n.interfaceName))
    ToolOutput(
        table(
            listOf(
                stringResource(R.string.local_ip) to n.ipv4,
                "IPv6" to n.ipv6,
                "Gateway" to n.gateways.ifEmpty { listOf("—") },
                "DNS" to n.dns.ifEmpty { listOf("—") },
                stringResource(R.string.private_dns) to listOfNotNull(n.privateDns),
                stringResource(R.string.domain) to listOfNotNull(n.domains),
                "MTU" to listOfNotNull(n.mtu.takeIf { it > 0 }?.toString()),
            ).filter { it.second.isNotEmpty() },
        ),
    )
}

@Composable
private fun PublicAddress(public: PublicState, enabled: Boolean, onLoad: () -> Unit) {
    val c = LocalFreedomColors.current
    ToolLabel(stringResource(R.string.public_ip))
    when (public.phase) {
        PublicPhase.IDLE -> Text(stringResource(R.string.public_ip_note), color = c.textDim, fontSize = 12.sp)
        PublicPhase.LOADING -> Text(stringResource(R.string.loading), color = c.accent, fontSize = 13.sp)
        PublicPhase.FAILED -> Text(stringResource(R.string.public_ip_failed), color = c.textDim, fontSize = 13.sp)
        PublicPhase.DONE -> {
            val none = stringResource(R.string.unavailable)
            ToolOutput(table(listOf("IPv4" to listOf(public.v4 ?: none), "IPv6" to listOf(public.v6 ?: none))))
        }
    }
    ToolButtons {
        ToolButton(
            stringResource(R.string.show_public_ip),
            enabled = enabled && public.phase != PublicPhase.LOADING,
            onClick = onLoad,
        )
    }
}

@Composable
private fun HostSearch(
    networks: List<NetworkDetails>,
    s: SearchState,
    makers: Makers?,
    nicknames: Map<String, String>,
    onSearch: (Subnet) -> Unit,
    onStop: () -> Unit,
    onRename: (List<String>, String) -> Unit,
) {
    val c = LocalFreedomColors.current
    val focus = LocalFocusManager.current
    val suggested = networks.firstNotNullOfOrNull { it.subnet }?.toString().orEmpty()
    // Follows the network until the user types something else.
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    val range = typed ?: suggested
    val subnet = Subnet.parse(range)

    ToolLabel(stringResource(R.string.hosts))
    // A pasted box may bring several lines, and the field would only show the first one.
    ToolField(range, { typed = it.lineSequence().first() }, "192.168.0.0/24")
    if (range.isEmpty() && suggested.isEmpty()) Text(stringResource(R.string.no_lan), color = c.textDim, fontSize = 12.sp)
    else if (subnet == null) {
        Text(stringResource(R.string.range_invalid, Subnet.MIN_PREFIX), color = c.textDim, fontSize = 12.sp)
    }
    if (suggested.isNotEmpty() && range != suggested) {
        ToolButtons {
            ToolButton(stringResource(R.string.use_my_network, suggested), primary = false) {
                focus.clearFocus()
                typed = null
            }
        }
    }
    ToolButtons {
        ToolButton(stringResource(R.string.search), enabled = !s.running && subnet != null) {
            focus.clearFocus()
            subnet?.let(onSearch)
        }
        ToolButton(stringResource(R.string.stop), primary = false, enabled = s.running, onClick = onStop)
    }
    if (s.phase == SearchPhase.IDLE) return

    LinearProgressIndicator(
        progress = { s.done.toFloat() / s.total },
        modifier = Modifier.fillMaxWidth(),
        color = c.accent,
        trackColor = c.surface,
    )
    val status = when (s.phase) {
        SearchPhase.DONE -> R.string.search_done
        SearchPhase.STOPPED -> R.string.search_stopped
        else -> if (s.insisting) R.string.search_insisting else R.string.search_running
    }
    Text(
        stringResource(status, s.range, s.done, s.total, s.hosts.size),
        color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
    )

    if (s.hosts.isEmpty()) return
    if (s.noMacs) Text(stringResource(R.string.no_macs), color = c.textDim, fontSize = 12.sp)
    if (s.hosts.values.any { it.randomMac }) Text(stringResource(R.string.random_note), color = c.textDim, fontSize = 12.sp)
    DeviceList(s.sorted, networks, makers, nicknames, onRename)
}
