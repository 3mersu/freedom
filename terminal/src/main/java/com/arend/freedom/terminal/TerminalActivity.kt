package com.arend.freedom.terminal

import android.content.Context
import android.os.Bundle
import com.arend.freedom.core.FreedomLocale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomApps
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val EDITOR_PKG = "com.arend.freedom.tools.editor"

class TerminalActivity : ComponentActivity(), ShellHost {

    private val lines = mutableStateListOf<Line>()
    private var colors by mutableStateOf<FreedomColors>(FreedomThemes.Eagle)
    private lateinit var shell: Shell

    private var appliedLanguage = FreedomLocale.SYSTEM

    override fun attachBaseContext(newBase: Context) {
        appliedLanguage = FreedomLocale.current()
        super.attachBaseContext(FreedomLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersive()
        colors = FreedomThemes.active()

        val sharedHome = FreedomStorage.ensureLayout()
        val home = if (sharedHome) FreedomStorage.home else File(filesDir, "home").apply { mkdirs() }
        shell = Shell(home, this)

        lines += Line(getString(R.string.welcome))
        if (!sharedHome) {
            lines += Line(getString(R.string.no_storage), Line.Kind.ERR)
            if (savedInstanceState == null) FreedomStorage.requestAccess(this)
        }

        setContent {
            FreedomTheme(colors) { TerminalScreen(shell, lines) }
        }

        // Command typed in the launcher's search ("Run in terminal").
        val command = if (savedInstanceState == null) intent?.getStringExtra(FreedomContract.EXTRA_TERMINAL_COMMAND) else null
        if (!command.isNullOrBlank()) {
            lines += Line("${shell.user}@${shell.hostname}:${shell.promptPath()}\$ $command", Line.Kind.CMD)
            Thread {
                val out = shell.run(command)
                runOnUiThread { lines += out }
            }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        // Language changed in Settings while we were in the background: reload texts.
        if (FreedomLocale.current() != appliedLanguage) { recreate(); return }
        enterImmersive()
    }

    // ---- ShellHost ----
    override fun listApps(): List<String> =
        FreedomApps.query(this).map { "%-20s %s".format(it.label, it.packageName) }

    override fun openApp(name: String): String? = FreedomApps.open(this, name)?.label

    override fun themes(): List<String> = FreedomThemes.available()
    override fun activeTheme(): String = colors.name
    override fun setTheme(name: String): Boolean {
        if (name !in FreedomThemes.available()) return false
        FreedomThemes.setActive(name)
        colors = FreedomThemes.load(name)
        return true
    }

    override fun edit(path: String): Boolean = runCatching {
        startActivity(
            android.content.Intent()
                .setClassName(EDITOR_PKG, "$EDITOR_PKG.MainActivity")
                .putExtra("com.arend.freedom.editor.PATH", path),
        )
    }.isSuccess

    override fun termuxInstalled(): Boolean = Termux.isInstalled(this)
    override fun openTermux(): Boolean = Termux.open(this)
    override fun termux(script: String, session: Boolean): List<Line> {
        if (!Termux.hasPermission(this)) {
            runOnUiThread { Termux.requestPermission(this) }
            return listOf(
                Line("termux: allow Freedom to run commands in Termux, then try again.", Line.Kind.ERR),
                Line("Not working? Type 'termux setup'."),
            )
        }
        if (!session) runOnUiThread { lines += Line("[termux] running…", Line.Kind.CMD) }
        return Termux.run(this, script, session)
    }

    override fun exit() = finish()
    override fun clear() = lines.clear()
}

@Composable
private fun TerminalScreen(shell: Shell, lines: MutableList<Line>) {
    val c = LocalFreedomColors.current
    var input by remember { mutableStateOf("") }
    var promptPath by remember { mutableStateOf(shell.promptPath()) }
    var historyIndex by remember { mutableStateOf(-1) }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val style = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 13.sp)

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.size)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        val cmd = input
        input = ""
        historyIndex = -1
        lines += Line("${shell.user}@${shell.hostname}:$promptPath\$ $cmd", Line.Kind.CMD)
        scope.launch {
            val out = withContext(Dispatchers.IO) { shell.run(cmd) }
            lines += out
            promptPath = shell.promptPath()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .imePadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                focus.requestFocus()
            },
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            items(lines) { line ->
                val color = when (line.kind) {
                    Line.Kind.ERR -> c.accent.copy(red = 1f, green = 0.35f, blue = 0.35f)
                    Line.Kind.DIR -> c.accent
                    Line.Kind.CMD -> c.textDim
                    Line.Kind.OUT -> c.text
                }
                Text(line.text, style = style.copy(color = color))
            }
            item {
                // Two-line prompt, desktop-Linux style:
                // ┌──(freedom㉿android)-[~]
                // └─$ _
                Column {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = c.promptUser)) { append("┌──(") }
                            withStyle(SpanStyle(color = c.promptUser, fontWeight = FontWeight.Bold)) {
                                append("${shell.user}㉿${shell.hostname}")
                            }
                            withStyle(SpanStyle(color = c.promptUser)) { append(")-[") }
                            withStyle(SpanStyle(color = c.promptPath, fontWeight = FontWeight.Bold)) { append(promptPath) }
                            withStyle(SpanStyle(color = c.promptUser)) { append("]") }
                        },
                        style = style,
                    )
                    Row {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = c.promptUser)) { append("└─") }
                                withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold)) { append("$ ") }
                            },
                            style = style,
                        )
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            singleLine = true,
                            textStyle = style,
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Send,
                            ),
                            keyboardActions = KeyboardActions(onSend = { submit() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                }
            }
        }
        ExtraKeys(
            onKey = { key ->
                when (key) {
                    "TAB" -> input = complete(shell, input)
                    "↑" -> if (shell.history.isNotEmpty()) {
                        historyIndex = if (historyIndex < 0) shell.history.lastIndex else (historyIndex - 1).coerceAtLeast(0)
                        input = shell.history[historyIndex]
                    }
                    "↓" -> if (historyIndex >= 0) {
                        historyIndex++
                        input = if (historyIndex > shell.history.lastIndex) { historyIndex = -1; "" } else shell.history[historyIndex]
                    }
                    "⏎" -> submit()
                    else -> input += key
                }
            },
        )
    }
}

