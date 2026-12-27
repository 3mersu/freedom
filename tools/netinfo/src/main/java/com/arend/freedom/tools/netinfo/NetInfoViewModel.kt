package com.arend.freedom.tools.netinfo

import android.app.Application
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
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
    /** Every address was asked once, and the silent ones are being asked again. */
    val insisting: Boolean = false,
    /** Devices found, by address. */
    val hosts: Map<Int, Device> = emptyMap(),
    /** This Android doesn't let the app read MAC addresses. */
    val noMacs: Boolean = false,
) {
    val running: Boolean get() = phase == SearchPhase.RUNNING

    /** After probing [ip], which answered in [ms], or didn't (null). */
    fun plus(ip: Int, ms: Int?) =
        copy(done = done + 1, hosts = if (ms != null) hosts + (ip to (hosts[ip] ?: Device(ip)).copy(ms = ms)) else hosts)

    /**
     * Fills in the MAC addresses and adds the devices in [range] that only the neighbour table noticed:
     * they ignore ping and connections, but nothing on a network can hide from ARP. A MAC that has just
     * answered for several addresses doesn't count, because some routers answer ARP in the place of everyone.
     * Unconfirmed entries don't matter for that: they may be the address that a device had before.
     */
    fun plus(table: List<Neighbour>, range: Set<Int>): SearchState {
        val shared = table.filter { it.confirmed }.groupingBy { it.mac }.eachCount().filterValues { it > 1 }.keys
        val seen = table.filter { it.ip in hosts || (it.ip in range && it.confirmed && it.mac !in shared) }
        return copy(hosts = hosts + seen.associate { it.ip to (hosts[it.ip] ?: Device(it.ip)).copy(mac = it.mac) })
    }

    /** [ip] answered in [ms] when asked again. */
    fun late(ip: Int, ms: Int) = plus(ip, ms).copy(done = done)

    fun named(ip: Int, name: String) = hosts[ip]?.let { copy(hosts = hosts + (ip to it.copy(name = name))) } ?: this

    /** In address order. */
    val sorted: List<Device> get() = hosts.values.sortedBy { it.ip.toUInt() }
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

    private val nicknamesStore = Nicknames(app)
    val nicknames: StateFlow<Map<String, String>> = nicknamesStore.all

    /** Null until the first search needs it. */
    private val _makers = MutableStateFlow<Makers?>(null)
    val makers: StateFlow<Makers?> = _makers.asStateFlow()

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
        if (_makers.value == null) viewModelScope.launch(Dispatchers.IO) {
            _makers.value = getApplication<Application>().assets.open("makers.txt").bufferedReader().useLines(::Makers)
        }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            val range = hosts.toSet()
            val asked = ConcurrentHashMap.newKeySet<Int>()
            // Names can take long to arrive, so they are looked up on the side, without holding the search.
            fun askNames() = _search.value.hosts.keys.filter(asked::add).forEach { ip ->
                launch {
                    val name = HostFinder.nameOf(ip)
                        ?: DeviceNames.ask(ip) { socket -> if (local != null) runCatching { local.bindSocket(socket) } }
                        ?: return@launch
                    _search.update { if (it.id == id) it.named(ip, name) else it }
                }
            }
            fun readNeighbours(): List<Neighbour> {
                val table = Neighbours.read()
                update(id) { if (table == null) it.copy(noMacs = true) else it.plus(table, range) }
                askNames()
                return table.orEmpty()
            }
            val neighbours = launch {
                while (true) {
                    delay(NEIGHBOURS_EVERY_MS)
                    readNeighbours()
                }
            }
            // Fails under VPNs that don't allow bypassing: then the default route is all there is.
            fun prepare(socket: Socket) {
                if (local != null) runCatching { local.bindSocket(socket) }
            }
            HostFinder.find(hosts, prepare = ::prepare) { ip, ms ->
                update(id) { it.plus(ip, ms) }
                if (ms != null) askNames()
            }
            update(id) { it.copy(insisting = true) }
            val silent = hosts.filter { _search.value.hosts[it]?.ms == null }
            HostFinder.find(silent, HostFinder.PATIENT, prepare = ::prepare) { ip, ms ->
                if (ms != null) {
                    update(id) { it.late(ip, ms) }
                    askNames()
                }
            }
            neighbours.cancelAndJoin()
            // A device the kernel already knew takes it a few more seconds to confirm.
            var waited = 0
            while (readNeighbours().any { it.pending && it.ip in range && it.ip !in _search.value.hosts } && waited < CONFIRM_MS) {
                delay(NEIGHBOURS_EVERY_MS)
                waited += NEIGHBOURS_EVERY_MS.toInt()
            }
            update(id) { it.copy(phase = SearchPhase.DONE) }
        }
    }

    fun stopSearch() {
        update(_search.value.id) { it.copy(phase = SearchPhase.STOPPED) }
        searchJob?.cancel()
    }

    fun rename(identities: List<String>, nickname: String) = nicknamesStore.set(identities, nickname)

    /** Ignores late results from a search that was already stopped or replaced. */
    private fun update(id: Int, change: (SearchState) -> SearchState) =
        _search.update { if (it.id == id && it.running) change(it) else it }

    override fun onCleared() = cm.unregisterNetworkCallback(callback)

    private companion object {
        const val NEIGHBOURS_EVERY_MS = 1_000L

        /** The kernel waits 5 s before asking again and gives up 3 s later. */
        const val CONFIRM_MS = 9_000
    }
}
