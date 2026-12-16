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
import java.io.File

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
    val builtIns = listOf(Eagle, Ember, Matrix)

    /** Names of all available themes (built-in + folders in Freedom/themes). */
    fun available(): List<String> {
        val custom = if (!FreedomStorage.hasAccess()) emptyList() else runCatching {
            FreedomStorage.themes.listFiles { f -> File(f, "theme.json").isFile }?.map { it.name }.orEmpty()
        }.getOrDefault(emptyList())
        return (builtIns.map { it.name } + custom).distinct()
    }

    fun active(): FreedomColors = load(FreedomStorage.readConfig("theme") ?: Eagle.name)

    fun setActive(name: String) = FreedomStorage.writeConfig("theme", name)

    fun load(name: String): FreedomColors {
        builtIns.firstOrNull { it.name == name }?.let { return it }
        val file = File(FreedomStorage.themes, "$name/theme.json")
        return runCatching { parse(name, JSONObject(file.readText())) }.getOrDefault(Eagle)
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
