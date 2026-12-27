package com.arend.freedom.tools.hash

import at.favre.lib.crypto.bcrypt.BCrypt
import at.favre.lib.crypto.bcrypt.LongPasswordStrategies

/** bcrypt password hashes (no Android dependency, unit-tested). */
object Bcrypt {
    /** bcrypt ignores everything after this many bytes. */
    const val MAX_BYTES = 72

    /** Each step doubles the time; above this a phone would take minutes. */
    val costs = 4..16

    private val format = Regex("\\$2[abxy]?\\$(\\d\\d)\\$([./A-Za-z0-9]{22})[./A-Za-z0-9]{31}")

    class Parts(val cost: Int, val salt: String)

    /** Null when [hash] is not a complete bcrypt hash. */
    fun parse(hash: String): Parts? {
        val (cost, salt) = format.matchEntire(hash.trim())?.destructured ?: return null
        return Parts(cost.toInt(), salt).takeIf { it.cost in BCrypt.MIN_COST..BCrypt.MAX_COST }
    }

    fun truncates(text: String) = text.encodeToByteArray().size > MAX_BYTES

    fun hash(text: String, cost: Int): String =
        BCrypt.with(BCrypt.Version.VERSION_2B, LongPasswordStrategies.none()).hash(cost, bytes(text)).decodeToString()

    /** The $2x$ hashes come from an old PHP bug that is not reproduced here. */
    fun canVerify(hash: String) = !hash.trim().startsWith("$2x$") && parse(hash)?.cost in costs

    fun verify(text: String, hash: String): Boolean {
        // The current versions only differ in name: the calculation is the same.
        val salt = hash.trim().replaceFirst(Regex("^\\$2[aby]?\\$"), "\\$2b\\$")
        return BCrypt.verifyer(BCrypt.Version.VERSION_2B, LongPasswordStrategies.none())
            .verify(bytes(text), salt.encodeToByteArray()).verified
    }

    private fun bytes(text: String) = text.encodeToByteArray().let { if (it.size > MAX_BYTES) it.copyOf(MAX_BYTES) else it }
}
