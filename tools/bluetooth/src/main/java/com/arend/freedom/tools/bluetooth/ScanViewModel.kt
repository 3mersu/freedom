package com.arend.freedom.tools.bluetooth

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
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
    val devices: List<Nearby> = emptyList(),
    /** When [devices] was put together, in the clock of [Nearby.lastSeen]. */
    val now: Long = 0,
    /** BLE starts in a moment, because of [StartLimit]. */
    val bleWaiting: Boolean = false,
    /** ScanCallback error, or [NO_BLE]. */
    val bleError: Int? = null,
    val classicFailed: Boolean = false,
) {
    companion object {
        const val NO_BLE = -1
    }
}

/**
 * Scans for BLE and classic devices at the same time and owns the results, so rotating the screen doesn't
 * interrupt it. It only listens: it never connects or pairs. Everything here runs on the main thread.
 * The activity only calls [start] with the permissions granted and Bluetooth on.
 */
@SuppressLint("MissingPermission")
class ScanViewModel(app: Application) : AndroidViewModel(app) {
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    private val _scan = MutableStateFlow(ScanState())
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    /** Null while loading. */
    private val _names = MutableStateFlow<Names?>(null)
    val names: StateFlow<Names?> = _names.asStateFlow()

    private val found = HashMap<String, Nearby>()
    private val bleStarts = StartLimit()
    private var scanner: BluetoothLeScanner? = null
    private var publishing: Job? = null
    private var bleStart: Job? = null
    private var nextDiscovery: Job? = null

