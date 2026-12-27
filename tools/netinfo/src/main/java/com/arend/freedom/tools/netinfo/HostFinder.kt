package com.arend.freedom.tools.netinfo

import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** Finds the devices that answer on the local network: ping plus TCP, no root, no external binaries. */
object HostFinder {
    private const val CONCURRENCY = 64

    /** How long to insist on each address. [ports] are only tried on the ones that ignore ping. */
    class Effort(val pingMs: Int, val tcpMs: Int, val ports: List<Int>)

    /** Enough for a device that is awake. The ports: http, https, smb, ssh and the one iPhones keep open. */
    val QUICK = Effort(pingMs = 500, tcpMs = 300, ports = listOf(80, 443, 445, 22, 62078))

    /** For phones saving battery, which take a while to answer, and for questions lost on a busy Wi-Fi. */
    val PATIENT = Effort(pingMs = 1_500, tcpMs = 1_000, ports = listOf(443))

    /**
     * Probes every address and calls [onResult] after each one, from background threads, with how long
     * the device took to answer, or null if nothing did.
     * [prepare] runs on each new socket, to tie it to the network being searched.
     * Cancelling the caller closes the sockets in flight, so it stops right away.
     */
    suspend fun find(
        hosts: List<Int>,
        effort: Effort = QUICK,
        prepare: (Socket) -> Unit = {},
        onResult: (ip: Int, ms: Int?) -> Unit,
    ) = coroutineScope {
        val inFlight = ConcurrentHashMap.newKeySet<Socket>()
        // Blocking connects ignore cancellation; closing their sockets is what wakes them up.
        val closer = launch(Dispatchers.Default) {
            try {
                awaitCancellation()
            } finally {
                inFlight.forEach { runCatching { it.close() } }
            }
        }
        val next = AtomicInteger(0)
        val dispatcher = Dispatchers.IO.limitedParallelism(CONCURRENCY)
        List(minOf(CONCURRENCY, hosts.size)) {
            launch(dispatcher) {
                while (true) {
                    val ip = hosts.getOrNull(next.getAndIncrement()) ?: break
                    val address = Subnet.address(ip)
                    val ms = timed { answersPing(address, effort.pingMs) } ?: effort.ports.firstNotNullOfOrNull { port ->
                        val socket = Socket()
                        inFlight += socket
                        try {
                            // Checked after registering, so the closer can't miss this socket.
                            ensureActive()
                            prepare(socket)
                            timed { answersTcp(socket, InetSocketAddress(address, port), effort.tcpMs) }
                        } finally {
                            inFlight -= socket
                            runCatching { socket.close() }
                        }
                    }
                    ensureActive()
                    onResult(ip, ms)
                }
            }
        }.joinAll()
        closer.cancel()
    }

    /** How long [probe] took, or null if it failed. */
    private inline fun timed(probe: () -> Boolean): Int? {
        val start = System.nanoTime()
        return if (probe()) ((System.nanoTime() - start) / 1_000_000).toInt() else null
    }

    private fun answersPing(address: InetAddress, timeoutMs: Int) = try {
        address.isReachable(timeoutMs)
    } catch (_: IOException) {
        false
    }

    /** An open port and a refused connection both prove that there is a device at the address. */
    private fun answersTcp(socket: Socket, target: InetSocketAddress, timeoutMs: Int) = try {
        socket.connect(target, timeoutMs)
        true
    } catch (e: ConnectException) {
        // Android reports several errors as ConnectException; only a refusal comes from the device.
        e.message.orEmpty().contains("refused", ignoreCase = true)
    } catch (_: IOException) {
        false
    }

    /** The name the network's DNS (usually the router) gives to the address, if any. */
    fun nameOf(ip: Int, lookup: (InetAddress) -> String = { it.canonicalHostName }): String? =
        lookup(Subnet.address(ip)).takeIf { it != Subnet.text(ip) }
}
