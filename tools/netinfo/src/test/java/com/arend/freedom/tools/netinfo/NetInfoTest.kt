package com.arend.freedom.tools.netinfo

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetInfoTest {
    private fun ip(text: String) = Subnet.ipv4(text)!!

    private fun network(transport: Transport, vararg ipv4: String) = NetworkDetails(
        network = null, transport = transport, active = true, interfaceName = "x0", ipv4 = ipv4.toList(),
        ipv6 = emptyList(), gateways = emptyList(), dns = emptyList(), privateDns = null, domains = null, mtu = 0,
    )

    @Test fun parsesRanges() {
        assertEquals("192.168.0.0/24", Subnet.parse(" 192.168.0.77/24 ").toString())
        assertEquals("10.0.4.0/22", Subnet.parse("10.0.7.1/22").toString())
        assertEquals("10.0.0.9/32", Subnet.parse("10.0.0.9").toString())
        val bad = listOf("", "192.168.0", "192.168.0.256", "1.2.3.4/33", "1.2.3.4/21", "1.2.3.4/0", "1.2.3.4/", "1.2.3.4/24/1", "a.b.c.d", "1..2.3", "+1.2.3.4")
        for (text in bad) assertNull(text, Subnet.parse(text))
    }

    @Test fun listsUsableHosts() {
        fun hosts(range: String) = Subnet.parse(range)!!.hosts.map(Subnet::text)
        assertEquals(254, hosts("192.168.0.0/24").size)
        assertEquals("192.168.0.1", hosts("192.168.0.0/24").first())
        assertEquals("192.168.0.254", hosts("192.168.0.0/24").last())
        assertEquals(1022, hosts("10.0.0.0/22").size)
        assertEquals(listOf("10.0.0.2", "10.0.0.3"), hosts("10.0.0.2/31"))
        assertEquals(listOf("10.0.0.9"), hosts("10.0.0.9"))
    }

    @Test fun suggestsTheLocalRange() {
        assertEquals("192.168.1.0/24", network(Transport.WIFI, "192.168.1.5/24").subnet.toString())
        assertEquals("172.16.9.0/24", network(Transport.ETHERNET, "172.16.9.8/16").subnet.toString())
        assertNull(network(Transport.MOBILE, "10.1.2.3/30").subnet)
        assertNull(network(Transport.VPN, "10.8.0.2/24").subnet)
        assertNull(network(Transport.WIFI).subnet)
    }

    @Test fun onlyAcceptsAddressesAsPublicIp() {
        assertTrue(PublicIp.isIpv6("2001:db8::1"))
        for (text in listOf("", "1.2.3.4", "<html>::</html>", "a:b")) assertFalse(text, PublicIp.isIpv6(text))
    }

    @Test fun sortsHostsByAddressAndKeepsCount() {
        val s = SearchState(total = 4).plus(ip("192.168.0.20"), true).plus(ip("192.168.0.3"), false)
            .plus(ip("192.168.0.9"), true).plus(ip("10.0.0.1"), true)
        assertEquals(4, s.done)
        assertEquals(listOf("10.0.0.1", "192.168.0.9", "192.168.0.20"), s.sorted.map { Subnet.text(it.first) })
    }

    @Test fun ignoresNamesThatAreJustTheAddress() {
        assertNull(HostFinder.nameOf(ip("192.168.0.9")) { "192.168.0.9" })
        assertEquals("tv.lan", HostFinder.nameOf(ip("192.168.0.9")) { "tv.lan" })
    }

    @Test fun findsLoopbackHosts() {
        val results = ConcurrentHashMap<Int, Boolean>()
        val hosts = Subnet.parse("127.0.0.0/29")!!.hosts
        runBlocking { HostFinder.find(hosts) { ip, alive -> results[ip] = alive } }
        assertEquals(hosts.associateWith { true }, results)
    }

    /** 192.0.2.0/24 is reserved for documentation: nothing answers there. */
    @Test fun stopsRightAway() = runBlocking {
        val job = launch(Dispatchers.Default) {
            HostFinder.find(Subnet.parse("192.0.2.0/24")!!.hosts) { _, _ -> }
        }
        delay(200)
        val before = System.nanoTime()
        job.cancelAndJoin()
        assertTrue((System.nanoTime() - before) / 1_000_000 < 2_000)
    }
}
