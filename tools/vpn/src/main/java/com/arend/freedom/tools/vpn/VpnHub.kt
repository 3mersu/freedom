package com.arend.freedom.tools.vpn

import com.arend.freedom.tools.vpn.engine.TunnelConfig
import com.arend.freedom.tools.vpn.engine.VpnException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { OFF, CONNECTING, CONNECTED, WAITING, FAILED }

data class VpnStatus(
    val phase: Phase = Phase.OFF,
    val profile: String? = null,
    val config: TunnelConfig? = null,
    val server: String? = null,
    val cipher: String? = null,
    /** From SystemClock.elapsedRealtime. */
    val since: Long = 0,
    val error: VpnException? = null,
)

/** Where the service, which outlives the screen, leaves what the screen shows. Both run in the same process. */
object VpnHub {
    private const val LOG_LINES = 200
    private val mutableStatus = MutableStateFlow(VpnStatus())
    private val mutableLog = MutableStateFlow(emptyList<String>())
    val status: StateFlow<VpnStatus> = mutableStatus.asStateFlow()
    val log: StateFlow<List<String>> = mutableLog.asStateFlow()
    val received = AtomicLong()
    val sent = AtomicLong()

    internal fun set(status: VpnStatus) { mutableStatus.value = status }

    internal fun clear() {
        mutableLog.value = emptyList()
        received.set(0)
        sent.set(0)
    }

    internal fun log(line: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        mutableLog.update { (it + "$time $line").takeLast(LOG_LINES) }
    }
}
