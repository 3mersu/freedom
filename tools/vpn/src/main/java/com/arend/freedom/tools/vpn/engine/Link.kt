package com.arend.freedom.tools.vpn.engine

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket

/** Carries whole OpenVPN packets to one server. Sending works from any thread. */
internal interface Link {
    /** Waits for a packet and returns its size. Throws when the link is closed. */
    fun receive(buffer: ByteArray): Int
    fun send(packet: ByteArray)
    fun close()
}

internal class UdpLink(address: InetSocketAddress, protect: (DatagramSocket) -> Unit) : Link {
    private val socket = DatagramSocket()

    init {
        try {
            protect(socket)
            // Connected: packets from any other address never reach the app.
            socket.connect(address)
            runCatching { socket.receiveBufferSize = 512 * 1024 }
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    override fun receive(buffer: ByteArray): Int = DatagramPacket(buffer, buffer.size).also { socket.receive(it) }.length
    override fun send(packet: ByteArray) = socket.send(DatagramPacket(packet, packet.size))
    override fun close() = socket.close()
}

/** Over TCP each packet goes after its size, in 2 bytes. */
internal class TcpLink(address: InetSocketAddress, protect: (Socket) -> Unit, private val socket: Socket = Socket()) : Link {
    private val input: DataInputStream

    init {
        try {
            // Android can only protect a socket that already exists in the system, which bind() does.
            socket.bind(null)
            protect(socket)
            socket.tcpNoDelay = true
            socket.connect(address, CONNECT_MS)
            input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    override fun receive(buffer: ByteArray): Int {
        val size = input.readUnsignedShort()
        if (size == 0 || size > buffer.size) throw java.io.IOException("this is not an OpenVPN server")
        input.readFully(buffer, 0, size)
        return size
    }

    @Synchronized
    override fun send(packet: ByteArray) {
        val out = ByteArray(packet.size + 2)
        out[0] = (packet.size shr 8).toByte()
        out[1] = packet.size.toByte()
        packet.copyInto(out, 2)
        socket.getOutputStream().write(out)
    }

    override fun close() = socket.close()

    private companion object { const val CONNECT_MS = 15_000 }
}
