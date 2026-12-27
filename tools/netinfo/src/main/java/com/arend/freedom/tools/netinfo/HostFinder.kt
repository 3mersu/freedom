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
    private const val PING_TIMEOUT_MS = 500
    private const val TCP_TIMEOUT_MS = 300

    /** Tried on devices that ignore ping: http, https, smb, ssh and the port iPhones keep open. */
    private val TCP_PORTS = listOf(80, 443, 445, 22, 62078)

    /**
     * Probes every address and calls [onResult] after each one, from background threads, with how long
     * the device took to answer, or null if nothing did.
     * [prepare] runs on each new socket, to tie it to the network being searched.
     * Cancelling the caller closes the sockets in flight, so it stops right away.
     */
    suspend fun find(
        hosts: List<Int>,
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
                    val ms = timed { answersPing(address) } ?: TCP_PORTS.firstNotNullOfOrNull { port ->
                        val socket = Socket()
                        inFlight += socket
                        try {
                            // Checked after registering, so the closer can't miss this socket.
                            ensureActive()
                            prepare(socket)
                            timed { answersTcp(socket, InetSocketAddress(address, port)) }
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

    private fun answersPing(address: InetAddress) = try {
        address.isReachable(PING_TIMEOUT_MS)
    } catch (_: IOException) {
        false
    }

    /** An open port and a refused connection both prove that there is a device at the address. */
    private fun answersTcp(socket: Socket, target: InetSocketAddress) = try {
        socket.connect(target, TCP_TIMEOUT_MS)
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
