package com.arend.freedom.tools.netinfo

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress

enum class Transport { WIFI, MOBILE, ETHERNET, VPN, OTHER }

/** What the screen shows about one connected network. */
data class NetworkDetails(
    val network: Network?,
    val transport: Transport,
    /** The one Android uses for regular traffic. */
    val active: Boolean,
    val interfaceName: String,
    /** With the prefix length, e.g. 192.168.0.5/24. */
    val ipv4: List<String>,
    val ipv6: List<String>,
    val gateways: List<String>,
    val dns: List<String>,
    val privateDns: String?,
    val domains: String?,
    /** 0 when unknown. */
    val mtu: Int,
) {
    /** The local range to search, or null on networks without neighbours (mobile data, VPN). */
    val subnet: Subnet?
        get() {
            if (transport != Transport.WIFI && transport != Transport.ETHERNET) return null
            val (ip, prefix) = ipv4.firstOrNull()?.split('/') ?: return null
            return Subnet.suggest(Subnet.ipv4(ip) ?: return null, prefix.toInt())
        }
}

/** Every connected network, the active one first. */
@Suppress("DEPRECATION") // allNetworks: its replacement only reports changes, not the current list.
fun readNetworks(cm: ConnectivityManager): List<NetworkDetails> {
    val active = cm.activeNetwork
    return cm.allNetworks.mapNotNull { network ->
        val link = cm.getLinkProperties(network) ?: return@mapNotNull null
        val capabilities = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
        details(network, link, capabilities, network == active)
    }.filter { it.ipv4.isNotEmpty() || it.ipv6.isNotEmpty() }.sortedByDescending { it.active }
}

private fun details(network: Network, link: LinkProperties, caps: NetworkCapabilities, active: Boolean): NetworkDetails {
    val (v4, v6) = link.linkAddresses.partition { it.address is Inet4Address }
    return NetworkDetails(
        network = network,
        transport = when {
            // First: a VPN also reports the transports it runs over.
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.MOBILE
            else -> Transport.OTHER
        },
        active = active,
        interfaceName = link.interfaceName.orEmpty(),
        ipv4 = v4.map { "${it.address.text()}/${it.prefixLength}" },
        ipv6 = v6.map { "${it.address.text()}/${it.prefixLength}" },
        gateways = link.routes.filter { it.isDefaultRoute }
            .mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }.map { it.text() }.distinct(),
        dns = link.dnsServers.map { it.text() },
        privateDns = if (Build.VERSION.SDK_INT >= 28) link.privateDnsServerName else null,
        domains = link.domains?.takeIf { it.isNotBlank() },
        mtu = if (Build.VERSION.SDK_INT >= 29) link.mtu else 0,
    )
}

/** Without the "%wlan0" scope of link-local addresses. */
private fun InetAddress.text() = hostAddress.orEmpty().substringBefore('%')
