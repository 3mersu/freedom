package com.arend.freedom.tools.dirbuster

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Freedom "Dir Buster": finds hidden pages, files and folders on a web server the user is allowed
 * to test, by trying a wordlist of common paths. The requests live in [DirBuster] and the scan in
 * [ScanViewModel]; this file is only the UI. The app joins the Freedom menu through the contract in
 * AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val scan: ScanViewModel by viewModels()

    /** The common-paths list shipped in assets/common.txt, loaded once on first use. */
    private val bundled: List<String> by lazy {
        runCatching { assets.open("common.txt").bufferedReader().use { it.readLines() } }
            .getOrDefault(emptyList())
            .let { Paths.parseList(it.joinToString("\n")) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val focus = LocalFocusManager.current
        val state by scan.state.collectAsState()

        var url by rememberSaveable { mutableStateOf("") }
        var extensions by rememberSaveable { mutableStateOf("php,html,txt") }
        var extraPaths by rememberSaveable { mutableStateOf("") }
        var concurrency by rememberSaveable { mutableFloatStateOf(30f) }
        var timeout by rememberSaveable { mutableFloatStateOf(2000f) }

        // A loaded list is held in plain state (a List can't go through rememberSaveable's bundle),
        // so it is lost on rotation — the user just picks the file again, like the other tools.
        var customName by remember { mutableStateOf("") }
        var customWords by remember { mutableStateOf(emptyList<String>()) }
        var customCount by remember { mutableIntStateOf(0) }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri ?: return@rememberLauncherForActivityResult
            runCatching {
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "wordlist"
                val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                customWords = Paths.parseList(text)
                customName = name
                customCount = customWords.size
            }
        }

        // The full path set: chosen wordlist + the user's extra paths, expanded with extensions.
        val words = (if (customWords.isNotEmpty()) customWords else bundled) + Paths.parseList(extraPaths)
        val paths = remember(words, extensions) { Paths.expand(words.distinct(), Paths.parseExtensions(extensions)) }
        val base = Paths.cleanBase(url)
        val sliderColors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent)

        LaunchedEffect(state.running) {
            val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (state.running) window.addFlags(flag) else window.clearFlags(flag)
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "dirbuster") {
            ToolLabel(stringResource(R.string.target))
            ToolField(url, { url = it }, stringResource(R.string.target_hint))

            ToolLabel(stringResource(R.string.wordlist))
            if (customCount > 0) {
                Text(stringResource(R.string.wordlist_custom, customName, customCount), color = c.accent, fontSize = 12.sp)
            } else {
                Text(stringResource(R.string.wordlist_bundled, bundled.size), color = c.textDim, fontSize = 12.sp)
            }
            ToolButtons {
                ToolButton(stringResource(R.string.choose_wordlist), primary = false) {
                    if (!state.running) picker.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                }
                if (customCount > 0) {
                    ToolButton(stringResource(R.string.wordlist_reset), primary = false) {
                        if (!state.running) { customWords = emptyList(); customName = ""; customCount = 0 }
                    }
                }
            }

            ToolLabel(stringResource(R.string.extensions))
            ToolField(extensions, { extensions = it }, "php,html,txt")

            ToolLabel(stringResource(R.string.extra_paths))
            ToolField(extraPaths, { extraPaths = it }, stringResource(R.string.extra_paths_hint), singleLine = false)

            ToolLabel(stringResource(R.string.concurrency, concurrency.roundToInt()))
            Slider(concurrency, { concurrency = it }, valueRange = 5f..100f, steps = 18, colors = sliderColors)
            ToolLabel(stringResource(R.string.timeout, timeout.roundToInt()))
            Slider(timeout, { timeout = it }, valueRange = 500f..8000f, steps = 14, colors = sliderColors)

            Text(stringResource(R.string.total_paths, paths.size), color = c.textDim, fontSize = 12.sp)

            ToolButtons {
                ToolButton(stringResource(R.string.start), enabled = !state.running && base != null && paths.isNotEmpty()) {
                    focus.clearFocus()
                    scan.start(url, paths, USER_AGENT, concurrency.roundToInt(), timeout.roundToInt())
                }
                ToolButton(stringResource(R.string.stop), primary = false, enabled = state.running) { scan.stop() }
            }

            if (state.phase != Phase.IDLE) ScanReport(state)
            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }
    }

    /** Live progress plus the findings, newest first. */
    @Composable
    private fun ScanReport(s: ScanState) {
        val c = LocalFreedomColors.current
        if (s.phase == Phase.BAD_URL) {
            Text(stringResource(R.string.error_url), color = c.textDim, fontSize = 13.sp)
            return
        }
        if (s.total > 0) {
            LinearProgressIndicator(
                progress = { s.done.toFloat() / s.total },
                modifier = Modifier.fillMaxWidth(),
                color = c.accent,
                trackColor = c.surface,
            )
            Text(
                stringResource(R.string.progress, s.done, s.total, s.done * 100 / s.total, s.findings.size),
                color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            )
        }

        val lines = buildList {
            val seconds = String.format(Locale.getDefault(), "%.1f", s.elapsedMs / 1000.0)
            when (s.phase) {
                Phase.DONE -> add(stringResource(R.string.log_done, seconds, s.findings.size, s.missing))
                Phase.STOPPED -> add(stringResource(R.string.log_stopped, seconds, s.findings.size, s.missing))
                else -> Unit
            }
            if (s.errors > 0) add(stringResource(R.string.log_errors, s.errors))
            for (f in s.findings.takeLast(MAX_LINES).asReversed()) {
                val code = f.code.toString().padEnd(3)
                val arrow = f.location?.takeIf { it.isNotBlank() }?.let { "  → $it" } ?: ""
                add("$code  /${f.path}$arrow")
            }
            if (s.findings.size > MAX_LINES) add(stringResource(R.string.log_more, s.findings.size - MAX_LINES))
        }
        if (lines.isNotEmpty()) {
            ToolLabel(stringResource(R.string.findings))
            ToolOutput(lines.joinToString("\n"))
        } else if (s.phase == Phase.DONE || s.phase == Phase.STOPPED) {
            Text(stringResource(R.string.nothing_found), color = c.textDim, fontSize = 13.sp)
        }
    }

    private companion object {
        /** A long findings list would otherwise fill the screen. */
        const val MAX_LINES = 300

        /** A plain desktop browser UA, so servers answer the way they would to a normal visitor. */
        const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0 Safari/537.36"
    }
}
