package com.arend.freedom.tools.bruteforce

import android.net.Uri
import android.os.Bundle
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
 * Freedom "Zip/Rar Bruteforce": pick a ZIP/RAR5 the user owns, choose a charset and a maximum
 * length, and recover its password offline. All the cracking lives in [BruteForceEngine];
 * this file is only the dark, minimal UI and the live log. The app joins the Freedom menu
 * through the contract declared in AndroidManifest.xml (no code registration needed).
 */
class MainActivity : FreedomActivity() {

    // Shared, non-Compose state the worker thread writes to; the UI polls it on a timer.
    @Volatile private var tries = 0L
    @Volatile private var lastCandidate = ""
    @Volatile private var running = false
    @Volatile private var stopRequested = false
    private var prepared: BruteForceEngine.Prepared? = null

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

        // Redraw a few times a second while an attack runs so the counters stay live.
        LaunchedEffect(active) {
            while (active) {
                tickTries = tries
                kotlinx.coroutines.delay(200)
            }
            tickTries = tries
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            ToolLabel(stringResource(R.string.target_file))
            ToolButton(if (fileName.isEmpty()) stringResource(R.string.pick_file) else fileName, primary = false) {
                if (!running) picker.launch(arrayOf("application/zip", "application/x-rar-compressed", "application/vnd.rar", "application/octet-stream", "*/*"))
            }
            if (status.isNotEmpty()) Text(status, color = c.textDim, fontSize = 12.sp)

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

            Row(Modifier.fillMaxWidth()) {
                ToolButtons {
                    val canStart = prepared is BruteForceEngine.ZipPrepared || prepared is BruteForceEngine.Rar5Prepared
                    ToolButton(stringResource(R.string.start_attack), enabled = canStart && !running) {
                        startAttack(charset, maxLen.toInt(), ::logLine) { done, pw, t, ms ->
                            active = false
                            finished = when {
                                pw != null -> getString(R.string.found, pw)
                                done -> getString(R.string.exhausted, t)
                                else -> getString(R.string.stopped, t)
                            }
                            logLine(finished)
                        }
                        active = true
                        startedAt = System.currentTimeMillis()
                        logLine(getString(R.string.attack_started, charset.length, maxLen.toInt()))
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

    private fun startAttack(
        charset: String,
        maxLen: Int,
        log: (String) -> Unit,
        onDone: (exhausted: Boolean, password: String?, tries: Long, ms: Long) -> Unit,
    ) {
        val target = prepared ?: return
        tries = 0; lastCandidate = ""; stopRequested = false; running = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            val r = BruteForceEngine.attack(
                prepared = target,
                charset = charset,
                minLen = 1,
                maxLen = maxLen,
                onProgress = { t, last -> tries = t; lastCandidate = last },
                shouldStop = { stopRequested },
            )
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
