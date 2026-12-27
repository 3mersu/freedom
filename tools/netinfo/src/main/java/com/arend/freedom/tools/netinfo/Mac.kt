package com.arend.freedom.tools.netinfo

object Mac {
    /** AA:BB:CC:DD:EE:FF, or null if it can't be the address of one device. */
    fun text(bytes: ByteArray): String? = when {
        bytes.size != 6 || bytes.all { it.toInt() == 0 } || bytes[0].toInt() and 0x01 != 0 -> null
        else -> bytes.joinToString(":") { "%02X".format(it) }
    }

    /**
     * Made up by the device (locally administered) instead of given by its maker: the second digit is
     * 2, 6, A or E. Phones do it so that they can't be followed from one network to another.
     */
    fun isRandom(mac: String): Boolean = mac.take(2).toInt(16) and 0x02 != 0
}

/** Who registered each MAC prefix, from the same list as the Bluetooth Scanner (see build.gradle.kts). */
class Makers(lines: Sequence<String>) {
    private val prefixes = HashMap<String, String>(120_000).apply {
        for (line in lines) {
            val (name, list) = line.split('\t').takeIf { it.size == 2 } ?: continue
            for (prefix in list.split(' ')) put(prefix, name)
        }
    }

    /** Null for random addresses, even when the numbers happen to match somebody's prefix. */
    fun of(mac: String): String? {
        if (Mac.isRandom(mac)) return null
        val digits = mac.filter { it != ':' }
        // The longest prefixes are the most specific ones.
        return PREFIX_DIGITS.firstNotNullOfOrNull { prefixes[digits.take(it)] }
    }

    private companion object {
        val PREFIX_DIGITS = listOf(9, 7, 6)
    }
}
