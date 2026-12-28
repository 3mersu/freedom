package com.arend.freedom.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val NOTE_KEY = "note.txt"

/** Goes up when the note is saved, so a note widget on another page shows the new text. */
private var noteVersion by mutableStateOf(0)

/** The widgets the user turned on for a desktop page, stacked above its icon grid. */
@Composable
fun DesktopWidgets(desktop: Desktop, page: Int, onChange: (Desktop) -> Unit, modifier: Modifier = Modifier) {
    val widgets = desktop.widgets[page]
    if (widgets.isEmpty()) return
    var menuFor by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        widgets.forEach { id ->
            when (id) {
                "clock" -> ClockWidget { menuFor = id }
                "calendar" -> CalendarWidget { menuFor = id }
                "weather" -> WeatherWidget { menuFor = id }
                "system" -> SystemWidget { menuFor = id }
                "note" -> NoteWidget { menuFor = id }
            }
        }
    }
    menuFor?.let { id ->
        WidgetMenu(
            title = widgetName(id),
            canMove = widgets.size > 1,
            otherPages = (0 until Desktop.PAGES) - page,
            onMoveUp = { onChange(desktop.moveWidgetUp(id, page)); menuFor = null },
            onMoveTo = { onChange(desktop.moveWidget(id, page, it)); menuFor = null },
            onRemove = { onChange(desktop.toggleWidget(id, page)); menuFor = null },
            onDismiss = { menuFor = null },
        )
    }
}

/** Picker opened from the app menu: turns each widget of the page showing on or off. */
@Composable
fun WidgetsDialog(desktop: Desktop, page: Int, onChange: (Desktop) -> Unit, onDismiss: () -> Unit) {
    val c = LocalFreedomColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.widgets_title, page + 1)) },
        text = {
            Column {
                Desktop.WIDGETS.forEach { id ->
                    ToolCheck(widgetName(id), id in desktop.widgets[page]) { onChange(desktop.toggleWidget(id, page)) }
                }
                Text(stringResource(R.string.widgets_hint), color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done), color = c.accent) } },
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}

@Composable
private fun widgetName(id: String): String = stringResource(
    when (id) {
        "clock" -> R.string.widget_clock
        "calendar" -> R.string.widget_calendar
        "weather" -> R.string.widget_weather
        "system" -> R.string.widget_system
        else -> R.string.widget_note
    },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WidgetCard(onClick: () -> Unit = {}, onLongClick: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalFreedomColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .background(c.surface.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .border(1.dp, c.accent.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) { content() }
}

@Composable
private fun ClockWidget(onLongClick: () -> Unit) {
    val c = LocalFreedomColors.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            // Wake up right after the next minute starts: one update a minute, no wasted work.
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
        }
    }
    val locale = currentLocale()
    val time = remember(now, locale) { SimpleDateFormat("HH:mm", locale).format(now) }
    val date = remember(now, locale) { SimpleDateFormat("EEEE, d MMMM yyyy", locale).format(now) }
    WidgetCard(onLongClick = onLongClick) {
        Column {
            Text(time, color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 44.sp)
            Text(date, color = c.textDim, fontFamily = TerminalFont, fontSize = 13.sp)
        }
    }
}

private data class SystemInfo(
    val battery: Int,
    val charging: Boolean,
    val storageUsed: Long,
    val storageTotal: Long,
    val ramUsed: Long,
    val ramTotal: Long,
    val uptimeMs: Long,
)

private fun readSystem(context: Context): SystemInfo {
    val bm = context.getSystemService(BatteryManager::class.java)
    val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
    val mem = ActivityManager.MemoryInfo()
    runCatching { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mem) }
    val total = stat?.totalBytes ?: 0L
    return SystemInfo(
        battery = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1,
        charging = bm?.isCharging == true,
        storageUsed = total - (stat?.availableBytes ?: 0L),
        storageTotal = total,
        ramUsed = mem.totalMem - mem.availMem,
        ramTotal = mem.totalMem,
        uptimeMs = SystemClock.elapsedRealtime(),
    )
}

