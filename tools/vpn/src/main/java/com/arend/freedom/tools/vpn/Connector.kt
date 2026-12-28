package com.arend.freedom.tools.vpn

import android.os.SystemClock
import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Failure
import com.arend.freedom.tools.vpn.engine.Profile
import com.arend.freedom.tools.vpn.engine.Session
import com.arend.freedom.tools.vpn.engine.SessionListener
import com.arend.freedom.tools.vpn.engine.TunnelConfig
import com.arend.freedom.tools.vpn.engine.VpnException
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Keeps one profile connected: goes through its servers and connects again when the connection drops.
 * The interface stays up between connections, so what should go through the VPN doesn't leave by another way.
 */
class Connector(
    private val name: String,
    private val profile: Profile,
    private val credentials: Credentials?,
    /** Creates the interface. Throws a [VpnException] when Android refuses. */
    private val openTun: (TunnelConfig, onPacket: (ByteArray, Int) -> Unit) -> Tun,
    private val protectUdp: (DatagramSocket) -> Unit,
    private val protectTcp: (Socket) -> Unit,
    private val onStatus: (VpnStatus) -> Unit,
) {
    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    @Volatile private var stopped = false
    @Volatile private var hurry = false
    @Volatile private var session: Session? = null
    @Volatile private var tun: Tun? = null
    private val thread = Thread({ run() }, "vpn-connector")

    fun start() = thread.start()

    /** Ends everything. It uses the network, so not from the main thread. */
    fun stop() {
        stopped = true
        session?.close()
        lock.withLock { wake.signalAll() }
        if (Thread.currentThread() !== thread) thread.join(5000)
    }

    /** The phone moved to another network: the old connection is dead even if it doesn't know yet. */
    fun reconnect() {
        hurry = true
        session?.close()
        lock.withLock { wake.signalAll() }
    }

    private fun run() {
        var attempt = 0
        var failures = 0
        var everUp = false
        var last: VpnException? = null
        try {
            while (!stopped) {
                hurry = false
                onStatus(VpnStatus(Phase.CONNECTING, name, error = last))
                var up = false
                last = try {
                    val s = Session(profile, profile.remotes[attempt % profile.remotes.size], attempt / profile.remotes.size, credentials, listener { up = true }) {
                        SystemClock.elapsedRealtime()
                    }
                    session = s
                    // stop() may have come before there was a session to close.
                    if (!stopped) s.run()
                    null
                } catch (e: VpnException) {
                    e
                } catch (e: Exception) {
                    VpnException(Failure.NETWORK, e.toString(), e)
                }
                session = null
                if (stopped) break
                last?.let { VpnHub.log("Failed: ${it.message}") }
                if (up) { everUp = true; failures = 0 }
                if (hurry) { VpnHub.log("The network changed"); continue }
                val error = last ?: continue
                attempt++
                failures++
                if (error.permanent || (!everUp && failures >= maxOf(FIRST_TRIES, profile.remotes.size))) {
                    onStatus(VpnStatus(Phase.FAILED, name, error = error))
                    return
                }
                onStatus(VpnStatus(Phase.WAITING, name, error = error))
                pause(minOf(1L shl minOf(failures, 5), LONGEST_WAIT_S) * 1000)
            }
            onStatus(VpnStatus())
        } finally {
            tun?.close()
            tun = null
        }
    }

    private fun pause(ms: Long) = lock.withLock {
        var left = ms * 1_000_000
        while (!stopped && !hurry && left > 0) left = wake.awaitNanos(left)
    }

    private fun listener(onUp: () -> Unit) = object : SessionListener {
        override fun log(line: String) = VpnHub.log(line)
        override fun protect(socket: DatagramSocket) = protectUdp(socket)
        override fun protect(socket: Socket) = protectTcp(socket)

        override fun connected(config: TunnelConfig, server: String, cipher: String) {
            val old = tun
            // The same interface keeps the connections of the apps alive.
            if (old == null || old.config != config) {
                tun = openTun(config) { bytes, length ->
                    session?.let { it.sendPacket(bytes, length); VpnHub.sent.addAndGet(length.toLong()) }
                }
                old?.close()
            }
            VpnHub.log("Connected: ${config.addresses.joinToString()} with $cipher")
            onUp()
            onStatus(VpnStatus(Phase.CONNECTED, name, config, server, cipher, SystemClock.elapsedRealtime()))
        }

        override fun packet(bytes: ByteArray, offset: Int, length: Int) {
            VpnHub.received.addAndGet(length.toLong())
            tun?.write(bytes, offset, length)
        }
    }

    private companion object {
        /** A first connection that keeps failing has a problem that waiting doesn't solve. */
        const val FIRST_TRIES = 3
        const val LONGEST_WAIT_S = 30L
    }
}
