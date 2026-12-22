package com.arend.freedom.launcher

import android.content.Intent
import android.os.Environment
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** What a search shortcut does: open another Freedom app on a screen, or act in the launcher. */
sealed interface SearchTarget {
    data class Open(val intent: Intent) : SearchTarget
    data object Widgets : SearchTarget
    data object AddApps : SearchTarget
    data object AndroidSettings : SearchTarget
}

/** A setting or action that the search can find. Keywords mix English and Portuguese. */
private class Shortcut(@StringRes val label: Int, val keywords: List<String>, val target: () -> SearchTarget)

private fun settings(screen: String) = SearchTarget.Open(
    Intent().setClassName(FreedomContract.PKG_SETTINGS, "${FreedomContract.PKG_SETTINGS}.SettingsActivity")
        .putExtra(FreedomContract.EXTRA_SETTINGS_SCREEN, screen),
)

private val shortcuts = listOf(
    Shortcut(R.string.search_theme, listOf("theme", "tema", "colors", "cores", "dark", "escuro")) { settings("theme") },
    Shortcut(R.string.search_wallpaper, listOf("wallpaper", "papel de parede", "fundo", "background", "imagem")) { settings("wallpaper") },
    Shortcut(R.string.search_language, listOf("language", "idioma", "lingua", "english", "portugues")) { settings("language") },
    Shortcut(R.string.search_menu_apps, listOf("menu apps", "apps do menu", "visible apps", "apps visiveis")) { settings("apps") },
    Shortcut(R.string.search_about, listOf("about", "sobre", "version", "versao", "system information", "informacoes do sistema")) { settings("about") },
    Shortcut(R.string.search_backup, listOf("backup", "restore", "restaurar", "copia de seguranca", "zip")) { settings("backup") },
    Shortcut(R.string.search_settings, listOf("settings", "configuracoes", "ajustes", "lock screen", "tela de bloqueio", "lite", "modo leve", "updates", "atualizacoes")) { settings("main") },
    Shortcut(R.string.menu_widgets, listOf("widgets", "clock", "relogio", "note", "nota", "monitor", "calendar", "calendario", "weather", "clima", "tempo")) { SearchTarget.Widgets },
    Shortcut(R.string.menu_add_apps, listOf("add apps", "adicionar apps", "termux")) { SearchTarget.AddApps },
    Shortcut(R.string.menu_android_settings, listOf("android", "wifi", "bluetooth", "configuracoes do android")) { SearchTarget.AndroidSettings },
)

/** Search state for one query: matching shortcuts at once, files after a short pause. */
class SearchResults(val shortcuts: List<Pair<Int, () -> SearchTarget>>, val files: List<File>)

@Composable
fun rememberSearch(query: String): SearchResults {
    val labels = shortcuts.map { stringResource(it.label) }
    val matched = remember(query, labels) {
        shortcuts.mapIndexedNotNull { i, s -> Search.scoreAny(query, labels[i], s.keywords)?.let { it to s } }
            .sortedByDescending { it.first }
            .map { (_, s) -> s.label to s.target }
    }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(query) {
        files = emptyList()
        if (query.trim().length < 2 || !FreedomStorage.hasAccess()) return@LaunchedEffect
        delay(250) // wait for the user to stop typing
        files = withContext(Dispatchers.IO) {
            val downloads = runCatching {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            }.getOrNull()
            runCatching { Search.findFiles(listOfNotNull(FreedomStorage.root, downloads), query) }.getOrDefault(emptyList())
        }
    }
    return SearchResults(matched, files)
}

/** Intent that opens a found file: text in the editor, anything else as its folder in Files. */
fun openFileIntent(f: File): Intent = if (Search.isText(f)) {
    Intent().setClassName(FreedomContract.PKG_EDITOR, "${FreedomContract.PKG_EDITOR}.MainActivity")
        .putExtra(FreedomContract.EXTRA_EDITOR_PATH, f.path)
} else {
    Intent().setClassName(FreedomContract.PKG_FILES, "${FreedomContract.PKG_FILES}.MainActivity")
        .putExtra(FreedomContract.EXTRA_FILES_PATH, if (f.isDirectory) f.path else f.parent)
}

fun terminalIntent(command: String): Intent =
    Intent().setClassName(FreedomContract.PKG_TERMINAL, "${FreedomContract.PKG_TERMINAL}.TerminalActivity")
        .putExtra(FreedomContract.EXTRA_TERMINAL_COMMAND, command)

/** The non-app sections of the search results, added below the matching apps. */
fun LazyListScope.searchSections(query: String, results: SearchResults, onTarget: (SearchTarget) -> Unit) {
    if (results.shortcuts.isNotEmpty()) {
        item(key = "s_h") { SectionHeader(R.string.search_section_settings) }
        items(results.shortcuts, key = { "s_${it.first}" }) { (label, target) ->
            ResultRow("⚙", stringResource(label), null) { onTarget(target()) }
        }
    }
    if (results.files.isNotEmpty()) {
        item(key = "f_h") { SectionHeader(R.string.search_section_files) }
        items(results.files, key = { "f_${it.path}" }) { f ->
            val home = FreedomStorage.root.parentFile?.path.orEmpty()
            ResultRow(if (f.isDirectory) "▸" else "≡", f.name, f.parent?.removePrefix(home)?.ifEmpty { "/" }) {
                onTarget(SearchTarget.Open(openFileIntent(f)))
            }
        }
    }
    item(key = "t_h") { SectionHeader(R.string.search_section_terminal) }
    item(key = "t_run") {
        ResultRow("$", stringResource(R.string.search_run, query.trim()), null) {
            onTarget(SearchTarget.Open(terminalIntent(query.trim())))
        }
    }
}

@Composable
private fun SectionHeader(@StringRes label: Int) {
    Text(
        stringResource(label),
        color = LocalFreedomColors.current.accent,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp, start = 4.dp),
    )
}

@Composable
private fun ResultRow(icon: String, title: String, subtitle: String?, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = c.accent, fontFamily = TerminalFont, fontSize = 16.sp, modifier = Modifier.width(28.dp))
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = c.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
