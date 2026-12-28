package com.arend.freedom.tools.vpn.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.TreeMap
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLEngineResult.HandshakeStatus

/**
 * One key negotiation: a TLS connection carried by small packets that are numbered, confirmed and sent again when
 * lost, because OpenVPN usually runs over UDP. A session has one when it starts and a new one about every hour.
 * It isn't thread-safe: [Session] calls it with its lock held.
 */
internal class Negotiation(
    val keyId: Int,
    private val resetOp: Int,
    private val engine: SSLEngine,
    /** The wrapped key of tls-crypt-v2, when the reset has to carry it. */
    private val wrappedKey: ByteArray?,
    /** Sends a packet: type, confirmations, its own number (null for only confirmations) and content. */
    private val send: (op: Int, acks: List<Int>, id: Int?, body: ByteArray) -> Unit,
) {

    private class Outgoing(val id: Int, var op: Int, var body: ByteArray) {
        var sentAt = 0L
        var wait = FIRST_WAIT_MS
    }

    val preMaster = random(48)
    val clientRandom1 = random(32)
    val clientRandom2 = random(32)

    private var nextOut = 0
    private val queue = ArrayDeque<Outgoing>()
    private val inFlight = TreeMap<Int, Outgoing>()
    private var nextIn = 0
    private val early = TreeMap<Int, ByteArray>()
    private val acks = ArrayDeque<Int>()

    private var tlsStarted = false
    private var netIn = ByteBuffer.allocate(64 * 1024)
    private var clearIn = ByteBuffer.allocate(engine.session.applicationBufferSize + 1024)
    private val netOut = ByteBuffer.allocate(engine.session.packetBufferSize + 1024)
    private val toWrite = ArrayDeque<ByteArray>()

    /** The TLS handshake is over. */
    var secure = false
        private set
    /** Each TLS message received, whole. */
    val messages = ArrayDeque<ByteArray>()

    init {
        enqueue(resetOp, if (resetOp == Op.HARD_RESET_CLIENT_V3) wrappedKey!! else ByteArray(0))
    }

    /** The other side confirmed these. */
    fun acknowledged(ids: List<Int>) = ids.forEach { inFlight.remove(it) }

    /** A control packet came. The ones that are too far ahead are left for the server to send again. */
    fun received(op: Int, id: Int, body: ByteArray) {
        // Unsigned distance, so a wild number doesn't fill the memory.
        val ahead = id - nextIn
        if (ahead >= WINDOW) return
        acks += id
        if (ahead < 0) return
        early[id] = if (op == Op.CONTROL) body else {
            if (op == Op.HARD_RESET_SERVER && asksForKey(body)) resendKey = true
            RESET
        }
        while (true) {
            val next = early.remove(nextIn) ?: break
            nextIn++
            if (next === RESET) startTls() else netIn(next)
        }
    }

    private var resendKey = false

    fun write(message: ByteArray) { toWrite += message }

    /** Moves TLS forward and sends what is ready or was lost. */
    fun step(now: Long) {
        if (tlsStarted) pump()
        while (inFlight.size < MAX_IN_FLIGHT && queue.isNotEmpty()) {
            val p = queue.removeFirst()
            inFlight[p.id] = p
        }
        for (p in inFlight.values) {
            if (p.sentAt != 0L) {
                if (now - p.sentAt < p.wait) continue
                p.wait = minOf(p.wait * 2, LAST_WAIT_MS)
            }
            p.sentAt = now
            send(p.op, takeAcks(MAX_ACKS_WITH_DATA), p.id, p.body)
        }
        while (acks.isNotEmpty()) send(Op.ACK, takeAcks(MAX_ACKS), null, ByteArray(0))
    }

    val idle get() = inFlight.isEmpty() && queue.isEmpty()

    private fun takeAcks(max: Int) = List(minOf(max, acks.size)) { acks.removeFirst() }

    private fun startTls() {
        if (tlsStarted) return
        tlsStarted = true
        engine.beginHandshake()
    }

    private fun netIn(body: ByteArray) {
        if (netIn.remaining() < body.size) {
            netIn = ByteBuffer.allocate(netIn.capacity() * 2 + body.size).also { netIn.flip(); it.put(netIn) }
        }
        netIn.put(body)
    }

    private fun pump() {
        val made = ByteArrayOutputStream()
        while (true) {
            var status = engine.handshakeStatus
            if (status == HandshakeStatus.NEED_TASK) {
                while (true) (engine.delegatedTask ?: break).run()
                continue
            }
            if (status == HandshakeStatus.NOT_HANDSHAKING || status == HandshakeStatus.FINISHED) {
                secure = true
                status = HandshakeStatus.NOT_HANDSHAKING
            }
            if (status == HandshakeStatus.NEED_WRAP) { wrap(ByteArray(0), made); continue }
            if (unwrap()) continue
            if (secure && status == HandshakeStatus.NOT_HANDSHAKING && toWrite.isNotEmpty()) { wrap(toWrite.removeFirst(), made); continue }
            break
        }
        val all = made.toByteArray()
        for (at in all.indices step PIECE) enqueue(Op.CONTROL, all.copyOfRange(at, minOf(at + PIECE, all.size)))
    }

    private fun wrap(clear: ByteArray, made: ByteArrayOutputStream) {
        val source = ByteBuffer.wrap(clear)
        do {
            netOut.clear()
            val result = engine.wrap(source, netOut)
            made.write(netOut.array(), 0, netOut.position())
            if (result.status != SSLEngineResult.Status.OK) throw VpnException(Failure.TLS, "TLS was closed")
        } while (source.hasRemaining())
    }

    /** Reads one TLS record. False when there isn't a whole one. */
    private fun unwrap(): Boolean {
        if (netIn.position() == 0) return false
        netIn.flip()
        clearIn.clear()
        val result = try {
            engine.unwrap(netIn, clearIn)
        } finally {
            netIn.compact()
        }
        when (result.status) {
            SSLEngineResult.Status.BUFFER_UNDERFLOW -> return false
            SSLEngineResult.Status.BUFFER_OVERFLOW -> { clearIn = ByteBuffer.allocate(clearIn.capacity() * 2); return true }
            SSLEngineResult.Status.CLOSED -> throw VpnException(Failure.TLS, "the server closed TLS")
            else -> Unit
        }
        if (clearIn.position() > 0) messages += clearIn.array().copyOf(clearIn.position())
        return result.bytesConsumed() > 0 || result.bytesProduced() > 0
    }

    private fun enqueue(op: Int, body: ByteArray) {
        val id = nextOut++
        // After a reset with the wrapped key, a server that kept nothing about it asks for the key again.
        val again = id == 1 && resendKey && op == Op.CONTROL
        queue += Outgoing(id, if (again) Op.CONTROL_WITH_KEY else op, if (again) body + wrappedKey!! else body)
    }

    /** The server's reset can carry flags: type 1, size 2, and the bit 0 asks for the key. */
    private fun asksForKey(body: ByteArray): Boolean {
        if (wrappedKey == null) return false
        val b = ByteBuffer.wrap(body)
        while (b.remaining() >= 4) {
            val type = b.short.toInt()
            val size = b.short.toInt() and 0xFFFF
            if (size > b.remaining()) return false
            if (type == 1 && size == 2) return b.short.toInt() and 1 != 0
            b.position(b.position() + size)
        }
        return false
    }


    private companion object {
        val RESET = ByteArray(0)
        const val WINDOW = 8
        const val MAX_IN_FLIGHT = 4
        const val MAX_ACKS = 8
        const val MAX_ACKS_WITH_DATA = 4
        const val FIRST_WAIT_MS = 1000L
        const val LAST_WAIT_MS = 8000L
        /** Small enough to cross any network in one piece, even with the wrapped key. */
        const val PIECE = 1000

        fun random(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }
    }
}
