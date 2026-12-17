package com.arend.freedom.tools.vault

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import kotlin.math.ln

data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val notes: String = "",
    val updated: Long = System.currentTimeMillis(),
)

/** The decrypted vault: a list of entries, turned into JSON before encryption. */
data class Vault(val entries: List<Entry> = emptyList()) {

    fun upsert(e: Entry): Vault =
        if (entries.any { it.id == e.id }) copy(entries = entries.map { if (it.id == e.id) e else it }) else copy(entries = entries + e)

    fun remove(id: String): Vault = copy(entries = entries.filter { it.id != id })

    fun search(q: String): List<Entry> {
        val t = q.trim().lowercase()
        val sorted = entries.sortedBy { it.title.lowercase() }
        if (t.isEmpty()) return sorted
        return sorted.filter { listOf(it.title, it.username, it.url, it.notes).any { f -> f.lowercase().contains(t) } }
    }

    fun toJson(): ByteArray = JSONObject().put("format", 1).put("entries", JSONArray(entries.map { e ->
        JSONObject().put("id", e.id).put("title", e.title).put("username", e.username).put("password", e.password)
            .put("url", e.url).put("notes", e.notes).put("updated", e.updated)
    })).toString().toByteArray(Charsets.UTF_8)

    companion object {
        fun fromJson(bytes: ByteArray): Vault {
            val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("entries") ?: JSONArray()
            return Vault((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Entry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = o.optString("title"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    url = o.optString("url"),
                    notes = o.optString("notes"),
                    updated = o.optLong("updated"),
                )
            })
        }
    }
}

object PasswordGenerator {
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz" // no l
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ" // no I, O
    private const val DIGITS = "23456789" // no 0, 1
    private const val SYMBOLS = "!@#\$%&*-_=+?"
    private val random = SecureRandom()

    /** Random password with at least one character of each chosen kind. Look-alike characters are left out. */
    fun generate(length: Int, upper: Boolean = true, digits: Boolean = true, symbols: Boolean = true): String {
        val sets = listOfNotNull(LOWER, UPPER.takeIf { upper }, DIGITS.takeIf { digits }, SYMBOLS.takeIf { symbols })
        val len = length.coerceIn(sets.size, 128)
        val all = sets.joinToString("")
        val chars = sets.map { it[random.nextInt(it.length)] }.toMutableList()
        while (chars.size < len) chars += all[random.nextInt(all.length)]
        for (i in chars.indices.reversed()) { val j = random.nextInt(i + 1); val t = chars[i]; chars[i] = chars[j]; chars[j] = t }
        return chars.joinToString("")
    }

    /** Rough strength in bits, from the kinds of characters used and the length. */
    fun entropyBits(password: String): Int {
        if (password.isEmpty()) return 0
        var pool = 0
        if (password.any { it.isLowerCase() }) pool += 26
        if (password.any { it.isUpperCase() }) pool += 26
        if (password.any { it.isDigit() }) pool += 10
        if (password.any { !it.isLetterOrDigit() }) pool += 32
        val distinct = password.toSet().size
        val effective = minOf(password.length, distinct * 2)
        return (effective * ln(pool.toDouble()) / ln(2.0)).toInt()
    }
}
