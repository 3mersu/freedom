package com.arend.freedom.tools.nfc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import android.provider.Settings
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen

enum class NfcStatus { MISSING, OFF, ON }

/**
 * Freedom "NFC Tools": reads, writes and locks NFC tags.
 * The state lives in [NfcViewModel] and the tags in [TagReader]; this file is the UI and the NFC switch.
 */
class MainActivity : FreedomActivity() {
    private val model: NfcViewModel by viewModels()
    private var adapter: NfcAdapter? = null
    private var status by mutableStateOf(NfcStatus.MISSING)

    private val nfcSwitched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = listen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        adapter = NfcAdapter.getDefaultAdapter(this)
        setFreedomContent { NfcScreen(model, status, onTurnOn = ::openNfcSettings) }
    }

    override fun onResume() {
        super.onResume()
        // Exported because it comes from the NFC service, which isn't the system user. Only Android can send it.
        ContextCompat.registerReceiver(
            this, nfcSwitched, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        listen()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(nfcSwitched)
        adapter?.disableReaderMode(this)
    }

    override fun onStop() {
        super.onStop()
        // Nobody should come back later and write or lock a tag by surprise.
        if (!isChangingConfigurations) model.cancel()
    }

    /** While the app is open, tags come here instead of opening other apps. */
    private fun listen() {
        val nfc = adapter ?: return
        status = if (nfc.isEnabled) NfcStatus.ON else NfcStatus.OFF
        if (status == NfcStatus.ON) nfc.enableReaderMode(this, { tag -> runOnUiThread { model.onTag(tag) } }, ALL_TAGS, null)
    }

    private fun openNfcSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
    }

    private companion object {
        const val ALL_TAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
    }
}

@Composable
internal fun NfcScreen(m: NfcViewModel, status: NfcStatus, onTurnOn: () -> Unit) {
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "nfc") {
        if (status == NfcStatus.MISSING) Bad(stringResource(R.string.nfc_missing))
        if (status == NfcStatus.OFF) {
            Bad(stringResource(R.string.nfc_off))
            ToolButtons { ToolButton(stringResource(R.string.nfc_turn_on), onClick = onTurnOn) }
        }
        Choices {
            ToolButton(stringResource(R.string.mode_read), primary = m.mode == Mode.READ) { m.show(Mode.READ) }
            ToolButton(stringResource(R.string.mode_write), primary = m.mode == Mode.WRITE) { m.show(Mode.WRITE) }
            ToolButton(stringResource(R.string.mode_lock), primary = m.mode == Mode.LOCK) { m.show(Mode.LOCK) }
        }
        val ready = status == NfcStatus.ON
        when (m.mode) {
            Mode.READ -> ReadMode(m, ready)
            Mode.WRITE -> WriteMode(m, ready)
            Mode.LOCK -> LockMode(m, ready)
        }
    }
}

@Composable
private fun ReadMode(m: NfcViewModel, ready: Boolean) {
    ToolCheck(stringResource(R.string.with_memory), m.withMemory) { m.withMemory = it }
    when (val state = m.read) {
        ReadState.Waiting -> if (ready) Status(stringResource(R.string.touch_to_read))
        ReadState.Reading -> Status(stringResource(R.string.reading))
        is ReadState.Done -> {
            Report(state.report)
            Note(stringResource(R.string.read_again))
        }
    }
}

@Composable
private fun Report(r: TagReport) {
    ToolLabel(stringResource(R.string.tag))
    val model = when (val model = r.model) {
        is Model.Named -> model.name
        Model.ClassicUnsupported -> "MIFARE Classic"
        Model.SmartCard -> stringResource(R.string.smart_card)
        Model.Unknown -> stringResource(R.string.unknown)
    }
    ToolOutput(
        table(
            listOfNotNull(
                stringResource(R.string.type) to model,
                r.maker?.let { stringResource(R.string.maker) to it },
                "UID" to r.uid.hex(":"),
                stringResource(R.string.techs) to r.techs.joinToString(),
            ) + r.details,
        ),
    )
    if (r.model == Model.ClassicUnsupported) Note(stringResource(R.string.classic_unsupported))

    ToolLabel(stringResource(R.string.ndef_area))
    val ndef = r.ndef
    if (ndef == null) Note(stringResource(if (r.formattable) R.string.formattable else R.string.no_ndef))
    else {
        ToolOutput(
            table(
                listOf(
                    stringResource(R.string.format) to ndef.format,
                    stringResource(R.string.capacity) to stringResource(R.string.used_of, ndef.used, ndef.capacity),
                    stringResource(R.string.writable) to yesNo(ndef.writable),
                    stringResource(R.string.lockable) to yesNo(ndef.lockable),
                ),
            ),
        )
        if (ndef.records.isEmpty()) Note(stringResource(R.string.no_records))
        ndef.records.forEachIndexed { i, record -> RecordCard(i + 1, record) }
    }
    Memory(r.memory)
}

