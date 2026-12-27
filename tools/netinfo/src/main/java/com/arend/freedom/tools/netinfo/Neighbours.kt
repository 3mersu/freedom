package com.arend.freedom.tools.netinfo

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileDescriptor
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An address this phone talked to on the local network, as the kernel remembers it. */
data class Neighbour(val ip: Int, val mac: String, val state: Int) {
    /** It has just answered. */
    val confirmed: Boolean get() = state and REACHABLE != 0

    /** The kernel is still finding out whether it is there. */
    val pending: Boolean get() = state and (DELAY or PROBE) != 0

    companion object {
        const val REACHABLE = 0x02
        const val DELAY = 0x08
        const val PROBE = 0x10
    }
}

/**
 * The kernel's neighbour (ARP) table: the only place where an app without root finds MAC addresses.
 *
 * Android 10 closed /proc/net/arp, but the same table can be asked for through a netlink socket, as long
 * as the socket is never bound (Android 11 forbids bind). Since Android 13 this also takes a targetSdk of
 * at most 31, which is why this app declares one: see build.gradle.kts.
 */
object Neighbours {
    private const val NLMSG_ERROR = 2
    private const val NLMSG_DONE = 3
    private const val RTM_NEWNEIGH = 28
    private const val RTM_GETNEIGH = 30
    private const val NLM_F_REQUEST = 0x1
    private const val NLM_F_DUMP = 0x300
    private const val NDA_DST = 1
    private const val NDA_LLADDR = 2
    private const val HEADER = 16
    private const val NDMSG = 12

    /** Null when this Android doesn't let the app read the table. */
    fun read(): List<Neighbour>? {
        var socket: FileDescriptor? = null
        return try {
            socket = Os.socket(OsConstants.AF_NETLINK, OsConstants.SOCK_DGRAM, OsConstants.NETLINK_ROUTE)
            Os.write(socket, request())
            val found = ArrayList<Neighbour>()
            val buffer = ByteBuffer.allocate(64 * 1024)
            var more = true
            while (more) {
                buffer.clear()
                val size = Os.read(socket, buffer)
                if (size <= 0) return null
                more = parse(buffer.array().copyOf(size), found) ?: return null
            }
            found
        } catch (_: ErrnoException) {
            null
        } catch (_: InterruptedIOException) {
            null
        } finally {
            socket?.let { runCatching { Os.close(it) } }
        }
    }

    private fun request(): ByteBuffer = ByteBuffer.allocate(HEADER + NDMSG).order(ByteOrder.nativeOrder()).apply {
        putInt(capacity())
        putShort(RTM_GETNEIGH.toShort())
        putShort((NLM_F_REQUEST or NLM_F_DUMP).toShort())
        putInt(1) // sequence
        putInt(0) // to the kernel
        put(OsConstants.AF_INET.toByte())
        position(capacity())
        flip()
    }

    /** Adds to [into] what one reply brings. True if more replies follow, null if the kernel refused. */
    fun parse(reply: ByteArray, into: MutableList<Neighbour>): Boolean? {
        val b = ByteBuffer.wrap(reply).order(ByteOrder.nativeOrder())
        var at = 0
        while (at + HEADER <= reply.size) {
            val length = b.getInt(at)
            if (length < HEADER || at + length > reply.size) return null
            when (b.getShort(at + 4).toInt()) {
                NLMSG_ERROR -> return null
                NLMSG_DONE -> return false
                RTM_NEWNEIGH -> neighbour(b, at + HEADER, at + length)?.let(into::add)
            }
            at += aligned(length)
        }
        return true
    }

    private fun neighbour(b: ByteBuffer, start: Int, end: Int): Neighbour? {
        if (start + NDMSG > end) return null
        val state = b.getShort(start + 8).toInt()
        var ip: Int? = null
        var mac: String? = null
        var at = start + NDMSG
        while (at + 4 <= end) {
            val length = b.getShort(at).toInt() and 0xFFFF
            if (length < 4 || at + length > end) break
            val data = ByteArray(length - 4) { b.get(at + 4 + it) }
            when (b.getShort(at + 2).toInt()) {
                NDA_DST -> if (data.size == 4) ip = data.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 0xFF) }
                NDA_LLADDR -> mac = Mac.text(data)
            }
            at += aligned(length)
        }
        return Neighbour(ip ?: return null, mac ?: return null, state)
    }

    private fun aligned(length: Int) = (length + 3) and 3.inv()
}