/** Row of keys that phone keyboards make hard to type. */
@Composable
private fun ExtraKeys(onKey: (String) -> Unit) {
    val c = LocalFreedomColors.current
    val keys = listOf("TAB", "/", "-", "~", "|", ">", "↑", "↓", "⏎")
    Row(Modifier.fillMaxWidth().background(c.surface)) {
        keys.forEach { k ->
            Text(
                k,
                color = c.text,
                fontFamily = TerminalFont,
                fontSize = 14.sp,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onKey(k) }
                    .padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/** Tab completion: command names for the first word, file names after that. */
private fun complete(shell: Shell, input: String): String {
    val parts = input.split(" ")
    val last = parts.last()
    val candidates = if (parts.size == 1) {
        shell.commandNames.filter { it.startsWith(last) }
    } else {
        val dirPart = last.substringBeforeLast('/', "")
        val prefix = last.substringAfterLast('/')
        val dir = if (dirPart.isEmpty() && !last.startsWith("/")) shell.cwd else shell.resolve(dirPart.ifEmpty { "/" })
        dir.listFiles()?.filter { it.name.startsWith(prefix) }?.map { f ->
            (if (last.contains('/')) "$dirPart/" else "") + f.name + if (f.isDirectory) "/" else ""
        }.orEmpty()
    }
    if (candidates.isEmpty()) return input
    val common = candidates.reduce { a, b -> a.commonPrefixWith(b) }
    val completed = if (candidates.size == 1 && parts.size == 1) "$common " else common
    return (parts.dropLast(1) + completed).joinToString(" ")
}
