package com.arend.freedom.tools.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.arend.freedom.core.ui.FreedomActivity

/** What is missing before a scan can work. */
enum class Need { NOTHING, BLUETOOTH, PERMISSION, PERMISSION_IN_SETTINGS, TURN_ON, LOCATION_ON }

/**
 * Freedom "Bluetooth Scanner": the BLE and classic Bluetooth devices around, with live signal.
 * The scan lives in [ScanViewModel] and the screens in Screens.kt; this file handles what Android
 * demands before a scan: permissions, Bluetooth on and location on.
 */
class MainActivity : FreedomActivity() {
    private val model: ScanViewModel by viewModels()
    private val bluetooth: BluetoothAdapter? by lazy { getSystemService(BluetoothManager::class.java)?.adapter }
    private var need by mutableStateOf(Need.NOTHING)
    /** Android stops asking after the user refuses twice. */
    private var refusedForGood = false

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refusedForGood = missing().isNotEmpty() && missing().none(::shouldShowRequestPermissionRationale)
        if (missing().isEmpty()) scan() else check()
    }
    private val turnOn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (bluetooth?.isEnabled == true) scan() else check()
    }

    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = check()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val scan by model.scan.collectAsState()
            val names by model.names.collectAsState()
            var selected by rememberSaveable { mutableStateOf<String?>(null) }
            val device = scan.devices.firstOrNull { it.mac == selected }

            LaunchedEffect(scan.running) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (scan.running) window.addFlags(flag) else window.clearFlags(flag)
            }
            BackHandler(device != null) { selected = null }
            // Keeps the position in the list while a device is open.
            val screens = rememberSaveableStateHolder()
            if (device == null) {
                screens.SaveableStateProvider("list") {
                    ListScreen(
                        scan, names, need,
                        onScan = ::scan, onRefresh = model::refresh, onStop = model::stop,
                        onFix = ::fix, onOpen = { selected = it },
                    )
                }
            } else {
                screens.SaveableStateProvider(device.mac) {
                    DeviceScreen(device, names, scan.now, scan.running, onBack = { selected = null })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        // Exported because Bluetooth isn't the system user. Only Android can send these.
        ContextCompat.registerReceiver(this, switched, filter, ContextCompat.RECEIVER_EXPORTED)
        check()
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(switched)
        // Android gives no results to an app that isn't on the screen; scanning would only use battery.
        if (!isChangingConfigurations) model.stop()
    }

    private fun check() {
        need = when {
            bluetooth == null -> Need.BLUETOOTH
            missing().isNotEmpty() -> if (refusedForGood) Need.PERMISSION_IN_SETTINGS else Need.PERMISSION
            bluetooth?.isEnabled != true -> Need.TURN_ON
            !LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java)) -> Need.LOCATION_ON
            else -> Need.NOTHING
        }
        if (need != Need.NOTHING) model.stop()
    }

    private fun scan() {
        check()
        if (need == Need.NOTHING) model.start() else fix()
    }

    private fun fix() {
        when (need) {
            Need.NOTHING, Need.BLUETOOTH -> Unit
            // Coarse goes along because Android 12 and later ignore a request for the precise one alone.
            Need.PERMISSION -> askPermissions.launch((missing() + Manifest.permission.ACCESS_COARSE_LOCATION).toTypedArray())
            Need.PERMISSION_IN_SETTINGS -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            Need.TURN_ON -> runCatching { turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                .onFailure { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            Need.LOCATION_ON -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    private fun missing(): List<String> = PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private companion object {
        val PERMISSIONS = listOfNotNull(
            Manifest.permission.BLUETOOTH_SCAN.takeIf { Build.VERSION.SDK_INT >= 31 },
            Manifest.permission.BLUETOOTH_CONNECT.takeIf { Build.VERSION.SDK_INT >= 31 },
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
}
