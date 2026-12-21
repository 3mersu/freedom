package com.arend.freedom.launcher

import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

enum class WeatherKind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM, UNKNOWN;

    companion object {
        /** Groups the WMO weather codes that Open-Meteo returns. */
        fun of(code: Int): WeatherKind = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..57 -> DRIZZLE
            in 61..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> UNKNOWN
        }
    }
}

/** [date] is yyyy-MM-dd. Temperatures in °C. */
data class DayForecast(val date: String, val kind: WeatherKind, val max: Int, val min: Int)

/** What the weather widget shows, read from an Open-Meteo reply. No Android dependency. */
data class Weather(
    val temperature: Int,
    val feelsLike: Int,
    val humidity: Int,
    val windKmh: Int,
    val kind: WeatherKind,
    val isDay: Boolean,
    /** Today first. */
    val days: List<DayForecast>,
) {
    companion object {
        /**
         * Open-Meteo: free for non-commercial use, no key or account, data under CC BY 4.0.
         * The position is rounded to two decimals (about 1 km): enough for a forecast.
         */
        fun url(latitude: Double, longitude: Double): String = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=4&timezone=auto",
            latitude, longitude,
        )

        /** Null when the reply is an error or is missing something. */
        fun parse(json: String?): Weather? = runCatching {
            val root = JSONObject(json!!)
            val now = root.getJSONObject("current")
            val daily = root.getJSONObject("daily")
            val dates = daily.getJSONArray("time")
            val codes = daily.getJSONArray("weather_code")
            val max = daily.getJSONArray("temperature_2m_max")
            val min = daily.getJSONArray("temperature_2m_min")
            Weather(
                temperature = now.getDouble("temperature_2m").roundToInt(),
                feelsLike = now.getDouble("apparent_temperature").roundToInt(),
                humidity = now.getDouble("relative_humidity_2m").roundToInt(),
                windKmh = now.getDouble("wind_speed_10m").roundToInt(),
                kind = WeatherKind.of(now.getInt("weather_code")),
                isDay = now.getInt("is_day") == 1,
                days = (0 until dates.length()).map {
                    DayForecast(
                        dates.getString(it), WeatherKind.of(codes.getInt(it)),
                        max.getDouble(it).roundToInt(), min.getDouble(it).roundToInt(),
                    )
                },
            )
        }.getOrNull()
    }
}
