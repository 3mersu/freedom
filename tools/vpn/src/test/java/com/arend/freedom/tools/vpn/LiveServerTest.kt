package com.arend.freedom.tools.vpn

import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Failure
import com.arend.freedom.tools.vpn.engine.Profile
import com.arend.freedom.tools.vpn.engine.Session
import com.arend.freedom.tools.vpn.engine.SessionListener
import com.arend.freedom.tools.vpn.engine.TunnelConfig
import com.arend.freedom.tools.vpn.engine.VpnException
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Connects to real OpenVPN servers and pings through them. It only runs when FREEDOM_OVPN has a folder made by
 * `tools/vpn/test-servers.sh`, which needs Linux, root and the openvpn package.
 */
class LiveServerTest {
    private val folder = System.getenv("FREEDOM_OVPN")?.let(::File)

    private fun live(name: String, seconds: Int = 3, user: Credentials? = null, minimum: Int = 95) {
        assumeTrue(folder != null)
        val result = connect(name, seconds, user)
        assertEquals("$name\n${result.log}", null, result.failure)
        assertTrue("$name: ${result.replies} of ${result.pings}\n${result.log}", result.pings > 0 && result.replies * 100 >= result.pings * minimum)
        println("$name: ${result.replies} of ${result.pings} pings, ${result.config}\n${result.log}")
    }

    private fun refused(name: String, failure: Failure, user: Credentials? = null) {
        assumeTrue(folder != null)
        assertEquals(failure, connect(name, 1, user).failure?.failure)
    }

    @Test fun likeTryHackMe() = live("cbc")
    @Test fun tcpWithTlsCrypt() = live("tcp")
    @Test fun tlsCryptV2WithCookies() = live("v2")
    @Test fun passwordAndCompression() = live("password", user = Credentials("ana", "right"))
    @Test fun newKeysWhileInUse() = live("reneg", seconds = 25)
    @Test fun manyLostPackets() = live("lossy", seconds = 25, minimum = 30)

    @Test fun wrongPassword() = refused("password", Failure.AUTH, Credentials("ana", "wrong"))
    @Test fun serverOfAnotherCa() = refused("wrong-ca", Failure.SERVER_CERTIFICATE)
    @Test fun clientCertificateAsServer() = refused("not-a-server", Failure.SERVER_CERTIFICATE)
    @Test fun wrongTlsAuthKey() = refused("wrong-key", Failure.NO_ANSWER)

    private class Result(val config: TunnelConfig?, val pings: Int, val replies: Int, val failure: VpnException?, val log: String)

    private fun connect(name: String, seconds: Int, user: Credentials?): Result {
        val log = StringBuffer()
        val up = CountDownLatch(1)
        val replies = AtomicInteger()
        var config: TunnelConfig? = null
        var failure: VpnException? = null
        val profile = Profile.parse(File(folder, "$name.ovpn").readText())
        val session = Session(profile, profile.remotes[0], 0, user, object : SessionListener {
            override fun log(line: String) { log.append(line).append('\n') }
            override fun connected(config_: TunnelConfig, server: String, cipher: String) { config = config_; log("up with $cipher"); up.countDown() }
            override fun packet(bytes: ByteArray, offset: Int, length: Int) {
                if (bytes[offset + 9] == 1.toByte() && bytes[offset + 20] == 0.toByte()) replies.incrementAndGet()
            }
            override fun protect(socket: DatagramSocket) = Unit
            override fun protect(socket: Socket) = Unit
        }) { System.nanoTime() / 1_000_000 }
        val thread = Thread { try { session.run() } catch (e: VpnException) { failure = e; up.countDown() } }
        thread.start()
        up.await(70, TimeUnit.SECONDS)
        var pings = 0
        config?.let { c ->
            val own = c.addresses.first().address
            val gateway = InetAddress.getByAddress(own.address.also { it[3] = 1 })
            repeat(seconds * 20) { i ->
                // Sizes up to the limit of the interface.
                val packet = echo(own, gateway, i, 28 + (i * 97) % (c.mtu - 28))
                session.sendPacket(packet, packet.size)
                pings++
                Thread.sleep(50)
            }
            Thread.sleep(500)
        }
        session.close()
        thread.join(5000)
        assertTrue("the session didn't end", !thread.isAlive)
        return Result(config, pings, replies.get(), failure, log.toString())
    }

    private fun echo(from: InetAddress, to: InetAddress, number: Int, size: Int): ByteArray {
        val b = ByteBuffer.allocate(size)
        b.put(0x45).put(0).putShort(size.toShort()).putInt(0).put(64).put(1).putShort(0).put(from.address).put(to.address)
        b.put(8).put(0).putShort(0).putShort(7).putShort(number.toShort())
        b.putShort(10, sum(b, 0, 20))
        b.putShort(22, sum(b, 20, size))
        return b.array()
    }

    private fun sum(b: ByteBuffer, from: Int, to: Int): Short {
        var s = 0
        for (i in from until to) s += (b.get(i).toInt() and 0xFF) shl (if ((i - from) % 2 == 0) 8 else 0)
        while (s shr 16 != 0) s = (s and 0xFFFF) + (s shr 16)
        return s.inv().toShort()
    }
}
