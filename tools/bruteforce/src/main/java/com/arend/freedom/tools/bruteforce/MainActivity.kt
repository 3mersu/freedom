package com.arend.freedom.tools.bruteforce

import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import kotlin.math.max

/**
 * Freedom "Zip/Rar Bruteforce": pick a ZIP/RAR5 the user owns and recover its password offline,
 * either by brute-forcing a charset or by trying a bundled wordlist of common passwords. All the
 * cracking lives in [BruteForceEngine]; this file is only the dark, minimal UI and the live log.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {

    private enum class Mode { CHARSET, WORDLIST }

    // Shared, non-Compose state the worker thread writes to; the UI polls it on a timer.
    @Volatile private var tries = 0L
    @Volatile private var lastCandidate = ""
    @Volatile private var running = false
    @Volatile private var stopRequested = false
    private var prepared: BruteForceEngine.Prepared? = null

    /** The common-passwords list shipped in assets/wordlist.txt, loaded once on first use. */
    private val wordlist: List<String> by lazy {
        runCatching { assets.open("wordlist.txt").bufferedReader().use { it.readLines() } }
            .getOrDefault(emptyList())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    override fun onDestroy() {
        stopRequested = true
        super.onDestroy()
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current

        var fileName by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf(Mode.CHARSET) }
        var customWords by remember { mutableStateOf<List<String>>(emptyList()) }
        var customWordsName by remember { mutableStateOf("") }
        var charset by remember { mutableStateOf(CHARSET_ALNUM_LOWER) }
        var maxLen by remember { mutableStateOf(4f) }
        var active by remember { mutableStateOf(false) }
        var tickTries by remember { mutableLongStateOf(0L) }
        var startedAt by remember { mutableLongStateOf(0L) }
        var finished by remember { mutableStateOf("") }
        val log = remember { mutableStateListOf<String>() }

        fun logLine(s: String) {
            log.add(0, s)
            if (log.size > 200) log.removeRange(200, log.size)
        }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            fileName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            finished = ""
            log.clear()
            Thread {
                val bytes = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
                val p = if (bytes != null) BruteForceEngine.prepare(bytes) else null
                prepared = p
                runOnUiThread {
                    status = describe(p)
                    logLine(status)
                }
            }.start()
        }

        val wordlistPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            Thread {
                val lines = runCatching {
                    contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readLines() }
                }.getOrDefault(emptyList()).map { it.trim() }.filter { it.isNotEmpty() }
                runOnUiThread {
                    customWords = lines
                    customWordsName = name
                    logLine(getString(R.string.wordlist_loaded, name, lines.size))
                }
            }.start()
        }

        // Poll the worker's counters a few times a second so the log/rate stay live during an attack.
        LaunchedEffect(active) {
            while (active) {
                tickTries = tries
                kotlinx.coroutines.delay(150)
            }
            tickTries = tries
        }

        fun onDone(exhausted: Boolean, pw: String?, t: Long) {
            active = false
            finished = when {
                pw != null -> getString(R.string.found, pw)
                exhausted -> getString(R.string.exhausted, t)
                else -> getString(R.string.stopped, t)
            }
            logLine(finished)
        }

        fun begin(work: () -> BruteForceEngine.Result) {
            launch(work) { done, pw, t, _ -> onDone(done, pw, t) }
            active = true
            startedAt = System.currentTimeMillis()
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            ToolLabel(stringResource(R.string.target_file))
            ToolButton(if (fileName.isEmpty()) stringResource(R.string.pick_file) else fileName, primary = false) {
                if (!running) picker.launch(arrayOf("application/zip", "application/x-rar-compressed", "application/vnd.rar", "application/octet-stream", "*/*"))
            }
            if (status.isNotEmpty()) Text(status, color = c.textDim, fontSize = 12.sp)

            ToolLabel(stringResource(R.string.mode))
            ToolButtons {
                ToolButton(stringResource(R.string.mode_charset), primary = mode == Mode.CHARSET) { if (!running) mode = Mode.CHARSET }
                ToolButton(stringResource(R.string.mode_wordlist), primary = mode == Mode.WORDLIST) { if (!running) mode = Mode.WORDLIST }
            }

            if (mode == Mode.CHARSET) {
                ToolLabel(stringResource(R.string.charset))
                ToolField(charset, { charset = it }, CHARSET_ALNUM_LOWER)
                ToolButtons {
                    ToolButton(stringResource(R.string.cs_digits), primary = false) { charset = CHARSET_DIGITS }
                    ToolButton(stringResource(R.string.cs_lower), primary = false) { charset = CHARSET_LOWER }
                    ToolButton(stringResource(R.string.cs_alnum), primary = false) { charset = CHARSET_ALNUM }
                }
                ToolButtons {
                    ToolButton(stringResource(R.string.cs_alnum_lower), primary = false) { charset = CHARSET_ALNUM_LOWER }
                    ToolButton(stringResource(R.string.cs_symbols), primary = false) { charset = CHARSET_ALNUM + CHARSET_SYMBOLS }
                }
                ToolLabel(stringResource(R.string.max_length, maxLen.toInt()))
                Slider(
                    value = maxLen,
                    onValueChange = { if (!running) maxLen = it },
                    valueRange = 1f..8f,
                    steps = 6,
                    colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent),
                )
            } else {
                ToolLabel(stringResource(R.string.wordlist))
                if (customWords.isEmpty()) {
                    Text(stringResource(R.string.wordlist_count, wordlist.size), color = c.textDim, fontSize = 12.sp)
                } else {
                    Text(stringResource(R.string.wordlist_custom, customWordsName, customWords.size), color = c.accent, fontSize = 12.sp)
                }
                ToolButtons {
                    ToolButton(stringResource(R.string.choose_wordlist), primary = false) {
                        if (!running) wordlistPicker.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                    }
                    if (customWords.isNotEmpty()) {
                        ToolButton(stringResource(R.string.use_builtin), primary = false) {
                            if (!running) { customWords = emptyList(); customWordsName = "" }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth()) {
                ToolButtons {
                    val canStart = prepared is BruteForceEngine.ZipPrepared || prepared is BruteForceEngine.Rar5Prepared
                    ToolButton(stringResource(R.string.start_attack), enabled = canStart && !running) {
                        val target = prepared ?: return@ToolButton
                        if (mode == Mode.WORDLIST) {
                            val words = if (customWords.isNotEmpty()) customWords else wordlist
                            logLine(getString(R.string.attack_started_wordlist, words.size))
                            begin { BruteForceEngine.attackWordlist(target, words, { t, last -> tries = t; lastCandidate = last }, { stopRequested }) }
                        } else {
                            val cs = charset
                            val ml = maxLen.toInt()
                            logLine(getString(R.string.attack_started, cs.length, ml))
                            begin { BruteForceEngine.attack(target, cs, 1, ml, { t, last -> tries = t; lastCandidate = last }, { stopRequested }) }
                        }
                    }
                    ToolButton(stringResource(R.string.stop), primary = false, enabled = running) { stopRequested = true }
                }
            }

            if (active || tickTries > 0) {
                val rate = if (active && startedAt > 0) tickTries * 1000 / max(1L, System.currentTimeMillis() - startedAt) else 0L
                Text(
                    stringResource(R.string.live_stats, tickTries, if (active) rate else 0L, lastCandidate),
                    color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                )
            }
            if (finished.isNotEmpty()) Text(finished, color = c.accent, fontWeight = FontWeight.Bold)

            if (log.isNotEmpty()) {
                ToolLabel(stringResource(R.string.log))
                ToolOutput(log.joinToString("\n"))
            }
            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }
    }

    /** Runs [work] on a background thread, keeping the screen on, and reports the result on the UI thread. */
    private fun launch(
        work: () -> BruteForceEngine.Result,
        onDone: (exhausted: Boolean, password: String?, tries: Long, ms: Long) -> Unit,
    ) {
        tries = 0; lastCandidate = ""; stopRequested = false; running = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            // Slightly below the UI thread so the live log keeps refreshing smoothly while cracking.
            Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_LESS_FAVORABLE)
            val r = work()
            running = false
            runOnUiThread {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDone(r.found == null && !stopRequested, r.found, r.tries, r.elapsedMs)
            }
        }.start()
    }

    private fun describe(p: BruteForceEngine.Prepared?): String = when (p) {
        is BruteForceEngine.ZipPrepared ->
            getString(R.string.detected_zip, p.entries.size, p.entries.first().name)
        is BruteForceEngine.Rar5Prepared ->
            getString(R.string.detected_rar5, 1 shl p.kdfCount)
        is BruteForceEngine.Unsupported -> p.reason
        null -> getString(R.string.read_failed)
    }

    companion object {
        private const val CHARSET_DIGITS = "0123456789"
        private const val CHARSET_LOWER = "abcdefghijklmnopqrstuvwxyz"
        private const val CHARSET_ALNUM_LOWER = "abcdefghijklmnopqrstuvwxyz0123456789"
        private const val CHARSET_ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private const val CHARSET_SYMBOLS = "!@#$%^&*()-_=+[]{}"
    }
}
