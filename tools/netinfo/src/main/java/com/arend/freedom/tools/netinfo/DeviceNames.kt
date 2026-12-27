package com.arend.freedom.tools.netinfo

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException

/**
 * Asks a device for its own name, for the networks whose DNS doesn't know it: mDNS (Apple, Linux,
 * printers, TVs) and then NetBIOS (Windows). Both questions go only to that device.
 */
object DeviceNames {
    private const val TIMEOUT_MS = 700
    private const val ATTEMPTS = 2
    private const val MDNS_PORT = 5353
    private const val NETBIOS_PORT = 137
    private const val PTR = 12
    private const val HEADER = 12

    fun ask(ip: Int, prepare: (DatagramSocket) -> Unit = {}): String? =
        ask(ip, MDNS_PORT, mdnsQuestion(ip), prepare)?.let(::mdnsName)
            ?: ask(ip, NETBIOS_PORT, netbiosQuestion(), prepare)?.let(::netbiosName)

    private fun ask(ip: Int, port: Int, question: ByteArray, prepare: (DatagramSocket) -> Unit): ByteArray? = try {
        DatagramSocket().use { socket ->
            prepare(socket)
            socket.soTimeout = TIMEOUT_MS
            // Connected: only answers from that device get in.
            socket.connect(Subnet.address(ip), port)
            (1..ATTEMPTS).firstNotNullOfOrNull {
                try {
                    socket.send(DatagramPacket(question, question.size))
                    val reply = DatagramPacket(ByteArray(1500), 1500)
                    socket.receive(reply)
                    reply.data.copyOf(reply.length)
                } catch (_: SocketTimeoutException) {
                    null
                }
            }
        }
    } catch (_: IOException) {
        null
    }

    /** "Who is 9.0.168.192.in-addr.arpa?" */
    fun mdnsQuestion(ip: Int): ByteArray {
        val labels = Subnet.text(ip).split('.').reversed() + listOf("in-addr", "arpa")
        return question(PTR) { out ->
            for (label in labels) {
                out.write(label.length)
                out.write(label.toByteArray())
            }
        }
    }

    /** NBSTAT for "*": every name the device has. */
    fun netbiosQuestion(): ByteArray = question(0x21) { out ->
        out.write(32)
        out.write("CK".toByteArray())
        repeat(30) { out.write('A'.code) }
    }

    private fun question(type: Int, name: (ByteArrayOutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x46, 0x44, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        name(out)
        out.write(byteArrayOf(0, 0, type.toByte(), 0, 1))
        return out.toByteArray()
    }

    /** The name in the first PTR answer. */
    fun mdnsName(reply: ByteArray): String? = parse {
        var at = HEADER
        repeat(reply.u16(4)) { at = reply.skipName(at) + 4 }
        repeat(reply.u16(6)) {
            at = reply.skipName(at)
            val data = at + 10
            if (reply.u16(at) == PTR) return@parse reply.name(data)
            at = data + reply.u16(at + 8)
        }
        null
    }

    /** The computer's own name: unique (not the workgroup's) and with the "workstation" suffix. */
    fun netbiosName(reply: ByteArray): String? = parse {
        if (reply.u16(6) == 0) return@parse null
        var at = reply.skipName(HEADER) + 10
        repeat(reply.u8(at++)) {
            val group = reply.u16(at + 16) and 0x8000 != 0
            if (reply.u8(at + 15) == 0 && !group) return@parse String(reply, at, 15, Charsets.ISO_8859_1)
            at += 18
        }
        null
    }

    /** Anyone on the network writes these replies: they may be cut short, malformed or have odd characters. */
    private fun parse(read: () -> String?): String? = try {
        read()?.filter { it.isLetterOrDigit() || it in " -_.'’()" }?.trim(' ', '.')?.take(80)?.ifEmpty { null }
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF
    private fun ByteArray.u16(at: Int) = (u8(at) shl 8) or u8(at + 1)

    private fun ByteArray.skipName(start: Int): Int {
        var at = start
        while (true) {
            val length = u8(at)
            when {
                length == 0 -> return at + 1
                length >= 0xC0 -> return at + 2
                else -> at += length + 1
            }
        }
    }

    /** Follows the pointers of compressed names, but never in circles. */
    private fun ByteArray.name(start: Int): String {
        val labels = ArrayList<String>()
        var at = start
        repeat(size) {
            val length = u8(at)
            when {
                length == 0 -> return labels.joinToString(".")
                length >= 0xC0 -> at = u16(at) and 0x3FFF
                else -> {
                    if (at + 1 + length > size) throw IndexOutOfBoundsException()
                    labels += String(this, at + 1, length, Charsets.UTF_8)
                    at += length + 1
                }
            }
        }
        throw IndexOutOfBoundsException()
    }
}
