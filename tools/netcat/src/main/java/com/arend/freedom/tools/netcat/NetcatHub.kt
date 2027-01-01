package com.arend.freedom.tools.netcat

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { OFF, LISTENING, CONNECTING, CONNECTED, CLOSED, FAILED }

data class NetStatus(
    val phase: Phase = Phase.OFF,
    val mode: Mode = Mode.LISTEN,
    val protocol: Protocol = Protocol.TCP,
    val localPort: Int = 0,
    val remoteHost: String = "",
    val remotePort: Int = 0,
    val error: String? = null,
) {
    val busy: Boolean get() = phase == Phase.LISTENING || phase == Phase.CONNECTING || phase == Phase.CONNECTED
}

/** One line of the connection transcript. */
data class LogLine(val time: String, val dir: Dir, val text: String)

/** Where a line came from: data in from the peer, data out from us, an event, or an error. */
enum class Dir { IN, OUT, INFO, ERROR }

/**
 * Shared state between the screen and [NetcatService], which outlives the screen. Both run in the
 * same process, so a plain object is enough: the service writes status and the transcript here, and
 * the screen reads them. The screen also sends through here, and the service picks it up.
 */
object NetcatHub {
    private const val MAX_LINES = 1000

    private val mutableStatus = MutableStateFlow(NetStatus())
    private val mutableLog = MutableStateFlow(emptyList<LogLine>())
    val status: StateFlow<NetStatus> = mutableStatus.asStateFlow()
    val log: StateFlow<List<LogLine>> = mutableLog.asStateFlow()
    val received = AtomicLong()
    val sent = AtomicLong()

    /** Set by the service while a connection is live; writing a socket off the UI thread is its job. */
    @Volatile private var sink: ((ByteArray) -> Unit)? = null

    internal fun set(status: NetStatus) { mutableStatus.value = status }
    internal fun update(change: (NetStatus) -> NetStatus) = mutableStatus.update(change)

    /** Starts a fresh session: clears the old transcript and counters. */
    internal fun reset(status: NetStatus) {
        mutableStatus.value = status
        mutableLog.value = emptyList()
        received.set(0)
        sent.set(0)
    }

    internal fun attachSink(s: (ByteArray) -> Unit) { sink = s }
    internal fun detachSink() { sink = null }

    /** Sends raw bytes to the peer. Returns false when nothing is connected. */
    fun send(bytes: ByteArray): Boolean {
        val s = sink ?: return false
        s(bytes)
        return true
    }

    internal fun add(dir: Dir, text: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        // A chunk can carry several lines; each becomes its own entry so the transcript stays readable.
        val parts = text.split("\n")
        mutableLog.update { old ->
            val next = ArrayList<LogLine>(old.size + parts.size)
            next.addAll(old)
            for (p in parts) next.add(LogLine(time, dir, p.trimEnd('\r')))
            if (next.size > MAX_LINES) next.subList(next.size - MAX_LINES, next.size).toList() else next
        }
    }
}
