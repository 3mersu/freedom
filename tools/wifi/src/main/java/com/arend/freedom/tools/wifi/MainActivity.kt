package com.arend.freedom.tools.wifi

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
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
enum class Need { NOTHING, WIFI, PERMISSION, PERMISSION_IN_SETTINGS, TURN_ON, LOCATION_ON }

/**
 * Freedom "Wi-Fi Scanner": the Wi-Fi networks around, with signal, channel, maker and security.
 * The scan lives in [ScanViewModel] and the screens in Screens.kt; this file handles what Android
 * demands before a scan: the location permission, Wi-Fi on and location on.
 */
class MainActivity : FreedomActivity() {
    private val model: ScanViewModel by viewModels()
    private val wifi: WifiManager? by lazy {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) applicationContext.getSystemService(WifiManager::class.java) else null
    }
    private var need by mutableStateOf(Need.NOTHING)
    /** Android stops asking after the user refuses twice. */
    private var refusedForGood = false

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refusedForGood = !allowed() && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        if (allowed()) scan() else check()
    }

    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = check()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val scan by model.scan.collectAsState()
            val makers by model.makers.collectAsState()
            var selected by rememberSaveable { mutableStateOf<String?>(null) }
            val point = scan.points.firstOrNull { it.bssid == selected }

            LaunchedEffect(scan.running) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (scan.running) window.addFlags(flag) else window.clearFlags(flag)
            }
            BackHandler(point != null) { selected = null }
            // Keeps the filters and the position in the list while a network is open.
            val screens = rememberSaveableStateHolder()
            if (point == null) {
                screens.SaveableStateProvider("list") {
                    ListScreen(
                        scan, makers, need,
                        onScan = ::scan, onStop = model::stop, onFix = ::fix, onOpen = { selected = it },
                        onThrottling = { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) },
                    )
                }
            } else {
                screens.SaveableStateProvider(point.bssid) {
                    PointScreen(point, makers, scan, onBack = { selected = null })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        // Only Android can send these.
        ContextCompat.registerReceiver(this, switched, filter, ContextCompat.RECEIVER_EXPORTED)
        check()
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(switched)
        // Android gives almost no scans to an app that isn't on the screen.
        if (!isChangingConfigurations) model.stop()
    }

    private fun check() {
        val wifi = wifi
        need = when {
            wifi == null -> Need.WIFI
            !allowed() -> if (refusedForGood) Need.PERMISSION_IN_SETTINGS else Need.PERMISSION
            // Android can be set to scan with the Wi-Fi off, to improve the location.
            !wifi.isWifiEnabled && @Suppress("DEPRECATION") !wifi.isScanAlwaysAvailable -> Need.TURN_ON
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
            Need.NOTHING, Need.WIFI -> Unit
            // Coarse goes along because Android 12 and later ignore a request for the precise one alone.
            Need.PERMISSION -> askPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            Need.PERMISSION_IN_SETTINGS -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            Need.TURN_ON -> open(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS))
            Need.LOCATION_ON -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
