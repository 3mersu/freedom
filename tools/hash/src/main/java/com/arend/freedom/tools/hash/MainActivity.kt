package com.arend.freedom.tools.hash

import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard

/**
 * Freedom "Hash Toolkit": hashes of texts and files, and what kind of hash a pasted one is.
 * The state lives in [HashViewModel]; this file is only the UI.
 */
class MainActivity : FreedomActivity() {
    private val model: HashViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.open(uri)
            }
            HashScreen(model, onPick = { picker.launch(arrayOf("*/*")) })
        }
    }
}

@Composable
internal fun HashScreen(m: HashViewModel, onPick: () -> Unit) {
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "hash") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(stringResource(R.string.mode_text), primary = m.mode == Mode.TEXT) { m.mode = Mode.TEXT }
            ToolButton(stringResource(R.string.mode_identify), primary = m.mode == Mode.IDENTIFY) { m.mode = Mode.IDENTIFY }
            ToolButton(stringResource(R.string.mode_file), primary = m.mode == Mode.FILE) { m.mode = Mode.FILE }
        }
        when (m.mode) {
            Mode.TEXT -> TextMode(m)
            Mode.IDENTIFY -> IdentifyMode(m)
            Mode.FILE -> FileMode(m, onPick)
        }
    }
}

@Composable
private fun TextMode(m: HashViewModel) {
    ToolLabel(stringResource(R.string.text))
    ToolField(m.text, m::changeText, stringResource(R.string.text_hint), singleLine = false)
    if (m.text.isEmpty()) return
    val results = remember(m.text) { Hashes.ofText(m.text) }
    Results(results)

    ToolLabel("bcrypt")
    val cost = m.cost.trim().toIntOrNull()?.takeIf { it in Bcrypt.costs }
    Note(stringResource(R.string.cost, Bcrypt.costs.first, Bcrypt.costs.last))
    ToolField(m.cost, { m.cost = it }, "10", number = true)
    if (Bcrypt.truncates(m.text)) Note(stringResource(R.string.bcrypt_truncates, Bcrypt.MAX_BYTES))
    val working = m.bcrypt == BcryptState.Working
    ToolButtons {
        ToolButton(stringResource(R.string.make_bcrypt), enabled = cost != null && !working) { cost?.let(m::makeBcrypt) }
    }
    if (working) Note(stringResource(R.string.working))
    (m.bcrypt as? BcryptState.Hash)?.let {
        HashBox(it.value)
        Note(stringResource(R.string.bcrypt_salt))
    }

    ToolLabel(stringResource(R.string.compare))
    ToolField(m.textExpected, m::changeTextExpected, stringResource(R.string.compare_text_hint), singleLine = false)
    when {
        m.textExpected.isBlank() -> Unit
        Bcrypt.parse(m.textExpected) == null -> Verdict(results, m.textExpected)
        !Bcrypt.canVerify(m.textExpected) -> Note(stringResource(R.string.bcrypt_unsupported, Bcrypt.costs.last))
        else -> {
            ToolButtons { ToolButton(stringResource(R.string.check_bcrypt), enabled = !working, onClick = m::checkBcrypt) }
            (m.bcrypt as? BcryptState.Checked)?.let {
                if (it.ok) Good(stringResource(R.string.match, "bcrypt")) else Bad(stringResource(R.string.no_match, "bcrypt"))
            }
        }
    }
}

@Composable
private fun IdentifyMode(m: HashViewModel) {
    ToolLabel(stringResource(R.string.pasted))
    ToolField(m.pasted, { m.pasted = it }, stringResource(R.string.pasted_hint), singleLine = false)
    if (m.pasted.isBlank()) return
    val guess = remember(m.pasted) { HashId.identify(m.pasted) }
    if (guess == null) {
        Note(stringResource(R.string.unknown, m.pasted.trim().length))
        return
    }
    guess.hexDigits?.let { Note(stringResource(R.string.hex_size, it, it * 4)) }
    ToolLabel(stringResource(if (guess.certain) R.string.recognized else R.string.likely))
    ToolOutput(guess.names.first())
    if (guess.names.size > 1) {
        ToolLabel(stringResource(R.string.possible))
        ToolOutput(guess.names.drop(1).joinToString("\n"))
    }
    Bcrypt.parse(m.pasted)?.let { Note(stringResource(R.string.bcrypt_parts, it.cost, 1L shl it.cost, it.salt)) }
    if (!guess.certain) Note(stringResource(R.string.guess_note))
}

@Composable
private fun FileMode(m: HashViewModel, onPick: () -> Unit) {
    val context = LocalContext.current
    ToolLabel(stringResource(R.string.expected))
    ToolField(m.fileExpected, { m.fileExpected = it }, stringResource(R.string.expected_hint), singleLine = false)
    ToolButtons { ToolButton(stringResource(R.string.pick_file), onClick = onPick) }
    when (val file = m.file) {
        FileState.None -> Unit
        is FileState.Reading -> {
            Note(file.name)
            val read = Formatter.formatShortFileSize(context, file.read)
            Note(
                if (file.size == null || file.size <= 0) stringResource(R.string.reading, read)
                else stringResource(R.string.reading_of, read, Formatter.formatShortFileSize(context, file.size)),
            )
        }
        is FileState.Failed -> {
            Note(file.name)
            Bad(stringResource(R.string.read_failed))
        }
        is FileState.Done -> {
            Note("${file.name} · ${Formatter.formatFileSize(context, file.size)}")
            if (m.fileExpected.isNotBlank()) Verdict(file.results, m.fileExpected)
            Results(file.results)
        }
    }
}

@Composable
private fun Results(results: Map<String, String>) {
    results.forEach { (name, value) ->
        ToolLabel(name)
        HashBox(value)
    }
    Note(stringResource(R.string.copy_hint))
}

/** Like [ToolOutput], but long hashes go on to the next line, so they are always seen whole. */
@Composable
private fun HashBox(value: String) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    Text(
        value,
        color = c.text,
        fontFamily = TerminalFont,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface, RoundedCornerShape(4.dp))
            .clickable { copyToClipboard(context, value) }
            .padding(10.dp),
    )
}

@Composable
private fun Verdict(results: Map<String, String>, expected: String) {
    val c = remember(results, expected) { Hashes.compare(results, expected) }
    when {
        !c.comparable -> Bad(stringResource(R.string.not_comparable))
        else -> {
            if (c.matching.isNotEmpty()) Good(stringResource(R.string.match, c.matching.joinToString()))
            if (c.different.isNotEmpty()) Bad(stringResource(R.string.no_match, c.different.joinToString()))
        }
    }
}

@Composable
private fun Good(text: String) = Text(text, color = Color(0xFF3DDC84), fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun Bad(text: String) = Text(text, color = Color(0xFFFF5A5A), fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun Note(text: String) = Text(text, color = LocalFreedomColors.current.textDim, fontSize = 13.sp)
