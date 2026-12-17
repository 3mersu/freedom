package com.arend.freedom.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.arend.freedom.core.FreedomStorage
import org.json.JSONObject

/** A Freedom theme. Loaded from Freedom/themes/<name>/theme.json, or one of the built-ins. */
data class FreedomColors(
    val name: String,
    val background: Color,
    val surface: Color,
    val panel: Color,
    val accent: Color,
    val text: Color,
    val textDim: Color,
    val promptUser: Color,
    val promptPath: Color,
)

object FreedomThemes {
    val Eagle = FreedomColors(
        name = "eagle",
        background = Color(0xFF0B0F14),
        surface = Color(0xFF131A22),
        panel = Color(0xE6101820),
        accent = Color(0xFF2F9BFF),
        text = Color(0xFFE6EDF3),
        textDim = Color(0xFF8B98A5),
        promptUser = Color(0xFF2F9BFF),
        promptPath = Color(0xFFE6EDF3),
    )
    val Ember = FreedomColors(
        name = "ember",
        background = Color(0xFF120B0A),
        surface = Color(0xFF1E1412),
        panel = Color(0xE6180F0D),
        accent = Color(0xFFFF6A2B),
        text = Color(0xFFF3E9E6),
        textDim = Color(0xFFA58F8B),
        promptUser = Color(0xFFFF6A2B),
        promptPath = Color(0xFFF3E9E6),
    )
    val Matrix = FreedomColors(
        name = "matrix",
        background = Color(0xFF050A05),
        surface = Color(0xFF0B140B),
        panel = Color(0xE60A120A),
        accent = Color(0xFF39FF6A),
        text = Color(0xFFD6FFD9),
        textDim = Color(0xFF6E9C73),
        promptUser = Color(0xFF39FF6A),
        promptPath = Color(0xFFD6FFD9),
    )
    val Crimson = FreedomColors(
        name = "crimson",
        background = Color(0xFF100709),
        surface = Color(0xFF1D0E12),
        panel = Color(0xE6170A0E),
        accent = Color(0xFFE5294B),
        text = Color(0xFFF3E6E9),
        textDim = Color(0xFFA88A90),
        promptUser = Color(0xFFE5294B),
        promptPath = Color(0xFFF3E6E9),
    )
    val Violet = FreedomColors(
        name = "violet",
        background = Color(0xFF0C0814),
        surface = Color(0xFF171026),
        panel = Color(0xE6120C1E),
        accent = Color(0xFFA66BFF),
        text = Color(0xFFECE6F7),
        textDim = Color(0xFF9488AB),
        promptUser = Color(0xFFA66BFF),
        promptPath = Color(0xFFECE6F7),
    )
    val Ocean = FreedomColors(
        name = "ocean",
        background = Color(0xFF061113),
        surface = Color(0xFF0D1E22),
        panel = Color(0xE60A181B),
        accent = Color(0xFF1FD1C1),
        text = Color(0xFFE2F4F2),
        textDim = Color(0xFF7FA3A0),
        promptUser = Color(0xFF1FD1C1),
        promptPath = Color(0xFFE2F4F2),
    )
    val Amber = FreedomColors(
        name = "amber",
        background = Color(0xFF0D0A04),
        surface = Color(0xFF19140A),
        panel = Color(0xE6141006),
        accent = Color(0xFFFFB000),
        text = Color(0xFFFFE9B8),
        textDim = Color(0xFFA68E5C),
        promptUser = Color(0xFFFFB000),
        promptPath = Color(0xFFFFE9B8),
    )
    val Mono = FreedomColors(
        name = "mono",
        background = Color(0xFF0C0C0C),
        surface = Color(0xFF181818),
        panel = Color(0xE6121212),
        accent = Color(0xFFE0E0E0),
        text = Color(0xFFF2F2F2),
        textDim = Color(0xFF8A8A8A),
        promptUser = Color(0xFFE0E0E0),
        promptPath = Color(0xFFF2F2F2),
    )
    val builtIns = listOf(Eagle, Ember, Matrix, Crimson, Violet, Ocean, Amber, Mono)

    /** Names of all available themes (built-in + folders in Freedom/themes). */
    fun available(): List<String> {
        val custom = FreedomStorage.customThemes()
        return (builtIns.map { it.name } + custom).distinct()
    }

    fun active(): FreedomColors = load(FreedomStorage.readConfig("theme") ?: Eagle.name)

    fun setActive(name: String): Boolean = FreedomStorage.writeConfig("theme", name)

    fun load(name: String): FreedomColors {
        builtIns.firstOrNull { it.name == name }?.let { return it }
        val json = FreedomStorage.themeJson(name) ?: return Eagle
        return runCatching { parse(name, JSONObject(json)) }.getOrDefault(Eagle)
    }

    private fun parse(name: String, j: JSONObject): FreedomColors {
        fun c(key: String, fallback: Color) =
            j.optString(key).takeIf { it.isNotBlank() }?.let { Color(android.graphics.Color.parseColor(it)) }
                ?: fallback
        val d = Eagle
        return FreedomColors(
            name = name,
            background = c("background", d.background),
            surface = c("surface", d.surface),
            panel = c("panel", d.panel),
            accent = c("accent", d.accent),
            text = c("text", d.text),
            textDim = c("textDim", d.textDim),
            promptUser = c("promptUser", d.promptUser),
            promptPath = c("promptPath", d.promptPath),
        )
    }
}

val LocalFreedomColors = staticCompositionLocalOf { FreedomThemes.Eagle }

val TerminalFont: FontFamily = FontFamily.Monospace

@Composable
fun FreedomTheme(colors: FreedomColors = FreedomThemes.active(), content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = colors.accent,
        background = colors.background,
        surface = colors.surface,
        onBackground = colors.text,
        onSurface = colors.text,
        onPrimary = colors.background,
    )
    CompositionLocalProvider(LocalFreedomColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
