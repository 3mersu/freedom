package com.arend.freedom.tools.portscanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NmapTest {
    @Test fun buildsTcpAndUdpCommands() {
        assertEquals("nmap -Pn -sT -sV -T4 -p '22,80' 'example.com'", Nmap.command("example.com", "22,80", Protocol.TCP))
        assertEquals("nmap -Pn -sU -sV -T4 -p '53' '10.0.0.1'", Nmap.command("10.0.0.1", "53", Protocol.UDP))
    }

    @Test fun quotesHostAndPortsForBash() {
        // A host with a quote/metachars cannot break out of the single quotes.
        val cmd = Nmap.command("a'b; rm -rf /", "1-10", Protocol.TCP)
        assertTrue(cmd.endsWith("""'a'\''b; rm -rf /'"""))
        assertTrue(cmd.contains("-p '1-10'"))
    }

    @Test fun parsesThePortTable() {
        val output = """
            Starting Nmap 7.94 ( https://nmap.org )
            Nmap scan report for example.com (93.184.216.34)
            Host is up (0.012s latency).

            PORT    STATE  SERVICE  VERSION
            22/tcp  open   ssh      OpenSSH 8.9p1 Ubuntu
            80/tcp  open   http     nginx 1.18.0
            443/tcp closed https
            53/udp  open|filtered domain

            Service detection performed.
        """.trimIndent()

        val rows = Nmap.parse(output)
        assertEquals(4, rows.size)

        val ssh = rows.first { it.port == 22 }
        assertEquals("tcp", ssh.protocol)
        assertEquals("open", ssh.state)
        assertEquals("ssh", ssh.service)
        assertEquals("OpenSSH 8.9p1 Ubuntu", ssh.version)
        assertTrue(ssh.open)

        val http = rows.first { it.port == 80 }
        assertEquals("nginx 1.18.0", http.version)
        val line = http.display()
        assertTrue(line.startsWith("80/tcp"))
        assertTrue(Regex("""80/tcp\s+open\s+http\s+nginx 1\.18\.0""").matches(line))

        assertFalse(rows.first { it.port == 443 }.open)
        assertTrue(rows.first { it.port == 53 }.open) // open|filtered counts as reachable

        assertEquals(listOf(22, 80, 53), rows.filter { it.open }.map { it.port })
    }

    @Test fun ignoresNonPortLines() {
        assertTrue(Nmap.parse("Host is up (0.010s latency).\nnot a port line").isEmpty())
    }
}
