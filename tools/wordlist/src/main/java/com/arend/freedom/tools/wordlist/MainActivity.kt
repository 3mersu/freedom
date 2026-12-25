package com.arend.freedom.tools.wordlist

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import java.text.NumberFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Freedom "Wordlist Generator": builds password/word lists and saves them as a .txt in
 * Freedom/wordlists/, ready to feed the Bruteforce tool's wordlist picker. Three modes:
 * a charset brute-force space, target-word mangling (CUPP/John style), and transforming an
 * existing list. The generation itself lives in [WordlistGenerator] (pure) and
 * [WordlistViewModel] (streaming + cancel); this file is only the dark UI. The app joins the
 * Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {

    private enum class Mode { CHARSET, PROFILE, TRANSFORM }

    private val vm: WordlistViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val scope = rememberCoroutineScope()
        val state by vm.state.collectAsState()
        val nf = remember { NumberFormat.getIntegerInstance() }

        var mode by rememberSaveable { mutableStateOf(Mode.PROFILE) }
        var outName by rememberSaveable { mutableStateOf("wordlist") }

        // Charset mode.
        var csLower by rememberSaveable { mutableStateOf(true) }
        var csUpper by rememberSaveable { mutableStateOf(false) }
        var csDigits by rememberSaveable { mutableStateOf(true) }
        var csSpecial by rememberSaveable { mutableStateOf(false) }
        var minLen by rememberSaveable { mutableFloatStateOf(1f) }
        var maxLen by rememberSaveable { mutableFloatStateOf(4f) }

        // Profile mode.
        var wordsText by rememberSaveable { mutableStateOf("") }

        // Transform mode.
        var loadedLines by remember { mutableStateOf<List<String>>(emptyList()) }
        var loadedName by rememberSaveable { mutableStateOf("") }

        // Shared mangling options (profile + transform).
        var mLeet by rememberSaveable { mutableStateOf(true) }
        var mCap by rememberSaveable { mutableStateOf(true) }
        var mUpper by rememberSaveable { mutableStateOf(true) }
        var mNums by rememberSaveable { mutableStateOf(true) }
        var mYears by rememberSaveable { mutableStateOf(true) }
        var mSpecial by rememberSaveable { mutableStateOf(false) }
        var mCombine by rememberSaveable { mutableStateOf(true) }

        val sliderColors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent)

        fun words(): List<String> = wordsText.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }

        fun mangleOpts() = WordlistGenerator.Mangle(
            leet = mLeet, capitalize = mCap, upper = mUpper,
            appendNumbers = mNums, appendYears = mYears, appendSpecial = mSpecial, combine = mCombine,
        )

        // The current (estimate, source) pair, recomputed from the inputs. Estimates are cheap.
        val charset = remember(csLower, csUpper, csDigits, csSpecial) {
            WordlistGenerator.Charset(csLower, csUpper, csDigits, csSpecial).chars()
        }
        val estimate: Long = when (mode) {
            Mode.CHARSET -> WordlistGenerator.combinatorialCount(charset.length, minLen.toInt(), maxLen.toInt())
            Mode.PROFILE -> WordlistGenerator.mangleUpperBound(words(), mangleOpts())
            Mode.TRANSFORM -> WordlistGenerator.mangleUpperBound(loadedLines, mangleOpts().copy(combine = false))
        }
        fun source(): Sequence<String> = when (mode) {
            Mode.CHARSET -> WordlistGenerator.combinatorial(charset, minLen.toInt(), maxLen.toInt())
            Mode.PROFILE -> WordlistGenerator.mangle(words(), mangleOpts())
            Mode.TRANSFORM -> WordlistGenerator.transform(loadedLines, mangleOpts())
        }
        val canGenerate = when (mode) {
            Mode.CHARSET -> charset.isNotEmpty() && minLen.toInt() <= maxLen.toInt()
            Mode.PROFILE -> words().isNotEmpty()
            Mode.TRANSFORM -> loadedLines.isNotEmpty()
        }

        // Debounced live preview of the first lines, without blocking the UI.
        val previewKey = listOf(mode, charset, minLen.toInt(), maxLen.toInt(), wordsText, loadedName, loadedLines.size, mLeet, mCap, mUpper, mNums, mYears, mSpecial, mCombine)
        LaunchedEffect(previewKey) {
            if (!state.running && canGenerate) {
                delay(250)
                vm.preview(estimate) { source() }
            }
        }

        LaunchedEffect(state.running) {
            val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            if (state.running) window.addFlags(flag) else window.clearFlags(flag)
        }

        val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            scope.launch {
                val lines = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readLines() } }
                        .getOrDefault(emptyList()).map { it.trim() }.filter { it.isNotEmpty() }
                }
                loadedLines = lines
                loadedName = name
            }
        }

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {

            ToolLabel(stringResource(R.string.mode))
            ToolButtons {
                ToolButton(stringResource(R.string.mode_charset), primary = mode == Mode.CHARSET) { if (!state.running) mode = Mode.CHARSET }
                ToolButton(stringResource(R.string.mode_profile), primary = mode == Mode.PROFILE) { if (!state.running) mode = Mode.PROFILE }
            }
            ToolButtons {
                ToolButton(stringResource(R.string.mode_transform), primary = mode == Mode.TRANSFORM) { if (!state.running) mode = Mode.TRANSFORM }
            }

            when (mode) {
                Mode.CHARSET -> {
                    ToolLabel(stringResource(R.string.charset))
                    ToolCheck(stringResource(R.string.cs_lower), csLower) { if (!state.running) csLower = it }
                    ToolCheck(stringResource(R.string.cs_upper), csUpper) { if (!state.running) csUpper = it }
                    ToolCheck(stringResource(R.string.cs_digits), csDigits) { if (!state.running) csDigits = it }
                    ToolCheck(stringResource(R.string.cs_special), csSpecial) { if (!state.running) csSpecial = it }
                    ToolLabel(stringResource(R.string.min_length, minLen.toInt()))
                    Slider(minLen, { if (!state.running) { minLen = it; if (maxLen < it) maxLen = it } }, valueRange = 1f..10f, steps = 8, colors = sliderColors)
                    ToolLabel(stringResource(R.string.max_length, maxLen.toInt()))
                    Slider(maxLen, { if (!state.running) { maxLen = it; if (minLen > it) minLen = it } }, valueRange = 1f..10f, steps = 8, colors = sliderColors)
                }

                Mode.PROFILE -> {
                    ToolLabel(stringResource(R.string.target_words))
                    ToolField(wordsText, { wordsText = it }, stringResource(R.string.target_words_hint), singleLine = false)
                    MangleOptions(state.running, mLeet, { mLeet = it }, mCap, { mCap = it }, mUpper, { mUpper = it }, mNums, { mNums = it }, mYears, { mYears = it }, mSpecial, { mSpecial = it }, mCombine, { mCombine = it }, showCombine = true)
                }

                Mode.TRANSFORM -> {
                    ToolLabel(stringResource(R.string.source_list))
                    ToolButton(if (loadedName.isEmpty()) stringResource(R.string.pick_list) else stringResource(R.string.list_loaded, loadedName, loadedLines.size), primary = false) {
                        if (!state.running) filePicker.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                    }
                    MangleOptions(state.running, mLeet, { mLeet = it }, mCap, { mCap = it }, mUpper, { mUpper = it }, mNums, { mNums = it }, mYears, { mYears = it }, mSpecial, { mSpecial = it }, mCombine, { mCombine = it }, showCombine = false)
                }
            }

            // Estimated line count.
            val estText = when {
                estimate < 0 -> stringResource(R.string.estimate_huge)
                else -> stringResource(R.string.estimate, nf.format(estimate))
            }
            ToolLabel(stringResource(R.string.output_name))
            ToolField(outName, { outName = it }, "wordlist")
            Text(estText, color = if (estimate < 0) c.accent else c.textDim, fontSize = 12.sp, fontWeight = if (estimate < 0) FontWeight.Bold else FontWeight.Normal)
            if (estimate < 0 || estimate > 5_000_000L) Text(stringResource(R.string.big_warning), color = c.accent, fontSize = 11.sp)

            // Generate / Stop.
            ToolButtons {
                ToolButton(stringResource(R.string.generate), enabled = canGenerate && !state.running) {
                    vm.generate(outName, estimate) { source() }
                }
                ToolButton(stringResource(R.string.stop), primary = false, enabled = state.running) { vm.stop() }
            }

            // Live progress.
            if (state.running || state.produced > 0) {
                Text(stringResource(R.string.progress, nf.format(state.produced)), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            when (state.phase) {
                GenPhase.DONE -> Text(stringResource(R.string.done, nf.format(state.produced), state.savedPath), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                GenPhase.STOPPED -> Text(stringResource(R.string.stopped, nf.format(state.produced), state.savedPath), color = c.accent, fontSize = 12.sp)
                GenPhase.ERROR -> {
                    if (state.needsStorage) {
                        Text(stringResource(R.string.needs_storage), color = c.accent, fontSize = 12.sp)
                        ToolButton(stringResource(R.string.grant_storage), primary = false) {
                            FreedomStorage.requestAccess(this@MainActivity); vm.clearError()
                        }
                    } else {
                        Text(stringResource(R.string.error, state.error), color = c.accent, fontSize = 12.sp)
                    }
                }
                else -> {}
            }

            // Preview.
            if (state.preview.isNotEmpty()) {
                ToolLabel(stringResource(R.string.preview))
                ToolOutput(state.preview.joinToString("\n"))
            }

            Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
        }
    }

    @Composable
    private fun MangleOptions(
        running: Boolean,
        leet: Boolean, onLeet: (Boolean) -> Unit,
        cap: Boolean, onCap: (Boolean) -> Unit,
        upper: Boolean, onUpper: (Boolean) -> Unit,
        nums: Boolean, onNums: (Boolean) -> Unit,
        years: Boolean, onYears: (Boolean) -> Unit,
        special: Boolean, onSpecial: (Boolean) -> Unit,
        combine: Boolean, onCombine: (Boolean) -> Unit,
        showCombine: Boolean,
    ) {
        ToolLabel(stringResource(R.string.rules))
        ToolCheck(stringResource(R.string.rule_leet), leet) { if (!running) onLeet(it) }
        ToolCheck(stringResource(R.string.rule_capitalize), cap) { if (!running) onCap(it) }
        ToolCheck(stringResource(R.string.rule_upper), upper) { if (!running) onUpper(it) }
        ToolCheck(stringResource(R.string.rule_numbers), nums) { if (!running) onNums(it) }
        ToolCheck(stringResource(R.string.rule_years), years) { if (!running) onYears(it) }
        ToolCheck(stringResource(R.string.rule_special), special) { if (!running) onSpecial(it) }
        if (showCombine) ToolCheck(stringResource(R.string.rule_combine), combine) { if (!running) onCombine(it) }
    }
}
