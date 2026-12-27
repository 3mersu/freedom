package com.arend.freedom.tools.wifi

/** [guess]: found by undoing the change that routers make to create the address of an extra network. */
data class Maker(val name: String, val guess: Boolean)

/** Who registered each MAC prefix, from the same list as the Bluetooth Scanner (see build.gradle.kts). */
class Makers(lines: Sequence<String>) {
    private val prefixes = HashMap<String, String>(120_000).apply {
        for (line in lines) {
            val (name, list) = line.split('\t').takeIf { it.size == 2 } ?: continue
            for (prefix in list.split(' ')) put(prefix, name)
        }
    }

    fun of(ap: AccessPoint): Maker? {
        val digits = ap.bssid.filter { it != ':' }.uppercase()
        // Most routers only turn on the "local" bit of their own address, so turning it off gives the maker's prefix.
        val own = if (!ap.virtual) digits
            else "%02X".format(digits.take(2).toInt(16) and AccessPoint.LOCAL.inv()) + digits.drop(2)
        // The longest prefixes are the most specific ones.
        return PREFIX_DIGITS.firstNotNullOfOrNull { prefixes[own.take(it)] }?.let { Maker(it, ap.virtual) }
    }

    private companion object {
        val PREFIX_DIGITS = listOf(9, 7, 6)
    }
}