    private val onBle = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = heard(result.toNearby())
        override fun onBatchScanResults(results: List<ScanResult>) = results.forEach { heard(it.toNearby()) }
        override fun onScanFailed(errorCode: Int) = _scan.update { it.copy(bleError = errorCode) }
    }

    private val onClassic = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> classic(intent)?.let(::heard)
                // The name may come after the device. Paired devices far away also send this one.
                BluetoothDevice.ACTION_NAME_CHANGED -> {
                    val device = device(intent) ?: return
                    val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: return
                    found[device.address]?.let { found[it.mac] = it.plus(Nearby(it.mac, name, paired = it.paired, lastSeen = it.lastSeen)) }
                }
                // One search takes about 12 seconds; the next one updates the signals.
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> discover(DISCOVERY_PAUSE_MS)
            }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val assets = app.assets
            _names.value = assets.open("makers.txt").bufferedReader().use { makers ->
                assets.open("companies.txt").bufferedReader().use { companies ->
                    assets.open("uuids.txt").bufferedReader().use { uuids ->
                        Names(makers.lineSequence(), companies.lineSequence(), uuids.lineSequence())
                    }
                }
            }
        }
    }

    fun start() {
        if (_scan.value.running || adapter?.isEnabled != true) return
        found.clear()
        _scan.value = ScanState(running = true, now = SystemClock.elapsedRealtime())
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        // Exported because it comes from the Bluetooth service, which isn't the system user. Only Android can send it.
        ContextCompat.registerReceiver(getApplication(), onClassic, filter, ContextCompat.RECEIVER_EXPORTED)
        discover(0)
        startBle()
        publishing = viewModelScope.launch {
            while (true) {
                delay(PUBLISH_MS)
                publish()
            }
        }
    }

    /** Forgets the devices and keeps scanning: whoever is still around comes back. */
    fun refresh() {
        found.clear()
        publish()
    }

    fun stop() {
        if (!_scan.value.running) return
        listOf(publishing, bleStart, nextDiscovery).forEach { it?.cancel() }
        getApplication<Application>().unregisterReceiver(onClassic)
        // Both fail if Bluetooth was turned off or the permission taken away, and then nothing is running.
        runCatching { scanner?.stopScan(onBle) }
        runCatching { adapter?.cancelDiscovery() }
        scanner = null
        publish()
        _scan.update { it.copy(running = false, bleWaiting = false) }
    }

    override fun onCleared() = stop()

    private fun startBle() {
        val wait = bleStarts.waitMs(SystemClock.elapsedRealtime())
        _scan.update { it.copy(bleWaiting = wait > 0) }
        bleStart = viewModelScope.launch {
            delay(wait)
            val le = adapter?.bluetoothLeScanner
            if (le == null) {
                _scan.update { it.copy(bleWaiting = false, bleError = ScanState.NO_BLE) }
                return@launch
            }
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            // By default Android leaves out the advertisements that only exist since Bluetooth 5.
            if (Build.VERSION.SDK_INT >= 26 && adapter.isLeExtendedAdvertisingSupported) {
                settings.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }
            bleStarts.started(SystemClock.elapsedRealtime())
            scanner = le
            le.startScan(null, settings.build(), onBle)
            _scan.update { it.copy(bleWaiting = false) }
        }
    }

    private fun discover(waitMs: Long) {
        nextDiscovery?.cancel()
        nextDiscovery = viewModelScope.launch {
            delay(waitMs)
            var started = adapter?.startDiscovery() == true
            _scan.update { it.copy(classicFailed = !started) }
            // Nothing will announce the end of a search that didn't start.
            while (!started) {
                delay(DISCOVERY_RETRY_MS)
                started = adapter?.startDiscovery() == true
                _scan.update { it.copy(classicFailed = !started) }
            }
        }
    }

    private fun heard(device: Nearby) {
        // Results still in the queue when the scan stopped.
        if (!_scan.value.running) return
        found[device.mac] = found[device.mac]?.plus(device) ?: device
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        _scan.update { it.copy(devices = found.values.bySignal(now), now = now) }
    }

    private fun ScanResult.toNearby(): Nearby {
        val raw = scanRecord?.bytes
        val fields = raw?.let(Advert::parse).orEmpty()
        val now = SystemClock.elapsedRealtime()
        return Nearby(
            mac = device.address,
            name = Advert.name(fields) ?: device.name,
            seenBle = true,
            androidKind = device.kind(),
            randomAddress = device.randomAddress(),
            paired = device.bondState == BluetoothDevice.BOND_BONDED,
            rssi = rssi.takeIf { it in RSSI },
            firstSeen = now,
            lastSeen = now,
            count = 1,
            services = Advert.services(fields).toSet(),
            advert = raw?.let(Advert::trim),
            radio = if (Build.VERSION.SDK_INT < 26) null else Radio(
                connectable = isConnectable,
                primaryPhy = primaryPhy,
                secondaryPhy = secondaryPhy.takeIf { it != ScanResult.PHY_UNUSED },
                txPower = txPower.takeIf { it != ScanResult.TX_POWER_NOT_PRESENT },
            ),
        )
    }

    private fun classic(intent: Intent): Nearby? {
        val device = device(intent) ?: return null
        val now = SystemClock.elapsedRealtime()
        val kind = device.kind()
        return Nearby(
            mac = device.address,
            name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: device.name,
            // The search for classic devices also reports BLE ones on some phones.
            seenClassic = kind != Kind.BLE,
            androidKind = kind,
            paired = device.bondState == BluetoothDevice.BOND_BONDED,
            rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt().takeIf { it in RSSI },
            firstSeen = now,
            lastSeen = now,
            count = 1,
            deviceClass = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_CLASS, BluetoothClass::class.java)
                // Its hash is the whole number; the getters only return parts of it.
                ?.hashCode()?.takeIf { it != 0 && it != UNCATEGORIZED },
            // Only what Android already knew, e.g. from pairing: asking the device would mean connecting to it.
            services = device.uuids.orEmpty().map { Advert.short(it.toString()) }.toSet(),
        )
    }

    private fun device(intent: Intent) =
        IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    private fun BluetoothDevice.kind() = when (type) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> Kind.CLASSIC
        BluetoothDevice.DEVICE_TYPE_LE -> Kind.BLE
        BluetoothDevice.DEVICE_TYPE_DUAL -> Kind.DUAL
        else -> Kind.UNKNOWN
    }

    private fun BluetoothDevice.randomAddress(): Boolean? = if (Build.VERSION.SDK_INT < 35) null else when (addressType) {
        BluetoothDevice.ADDRESS_TYPE_PUBLIC -> false
        BluetoothDevice.ADDRESS_TYPE_RANDOM -> true
        else -> null
    }

    private companion object {
        const val PUBLISH_MS = 1_000L
        /** Leaves some radio time for BLE between two searches. */
        const val DISCOVERY_PAUSE_MS = 3_000L
        const val DISCOVERY_RETRY_MS = 5_000L
        /** 127 means "no reading". */
        val RSSI = -127..20
        const val UNCATEGORIZED = 0x1F00
    }
}
