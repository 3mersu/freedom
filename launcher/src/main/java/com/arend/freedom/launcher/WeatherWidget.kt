package com.arend.freedom.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

private const val HOUR = 3_600_000L

/** The last forecast, kept in the launcher's private storage so the widget opens already filled. */
private class SavedWeather(val weather: Weather, val place: String, val time: Long)

private object WeatherStore {
    private fun prefs(context: Context) = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun load(context: Context): SavedWeather? {
        val p = prefs(context)
        val weather = Weather.parse(p.getString("json", null)) ?: return null
        val time = p.getLong("time", 0)
        // A reading from yesterday says nothing about now.
        if (System.currentTimeMillis() - time !in 0..12 * HOUR) return null
        return SavedWeather(weather, p.getString("place", "").orEmpty(), time)
    }

    fun save(context: Context, json: String, place: String) {
        prefs(context).edit().putString("json", json).putString("place", place)
            .putLong("time", System.currentTimeMillis()).apply()
    }
}

private fun hasLocation(context: Context) =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Approximate position: a recent known one, or a new low-power fix. */
@SuppressLint("MissingPermission") // callers check hasLocation()
private suspend fun findLocation(context: Context): Location? {
    val lm = context.getSystemService(LocationManager::class.java) ?: return null
    // Android 11 and older only give GPS to apps with precise location, which is not asked here.
    val wanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
    } else listOf(LocationManager.NETWORK_PROVIDER)
    val enabled = wanted.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    val known = (enabled + LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    if (known != null && System.currentTimeMillis() - known.time < HOUR) return known
    for (provider in enabled) {
        // Gives null by itself after about 30 seconds without a fix.
        val fresh = suspendCancellableCoroutine<Location?> { cont ->
            val signal = android.os.CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
                LocationManagerCompat.getCurrentLocation(lm, provider, signal, { it.run() }) { if (cont.isActive) cont.resume(it) }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
        if (fresh != null) return fresh
    }
    return known
}

private fun download(url: String): String? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    try {
        if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
    } finally {
        conn.disconnect()
    }
}.getOrNull()

/** City name from the phone's own geocoder; empty when it has none. */
@Suppress("DEPRECATION") // the replacement needs Android 13
private fun placeName(context: Context, location: Location, locale: Locale): String = runCatching {
    // Same rounding as the forecast request.
    fun round(v: Double) = Math.round(v * 100) / 100.0
    val a = Geocoder(context, locale).getFromLocation(round(location.latitude), round(location.longitude), 1)?.firstOrNull()
    a?.locality ?: a?.subAdminArea ?: a?.adminArea
}.getOrNull().orEmpty()

/** Weather where the user is, from Open-Meteo. Updates hourly while visible; tap to update now. */
@Composable
internal fun WeatherWidget(onLongClick: () -> Unit) {
    val context = LocalContext.current
    val locale = currentLocale()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var saved by remember { mutableStateOf(WeatherStore.load(context)) }
    var allowed by remember { mutableStateOf(hasLocation(context)) }
    var denied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var forced by remember { mutableStateOf(0) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        // Android stops showing the question after repeated refusals; then only its settings can allow it.
        denied = !ok && (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) != true
    }

    LaunchedEffect(lifecycle, forced) {
        var force = forced > 0
        // Only while the home screen is in front: no background location or network use.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            allowed = hasLocation(context)
            while (allowed) {
                val age = saved?.let { System.currentTimeMillis() - it.time }
                if (!force && age != null && age in 0 until HOUR) {
                    delay(HOUR - age)
                    continue
                }
                error = null
                val location = findLocation(context)
                val ok = if (location == null) {
                    error = R.string.weather_no_location
                    false
                } else {
                    withContext(Dispatchers.IO) {
                        val json = download(Weather.url(location.latitude, location.longitude))
                        if (Weather.parse(json) == null) false
                        else true.also { WeatherStore.save(context, json!!, placeName(context, location, locale)) }
                    }.also { if (!it) error = R.string.weather_no_network }
                }
                force = false
                if (ok) saved = WeatherStore.load(context) else delay(10 * 60_000L)
            }
        }
    }

    val c = LocalFreedomColors.current
    val s = saved
    WidgetCard(
        onClick = {
            when {
                allowed -> forced++
                denied -> runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }
                else -> permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        },
        onLongClick = onLongClick,
    ) {
        if (!allowed || s == null) {
            val message = when {
                !allowed && denied -> R.string.weather_denied
                !allowed -> R.string.weather_allow
                else -> error ?: R.string.weather_loading
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("⛅", fontSize = 26.sp)
                Text(stringResource(message), color = c.textDim, fontFamily = TerminalFont, fontSize = 13.sp)
            }
        } else {
            WeatherContent(s.weather, s.place, s.time, locale)
        }
    }
}

@Composable
private fun WeatherContent(w: Weather, place: String, time: Long, locale: Locale) {
    val c = LocalFreedomColors.current
    val small = TextStyle(color = c.textDim, fontFamily = TerminalFont, fontSize = 11.sp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(icon(w.kind, w.isDay), fontSize = 34.sp)
            Text("${w.temperature}°", color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 34.sp)
            Column(Modifier.weight(1f)) {
                if (place.isNotEmpty()) {
                    Text(place, color = c.accent, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(label(w.kind)), color = c.text, fontFamily = TerminalFont, fontSize = 13.sp)
            }
        }
        Text(stringResource(R.string.weather_details, w.feelsLike, w.humidity, w.windKmh), style = small)
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            w.days.forEach { day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(remember(day.date, locale) { weekday(day.date, locale) }, style = small)
                    Text(icon(day.kind, true), fontSize = 17.sp)
                    Text("${day.max}° ${day.min}°", style = small.copy(color = c.text), maxLines = 1)
                }
            }
        }
        // Open-Meteo's licence (CC BY 4.0) asks for this credit.
        Text("Open-Meteo.com · " + remember(time, locale) { SimpleDateFormat("HH:mm", locale).format(Date(time)) }, style = small.copy(fontSize = 9.sp))
    }
}

private fun weekday(date: String, locale: Locale): String = runCatching {
    SimpleDateFormat("EEE", locale).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)!!)
}.getOrDefault("")

private fun icon(kind: WeatherKind, isDay: Boolean): String = when (kind) {
    WeatherKind.CLEAR -> if (isDay) "☀️" else "🌙"
    WeatherKind.PARTLY -> if (isDay) "⛅" else "☁️"
    WeatherKind.CLOUDY -> "☁️"
    WeatherKind.FOG -> "🌫️"
    WeatherKind.DRIZZLE -> "🌦️"
    WeatherKind.RAIN -> "🌧️"
    WeatherKind.SNOW -> "❄️"
    WeatherKind.STORM -> "⛈️"
    WeatherKind.UNKNOWN -> "·"
}

@StringRes
private fun label(kind: WeatherKind): Int = when (kind) {
    WeatherKind.CLEAR -> R.string.weather_clear
    WeatherKind.PARTLY -> R.string.weather_partly
    WeatherKind.CLOUDY -> R.string.weather_cloudy
    WeatherKind.FOG -> R.string.weather_fog
    WeatherKind.DRIZZLE -> R.string.weather_drizzle
    WeatherKind.RAIN -> R.string.weather_rain
    WeatherKind.SNOW -> R.string.weather_snow
    WeatherKind.STORM -> R.string.weather_storm
    WeatherKind.UNKNOWN -> R.string.weather_unknown
}
