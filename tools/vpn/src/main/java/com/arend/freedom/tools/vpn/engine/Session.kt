package com.arend.freedom.tools.vpn.engine

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException

class Credentials(val user: String, val password: String)

/** What a session needs from whoever runs it. Calls come from the threads of the session. */
interface SessionListener {
    fun log(line: String)
    /** The server accepted and said how the interface must be. Throwing ends the session. */
    fun connected(config: TunnelConfig, server: String, cipher: String)
    /** A packet for the interface. */
    fun packet(bytes: ByteArray, offset: Int, length: Int)
    /** Keeps the socket out of the VPN. */
    fun protect(socket: DatagramSocket)
    fun protect(socket: Socket)
}

/**
 * One connection to one server, from the first packet until it ends. It speaks the protocol of OpenVPN 2.4 to 2.7 as a
 * client: https://openvpn.github.io/openvpn-rfc/openvpn-wire-protocol.html
 */
class Session(
    private val profile: Profile,
    private val remote: Remote,
    /** Which of the addresses of the server's name to use, when it has several. */
    private val attempt: Int,
    private val credentials: Credentials?,
    private val listener: SessionListener,
    /** Milliseconds that never go back and also count while the phone sleeps. */
    private val clock: () -> Long,
) {
    private val lock = Any()
    private val tls = Tls(profile)
    private val digest = Digest.of(profile.auth)
    private val wrap = ControlWrap.of(profile)
    private val ciphers = offeredCiphers()

    @Volatile private var link: Link? = null
    @Volatile private var closed = false
    private var failure: VpnException? = null

    private val sessionId = ByteArray(8).also { SecureRandom().nextBytes(it) }
    private var serverSession: ByteArray? = null
    private var current: Negotiation? = null
    private val material = HashMap<Negotiation, ByteArray>()
    private var pushed: Pushed? = null
    private var cipher: DataCipher? = null
    private var password = credentials?.password
    private val replies = mutableListOf<String>()

    /** By key number. Only the current and the previous one are kept. */
    private val channels = arrayOfNulls<DataChannel>(8)
    @Volatile private var channel: DataChannel? = null

    private var startedAt = 0L
    private var negotiatedAt = 0L
    private var askedAt = 0L
    @Volatile private var heardAt = 0L
    @Volatile private var spokeAt = 0L

    private fun offeredCiphers(): List<DataCipher> {
        val listed = profile.dataCiphers.mapNotNull { DataCipher.of(it) }
        val usual = listOf(DataCipher.AES_256_GCM, DataCipher.AES_128_GCM, DataCipher.CHACHA20_POLY1305).filter { it.available }
        return (listed.ifEmpty { usual } + listOfNotNull(profile.fallbackCipher?.let { DataCipher.of(it) })).distinct()
    }

    /** Connects and stays until [close] or until something fails, which throws a [VpnException]. */
    fun run() {
        val link = open()
        this.link = link
        if (closed) { link.close(); return }
        val timer = Thread({ tick() }, "vpn-timer")
        try {
            synchronized(lock) {
                startedAt = clock()
                negotiatedAt = startedAt
                heardAt = startedAt
                val op = if (wrap.wrappedKey != null) Op.HARD_RESET_CLIENT_V3 else Op.HARD_RESET_CLIENT
                current = negotiation(0, op)
                step()
            }
            timer.start()
            val buffer = ByteArray(MAX_PACKET)
            while (!closed) {
                val length = link.receive(buffer)
                if (length > 0) incoming(buffer, length)
            }
        } catch (e: Exception) {
            if (!closed) throw synchronized(lock) { failure } ?: explain(e)
        } finally {
            closed = true
            link.close()
            timer.interrupt()
        }
        synchronized(lock) { failure }?.let { throw it }
    }

    /** Ends the session and tells the server, which then frees the place at once. Works from any thread. */
    fun close() {
        if (closed) return
        runCatching { if (!remote.tcp) channel?.let { send(it, EXIT, EXIT.size) } }
        closed = true
        link?.close()
    }

    /** Sends a packet from the interface. Dropped while the VPN isn't up. */
    fun sendPacket(bytes: ByteArray, length: Int) {
        val c = channel ?: return
        try {
            send(c, bytes, length)
        } catch (e: VpnException) {
            fail(e)
        } catch (e: IOException) {
            // UDP recovers alone when the network comes back; a broken TCP connection doesn't.
            if (remote.tcp) fail(explain(e))
        }
    }

    private fun send(c: DataChannel, bytes: ByteArray, length: Int) {
        val packet = c.encrypt(bytes, length)
        link?.send(packet)
        spokeAt = clock()
    }

    private fun open(): Link {
        val addresses = try {
            InetAddress.getAllByName(remote.host).sortedBy { it !is Inet4Address }
        } catch (e: Exception) {
            throw VpnException(Failure.NO_ADDRESS, remote.host, e)
        }
        val address = InetSocketAddress(addresses[attempt % addresses.size], remote.port)
        log("Connecting to ${remote.host} (${address.address.hostAddress}) ${if (remote.tcp) "TCP" else "UDP"} ${remote.port}")
        return try {
            if (remote.tcp) TcpLink(address, listener::protect) else UdpLink(address, listener::protect)
        } catch (e: java.net.SocketTimeoutException) {
            throw VpnException(Failure.NO_ANSWER, "$remoteName", e)
        } catch (e: Exception) {
            throw VpnException(Failure.NETWORK, e.message.orEmpty(), e)
        }
    }

    private val remoteName get() = "${remote.host}:${remote.port}"

    private fun negotiation(keyId: Int, op: Int) =
        Negotiation(keyId, op, tls.engine(), wrap.wrappedKey) { type, acks, id, body -> sendControl(keyId, type, acks, id, body) }

    private fun sendControl(keyId: Int, op: Int, acks: List<Int>, id: Int?, body: ByteArray) {
        val key = wrap.wrappedKey
        // The wrapped key goes after the protected part, in clear: the server needs it to open the rest.
        val tail = if (key != null && (op == Op.HARD_RESET_CLIENT_V3 || op == Op.CONTROL_WITH_KEY)) key.size else 0
        val rest = ByteBuffer.allocate(1 + acks.size * 4 + 8 + 4 + body.size)
        // Confirmations only mean something together with the session that they are about.
        val known = if (serverSession == null) emptyList() else acks
        rest.put(known.size.toByte())
        known.forEach { rest.putInt(it) }
        if (known.isNotEmpty()) rest.put(serverSession!!)
        if (id != null) rest.putInt(id)
        rest.put(body, 0, body.size - tail)
        val head = byteArrayOf(((op shl 3) or keyId).toByte()) + sessionId
        var packet = wrap.wrap(head, rest.array().copyOf(rest.position()))
        if (tail > 0) packet += key!!
        try {
            link?.send(packet)
        } catch (e: IOException) {
            // It is sent again later, unless the connection itself is gone.
            if (remote.tcp) throw e
        }
    }

    private fun incoming(b: ByteArray, length: Int) {
        val op = (b[0].toInt() and 0xFF) shr 3
        val keyId = b[0].toInt() and 7
        if (op == Op.DATA_V1 || op == Op.DATA_V2) {
            val c = synchronized(lock) { channels[keyId] } ?: return
            if (length < 24) return
            val ok = c.decrypt(b, length) { bytes, offset, n ->
                if (n == PING.size && PING.indices.all { bytes[offset + it] == PING[it] }) return@decrypt
                // OpenVPN's own messages start with other values: only IP goes to the interface.
                val version = (bytes[offset].toInt() and 0xFF) shr 4
                if (n >= 20 && (version == 4 || version == 6)) listener.packet(bytes, offset, n)
            }
            if (ok) heardAt = clock()
            return
        }
        synchronized(lock) { control(op, keyId, b, length) }
    }

    private fun control(op: Int, keyId: Int, b: ByteArray, length: Int) {
        val rest = wrap.unwrap(b, length)?.let { ByteBuffer.wrap(it) } ?: return
        if (rest.remaining() < 1) return
        val session = b.copyOfRange(1, ControlWrap.HEAD)
        val count = rest.get().toInt() and 0xFF
        if (rest.remaining() < count * 4 + if (count > 0) 8 else 0) return
        val acks = List(count) { rest.int }
        if (count > 0) {
            val about = ByteArray(8).also { rest.get(it) }
            if (!MessageDigest.isEqual(about, sessionId)) return
        }
        val known = serverSession
        if (known == null) {
            // Without the confirmation of our first packet, this could be from an earlier connection.
            if (op != Op.HARD_RESET_SERVER || count == 0) return
            serverSession = session
            log("The server answered")
        } else if (!MessageDigest.isEqual(known, session)) return

        val now = current ?: return
        var target = if (now.keyId == keyId) now else null
        if (target == null && op == Op.SOFT_RESET && now.secure && channel != null && keyId == nextKey(now.keyId)) target = renegotiate("server")
        if (target == null) {
            // The last confirmations of the previous negotiation: nobody is waiting for them anymore.
            return
        }
        heardAt = clock()
        target.acknowledged(acks)
        if (op != Op.ACK) {
            if (rest.remaining() < 4) return
            val id = rest.int
            target.received(op, id, ByteArray(rest.remaining()).also { rest.get(it) })
        }
        step()
    }

    private fun nextKey(id: Int) = id % 7 + 1

    private fun renegotiate(who: String): Negotiation {
        log("New keys (asked by the $who)")
        material.clear()
        negotiatedAt = clock()
        return negotiation(nextKey(current!!.keyId), Op.SOFT_RESET).also { current = it }
    }

    /** Moves the current negotiation forward until there is nothing else to do now. */
    private fun step() {
        val n = current ?: return
        val before = n.secure
        n.step(clock())
        if (n.secure && !before) {
            log("TLS is up")
            n.write(keyMessage(n))
            n.step(clock())
        }
        while (n.messages.isNotEmpty()) message(n, n.messages.removeFirst())
        n.step(clock())
    }

    private fun message(n: Negotiation, m: ByteArray) {
        if (n !in material) { material[n] = keys(n, m); keysReady(n); return }
        val text = String(m, Charsets.UTF_8)
        for (line in text.split('\u0000')) if (line.isNotBlank()) command(line.trim())
    }

    private fun keysReady(n: Negotiation) {
        if (pushed == null) {
            n.write(PUSH_REQUEST)
            askedAt = clock()
        } else {
            activate(n)
            log("The new keys are in use")
        }
    }

    private fun command(line: String) {
        when {
            line.startsWith("PUSH_REPLY") -> if (pushed == null) {
                replies += line.split(',').drop(1).map { it.trim() }.filter { it.isNotEmpty() }
                val more = replies.lastOrNull() == "push-continuation 2"
                replies.removeAll { it.startsWith("push-continuation") }
                if (!more) configure()
            }
            line.startsWith("AUTH_FAILED") -> throw VpnException(Failure.AUTH, line.substringAfter(',', "").let { if (it.startsWith("CRV1")) "" else it })
            line.startsWith("RESTART") || line.startsWith("HALT") -> throw VpnException(Failure.SERVER_CLOSED, line.substringAfter(',', ""))
            else -> log("Server: ${line.take(200)}")
        }
    }

    private fun configure() {
        // The session token is a password: it stays out of the log.
        log("Options from the server: " + replies.joinToString(", ") { if (it.startsWith("auth-token")) "auth-token ***" else it })
        val p = Pushed.parse(profile, replies)
        val name = p.cipher ?: profile.fallbackCipher ?: throw VpnException(Failure.UNSUPPORTED, "the server chose no cipher")
        val chosen = DataCipher.of(name) ?: throw VpnException(Failure.UNSUPPORTED, "cipher $name")
        cipher = chosen
        pushed = p
        p.authToken?.let { password = it }
        activate(current!!)
        listener.connected(p.tunnel(DataChannel.overhead(chosen, digest)), remoteName, chosen.label)
    }

    private fun activate(n: Negotiation) {
        val p = pushed!!
        val made = DataChannel(n.keyId, material.getValue(n), cipher!!, digest, p.framing, p.peerId)
        for (i in channels.indices) if (channels[i] !== channel) channels[i] = null
        channels[n.keyId] = made
        channel = made
    }

    /** The client's half of the keys, the account and what this client can do. */
    private fun keyMessage(n: Negotiation): ByteArray {
        val out = ByteArrayOutputStream()
        fun text(s: String?) {
            val bytes = s?.toByteArray(Charsets.UTF_8)?.plus(0) ?: ByteArray(0)
            out.write(bytes.size shr 8); out.write(bytes.size); out.write(bytes)
        }
        out.write(byteArrayOf(0, 0, 0, 0, 2))
        out.write(n.preMaster); out.write(n.clientRandom1); out.write(n.clientRandom2)
        val cipher = profile.fallbackCipher ?: ciphers.first().label
        val bits = Regex("\\d{3}").find(cipher)?.value ?: "256"
        text("V4,dev-type tun,tun-mtu 1500,proto ${if (remote.tcp) "TCPv4_CLIENT" else "UDPv4"},cipher $cipher,auth ${profile.auth},keysize $bits,key-method 2,tls-client")
        text(credentials?.user)
        text(if (credentials == null) null else password)
        // IV_PROTO 2: knows about data packets with the client's number.
        text(
            "IV_VER=2.6.0\nIV_PLAT=android\nIV_TCPNL=1\nIV_NCP=2\nIV_CIPHERS=${ciphers.joinToString(":") { it.label }}\nIV_PROTO=2\n" +
                "IV_LZO_STUB=1\nIV_COMP_STUB=1\nIV_COMP_STUBv2=1\n",
        )
        return out.toByteArray()
    }

    /** Joins both halves into the 256 bytes that encrypt the data. */
    private fun keys(n: Negotiation, reply: ByteArray): ByteArray {
        if (reply.size < 5 + 64 || reply[4].toInt() and 0x0F != 2) {
            throw VpnException(Failure.UNSUPPORTED, "key method")
        }
        val serverRandom1 = reply.copyOfRange(5, 37)
        val serverRandom2 = reply.copyOfRange(37, 69)
        val master = Prf.derive(n.preMaster, "OpenVPN master secret", n.clientRandom1 + serverRandom1, 48)
        return Prf.derive(master, "OpenVPN key expansion", n.clientRandom2 + serverRandom2 + sessionId + serverSession!!, 256)
    }

    private fun tick() {
        try {
            while (!closed) {
                Thread.sleep(synchronized(lock) { if (pushed == null || current?.idle == false) 250L else 1000L })
                synchronized(lock) { if (!closed) check() }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            fail(explain(e))
        }
    }

    private fun check() {
        val now = clock()
        val p = pushed
        if (p == null) {
            if (serverSession == null && now - startedAt > ANSWER_MS) throw VpnException(Failure.NO_ANSWER, remoteName)
            if (now - startedAt > HANDSHAKE_MS) {
                // A server that refuses the certificate usually just goes silent.
                throw VpnException(if (current?.secure == true) Failure.NO_ANSWER else Failure.TLS, remoteName)
            }
            if (askedAt != 0L && now - askedAt > ASK_AGAIN_MS) { current!!.write(PUSH_REQUEST); askedAt = now }
        } else {
            if (p.restartSeconds > 0 && now - heardAt > p.restartSeconds * 1000L) throw VpnException(Failure.LOST, remoteName)
            if (p.pingSeconds > 0 && now - spokeAt >= p.pingSeconds * 1000L) runCatching { send(channel!!, PING, PING.size) }
            if (current!! !in material) {
                if (now - negotiatedAt > HANDSHAKE_MS) throw VpnException(Failure.LOST, "new keys")
            } else {
                // Servers do this every hour. The extra time lets them start, so both don't ask together.
                val due = profile.renegSeconds > 0 && now - negotiatedAt > (profile.renegSeconds + RENEG_GRACE_S) * 1000L
                if (due || channel!!.worn) renegotiate("client")
            }
        }
        step()
    }

    private fun fail(e: VpnException) {
        synchronized(lock) { if (failure == null && !closed) failure = e }
        link?.close()
    }

    private fun explain(e: Exception): VpnException {
        if (e is VpnException) return e
        val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        val certificate = causes.filterIsInstance<CertificateException>().firstOrNull()
        return when {
            certificate != null -> VpnException(Failure.SERVER_CERTIFICATE, certificate.message.orEmpty(), e)
            causes.any { it is javax.net.ssl.SSLException } -> VpnException(Failure.TLS, e.message.orEmpty(), e)
            e is java.net.PortUnreachableException -> VpnException(Failure.NO_ANSWER, remoteName, e)
            e is java.io.EOFException -> VpnException(if (pushed == null) Failure.TLS else Failure.LOST, remoteName, e)
            else -> VpnException(Failure.NETWORK, e.message ?: e.javaClass.simpleName, e)
        }
    }

    private fun log(line: String) = listener.log(line)

    private companion object {
        const val MAX_PACKET = 65_536
        const val ANSWER_MS = 20_000L
        const val HANDSHAKE_MS = 60_000L
        const val ASK_AGAIN_MS = 5_000L
        const val RENEG_GRACE_S = 120
        val PUSH_REQUEST = "PUSH_REQUEST\u0000".toByteArray()

        fun bytes(hex: String) = hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()
        /** Fixed by the protocol. */
        val PING = bytes("2a 18 7b f3 64 1e b4 cb 07 ed 2d 0a 98 1f c7 48")
        /** "I am leaving": a fixed mark and the message number 6. */
        val EXIT = bytes("28 7f 34 6b d4 ef 7a 81 2d 56 b8 d3 af c5 45 9c 06")
    }
}
