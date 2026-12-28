package com.arend.freedom.tools.vpn.engine

import java.net.Inet6Address
import java.net.InetAddress

/** An address and how many of its bits are the network. */
data class Net(val address: InetAddress, val prefix: Int) {
    override fun toString() = "${address.hostAddress}/$prefix"
}

/** How to set up the VPN interface. */
data class TunnelConfig(
    val addresses: List<Net>,
    val routes: List<Net>,
    val dns: List<InetAddress>,
    val domains: List<String>,
    val mtu: Int,
    /** All the traffic goes through the VPN, instead of only its networks. */
    val everything: Boolean,
)

/** What the server decided for this connection, from its PUSH_REPLY and the file. */
internal class Pushed(
    val cipher: String?,
    val peerId: Int?,
    val authToken: String?,
    val framing: Framing,
    val pingSeconds: Int,
    /** Seconds of silence before connecting again; 0 for never. */
    val restartSeconds: Int,
    private val addresses: List<Net>,
    private val routes: List<Net>,
    private val dns: List<InetAddress>,
    private val domains: List<String>,
    private val tunMtu: Int,
    private val everything: Boolean,
) {
    fun tunnel(overhead: Int): TunnelConfig {
        // Room for the encryption, so the packets of the VPN don't get split on the way.
        val mtu = minOf(tunMtu, 1492 - 48 - overhead).coerceAtLeast(if (addresses.any { it.address is Inet6Address }) 1280 else 576)
        return TunnelConfig(addresses, routes, dns, domains, mtu, everything)
    }

    companion object {
        /** [parts] are the options of the PUSH_REPLY, already split. */
        fun parse(profile: Profile, parts: List<String>): Pushed {
            val pushed = parts.filter { text ->
                // The first rule that matches decides, as in OpenVPN.
                val rule = profile.pullFilters.firstOrNull { text.startsWith(it.second) }?.first
                if (rule == "reject") throw VpnException(Failure.UNSUPPORTED, "pull-filter reject: $text")
                rule != "ignore"
            }.map { Profile.words(it) }.filter { it.isNotEmpty() }
                .filterNot { profile.routeNoPull && it[0] in setOf("route", "route-ipv6", "redirect-gateway", "dhcp-option", "dns", "route-gateway") }
            // The server's come last because the last one wins when only one can.
            val all = profile.options + pushed
            fun last(vararg names: String) = all.lastOrNull { it[0] in names }
            fun number(name: String) = last(name)?.getOrNull(1)?.toIntOrNull()

            val addresses = mutableListOf<Net>()
            val routes = mutableListOf<Net>()
            last("ifconfig")?.let { o ->
                val own = ip(o.getOrNull(1))
                val second = ip(o.getOrNull(2))
                if (own == null || second == null) invalid(o)
                if (last("topology")?.getOrNull(1) == "subnet") {
                    val net = Net(own, prefix(second) ?: invalid(o))
                    addresses += net
                    routes += network(net)
                } else {
                    // net30 and p2p: the second address is the other end.
                    addresses += Net(own, 32)
                    routes += Net(second, 32)
                }
            }
            last("ifconfig-ipv6")?.let { o ->
                val net = net6(o.getOrNull(1)) ?: invalid(o)
                addresses += net
                routes += network(net)
            }
            if (addresses.isEmpty()) throw VpnException(Failure.TUNNEL, "the server gave no address")
            val has6 = addresses.any { it.address is Inet6Address }

            for (o in all) when (o[0]) {
                "route" -> {
                    // Names like vpn_gateway or net_gateway mean nothing here: Android has one route table per VPN.
                    val address = ip(o.getOrNull(1)) ?: continue
                    if (o.getOrNull(3) == "net_gateway") continue
                    val mask = o.getOrNull(2)?.takeIf { it != "default" }
                    val bits = if (mask == null) 32 else ip(mask)?.let { prefix(it) } ?: continue
                    routes += network(Net(address, bits))
                }
                "route-ipv6" -> if (has6) net6(o.getOrNull(1))?.let { routes += network(it) }
            }
            var everything = false
            last("redirect-gateway")?.let { o ->
                if ("!ipv4" !in o) { everything = true; routes += Net(InetAddress.getByAddress(ByteArray(4)), 0) }
                if ("ipv6" in o && has6) routes += Net(InetAddress.getByAddress(ByteArray(16)), 0)
            }

            val dns = mutableListOf<InetAddress>()
            val domains = mutableListOf<String>()
            for (o in all) when {
                o[0] == "dhcp-option" && o.getOrNull(1) in setOf("DNS", "DNS6") -> ip(o.getOrNull(2))?.let { dns += it }
                o[0] == "dhcp-option" && o.getOrNull(1) in setOf("DOMAIN", "DOMAIN-SEARCH", "ADAPTER_DOMAIN_SUFFIX") -> o.getOrNull(2)?.let { domains += it }
                o[0] == "dns" && o.getOrNull(1) == "server" && o.getOrNull(3) == "address" -> dns += o.drop(4).mapNotNull { ip(it) }
                o[0] == "dns" && o.getOrNull(1) == "search-domains" -> domains += o.drop(2)
            }

            val keepalive = last("keepalive")
            val ping = number("ping") ?: keepalive?.getOrNull(1)?.toIntOrNull() ?: 0
            // Without a ping from the server, silence is normal and says nothing about the connection.
            val restart = last("ping-restart", "ping-exit")?.getOrNull(1)?.toIntOrNull() ?: keepalive?.getOrNull(2)?.toIntOrNull() ?: 0
            return Pushed(
                cipher = pushed.lastOrNull { it[0] == "cipher" }?.getOrNull(1),
                peerId = pushed.lastOrNull { it[0] == "peer-id" }?.getOrNull(1)?.toIntOrNull(),
                authToken = pushed.lastOrNull { it[0] == "auth-token" }?.getOrNull(1),
                framing = last("comp-lzo", "compress")?.let { Framing.of(it) } ?: Framing.NONE,
                pingSeconds = ping.coerceAtLeast(0),
                restartSeconds = restart.coerceAtLeast(0),
                addresses = addresses,
                routes = routes.distinct(),
                dns = dns.distinct(),
                domains = domains.distinct(),
                tunMtu = number("tun-mtu")?.takeIf { it in 576..9000 } ?: 1500,
                everything = everything,
            )
        }

        private fun invalid(o: List<String>): Nothing = throw VpnException(Failure.TUNNEL, o.joinToString(" "))

        /** Only numeric addresses: this never asks a DNS server. */
        private fun ip(text: String?): InetAddress? {
            if (text == null) return null
            val v4 = text.split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
            if (v4.size == 4 && text.count { it == '.' } == 3) return InetAddress.getByAddress(ByteArray(4) { v4[it].toByte() })
            if (':' !in text || text.any { it !in "0123456789abcdefABCDEF:." }) return null
            return runCatching { InetAddress.getByName(text) }.getOrNull()
        }

        private fun net6(text: String?): Net? {
            val address = ip(text?.substringBefore('/')) as? Inet6Address ?: return null
            val bits = text!!.substringAfter('/', "128").toIntOrNull()?.takeIf { it in 0..128 } ?: return null
            return Net(address, bits)
        }

        /** 255.255.0.0 is 16. Null for a mask with holes. */
        private fun prefix(mask: InetAddress): Int? {
            val bits = DataChannel.getInt(mask.address.takeIf { it.size == 4 } ?: return null, 0)
            val ones = Integer.bitCount(bits)
            return ones.takeIf { bits == if (ones == 0) 0 else -1 shl (32 - ones) }
        }

        /** The same network with the bits of the host at zero, which Android demands in a route. */
        internal fun network(net: Net): Net {
            val b = net.address.address
            for (i in b.indices) {
                val keep = (net.prefix - i * 8).coerceIn(0, 8)
                b[i] = (b[i].toInt() and (0xFF shl (8 - keep))).toByte()
            }
            return Net(InetAddress.getByAddress(b), net.prefix)
        }
    }
}