@Composable
private fun RecordCard(number: Int, record: Record) {
    val content = NdefContent.decode(record)
    val (label, value) = describe(content)
    ToolLabel(stringResource(R.string.record, number, label))
    if (value != null) ToolOutput(value)
    val uri = when (content) {
        is Content.Link -> content.uri
        is Content.SmartPoster -> content.uri
        else -> null
    }
    if (uri != null) {
        val context = LocalContext.current
        ToolButtons {
            ToolButton(stringResource(R.string.open), primary = false) {
                // Fails when no app knows this kind of address.
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
            }
        }
    }
    val header = buildList {
        add("TNF ${record.tnf}")
        if (record.type.isNotEmpty()) add(stringResource(R.string.raw_type, record.type.ascii()))
        if (record.id.isNotEmpty()) add("ID ${record.id.ascii()}")
        add("${record.payload.size} bytes")
    }
    Note(header.joinToString(" · "))
    if (record.payload.isNotEmpty()) ToolOutput(record.payload.hexDump())
}

/** Name of the kind of record, and what it says. */
@Composable
private fun describe(content: Content): Pair<String, String?> = when (content) {
    Content.Empty -> stringResource(R.string.empty) to null
    is Content.Text -> "${stringResource(R.string.kind_text)} (${content.language})" to content.text
    is Content.Link -> stringResource(R.string.kind_link) to content.uri
    is Content.SmartPoster -> "Smart Poster" to (content.titles + listOfNotNull(content.uri)).joinToString("\n")
    is Content.Contact -> stringResource(R.string.kind_contact) to content.card.trim()
    is Content.Wifi -> "Wi-Fi" to content.networks.map { network ->
        table(
            listOfNotNull(
                stringResource(R.string.ssid) to network.ssid,
                stringResource(R.string.password) to network.key,
                network.authName?.let { stringResource(R.string.security) to it },
            ),
        )
    }.joinToString("\n\n")
    is Content.App -> stringResource(R.string.kind_app) to content.packageName
    is Content.Data -> content.type to content.text
    Content.Unknown -> stringResource(R.string.unknown) to null
}

@Composable
private fun Memory(memory: MemoryState) {
    if (memory == MemoryState.NotAsked) return
    ToolLabel(stringResource(R.string.memory))
    when (memory) {
        MemoryState.NotAsked -> Unit
        MemoryState.Unsupported -> Note(stringResource(R.string.memory_unsupported))
        MemoryState.Interrupted -> Bad(stringResource(R.string.memory_interrupted))
        is MemoryState.Read -> {
            val sector = stringResource(R.string.sector)
            ToolOutput(dump(memory.sections, sector))
            if (memory.sections.any { s -> s.lines.any { it.bytes == null } }) Note(stringResource(R.string.memory_protected))
            Note(stringResource(R.string.memory_note))
        }
    }
}

/** Line number, hex and text. What the tag refused to show appears as "??". */
internal fun dump(sections: List<MemorySection>, sectorName: String): String = sections.joinToString("\n\n") { section ->
    val size = section.lines.firstNotNullOfOrNull { it.bytes?.size } ?: if (section.sector == null) 4 else 16
    val lines = section.lines.map { line ->
        val hex = line.bytes?.hex() ?: List(size) { "??" }.joinToString(" ")
        "%3d  %s  %s".format(line.number, hex, line.bytes?.ascii().orEmpty()).trimEnd()
    }
    (listOfNotNull(section.sector?.let { "$sectorName $it" }) + lines).joinToString("\n")
}

@Composable
private fun WriteMode(m: NfcViewModel, ready: Boolean) {
    Choices {
        WriteKind.entries.forEach { kind ->
            val label = when (kind) {
                WriteKind.TEXT -> stringResource(R.string.kind_text)
                WriteKind.LINK -> stringResource(R.string.kind_link)
                WriteKind.CONTACT -> stringResource(R.string.kind_contact)
                WriteKind.WIFI -> "Wi-Fi"
                WriteKind.ERASE -> stringResource(R.string.kind_erase)
            }
            ToolButton(label, primary = m.kind == kind) { m.choose(kind) }
        }
    }
    val waiting = m.order is Order.Write
    // While waiting for the tag the form is hidden: what will be written is already decided.
    if (!waiting && !m.busy) WriteForm(m)

    val language = LocalConfiguration.current.locales[0].language
    val focus = LocalFocusManager.current
    val record = m.record(language)
    if (record != null) Note(stringResource(R.string.size, messageSize(record)))
    when {
        m.busy -> Status(stringResource(R.string.writing))
        waiting -> Waiting(stringResource(R.string.touch_to_write), m::cancel)
        else -> {
            ToolButtons {
                val label = stringResource(if (m.kind == WriteKind.ERASE) R.string.erase else R.string.write)
                ToolButton(label, enabled = ready && record != null) {
                    focus.clearFocus()
                    record?.let(m::orderWrite)
                }
            }
            m.written?.let { WriteOutcome(it) }
        }
    }
    Note(stringResource(R.string.write_note))
}

