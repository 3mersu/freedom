package com.arend.freedom.tools.portscanner

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortScannerTest {
    private val local: InetAddress = InetAddress.getByName("127.0.0.1")

    private fun freePort() = ServerSocket(0, 1, local).use { it.localPort }

    private fun scan(ports: List<Int>, protocol: Protocol, timeoutMs: Int = 500): Map<Int, PortState> {
        val results = ConcurrentHashMap<Int, PortState>()
        runBlocking { PortScanner.scan(local, ports, protocol, 20, timeoutMs) { p, s -> results[p] = s } }
        return results
    }

    @Test fun parsesListsAndRanges() {
        assertEquals(listOf(22, 80, 81, 82), Ports.parse("80-82, 22,80"))
        assertEquals(65535, Ports.parse(Ports.ALL)!!.size)
        for (bad in listOf("", "0", "65536", "90-80", "a", "1-2-3", "-5", "80-")) assertNull(bad, Ports.parse(bad))
        for (p in Protocol.entries) assertTrue(Ports.parse(Ports.common(p))!!.isNotEmpty())
    }

    @Test fun cleansPastedHosts() {
        assertEquals("example.com", Ports.cleanHost(" https://user@example.com:8443/path "))
        assertEquals("192.168.0.1", Ports.cleanHost("192.168.0.1"))
        assertEquals("::1", Ports.cleanHost("[::1]:80"))
        assertEquals("fe80::1", Ports.cleanHost("fe80::1"))
    }

    @Test fun tellsOpenFromClosedTcpPorts() {
        ServerSocket(0, 5, local).use { server ->
            val closed = freePort()
            assertEquals(
                mapOf(server.localPort to PortState.OPEN, closed to PortState.CLOSED),
                scan(listOf(server.localPort, closed), Protocol.TCP),
            )
        }
    }

    @Test fun tellsUdpStatesApart() {
        DatagramSocket(0, local).use { echo ->
            DatagramSocket(0, local).use { silent ->
                thread(isDaemon = true) {
                    runCatching {
                        val p = DatagramPacket(ByteArray(64), 64)
                        while (true) { echo.receive(p); echo.send(p) }
                    }
                }
                val closed = DatagramSocket(0, local).use { it.localPort }
                assertEquals(
                    mapOf(
                        echo.localPort to PortState.OPEN,
                        silent.localPort to PortState.NO_RESPONSE,
                        closed to PortState.CLOSED,
                    ),
                    scan(listOf(echo.localPort, silent.localPort, closed), Protocol.UDP),
                )
            }
        }
    }

    /** Fills a listener's queue so further connects hang, like a port behind a firewall. */
    private fun withHangingPort(block: (Int) -> Unit) {
        ServerSocket(0, 1, local).use { server ->
            val fillers = List(4) { Socket() }
            try {
                fillers.forEach { runCatching { it.connect(InetSocketAddress(local, server.localPort), 200) } }
                block(server.localPort)
            } finally {
                fillers.forEach { it.close() }
            }
        }
    }

    @Test fun reportsEachPortWhileOthersAreStillPending() = withHangingPort { hanging ->
        val done = AtomicInteger()
        runBlocking {
            val job = launch(Dispatchers.Default) {
                PortScanner.scan(local, listOf(hanging) + List(50) { freePort() }, Protocol.TCP, 4, 20_000) { _, _ ->
                    done.incrementAndGet()
                }
            }
            val deadline = System.nanoTime() + 5_000_000_000
            while (done.get() < 50 && System.nanoTime() < deadline) delay(10)
            assertEquals(50, done.get())
            assertTrue(job.isActive)

            // Stop must not wait for the 20 s timeout of the port still pending.
            val before = System.nanoTime()
            job.cancelAndJoin()
            assertTrue((System.nanoTime() - before) / 1_000_000 < 2_000)
            assertEquals(50, done.get())
        }
    }

    @Test fun timeoutMeansNoResponse() = withHangingPort { hanging ->
        assertEquals(mapOf(hanging to PortState.NO_RESPONSE), scan(listOf(hanging), Protocol.TCP, 200))
    }

    @Test fun stateCountsEveryResult() {
        val s = ScanState(total = 4)
            .plus(1, PortState.CLOSED).plus(80, PortState.OPEN)
            .plus(3, PortState.NO_RESPONSE).plus(22, PortState.OPEN)
        assertEquals(4, s.done)
        assertEquals(listOf(80, 22), s.open)
        assertEquals(1, s.closed)
        assertEquals(1, s.noResponse)
        assertEquals("http", Ports.service(80, Protocol.TCP))
    }
}
