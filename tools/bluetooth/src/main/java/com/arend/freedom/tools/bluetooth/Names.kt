package com.arend.freedom.tools.bluetooth

/** Who owns each MAC prefix, company id and UUID. The lists in assets come from update-names.py. */
class Names(makers: Sequence<String>, companies: Sequence<String>, uuids: Sequence<String>) {
    private val prefixes = HashMap<String, String>(120_000).apply {
        for (line in makers) {
            val (name, list) = line.split('\t').takeIf { it.size == 2 } ?: continue
            for (prefix in list.split(' ')) put(prefix, name)
        }
    }
    private val companies = byId(companies)
    private val uuids = byId(uuids)

    /** The maker that registered the address, looking first at the longest (most specific) prefixes. */
    fun maker(mac: String): String? {
        val digits = mac.filter { it != ':' }.uppercase()
        return PREFIX_DIGITS.firstNotNullOfOrNull { prefixes[digits.take(it)] }
    }

    fun company(id: Int): String? = companies[id]

    /** [uuid] as [Advert.short] writes it. */
    fun service(uuid: String): String? = if (uuid.length == 4) uuids[uuid.toInt(16)] else null

    private fun byId(lines: Sequence<String>): Map<Int, String> =
        lines.map { it.split('\t') }.filter { it.size == 2 }.associate { (id, name) -> id.toInt(16) to name }

    private companion object {
        val PREFIX_DIGITS = listOf(9, 7, 6)
    }
}
