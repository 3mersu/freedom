package com.arend.freedom.tools.dnswhois

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Freedom "DNS/WHOIS Lookup": the DNS records of a domain and who registered it.
 * The state lives in [LookupViewModel]; this file is only the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val model: LookupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val dns by model.dns.collectAsState()
            val whois by model.whois.collectAsState()
            LookupScreen(dns, whois, model::lookupDns, model::lookupWhois)
        }
    }
}

@Composable
internal fun LookupScreen(
    dns: DnsState,
    whois: WhoisState,
    onDns: (String, List<RecordType>) -> Unit,
    onWhois: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    var whoisMode by rememberSaveable { mutableStateOf(false) }
    /** Null: all of them. */
    var type by rememberSaveable { mutableStateOf<RecordType?>(null) }
    val domain = Domain.clean(text)
    val search = {
        if (domain != null) {
            focus.clearFocus()
            if (whoisMode) onWhois(domain) else onDns(domain, type?.let(::listOf) ?: RecordType.entries)
        }
    }

    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = "dnswhois") {
        ToolButtons {
            ToolButton("DNS", primary = !whoisMode) { whoisMode = false }
            ToolButton("WHOIS", primary = whoisMode) { whoisMode = true }
        }
        ToolLabel(stringResource(R.string.domain))
        // A pasted box may bring several lines, and the field would only show the first one.
        ToolField(
            text, { text = it.lineSequence().first() }, stringResource(R.string.domain_hint),
            imeAction = ImeAction.Search, onImeAction = search,
        )
        if (text.isNotBlank() && domain == null) Note(stringResource(R.string.domain_invalid))
        if (!whoisMode) {
            ToolLabel(stringResource(R.string.records))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(stringResource(R.string.all), primary = type == null) { type = null }
                RecordType.entries.forEach { t -> ToolButton(t.name, primary = type == t) { type = t } }
            }
        }
        ToolButtons { ToolButton(stringResource(R.string.search), enabled = domain != null, onClick = search) }

        if (whoisMode) WhoisResult(whois) else DnsResult(dns)
        Note(stringResource(if (whoisMode) R.string.whois_note else R.string.dns_note), small = true)
    }
}

@Composable
private fun DnsResult(state: DnsState) {
    when (state) {
        DnsState.Idle -> Unit
        is DnsState.Loading -> Status(stringResource(R.string.loading, state.domain))
        is DnsState.Failed -> Status(stringResource(R.string.failed, state.domain))
        is DnsState.Done -> {
            if (!state.exists) return Status(stringResource(R.string.no_domain, state.domain))
            Status(stringResource(R.string.dns_of, state.domain))
            state.records.groupBy { it.type to it.name }.forEach { (key, records) ->
                val (type, name) = key
                // Behind an alias the records belong to another name.
                val owner = name.takeUnless { it.equals(state.domain, ignoreCase = true) }
                ToolLabel(listOfNotNull(type.name, owner, "TTL ${records.first().ttl} s").joinToString(" · "))
                ToolOutput(if (type == RecordType.SOA) soa(records.first().value) else values(type, records))
            }
            if (state.none.isNotEmpty()) Note(stringResource(R.string.no_records, state.none.joinToString { it.name }))
            if (state.failed.isNotEmpty()) Note(stringResource(R.string.types_failed, state.failed.joinToString { it.name }))
        }
    }
}

private fun values(type: RecordType, records: List<DnsRecord>): String {
    val values = records.map { it.value }
    return (if (type == RecordType.MX) values.sortedBy { it.substringBefore(' ').toInt() } else values.sorted()).joinToString("\n")
}

@Composable
private fun soa(value: String): String {
    val parts = value.split(' ')
    if (parts.size != 7) return value
    val labels = listOf(
        R.string.soa_server, R.string.soa_contact, R.string.soa_serial, R.string.soa_refresh,
        R.string.soa_retry, R.string.soa_expire, R.string.soa_minimum,
    ).map { stringResource(it) }
    return table(labels.zip(parts.map(::listOf)))
}

@Composable
private fun WhoisResult(state: WhoisState) {
    when (state) {
        WhoisState.Idle -> Unit
        is WhoisState.Loading -> Status(stringResource(R.string.loading, state.domain))
        is WhoisState.Failed -> Status(stringResource(R.string.whois_failed, state.domain))
        is WhoisState.Done -> when (val result = state.result) {
            RegistryResult.NotRegistered -> Status(stringResource(R.string.not_registered, state.domain))
            RegistryResult.Unsupported -> Status(stringResource(R.string.unsupported, state.domain.substringAfterLast('.')))
            is RegistryResult.Found -> RegistrationCard(result.registration)
        }
    }
}

@Composable
private fun RegistrationCard(r: Registration) {
    Status(stringResource(R.string.whois_of, r.domain))
    r.expires?.let(::day)?.let { expiry ->
        val days = TimeUnit.MILLISECONDS.toDays(expiry.time - System.currentTimeMillis())
        Note(if (expiry.time < System.currentTimeMillis()) stringResource(R.string.expired) else stringResource(R.string.expires_in, days))
    }
    val hidden = listOf(stringResource(R.string.not_public))
    ToolOutput(
        table(
            listOf(
                stringResource(R.string.registrant) to r.registrant.ifEmpty { hidden },
                stringResource(R.string.registrar) to listOfNotNull(r.registrar),
                stringResource(R.string.created) to listOfNotNull(r.created?.let(::date)),
                stringResource(R.string.updated) to listOfNotNull(r.updated?.let(::date)),
                stringResource(R.string.expires) to listOfNotNull(r.expires?.let(::date)),
                stringResource(R.string.name_servers) to r.nameServers,
                "Status" to r.status,
                "DNSSEC" to listOfNotNull(r.dnssec?.let { stringResource(if (it) R.string.yes else R.string.no) }),
                stringResource(R.string.source) to listOf(r.source),
            ).filter { it.second.isNotEmpty() },
        ),
    )
    r.raw?.let {
        ToolLabel(stringResource(R.string.full_answer))
        ToolOutput(it)
    }
}

/** Label and value columns; more values of the same kind go on their own lines. */
private fun table(rows: List<Pair<String, List<String>>>): String {
    val width = rows.maxOf { it.first.length } + 2
    return rows.flatMap { (label, values) ->
        values.mapIndexed { i, value -> (if (i == 0) label else "").padEnd(width) + value }
    }.joinToString("\n")
}

/** The day in dates that start as 2026-12-31, which is how RDAP and most WHOIS servers write them. */
internal fun day(text: String): Date? = try {
    if (!Regex("\\d{4}-\\d{2}-\\d{2}.*").matches(text)) null
    else SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text.take(10))
} catch (_: ParseException) {
    null
}

private fun date(text: String): String = day(text)
    ?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(it) } ?: text

@Composable
private fun Status(text: String) = Text(text, color = LocalFreedomColors.current.accent, fontSize = 14.sp)

@Composable
private fun Note(text: String, small: Boolean = false) =
    Text(text, color = LocalFreedomColors.current.textDim, fontSize = if (small) 11.sp else 13.sp)
