package com.arend.freedom.tools.vpn

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.arend.freedom.tools.vpn.engine.TunnelConfig
import java.io.FileDescriptor

/**
 * The VPN interface. A thread waits for the packets of the phone and gives them to [onPacket].
 * The descriptor must be in non-blocking mode: closing one doesn't wake up a thread that is reading it, and the
 * interface would stay alive, so the thread also waits on a pipe that [close] writes to.
 */
class Tun(private val interfaceFd: ParcelFileDescriptor, val config: TunnelConfig, private val onPacket: (ByteArray, Int) -> Unit) {
    private val fd: FileDescriptor = interfaceFd.fileDescriptor
    private val wake: Array<FileDescriptor> = Os.pipe()
    private val reader = Thread({ read() }, "vpn-tun").apply { start() }

    private fun read() {
        val buffer = ByteArray(65_536)
        val polls = arrayOf(fd, wake[0]).map { StructPollfd().apply { fd = it; events = OsConstants.POLLIN.toShort() } }.toTypedArray()
        try {
            while (true) {
                try {
                    Os.poll(polls, -1)
                    if (polls[1].revents.toInt() != 0) return
                    // Everything that is waiting, before sleeping again.
                    while (true) {
                        val n = Os.read(fd, buffer, 0, buffer.size)
                        if (n <= 0) break
                        onPacket(buffer, n)
                    }
                } catch (e: ErrnoException) {
                    if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) return
                }
            }
        } finally {
            runCatching { interfaceFd.close() }
            wake.forEach { runCatching { Os.close(it) } }
        }
    }

    /** From the server to the phone. A packet that doesn't fit is lost, as in any network. */
    fun write(bytes: ByteArray, offset: Int, length: Int) {
        try {
            Os.write(fd, bytes, offset, length)
        } catch (_: ErrnoException) {
        } catch (_: java.io.InterruptedIOException) {
        }
    }

    fun close() {
        runCatching { Os.write(wake[1], ByteArray(1), 0, 1) }
        if (Thread.currentThread() !== reader) reader.join(2000)
    }
}
