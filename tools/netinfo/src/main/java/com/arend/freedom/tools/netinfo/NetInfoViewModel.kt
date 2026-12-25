package com.arend.freedom.tools.netinfo

import android.app.Application
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PublicPhase { IDLE, LOADING, DONE, FAILED }

data class PublicState(val phase: PublicPhase = PublicPhase.IDLE, val v4: String? = null, val v6: String? = null)

enum class SearchPhase { IDLE, RUNNING, DONE, STOPPED }

/** Everything the screen shows about a host search. */
data class SearchState(
    val id: Int = 0,
    val phase: SearchPhase = SearchPhase.IDLE,
    val range: String = "",
    val total: Int = 0,
    val done: Int = 0,
    /** Devices found, by address, with the name when the network knows one. */
    val hosts: Map<Int, String?> = emptyMap(),
) {
    val running: Boolean get() = phase == SearchPhase.RUNNING

    fun plus(ip: Int, alive: Boolean) = copy(done = done + 1, hosts = if (alive) hosts + (ip to null) else hosts)

    /** In address order. */
    val sorted: List<Pair<Int, String?>> get() = hosts.toList().sortedBy { it.first.toUInt() }
}

/** Follows the connected networks and owns the host search, so rotating the screen doesn't interrupt it. */
class NetInfoViewModel(app: Application) : AndroidViewModel(app) {
    private val cm = app.getSystemService(ConnectivityManager::class.java)

    /** Null until the first reading. */
    private val _networks = MutableStateFlow<List<NetworkDetails>?>(null)
    val networks: StateFlow<List<NetworkDetails>?> = _networks.asStateFlow()

    private val _public = MutableStateFlow(PublicState())
    val public: StateFlow<PublicState> = _public.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private var publicJob: Job? = null
    private var searchJob: Job? = null
    private val changes = Channel<Unit>(Channel.CONFLATED)

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed()
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) = changed()
        override fun onLost(network: Network) = changed()
        private fun changed() { changes.trySend(Unit) }
    }

    init {
        refresh()
        cm.registerDefaultNetworkCallback(callback)
        viewModelScope.launch {
            changes.consumeAsFlow().collectLatest {
                // Changes come in bursts, and Android's getters may lag behind the callback.
                delay(300)
                refresh()
            }
        }
    }

    fun refresh() {
        val before = _networks.value
        val now = readNetworks(cm)
        _networks.value = now
        // The public address belongs to the active network: don't keep showing the old one.
        if (before != null && before.activeNetwork() != now.activeNetwork()) {
            publicJob?.cancel()
            _public.value = PublicState()
        }
    }

    private fun List<NetworkDetails>.activeNetwork() = firstOrNull { it.active }?.network

    fun loadPublicIp() {
        publicJob?.cancel()
        _public.value = PublicState(PublicPhase.LOADING)
        publicJob = viewModelScope.launch {
            val v4 = async(Dispatchers.IO) { PublicIp.v4() }
            val v6 = async(Dispatchers.IO) { PublicIp.v6() }
            val result = PublicState(PublicPhase.DONE, v4.await(), v6.await())
            _public.value = if (result.v4 == null && result.v6 == null) PublicState(PublicPhase.FAILED) else result
        }
    }

    fun startSearch(subnet: Subnet) {
        if (_search.value.running) return
        searchJob?.cancel()
        val hosts = subnet.hosts
        val id = _search.value.id + 1
        _search.value = SearchState(id, SearchPhase.RUNNING, subnet.toString(), hosts.size)
        // With Wi-Fi connected but another network active, only sockets tied to Wi-Fi reach its devices.
        val local = _networks.value.orEmpty().firstOrNull { it.subnet == subnet && !it.active }?.network
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            HostFinder.find(
                hosts,
                // Fails under VPNs that don't allow bypassing: then the default route is all there is.
                prepare = { socket -> if (local != null) runCatching { local.bindSocket(socket) } },
            ) { ip, alive ->
                update(id) { it.plus(ip, alive) }
                // Names can take long to resolve, so they arrive later, without holding the search.
                if (alive) launch {
                    val name = HostFinder.nameOf(ip) ?: return@launch
                    _search.update { if (it.id == id) it.copy(hosts = it.hosts + (ip to name)) else it }
                }
            }
            update(id) { it.copy(phase = SearchPhase.DONE) }
        }
    }

    fun stopSearch() {
        update(_search.value.id) { it.copy(phase = SearchPhase.STOPPED) }
        searchJob?.cancel()
    }

    /** Ignores late results from a search that was already stopped or replaced. */
    private fun update(id: Int, change: (SearchState) -> SearchState) =
        _search.update { if (it.id == id && it.running) change(it) else it }

    override fun onCleared() = cm.unregisterNetworkCallback(callback)
}
