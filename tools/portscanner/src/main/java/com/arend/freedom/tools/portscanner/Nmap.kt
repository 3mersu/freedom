package com.arend.freedom.tools.portscanner

/**
 * Builds the `nmap` command the Termux backend runs, and parses its output back into the rows the
 * screen shows. Kept pure (no Android) so it is unit-tested.
 *
 * Why nmap instead of the built-in socket scanner: it adds service/version detection (`-sV`), the
 * NSE script engine, and a real UDP scan — things plain Kotlin sockets cannot do. In Termux without
 * root, nmap uses a TCP connect scan (`-sT`); raw-socket scans (SYN `-sS`, OS detection `-O`) would
 * need root, so they are left out.
 */
object Nmap {
    /** The package the user installs in Termux, and the binary to look for. */
    const val PACKAGE = "nmap"
    const val BINARY = "nmap"

    /** One line of the port table. [version] is empty unless `-sV` identified it. */
    data class Row(
        val port: Int,
        val protocol: String,
        val state: String,
        val service: String,
        val version: String,
    ) {
        /** True for states nmap reports as reachable: "open" and "open|filtered". */
        val open: Boolean get() = state == "open" || state == "open|filtered"

        /** One display line: "22/tcp    open    ssh  OpenSSH 8.9p1". */
        fun display(): String {
            val head = "$port/$protocol".padEnd(9) + " " + state.padEnd(13) + " " + service
            return if (version.isEmpty()) head else "$head  $version"
        }
    }

    /**
     * The command for a scan. [ports] is an nmap `-p` spec (e.g. "22,80,8000-8100"); callers must
     * pass one already validated by [Ports.parse]. Host and ports are single-quoted for bash.
     */
    fun command(host: String, ports: String, protocol: Protocol): String {
        val scan = if (protocol == Protocol.UDP) "-sU" else "-sT"
        // -Pn: treat the host as up (many hosts block ping). -sV: service/version. -T4: brisk timing.
        return "nmap -Pn $scan -sV -T4 -p ${quote(ports)} ${quote(host)}"
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private val PORT_LINE = Regex("""^(\d{1,5})/(tcp|udp)\s+(\S+)\s+(\S+)(?:\s+(.*\S))?\s*$""")

    /** Pulls the port table out of nmap's output. Returns every listed port, open or not. */
    fun parse(output: String): List<Row> = output.lines().mapNotNull { line ->
        val m = PORT_LINE.matchEntire(line.trim()) ?: return@mapNotNull null
        val port = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        Row(
            port = port,
            protocol = m.groupValues[2],
            state = m.groupValues[3],
            service = m.groupValues[4],
            version = m.groupValues[5],
        )
    }
}
