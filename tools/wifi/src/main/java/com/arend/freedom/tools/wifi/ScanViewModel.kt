package com.arend.freedom.tools.wifi

import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the screen shows about the scan. */
data class ScanState(
    val running: Boolean = false,
    /** In order of signal. */
    val points: List<AccessPoint> = emptyList(),
    /** When [points] was put together, in the clock of [AccessPoint.lastSeen]. */
    val now: Long = 0,
    /** Android only allows a scan now and then; see [ScanViewModel.throttled]. */
    val throttled: Boolean = false,
    /** When the next scan starts. */
    val nextScan: Long = 0,
    /** Android refused the last scan. */
    val refused: Boolean = false,
    /** The access point this phone is connected to. */
    val connected: String? = null,
)

/**
 * Asks Android for scans and owns the results, so rotating the screen doesn't interrupt it. It never connects to
 * a network. Everything here runs on the main thread. The activity only calls [start] with the permissions granted.
 */
@SuppressLint("MissingPermission")
class ScanViewModel(app: Application) : AndroidViewModel(app) {
    private val wifi: WifiManager? = app.getSystemService(WifiManager::class.java)

    private val _scan = MutableStateFlow(ScanState())
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    /** Null while loading. */
    private val _makers = MutableStateFlow<Makers?>(null)
    val makers: StateFlow<Makers?> = _makers.asStateFlow()

    private val found = HashMap<String, AccessPoint>()
    private var startedAt = 0L
    private var scanning: Job? = null
    private var publishing: Job? = null

    /** Also called for the scans of other apps and of Android itself, which are as good as ours. */
    private val onResults = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = read()
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _makers.value = app.assets.open("makers.txt").bufferedReader().useLines(::Makers)
        }
    }

    fun start() {
        if (_scan.value.running || wifi == null) return
        found.clear()
        startedAt = SystemClock.elapsedRealtime()
        _scan.value = ScanState(running = true, now = startedAt)
        // Exported because on some versions it doesn't come from the system user. Only Android can send it.
        ContextCompat.registerReceiver(
            getApplication(), onResults, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_EXPORTED,
        )
        read()
        scanning = viewModelScope.launch {
            while (true) {
                @Suppress("DEPRECATION") // Nothing replaces it.
                val accepted = runCatching { wifi.startScan() }.getOrDefault(false)
                val throttled = throttled()
                val wait = if (!accepted) RETRY_MS else if (throttled) THROTTLED_MS else FREE_MS
                _scan.update { it.copy(throttled = throttled, refused = !accepted, nextScan = SystemClock.elapsedRealtime() + wait) }
                delay(wait)
            }
        }
        publishing = viewModelScope.launch {
            while (true) {
                publish()
                delay(PUBLISH_MS)
            }
        }
    }

    fun stop() {
        if (!_scan.value.running) return
        scanning?.cancel()
        publishing?.cancel()
        getApplication<Application>().unregisterReceiver(onResults)
        _scan.update { it.copy(running = false) }
    }

    override fun onCleared() = stop()

    /** Since Android 9, 4 scans every 2 minutes. Since Android 10, the developer options can turn that off. */
    private fun throttled(): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> wifi?.isScanThrottleEnabled != false
        else -> Build.VERSION.SDK_INT >= 28
    }

    private fun read() {
        val now = SystemClock.elapsedRealtime()
        for (result in runCatching { wifi?.scanResults }.getOrNull().orEmpty()) {
            val ap = result.toAccessPoint(now) ?: continue
            // Android also hands out what it remembers from before.
            if (ap.lastSeen < startedAt - RECENT_MS || ap.lastSeen < (found[ap.bssid]?.lastSeen ?: 0)) continue
            // A hidden network only says its name now and then.
            found[ap.bssid] = ap.copy(ssid = ap.ssid ?: found[ap.bssid]?.ssid)
        }
        publish()
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        val connected = readConnection(now)
        _scan.update { it.copy(points = found.values.bySignal(now), now = now, connected = connected) }
    }

    /** The signal of the network in use doesn't depend on scans, so it's always current. */
    private fun readConnection(now: Long): String? {
        @Suppress("DEPRECATION") // The replacement only tells when the signal changes a lot.
        val info = runCatching { wifi?.connectionInfo }.getOrNull() ?: return null
        val bssid = info.bssid?.uppercase() ?: return null
        val ap = found[bssid] ?: return null
        if (info.rssi in RSSI) found[bssid] = ap.copy(rssi = info.rssi, lastSeen = now)
        return bssid
    }

    private fun ScanResult.toAccessPoint(now: Long): AccessPoint? {
        val bssid = BSSID?.uppercase()?.takeIf(MAC::matches) ?: return null
        return AccessPoint(
            bssid = bssid,
            // Hidden networks send an empty name or one made of zeros.
            ssid = @Suppress("DEPRECATION") SSID?.filterNot(Char::isISOControl)?.ifBlank { null },
            frequency = frequency,
            rssi = level,
            capabilities = capabilities.orEmpty(),
            width = when (channelWidth) {
                ScanResult.CHANNEL_WIDTH_20MHZ -> "20"
                ScanResult.CHANNEL_WIDTH_40MHZ -> "40"
                ScanResult.CHANNEL_WIDTH_80MHZ -> "80"
                ScanResult.CHANNEL_WIDTH_160MHZ -> "160"
                ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> "80+80"
                ScanResult.CHANNEL_WIDTH_320MHZ -> "320"
                else -> null
            },
            generation = if (Build.VERSION.SDK_INT < 30) null else when (wifiStandard) {
                ScanResult.WIFI_STANDARD_11N -> 4
                ScanResult.WIFI_STANDARD_11AC -> 5
                ScanResult.WIFI_STANDARD_11AX -> 6
                ScanResult.WIFI_STANDARD_11BE -> 7
                else -> null
            },
            // In microseconds. Some phones fill it with another clock.
            lastSeen = (timestamp / 1000).takeIf { it in 1..now } ?: now,
        )
    }

    private companion object {
        const val PUBLISH_MS = 1_000L
        /** A little over what fits 4 scans in 2 minutes. */
        const val THROTTLED_MS = 31_000L
        const val FREE_MS = 5_000L
        const val RETRY_MS = 10_000L
        const val RECENT_MS = 30_000L
        /** -127 means "no reading". */
        val RSSI = -126..0
        val MAC = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")
    }
}
