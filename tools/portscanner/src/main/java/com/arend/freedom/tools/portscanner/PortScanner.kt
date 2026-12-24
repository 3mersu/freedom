package com.arend.freedom.tools.portscanner

import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

enum class PortState {
    OPEN,
    CLOSED,
    /** Nothing came back in time: filtered by a firewall or, for UDP, possibly open. */
    NO_RESPONSE,
    /** The probe never reached the target (no route, no network). */
    UNREACHABLE,
}

/** Connect-based port scanner: plain sockets, no root, no external binaries. */
object PortScanner {

    /**
     * Probes every port with up to [concurrency] sockets at a time and calls [onResult] after each
     * one, from background threads. Cancelling the caller closes the sockets in flight, so it stops
     * right away instead of waiting for their timeouts.
     */
    suspend fun scan(
        address: InetAddress,
        ports: List<Int>,
        protocol: Protocol,
        concurrency: Int,
        timeoutMs: Int,
        onResult: (port: Int, state: PortState) -> Unit,
    ) = coroutineScope {
        val inFlight = ConcurrentHashMap.newKeySet<Closeable>()
        // Blocking connects ignore cancellation; closing their sockets is what wakes them up.
        val closer = launch(Dispatchers.Default) {
            try {
                awaitCancellation()
            } finally {
                inFlight.forEach { runCatching { it.close() } }
            }
        }
        val next = AtomicInteger(0)
        val dispatcher = Dispatchers.IO.limitedParallelism(concurrency)
        List(minOf(concurrency, ports.size)) {
            launch(dispatcher) {
                while (true) {
                    val port = ports.getOrNull(next.getAndIncrement()) ?: break
                    val state = try {
                        val socket: Closeable = if (protocol == Protocol.TCP) Socket() else DatagramSocket()
                        inFlight += socket
                        try {
                            // Checked after registering, so the closer can't miss this socket.
                            ensureActive()
                            val target = InetSocketAddress(address, port)
                            if (socket is Socket) probeTcp(socket, target, timeoutMs)
                            else probeUdp(socket as DatagramSocket, target, timeoutMs)
                        } finally {
                            inFlight -= socket
                            runCatching { socket.close() }
                        }
                    } catch (_: IOException) {
                        PortState.UNREACHABLE
                    }
                    ensureActive()
                    onResult(port, state)
                }
            }
        }.joinAll()
        closer.cancel()
    }

    private fun probeTcp(socket: Socket, target: InetSocketAddress, timeoutMs: Int): PortState = try {
        socket.connect(target, timeoutMs)
        PortState.OPEN
    } catch (_: SocketTimeoutException) {
        PortState.NO_RESPONSE
    } catch (e: ConnectException) {
        // Android reports several errors as ConnectException; only a refusal means "closed".
        if (e.message.orEmpty().contains("refused", ignoreCase = true)) PortState.CLOSED else PortState.UNREACHABLE
    }

    private fun probeUdp(socket: DatagramSocket, target: InetSocketAddress, timeoutMs: Int): PortState {
        // A connected UDP socket is told about the ICMP "port unreachable" sent by closed ports.
        socket.connect(target)
        socket.soTimeout = maxOf(1, timeoutMs / UDP_ATTEMPTS)
        val probe = udpProbe(target.port)
        val reply = DatagramPacket(ByteArray(512), 512)
        repeat(UDP_ATTEMPTS) {
            try {
                socket.send(DatagramPacket(probe, probe.size))
                socket.receive(reply)
                return PortState.OPEN
            } catch (_: SocketTimeoutException) {
                // UDP may lose packets: try again.
            } catch (_: PortUnreachableException) {
                return PortState.CLOSED
            }
        }
        return PortState.NO_RESPONSE
    }

    /** UDP services only answer requests they understand, so the usual ones get a real one. */
    private fun udpProbe(port: Int): ByteArray = when (port) {
        // DNS header (one question) + root name, type NS, class IN.
        53, 5353 -> byteArrayOf(0x46, 0x52, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 1)
        // NTP v3 client request: 48 bytes, only the first one set.
        123 -> ByteArray(48).also { it[0] = 0x1B }
        else -> byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
    }

    private const val UDP_ATTEMPTS = 2
}
