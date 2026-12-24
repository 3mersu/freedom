package com.arend.freedom.tools.portscanner

enum class Protocol { TCP, UDP }

/** Port lists: parsing what the user types and naming well-known services. */
object Ports {
    const val ALL = "1-65535"
    const val FIRST_1000 = "1-1000"

    /**
     * Parses "22,80,8000-8100" into sorted, distinct ports.
     * Returns null when anything is malformed or outside 1..65535.
     */
    fun parse(text: String): List<Int>? {
        val parts = text.split(',', ';', ' ', '\n').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val ports = java.util.TreeSet<Int>()
        for (part in parts) {
            val ends = part.split('-').map { it.toIntOrNull() ?: return null }
            if (ends.size > 2 || ends.any { it !in 1..65535 } || ends.first() > ends.last()) return null
            ports.addAll(ends.first()..ends.last())
        }
        return ports.toList()
    }

    /** Accepts a pasted URL or "[IPv6]" and keeps only the host. */
    fun cleanHost(text: String): String {
        val host = text.trim().substringAfter("://").substringBefore('/').substringAfterLast('@')
        return when {
            host.startsWith("[") -> host.substring(1).substringBefore(']')
            host.count { it == ':' } == 1 -> host.substringBefore(':')
            else -> host // plain name, IPv4, or a bare IPv6 address
        }
    }

    /** The preset for [protocol]: every port whose service we know. */
    fun common(protocol: Protocol): String = services(protocol).keys.sorted().joinToString(",")

    fun service(port: Int, protocol: Protocol): String? = services(protocol)[port]

    private fun services(protocol: Protocol) = if (protocol == Protocol.TCP) TCP else UDP

    private val TCP = mapOf(
        21 to "ftp", 22 to "ssh", 23 to "telnet", 25 to "smtp", 53 to "dns", 80 to "http",
        88 to "kerberos", 110 to "pop3", 111 to "rpcbind", 119 to "nntp", 135 to "msrpc",
        139 to "netbios-ssn", 143 to "imap", 179 to "bgp", 389 to "ldap", 443 to "https",
        445 to "smb", 465 to "smtps", 502 to "modbus", 515 to "printer", 548 to "afp",
        554 to "rtsp", 587 to "smtp-submission", 631 to "ipp", 636 to "ldaps", 873 to "rsync",
        990 to "ftps", 993 to "imaps", 995 to "pop3s", 1080 to "socks", 1194 to "openvpn",
        1433 to "mssql", 1521 to "oracle", 1723 to "pptp", 1883 to "mqtt", 2049 to "nfs",
        2181 to "zookeeper", 2375 to "docker", 2376 to "docker-tls", 3000 to "http-dev",
        3128 to "http-proxy", 3306 to "mysql", 3389 to "rdp", 5000 to "http-dev / upnp",
        5060 to "sip", 5222 to "xmpp", 5432 to "postgresql", 5555 to "adb", 5672 to "amqp",
        5900 to "vnc", 5985 to "winrm", 6379 to "redis", 6443 to "kubernetes", 6667 to "irc",
        8000 to "http-alt", 8008 to "http-alt", 8009 to "ajp / chromecast", 8080 to "http-proxy",
        8081 to "http-alt", 8443 to "https-alt", 8883 to "mqtts", 8888 to "http-alt",
        9000 to "http-alt", 9090 to "http-alt", 9100 to "jetdirect", 9200 to "elasticsearch",
        9418 to "git", 10000 to "webmin", 11211 to "memcached", 27017 to "mongodb",
        32400 to "plex",
    )

    private val UDP = mapOf(
        53 to "dns", 67 to "dhcp", 69 to "tftp", 111 to "rpcbind", 123 to "ntp",
        137 to "netbios-ns", 138 to "netbios-dgm", 161 to "snmp", 162 to "snmp-trap",
        443 to "quic", 500 to "isakmp", 514 to "syslog", 520 to "rip", 623 to "ipmi",
        1194 to "openvpn", 1701 to "l2tp", 1812 to "radius", 1900 to "ssdp", 3478 to "stun",
        4500 to "ipsec-nat-t", 5060 to "sip", 5353 to "mdns", 5683 to "coap", 11211 to "memcached",
        51820 to "wireguard",
    )
}
