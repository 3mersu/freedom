package com.arend.freedom.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Freedom's lock screen: clock, date and the eagle; swipe up to unlock. It is a look, not
 * security: Android's own lock (PIN, fingerprint) still protects the phone underneath.
 */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val c = LocalFreedomColors.current
    var now by remember { mutableStateOf(Date()) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) { now = Date(); delay(10_000) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (drag < -250f) onUnlock(); drag = 0f },
                    onDragCancel = { drag = 0f },
                ) { _, dy -> drag = (drag + dy).coerceAtMost(0f) }
            },
    ) {
        Column(
            Modifier.align(Alignment.Center).offset { IntOffset(0, (drag / 2).roundToInt()) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painterResource(com.arend.freedom.core.R.drawable.ic_freedom_eagle),
                contentDescription = null,
                colorFilter = ColorFilter.tint(c.accent),
                modifier = Modifier.size(72.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), color = c.text,
                fontFamily = TerminalFont, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault()).format(now), color = c.textDim, fontSize = 16.sp)
        }
        Text(
            "▲  " + stringResource(R.string.swipe_unlock),
            color = c.textDim,
            fontFamily = TerminalFont,
            fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp),
        )
    }
}