@Composable
private fun WriteForm(m: NfcViewModel) {
    when (m.kind) {
        WriteKind.TEXT -> ToolField(m.text, { m.text = it }, stringResource(R.string.text_hint), singleLine = false)
        WriteKind.LINK -> {
            ToolField(m.link, { m.link = it }, stringResource(R.string.link_hint))
            Note(NdefContent.cleanLink(m.link) ?: stringResource(R.string.link_note))
        }
        WriteKind.CONTACT -> {
            Field(stringResource(R.string.name), m.name) { m.name = it }
            Field(stringResource(R.string.phone), m.phone) { m.phone = it }
            Field(stringResource(R.string.email), m.email) { m.email = it }
            Field(stringResource(R.string.organization), m.organization) { m.organization = it }
        }
        WriteKind.WIFI -> {
            Field(stringResource(R.string.ssid), m.ssid) { m.ssid = it }
            Field(stringResource(R.string.password), m.wifiKey) { m.wifiKey = it }
            Note(stringResource(R.string.wifi_note))
        }
        WriteKind.ERASE -> Note(stringResource(R.string.erase_note))
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    ToolLabel(label)
    ToolField(value, onChange, "")
}

/** Size of a message with only this record: header, type, payload length and payload. */
internal fun messageSize(r: Record): Int =
    2 + (if (r.payload.size < 256) 1 else 4) + r.type.size + r.payload.size + (if (r.id.isEmpty()) 0 else 1 + r.id.size)

@Composable
private fun WriteOutcome(result: WriteResult) = when (result) {
    is WriteResult.Written -> {
        when (result.verified) {
            true -> Good(stringResource(R.string.written_verified))
            false -> Bad(stringResource(R.string.written_different))
            null -> Good(stringResource(R.string.written_unverified))
        }
        if (result.capacity != null) Note(stringResource(R.string.used_of, result.size, result.capacity)) else Unit
    }
    is WriteResult.TooBig -> Bad(stringResource(R.string.too_big, result.size, result.capacity))
    WriteResult.ReadOnly -> Bad(stringResource(R.string.read_only))
    WriteResult.Unsupported -> Bad(stringResource(R.string.write_unsupported))
    WriteResult.Failed -> Bad(stringResource(R.string.write_failed))
}

@Composable
private fun LockMode(m: NfcViewModel, ready: Boolean) {
    Bad(stringResource(R.string.lock_warning))
    Note(stringResource(R.string.lock_explained))
    when {
        m.busy -> Status(stringResource(R.string.locking))
        m.order == Order.Lock -> Waiting(stringResource(R.string.touch_to_lock), m::cancel)
        else -> {
            ToolCheck(stringResource(R.string.lock_understood), m.understood) { m.understood = it }
            ToolButtons {
                ToolButton(stringResource(R.string.lock), enabled = ready && m.understood, onClick = m::orderLock)
            }
            when (m.locked) {
                null -> Unit
                LockResult.LOCKED -> Good(stringResource(R.string.locked))
                LockResult.ALREADY -> Note(stringResource(R.string.already_locked))
                LockResult.UNSUPPORTED -> Bad(stringResource(R.string.lock_unsupported))
                LockResult.FAILED -> Bad(stringResource(R.string.lock_failed))
            }
        }
    }
}

@Composable
private fun Waiting(text: String, onCancel: () -> Unit) {
    Status(text)
    ToolButtons { ToolButton(stringResource(R.string.cancel), primary = false, onClick = onCancel) }
}

@Composable
private fun Choices(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Label and value columns. */
private fun table(rows: List<Pair<String, String>>): String {
    val width = rows.maxOf { it.first.length } + 2
    return rows.joinToString("\n") { (label, value) -> label.padEnd(width) + value }
}

@Composable
private fun yesNo(value: Boolean) = stringResource(if (value) R.string.yes else R.string.no)

@Composable
private fun Status(text: String) = Text(text, color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun Good(text: String) = Text(text, color = Color(0xFF3DDC84), fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun Bad(text: String) = Text(text, color = Color(0xFFFF5A5A), fontWeight = FontWeight.Bold, fontSize = 15.sp)

@Composable
private fun Note(text: String) = Text(text, color = LocalFreedomColors.current.textDim, fontSize = 13.sp)
