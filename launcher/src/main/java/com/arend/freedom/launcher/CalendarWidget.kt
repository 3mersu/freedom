package com.arend.freedom.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.delay
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar

/** A calendar day. [month] is 0-11, like java.util.Calendar. */
data class Day(val year: Int, val month: Int, val day: Int) {
    companion object {
        fun today(): Day = Calendar.getInstance().let {
            Day(it.get(Calendar.YEAR), it.get(Calendar.MONTH), it.get(Calendar.DAY_OF_MONTH))
        }
    }
}

object MonthGrid {
    /** Weeks of a month, 7 cells each; null = a cell outside the month. */
    fun weeks(year: Int, month: Int, firstDayOfWeek: Int): List<List<Int?>> {
        val first = GregorianCalendar(year, month, 1)
        val blanks = (first.get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7
        val days = (1..first.getActualMaximum(Calendar.DAY_OF_MONTH)).toList()
        return (List<Int?>(blanks) { null } + days).chunked(7).map { it + List(7 - it.size) { null } }
    }

    /** The year and month [offset] months away from [from]. */
    fun shift(from: Day, offset: Int): Pair<Int, Int> {
        val months = from.year * 12 + from.month + offset
        return months.floorDiv(12) to months.mod(12)
    }
}

/** One month at a glance, today highlighted. Arrows change the month; tapping its name comes back. */
@Composable
internal fun CalendarWidget(onLongClick: () -> Unit) {
    val c = LocalFreedomColors.current
    var today by remember { mutableStateOf(Day.today()) }
    var offset by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            today = Day.today() // only redraws when the day changes
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
        }
    }
    val locale = currentLocale()
    val (year, month) = MonthGrid.shift(today, offset)
    val firstDay = remember(locale) { Calendar.getInstance(locale).firstDayOfWeek }
    val weeks = remember(year, month, firstDay) { MonthGrid.weeks(year, month, firstDay) }
    val title = remember(year, month, locale) {
        SimpleDateFormat("LLLL yyyy", locale).format(GregorianCalendar(year, month, 1).time)
            .replaceFirstChar { it.titlecase(locale) }
    }
    val weekdays = remember(locale, firstDay) {
        val names = DateFormatSymbols.getInstance(locale).shortWeekdays
        (0 until 7).map { names[(firstDay - 1 + it) % 7 + 1].take(1).uppercase(locale) }
    }
    WidgetCard(onLongClick = onLongClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arrow("‹", stringResource(R.string.calendar_previous)) { offset-- }
                Text(
                    title,
                    color = c.accent,
                    fontFamily = TerminalFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clickable { offset = 0 }.padding(vertical = 4.dp),
                )
                Arrow("›", stringResource(R.string.calendar_next)) { offset++ }
            }
            Row { weekdays.forEach { Cell(it, c.textDim, modifier = Modifier.weight(1f)) } }
            weeks.forEach { week ->
                Row {
                    week.forEach { day ->
                        val isToday = day != null && Day(year, month, day) == today
                        Cell(
                            day?.toString().orEmpty(),
                            if (isToday) c.background else c.text,
                            if (isToday) c.accent else Color.Transparent,
                            Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Arrow(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp, 28.dp).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, color = LocalFreedomColors.current.accent, fontSize = 20.sp) }
}

@Composable
private fun Cell(text: String, color: Color, background: Color = Color.Transparent, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(23.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
            Text(text, color = color, fontFamily = TerminalFont, fontSize = 11.sp, maxLines = 1)
        }
    }
}