/** Conky-style system monitor: battery, storage, RAM and uptime, refreshed every 30 s. */
@Composable
private fun SystemWidget(onLongClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    var info by remember { mutableStateOf<SystemInfo?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            info = readSystem(context)
            delay(30_000)
        }
    }
    val i = info ?: return
    val style = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 12.sp)
    WidgetCard(onLongClick = onLongClick) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}", style = style.copy(color = c.accent, fontWeight = FontWeight.Bold))
            if (i.battery >= 0) {
                Meter(stringResource(R.string.sys_battery), (if (i.charging) "⚡ " else "") + "${i.battery}%", i.battery / 100f, style)
            }
            if (i.storageTotal > 0) {
                Meter(stringResource(R.string.sys_storage), "${gb(i.storageUsed)} / ${gb(i.storageTotal)}", i.storageUsed.toFloat() / i.storageTotal, style)
            }
            if (i.ramTotal > 0) {
                Meter("RAM", "${gb(i.ramUsed)} / ${gb(i.ramTotal)}", i.ramUsed.toFloat() / i.ramTotal, style)
            }
            Text(stringResource(R.string.sys_uptime) + ": " + uptime(i.uptimeMs), style = style.copy(color = c.textDim))
        }
    }
}

@Composable
private fun Meter(label: String, value: String, fraction: Float, style: TextStyle) {
    val c = LocalFreedomColors.current
    Column {
        Row {
            Text(label, style = style, modifier = Modifier.weight(1f))
            Text(value, style = style.copy(color = c.textDim))
        }
        Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(4.dp).background(c.textDim.copy(alpha = 0.25f), RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(c.accent, RoundedCornerShape(2.dp)))
        }
    }
}

private fun gb(bytes: Long): String = String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)

private fun uptime(ms: Long): String {
    val min = ms / 60_000
    val d = min / 1440
    val h = (min % 1440) / 60
    val m = min % 60
    return if (d > 0) "${d}d ${h}h ${m}m" else "${h}h ${m}m"
}

/** A short note kept in Freedom/config/note.txt. Tap to edit. */
@Composable
private fun NoteWidget(onLongClick: () -> Unit) {
    val c = LocalFreedomColors.current
    val note = remember(noteVersion) { FreedomStorage.readConfig(NOTE_KEY).orEmpty() }
    var editing by remember { mutableStateOf(false) }
    WidgetCard(onClick = { editing = true }, onLongClick = onLongClick) {
        Text(
            note.ifBlank { stringResource(R.string.note_empty) },
            color = if (note.isBlank()) c.textDim else c.text,
            fontFamily = TerminalFont,
            fontSize = 13.sp,
            maxLines = 6,
        )
    }
    if (editing) {
        var draft by remember { mutableStateOf(note) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.widget_note)) },
            text = { ToolField(draft, { draft = it.take(1000) }, stringResource(R.string.note_empty), singleLine = false) },
            confirmButton = {
                TextButton(onClick = {
                    FreedomStorage.writeConfig(NOTE_KEY, draft)
                    noteVersion++
                    editing = false
                }) { Text(stringResource(R.string.done), color = c.accent) }
            },
            containerColor = c.surface,
            titleContentColor = c.accent,
        )
    }
}

@Composable
private fun WidgetMenu(
    title: String,
    canMove: Boolean,
    otherPages: List<Int>,
    onMoveUp: () -> Unit,
    onMoveTo: (Int) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (canMove) MenuText(stringResource(R.string.widget_move_up), onMoveUp)
                otherPages.forEach { MenuText(stringResource(R.string.widget_move_page, it + 1)) { onMoveTo(it) } }
                MenuText(stringResource(R.string.widget_remove), onRemove)
            }
        },
        confirmButton = {},
        containerColor = c.surface,
        titleContentColor = c.accent,
    )
}

@Composable
private fun MenuText(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = LocalFreedomColors.current.text,
        fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
    )
}
