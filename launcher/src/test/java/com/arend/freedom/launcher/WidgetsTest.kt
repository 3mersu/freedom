package com.arend.freedom.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WidgetsTest {
    @Test fun monthGridStartsOnTheRightWeekday() {
        // 1 December 2026 is a Tuesday.
        val sunday = MonthGrid.weeks(2026, 11, Calendar.SUNDAY)
        assertEquals(listOf(null, null, 1, 2, 3, 4, 5), sunday.first())
        assertEquals(listOf(27, 28, 29, 30, 31, null, null), sunday.last())
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), MonthGrid.weeks(2026, 11, Calendar.MONDAY).first())
        assertEquals(29, MonthGrid.weeks(2028, 1, Calendar.SUNDAY).flatten().filterNotNull().last())
        assertTrue(sunday.all { it.size == 7 })
    }

    @Test fun monthShiftCrossesYears() {
        val d = Day(2026, 11, 21)
        assertEquals(2027 to 0, MonthGrid.shift(d, 1))
        assertEquals(2025 to 11, MonthGrid.shift(d, -12))
        assertEquals(2026 to 11, MonthGrid.shift(d, 0))
    }

    @Test fun weatherReply() {
        val w = Weather.parse(
            """{"current":{"time":"2026-12-21T20:45","interval":900,"temperature_2m":27.6,"apparent_temperature":30.2,
            "relative_humidity_2m":74,"weather_code":80,"wind_speed_10m":9.4,"is_day":0},
            "daily":{"time":["2026-12-21","2026-12-22"],"weather_code":[95,2],
            "temperature_2m_max":[31.5,29.0],"temperature_2m_min":[-0.4,20.1]}}""",
        )!!
        assertEquals(28, w.temperature)
        assertEquals(WeatherKind.RAIN, w.kind)
        assertEquals(false, w.isDay)
        assertEquals(DayForecast("2026-12-21", WeatherKind.STORM, 32, 0), w.days[0])
        assertNull(Weather.parse("""{"error":true,"reason":"bad"}"""))
        assertNull(Weather.parse(null))
    }

    @Test fun weatherUrlRoundsThePosition() {
        assertTrue("latitude=-23.55&longitude=-46.63&" in Weather.url(-23.550520, -46.633308))
    }
}
