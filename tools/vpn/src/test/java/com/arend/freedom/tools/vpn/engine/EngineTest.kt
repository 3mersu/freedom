package com.arend.freedom.tools.vpn.engine

import com.arend.freedom.tools.vpn.ProfileStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val blocks = "<ca>\nCA\n</ca>\n<cert>\nC\n</cert>\n<key>\nK\n</key>\n"

    /** The shape of the files that TryHackMe gives. */
    private val tryHackMe = """
        client
        dev tun
        proto udp
        sndbuf 0
        rcvbuf 0
        remote 10.20.30.40 1194
        resolv-retry infinite
        nobind
        persist-key
        persist-tun
        remote-cert-tls server
        auth SHA512
        cipher AES-256-CBC
        setenv opt block-outside-dns
        key-direction 1
        verb 3
    """.trimIndent() + "\n$blocks<tls-auth>\nT\n</tls-auth>\n"

    private fun failure(text: String) = assertThrows(VpnException::class.java) { Profile.parse(text) }

    @Test fun readsProfile() {
        // With the line ends of Windows and a mark at the start, as some sites send.
        for (text in listOf(tryHackMe, "\uFEFF" + tryHackMe.replace("\n", "\r\n"))) {
            val p = Profile.parse(text)
            assertEquals(listOf(Remote("10.20.30.40", 1194, false)), p.remotes)
            assertEquals("SHA512", p.auth)
            assertEquals("AES-256-CBC", p.fallbackCipher)
            assertEquals(ControlKey.TLS_AUTH, p.controlKey)
            assertEquals(1, p.keyDirection)
            assertTrue(p.requireServerCertificate)
            assertFalse(p.needsPassword)
            assertEquals(emptyList<String>(), p.ignored)
        }
    }

    @Test fun readsSeveralServers() {
        val p = Profile.parse("client\nport 53\nremote a\nremote b 443 tcp # comment\n<connection>\nremote c 80\nproto tcp-client\n</connection>\nup script.sh\n$blocks")
        assertEquals(listOf(Remote("a", 53, false), Remote("b", 443, true), Remote("c", 80, true)), p.remotes)
        assertEquals(listOf("up"), p.ignored)
    }

    @Test fun explainsBadFiles() {
        assertEquals(Failure.BAD_FILE, failure("").failure)
        assertEquals(Failure.BAD_FILE, failure("PK\u0003\u0004 zip").failure)
        assertEquals(Failure.BAD_FILE, failure("client\n$blocks").failure)
        assertEquals("ca is in another file (ca.crt)", failure("remote a\nca ca.crt\nauth-user-pass").detail)
        assertEquals(Failure.BAD_FILE, failure(tryHackMe.substringBefore("</key>")).failure)
        assertEquals(Failure.UNSUPPORTED, failure(tryHackMe.replace("dev tun", "dev tap")).failure)
    }

    @Test fun splitsWords() {
        assertEquals(listOf("a", "b c", "d e", "", "f\"g"), Profile.words("a \"b c\" 'd e' \"\" f\\\"g # h"))
        assertEquals(listOf("a#b"), Profile.words("a#b ; c"))
    }

    @Test fun readsPushedOptions() {
        val options = "route 10.10.0.0 255.255.0.0,route 10.101.3.7 255.255.0.0,route-gateway 10.8.0.1,topology subnet,ping 5,ping-restart 120," +
            "dhcp-option DNS 10.8.0.1,ifconfig 10.8.4.9 255.255.0.0,peer-id 7,cipher AES-256-CBC"
        val p = Pushed.parse(Profile.parse(tryHackMe), options.split(','))
        assertEquals(7, p.peerId)
        assertEquals(120, p.restartSeconds)
        val t = p.tunnel(DataChannel.overhead(DataCipher.AES_256_CBC, Digest.SHA512))
        assertEquals("10.8.4.9/16", t.addresses.single().toString())
        assertEquals(listOf("10.8.0.0/16", "10.10.0.0/16", "10.101.0.0/16"), t.routes.map { it.toString() })
        assertEquals("10.8.0.1", t.dns.single().hostAddress)
        assertFalse(t.everything)
        assertTrue(t.mtu in 1280..1400)
    }

    @Test fun obeysTheFileAboutRoutes() {
        val pushed = listOf("ifconfig 10.8.0.6 10.8.0.5", "redirect-gateway def1", "route 10.1.0.0 255.255.0.0", "dhcp-option DNS 1.1.1.1")
        assertTrue(Pushed.parse(Profile.parse(tryHackMe), pushed).tunnel(0).everything)
        val none = Pushed.parse(Profile.parse("route-nopull\nroute 10.2.0.0 255.255.0.0\n$tryHackMe"), pushed).tunnel(0)
        assertEquals(listOf("10.8.0.5/32", "10.2.0.0/16"), none.routes.map { it.toString() })
        assertTrue(none.dns.isEmpty() && !none.everything)
        val some = Pushed.parse(Profile.parse("pull-filter ignore redirect-gateway\n$tryHackMe"), pushed).tunnel(0)
        assertEquals(listOf("10.8.0.5/32", "10.1.0.0/16"), some.routes.map { it.toString() })
    }

    @Test fun derivesKeysLikeTls10() {
        // Vector published on the IETF's TLS list for the PRF of RFC 2246.
        val out = Prf.derive(ByteArray(48) { 0xAB.toByte() }, "PRF Testvector", ByteArray(64) { 0xCD.toByte() }, 104)
        assertEquals("d3d4d1e349b5d515044666d51de32bab258cb521b6b053463e354832fd976754", out.copyOf(32).joinToString("") { "%02x".format(it) })
    }

    /** The other side of the same keys. */
    private fun swap(keys: ByteArray) = keys.copyOfRange(128, 256) + keys.copyOf(128)

    @Test fun encryptsAndDecrypts() {
        val keys = ByteArray(256) { (it * 7).toByte() }
        for (cipher in DataCipher.entries.filter { it.available }) for (framing in Framing.entries) for (peer in listOf(null, 5)) {
            val here = DataChannel(1, keys, cipher, Digest.SHA512, framing, peer)
            val there = DataChannel(1, swap(keys), cipher, Digest.SHA512, framing, peer)
            for (size in listOf(1, 20, 1400)) {
                val data = ByteArray(size) { (0x50 + it).toByte() }
                val packet = here.encrypt(data, size)
                assertTrue(packet.size - size <= DataChannel.overhead(cipher, Digest.SHA512))
                var got: ByteArray? = null
                val damaged = packet.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
                assertFalse(there.decrypt(damaged, damaged.size) { _, _, _ -> })
                assertTrue(there.decrypt(packet, packet.size) { b, at, n -> got = b.copyOfRange(at, at + n) })
                assertArrayEquals("$cipher $framing $peer", data, got)
                assertFalse("twice", there.decrypt(packet, packet.size) { _, _, _ -> })
            }
        }
    }

    @Test fun acceptsPacketsOutOfOrderOnce() {
        val w = ReplayWindow()
        assertFalse(w.accept(0))
        assertTrue(w.accept(1)); assertTrue(w.accept(5)); assertTrue(w.accept(3)); assertFalse(w.accept(3))
        assertTrue(w.accept(1500)); assertFalse(w.accept(5)); assertTrue(w.accept(1000)); assertFalse(w.accept(1000))
        // After a long jump nothing old may look as if it had come, or as new.
        assertTrue(w.accept(9000)); assertTrue(w.accept(8999)); assertFalse(w.accept(1500))
    }

    @Test fun neverLeavesTheFolder() {
        assertEquals("emersu", ProfileStore.cleanName("emersu.ovpn"))
        assertEquals("_.._x", ProfileStore.cleanName("../../x.ovpn"))
        assertEquals("vpn", ProfileStore.cleanName("..ovpn"))
        assertNull(DataCipher.of("BF-CBC"))
    }
}
