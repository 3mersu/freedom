package com.arend.freedom.tools.netinfo

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A device found on the local network. What isn't known yet, or can't be, is null. */
data class Device(
    val ip: Int,
    val name: String? = null,
    val mac: String? = null,
    /** How long it took to answer. Null: it is on the network, but ignores ping and connections. */
    val ms: Int? = null,
) {
    val randomMac: Boolean get() = mac != null && Mac.isRandom(mac)

    /**
     * What a nickname can be tied to, best first: the maker's MAC never changes, a random one may, so then
     * the name comes first. Empty: nothing tells this device from others (its IP can go to another one).
     */
    fun identities(own: Boolean): List<String> {
        // Only the first part: the same device may be "tv.lan" to the router and "tv.local" to itself.
        val byName = name?.substringBefore('.')?.lowercase()?.takeIf { it.isNotBlank() }?.let { "name:$it" }
        return when {
            own -> listOf("own")
            mac != null && !randomMac -> listOf("mac:$mac")
            else -> listOfNotNull(byName, mac?.let { "mac:$it" })
        }
    }
}

/** The nicknames the user gave, by [Device.identities]. They never leave the phone. */
class Nicknames(context: Context) {
    private val prefs = context.getSharedPreferences("nicknames", Context.MODE_PRIVATE)

    private val _all = MutableStateFlow(prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap())
    val all: StateFlow<Map<String, String>> = _all.asStateFlow()

    fun set(identities: List<String>, nickname: String) {
        _all.value = _all.value.renamed(identities, nickname)
        prefs.edit {
            clear()
            _all.value.forEach { (key, value) -> putString(key, value) }
        }
    }
}

fun Map<String, String>.nicknameOf(identities: List<String>): String? = identities.firstNotNullOfOrNull(::get)

/** Blank removes the nickname. */
fun Map<String, String>.renamed(identities: List<String>, nickname: String): Map<String, String> {
    val rest = this - identities.toSet()
    val text = nickname.trim()
    return if (text.isEmpty() || identities.isEmpty()) rest else rest + (identities.first() to text)
}
