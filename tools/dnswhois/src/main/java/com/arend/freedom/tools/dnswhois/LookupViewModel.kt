package com.arend.freedom.tools.dnswhois

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DnsState {
    data object Idle : DnsState
    data class Loading(val domain: String) : DnsState
    data class Failed(val domain: String) : DnsState
    data class Done(
        val domain: String,
        val exists: Boolean,
        val records: List<DnsRecord>,
        val none: List<RecordType>,
        val failed: List<RecordType>,
    ) : DnsState
}

sealed interface WhoisState {
    data object Idle : WhoisState
    data class Loading(val domain: String) : WhoisState
    data class Failed(val domain: String) : WhoisState
    data class Done(val domain: String, val result: RegistryResult) : WhoisState
}

/** Owns the lookups, so rotating the screen doesn't interrupt them. */
class LookupViewModel : ViewModel() {
    private val _dns = MutableStateFlow<DnsState>(DnsState.Idle)
    val dns: StateFlow<DnsState> = _dns.asStateFlow()

    private val _whois = MutableStateFlow<WhoisState>(WhoisState.Idle)
    val whois: StateFlow<WhoisState> = _whois.asStateFlow()

    private var dnsJob: Job? = null
    private var whoisJob: Job? = null

    fun lookupDns(domain: String, types: List<RecordType>) {
        dnsJob?.cancel()
        _dns.value = DnsState.Loading(domain)
        dnsJob = viewModelScope.launch {
            val answers = types.map { type ->
                async(Dispatchers.IO) { type to attempt { Dns.lookup(domain, type) } }
            }.awaitAll()
            _dns.value = combine(domain, answers)
        }
    }

    fun lookupWhois(domain: String) {
        whoisJob?.cancel()
        _whois.value = WhoisState.Loading(domain)
        whoisJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { attempt { Registry.lookup(domain) } }
            _whois.value = if (result == null) WhoisState.Failed(domain) else WhoisState.Done(domain, result)
        }
    }

    private fun <T> attempt(request: () -> T): T? = try {
        request()
    } catch (_: IOException) {
        null
    }

    companion object {
        /** Joins the answers of all the types; a null answer is one that failed. */
        fun combine(domain: String, answers: List<Pair<RecordType, DnsAnswer?>>): DnsState {
            val received = answers.mapNotNull { it.second }
            if (received.isEmpty()) return DnsState.Failed(domain)
            // Behind an alias, every answer repeats the CNAME.
            val records = received.flatMap { it.records }.distinctBy { Triple(it.name, it.type, it.value) }
            return DnsState.Done(
                domain,
                exists = received.any { it.exists },
                records = records.sortedBy { it.type },
                none = answers.filter { (type, answer) -> answer != null && answer.records.none { it.type == type } }.map { it.first },
                failed = answers.filter { it.second == null }.map { it.first },
            )
        }
    }
}
