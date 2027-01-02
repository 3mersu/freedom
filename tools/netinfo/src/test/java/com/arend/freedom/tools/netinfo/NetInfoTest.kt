package com.arend.freedom.tools.netinfo

import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        val s = SearchState(total = 4).plus(ip("192.168.0.20"), 5).plus(ip("192.168.0.3"), null)
            .plus(ip("192.168.0.9"), 0).plus(ip("10.0.0.1"), 9)
        assertEquals(4, s.done)
        assertEquals(listOf("10.0.0.1", "192.168.0.9", "192.168.0.20"), s.sorted.map { Subnet.text(it.ip) })
    }

    @Test fun addsWhatTheNeighbourTableKnows() {
        val range = Subnet.parse("192.168.0.0/24")!!.hosts.toSet()
        fun entry(address: String, mac: String, state: Int = Neighbour.REACHABLE) = Neighbour(ip(address), mac, state)
        val s = SearchState().plus(ip("192.168.0.1"), 3).plus(
            listOf(
                entry("192.168.0.1", "A4:00:00:00:00:01", state = 0x04),
                entry("192.168.0.2", "A4:00:00:00:00:02"),
                // Not confirmed, out of the range, and a router answering for others.
                entry("192.168.0.3", "A4:00:00:00:00:03", state = 0x04),
                entry("10.0.0.4", "A4:00:00:00:00:04"),
                entry("192.168.0.5", "A4:00:00:00:00:05"),
                entry("192.168.0.6", "A4:00:00:00:00:05"),
                // The address that 192.168.0.2 had before.
                entry("192.168.0.7", "A4:00:00:00:00:02", state = 0x04),
            ),
            range,
        )
        assertEquals(
            listOf(
                Device(ip("192.168.0.1"), mac = "A4:00:00:00:00:01", ms = 3),
                Device(ip("192.168.0.2"), mac = "A4:00:00:00:00:02"),
            ),
            s.sorted,
        )
        // Answering later keeps what was known.
        assertEquals(1, s.late(ip("192.168.0.2"), 7).done)
        assertEquals("A4:00:00:00:00:02", s.plus(ip("192.168.0.2"), 7).hosts[ip("192.168.0.2")]?.mac)
    }

    @Test fun readsTheNeighbourTable() {
        fun message(type: Int, body: ByteArray): ByteArray =
            ByteBuffer.allocate(16 + body.size).order(ByteOrder.nativeOrder())
                .putInt(16 + body.size).putShort(type.toShort()).position(16).let { (it as ByteBuffer).put(body).array() }

        fun entry(address: String, mac: ByteArray): ByteArray =
            ByteBuffer.allocate(12 + 8 + 12).order(ByteOrder.nativeOrder()).apply {
                put(2).position(8)
                putShort(Neighbour.REACHABLE.toShort()).position(12)
                putShort(8).putShort(1).put(Subnet.address(ip(address)).address)
                putShort(10).putShort(2).put(mac)
            }.array()

        val mac = byteArrayOf(0xA4.toByte(), 0, 1, 2, 3, 0xFF.toByte())
        val found = ArrayList<Neighbour>()
        val entries = message(28, entry("192.168.0.9", mac)) + message(28, entry("192.168.0.10", ByteArray(6)))
        assertEquals(true, Neighbours.parse(entries, found))
        assertEquals(false, Neighbours.parse(message(3, ByteArray(4)), found))
        assertEquals(listOf(Neighbour(ip("192.168.0.9"), "A4:00:01:02:03:FF", Neighbour.REACHABLE)), found)
        assertNull(Neighbours.parse(message(2, ByteArray(20)), found))
    }

    @Test fun recognizesRandomMacs() {
        for (digit in "26AE") assertTrue(Mac.isRandom("D$digit:00:00:00:00:01"))
        for (digit in "048C") assertFalse(Mac.isRandom("D$digit:00:00:00:00:01"))
        val makers = Makers(sequenceOf("Big\tA40000 DA0000", "Small\tA400001"))
        assertEquals("Small", makers.of("A4:00:00:1F:00:00"))
        assertEquals("Big", makers.of("A4:00:00:2F:00:00"))
        assertNull(makers.of("DA:00:00:00:00:00"))
        assertNull(makers.of("00:00:00:00:00:01"))
    }

    @Test fun tiesNicknamesToWhatDoesNotChange() {
        val fixed = Device(1, "TV.lan", "A4:00:00:00:00:01")
        val random = Device(2, "Phone.lan", "DA:00:00:00:00:02")
        assertEquals(listOf("mac:A4:00:00:00:00:01"), fixed.identities(own = false))
        assertEquals(listOf("name:phone", "mac:DA:00:00:00:00:02"), random.identities(own = false))
        assertEquals(emptyList<String>(), Device(3).identities(own = false))

        // Named before the device told its name, it still has the nickname after.
        val early = emptyMap<String, String>().renamed(random.copy(name = null).identities(false), " Ana ")
        assertEquals("Ana", early.nicknameOf(random.identities(false)))
        // Another MAC and another domain, same device.
        val saved = early.renamed(random.identities(false), "Bia")
        assertEquals("Bia", saved.nicknameOf(Device(9, "phone.local", "DE:00:00:00:00:09").identities(false)))
        assertEquals(emptyMap<String, String>(), saved.renamed(random.identities(false), " "))
    }

    private fun entry(name: String? = null, maker: String? = null, nickname: String? = null, mac: String? = "A4:00:00:00:00:01", gateway: Boolean = false) =
        Entry(Device(ip("192.168.1.23"), name, mac), nickname, maker, own = false, gateway = gateway)

    @Test fun guessesTheType() {
        fun named(name: String) = entry(name).type
        for (name in listOf("Redmi-Note-14-5G.home", "iPhonedeAna", "Galaxy-A14", "android-1a2b", "moto-g54")) assertEquals(name, DeviceType.PHONE, named(name))
        for (name in listOf("DESKTOP-AB12", "Galaxy-Book3", "MacBook-Air", "PC01.lan")) assertEquals(name, DeviceType.COMPUTER, named(name))
        for (name in listOf("android-tv", "SmartTV", "tv2.lan", "PS5-123")) assertEquals(name, DeviceType.TV, named(name))
        assertEquals(DeviceType.PRINTER, named("HP3C52A1.home"))
        // Not "pc", "cam" or the network's own name.
        for (name in listOf("upcoming", "camila", "x.router")) assertEquals(name, DeviceType.UNKNOWN, named(name))

        assertEquals(DeviceType.CAMERA, entry("ln_sta.home", "Hangzhou Huacheng Network Technology Co.,Ltd").type)
        assertEquals(DeviceType.TV, entry(maker = "LG Electronics").type)
        assertEquals(DeviceType.PHONE, entry(maker = "LG Electronics (Mobile Communications)").type)
        assertEquals(DeviceType.UNKNOWN, entry(maker = "Samsung Electronics Co.,Ltd").type)
        assertEquals(DeviceType.NETWORK, entry("home", gateway = true).type)
        assertEquals(DeviceType.PHONE, entry(mac = "92:00:00:00:00:01").type)
        assertEquals(DeviceType.SMART_HOME, entry("android", nickname = "Lâmpada da TV").type)
    }

    @Test fun findsByNameIpOrMac() {
        val e = entry("Redmi-Note-14.home", "Maker", "Câmera da Ana", "9A:7D:27:2C:26:31")
        for (query in listOf("", " ", "redmi", "note 14", "camera ANA", "1.23", "9a:7d", "9A-7D", "7d272c")) assertTrue(query, e.matches(query))
        for (query in listOf("iphone", "redmi tv", "1.24", "9a:7e")) assertFalse(query, e.matches(query))
    }

    @Test fun readsMdnsAndNetbiosNames() {
        val question = DeviceNames.mdnsQuestion(ip("192.168.0.9"))
        assertTrue(String(question, Charsets.ISO_8859_1).contains("\u00019\u00010\u0003168\u0003192\u0007in-addr\u0004arpa"))
        // The answer's own name is a pointer to the one in the question.
        val answer = question.copyOf().also { it[7] = 1 } + byteArrayOf(0xC0.toByte(), 12, 0, 12, 0, 1, 0, 0, 0, 9, 0, 10) +
            byteArrayOf(2) + "tv".toByteArray() + byteArrayOf(5) + "local".toByteArray() + byteArrayOf(0)
        assertEquals("tv.local", DeviceNames.mdnsName(answer))
        for (size in answer.indices) assertNull(DeviceNames.mdnsName(answer.copyOf(size)))
        // A name that points to itself.
        val loop = answer.copyOf(question.size + 12) + byteArrayOf(0xC0.toByte(), (question.size + 12).toByte())
        assertNull(DeviceNames.mdnsName(loop))

        fun name(text: String, suffix: Int, flags: Int) =
            text.padEnd(15).toByteArray() + byteArrayOf(suffix.toByte(), flags.toByte(), 0)
        val status = DeviceNames.netbiosQuestion().copyOf(46).also { it[5] = 0; it[7] = 1 } +
            byteArrayOf(0, 0x21, 0, 1, 0, 0, 0, 0, 0, 55, 3) +
            name("WORKGROUP", 0, 0x84) + name("SERVER", 0x20, 4) + name("PC-ANA", 0, 4)
        assertEquals("PC-ANA", DeviceNames.netbiosName(status))
        assertNull(DeviceNames.netbiosName(status.copyOf(70)))
    }

    @Test fun ignoresNamesThatAreJustTheAddress() {
        assertNull(HostFinder.nameOf(ip("192.168.0.9")) { "192.168.0.9" })
        assertEquals("tv.lan", HostFinder.nameOf(ip("192.168.0.9")) { "tv.lan" })
    }

    @Test fun findsLoopbackHosts() {
        val results = ConcurrentHashMap<Int, Boolean>()
        val hosts = Subnet.parse("127.0.0.0/29")!!.hosts
        runBlocking { HostFinder.find(hosts) { ip, ms -> results[ip] = ms != null } }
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
