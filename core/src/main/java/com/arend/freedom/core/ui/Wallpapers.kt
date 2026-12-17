package com.arend.freedom.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.R
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Freedom's own wallpapers. They are drawn by code in the colors of the active theme, so they
 * cost nothing in APK size and look sharp on any screen. Stored in config as "builtin:<id>".
 */
object BuiltinWallpapers {
    const val PREFIX = "builtin:"
    val ids = listOf("eagle", "grid", "circuit", "horizon", "rings", "minimal")
    const val DEFAULT = "eagle"

    /** "builtin:grid" → "grid"; null when the value is not a built-in wallpaper. */
    fun idOf(configValue: String?): String? =
        configValue?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf { it in ids }
}

@Composable
fun BuiltinWallpaper(id: String, c: FreedomColors, modifier: Modifier = Modifier, showText: Boolean = true) {
    Box(modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
        when (id) {
            "grid" -> Canvas(Modifier.fillMaxSize()) { drawGrid(c) }
            "circuit" -> Canvas(Modifier.fillMaxSize()) { drawCircuit(c) }
            "horizon" -> Canvas(Modifier.fillMaxSize()) { drawHorizon(c) }
            "rings" -> Canvas(Modifier.fillMaxSize()) { drawRings(c) }
            "minimal" -> Box(Modifier.fillMaxSize().background(c.background))
            else -> Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(c.surface, c.background), radius = 1400f)))
        }
        when (id) {
            "eagle" -> EagleMark(c, 220, showText)
            "minimal" -> EagleMark(c, 64, false, alpha = 0.5f)
            "rings", "horizon" -> EagleMark(c, 120, false, alpha = 0.9f)
        }
    }
}

@Composable
private fun EagleMark(c: FreedomColors, sizeDp: Int, showText: Boolean, alpha: Float = 0.85f) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(R.drawable.ic_freedom_eagle),
            contentDescription = null,
            colorFilter = ColorFilter.tint(c.accent),
            modifier = Modifier.size(sizeDp.dp).alpha(alpha),
        )
        if (showText) {
            Text("FREEDOM", color = c.text.copy(alpha = 0.85f), fontFamily = TerminalFont,
                fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = 10.sp)
            Text("your device, your rules", color = c.textDim, fontFamily = TerminalFont, fontSize = 11.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** Retro perspective grid fading into a glowing horizon. */
private fun DrawScope.drawGrid(c: FreedomColors) {
    val horizon = size.height * 0.55f
    drawRect(Brush.verticalGradient(listOf(c.background, c.surface, c.accent.copy(alpha = 0.25f), c.background),
        startY = 0f, endY = horizon + 2f), size = size.copy(height = horizon))
    val line = c.accent.copy(alpha = 0.45f)
    val cx = size.width / 2
    for (i in -12..12) {
        val x = cx + i * size.width / 6
        drawLine(line, Offset(cx + i * 6f, horizon), Offset(x, size.height), strokeWidth = 2f)
    }
    var y = horizon
    var gap = 6f
    while (y < size.height) {
        drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
        gap *= 1.35f
        y += gap
    }
    drawLine(c.accent, Offset(0f, horizon), Offset(size.width, horizon), strokeWidth = 3f)
}

/** Circuit-board traces with nodes; fixed seed so it never changes between launches. */
private fun DrawScope.drawCircuit(c: FreedomColors) {
    val rnd = Random(7)
    val step = size.width / 14
    val trace = c.accent.copy(alpha = 0.35f)
    repeat(70) {
        var x = (rnd.nextInt(15)) * step
        var y = (rnd.nextInt((size.height / step).toInt() + 1)) * step
        val path = Path().apply { moveTo(x, y) }
        repeat(3 + rnd.nextInt(4)) {
            when (rnd.nextInt(3)) {
                0 -> x += step * (1 + rnd.nextInt(3))
                1 -> y += step * (1 + rnd.nextInt(3))
                else -> { x += step; y += step }
            }
            path.lineTo(x, y)
        }
        drawPath(path, trace, style = Stroke(width = 3f))
        drawCircle(c.accent.copy(alpha = 0.7f), radius = 6f, center = Offset(x, y))
    }
    drawRect(Brush.radialGradient(listOf(Color.Transparent, c.background), radius = size.maxDimension * 0.7f))
}

/** Layered mountain ridges under a sunset sky. */
private fun DrawScope.drawHorizon(c: FreedomColors) {
    drawRect(Brush.verticalGradient(listOf(c.background, c.surface, c.accent.copy(alpha = 0.35f))))
    val rnd = Random(3)
    for (layer in 0 until 4) {
        val base = size.height * (0.62f + layer * 0.1f)
        val path = Path().apply {
            moveTo(0f, size.height)
            lineTo(0f, base)
            var x = 0f
            while (x < size.width) {
                x += size.width / (6 + layer * 2)
                lineTo(x, base - rnd.nextFloat() * size.height * (0.12f - layer * 0.02f))
            }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, lerpColor(c.surface, c.background, layer / 3f))
    }
}

/** Concentric radar rings with sweep lines. */
private fun DrawScope.drawRings(c: FreedomColors) {
    val center = Offset(size.width / 2, size.height / 2)
    val max = size.maxDimension * 0.6f
    var r = max / 10
    while (r < max) {
        drawCircle(c.accent.copy(alpha = 0.25f), radius = r, center = center, style = Stroke(width = 2f))
        r += max / 10
    }
    for (a in 0 until 360 step 30) {
        val rad = Math.toRadians(a.toDouble())
        drawLine(c.accent.copy(alpha = 0.15f), center,
            Offset(center.x + (max * cos(rad)).toFloat(), center.y + (max * sin(rad)).toFloat()), strokeWidth = 1.5f)
    }
    drawRect(Brush.radialGradient(listOf(Color.Transparent, c.background), center = center, radius = max))
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)

