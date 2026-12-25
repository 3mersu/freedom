package com.arend.freedom.tools.wordlist

import java.util.Calendar

/**
 * Pure, testable wordlist generation. No Android, no I/O: every mode returns a lazy
 * [Sequence] of candidate lines so the caller can stream them to a file and stop at any
 * time without building a huge list in memory. The UI ([MainActivity]) and the streaming,
 * cancellation and file writing live in [WordlistViewModel]; the rules below are CUPP/John
 * flavoured and deliberately simple so the output stays useful for the Freedom Bruteforce tool.
 */
object WordlistGenerator {

    const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val DIGITS = "0123456789"
    const val SPECIAL = "!@#$%&*_-.?"

    /** Which character sets go into a combinatorial charset, in a stable order. */
    data class Charset(
        val lower: Boolean = true,
        val upper: Boolean = false,
        val digits: Boolean = true,
        val special: Boolean = false,
    ) {
        fun chars(): String = buildString {
            if (lower) append(LOWER)
            if (upper) append(UPPER)
            if (digits) append(DIGITS)
            if (special) append(SPECIAL)
        }
    }

    /**
     * Exact number of combinations for [chars] of every length in [min]..[max], i.e.
     * Σ size^len. Capped at [Long.MAX_VALUE] (returned as -1) so an astronomically large
     * request can be shown as "too big" instead of overflowing.
     */
    fun combinatorialCount(size: Int, min: Int, max: Int): Long {
        if (size <= 0 || min < 1 || max < min) return 0
        var total = 0L
        var pow = 1L
        for (len in 1..max) {
            // pow = size^len, guarding against overflow.
            if (pow > Long.MAX_VALUE / size) return -1
            pow *= size
            if (len >= min) {
                if (total > Long.MAX_VALUE - pow) return -1
                total += pow
            }
        }
        return total
    }

    /**
     * Every combination of [chars] with length in [min]..[max], shortest first, in
     * odometer order. Lazy: nothing is built until it is consumed.
     */
    fun combinatorial(chars: String, min: Int, max: Int): Sequence<String> = sequence {
        val alphabet = chars.toCharArray()
        if (alphabet.isEmpty() || min < 1 || max < min) return@sequence
        for (len in min..max) {
            val idx = IntArray(len)
            val buf = CharArray(len)
            while (true) {
                for (i in 0 until len) buf[i] = alphabet[idx[i]]
                yield(String(buf))
                // Increment the odometer from the right.
                var pos = len - 1
                while (pos >= 0) {
                    idx[pos]++
                    if (idx[pos] < alphabet.size) break
                    idx[pos] = 0
                    pos--
                }
                if (pos < 0) break
            }
        }
    }

    private val LEET = mapOf('a' to '@', 'e' to '3', 'o' to '0', 'i' to '1', 's' to '$')

    /** Applies the leetspeak substitution to every matching letter (case-insensitive). */
    fun leet(word: String): String = buildString {
        for (ch in word) append(LEET[ch.lowercaseChar()] ?: ch)
    }

    /** Options that control how target words are mangled into variations. */
    data class Mangle(
        val leet: Boolean = true,
        val capitalize: Boolean = true,
        val upper: Boolean = true,
        val appendNumbers: Boolean = true,
        val appendYears: Boolean = true,
        val appendSpecial: Boolean = true,
        val combine: Boolean = true,
        val yearFrom: Int = currentYear() - 50,
        val yearTo: Int = currentYear() + 1,
    )

    private fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

    /** Common numeric suffixes, CUPP style. */
    private val NUMBERS: List<String> = buildList {
        for (n in 0..9) add(n.toString())
        for (n in 0..99) add(n.toString().padStart(2, '0'))
        addAll(listOf("123", "1234", "12345", "123456", "007", "69", "321", "111", "666", "777", "000"))
    }.distinct()

    private val SPECIALS = listOf("!", "@", "#", "$", "*", ".", "!!", "123!", "@123", "#1", "!@#")

    /**
     * Expands each base word into a set of case/leet variations and, when enabled, appends
     * years, numbers and symbols and concatenates word pairs. Deduplicated and order-preserving,
     * so the first lines make a sensible preview. The base words themselves are always included.
     */
    fun mangle(words: List<String>, opts: Mangle = Mangle()): Sequence<String> {
        val clean = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return emptySequence()

        val years: List<String> = if (opts.appendYears && opts.yearFrom <= opts.yearTo) {
            buildList {
                for (y in opts.yearFrom..opts.yearTo) {
                    add(y.toString())
                    add((y % 100).toString().padStart(2, '0')) // two-digit year
                }
            }.distinct()
        } else emptyList()

        // Case variations of a single word (before leet is layered on top).
        fun cases(word: String): List<String> = buildList {
            add(word)
            add(word.lowercase())
            if (opts.upper) add(word.uppercase())
            if (opts.capitalize) add(word.replaceFirstChar { it.uppercaseChar() })
        }.distinct()

        // A word plus its leet version (leet applied to every case variation).
        fun variants(word: String): List<String> = buildList {
            val cs = cases(word)
            addAll(cs)
            if (opts.leet) cs.forEach { add(leet(it)) }
        }.distinct()

        val suffixes: List<String> = buildList {
            add("")
            if (opts.appendNumbers) addAll(NUMBERS)
            addAll(years)
            if (opts.appendSpecial) addAll(SPECIALS)
        }.distinct()

        return sequence {
            val seen = HashSet<String>()
            suspend fun SequenceScope<String>.emit(s: String) {
                if (s.isNotEmpty() && seen.add(s)) yield(s)
            }

            // Single words with every suffix.
            for (word in clean) {
                for (base in variants(word)) {
                    for (suf in suffixes) emit(base + suf)
                }
            }
            // Concatenated pairs (bare, then with suffixes).
            if (opts.combine && clean.size > 1) {
                for (a in clean) {
                    for (b in clean) {
                        if (a == b) continue
                        for (base in listOf(a + b, a.replaceFirstChar { it.uppercaseChar() } + b.replaceFirstChar { it.uppercaseChar() })) {
                            for (suf in suffixes) emit(base + suf)
                        }
                    }
                }
            }
        }
    }

    /**
     * Rough upper bound of how many lines [mangle] can emit, before dedup. Used to warn the
     * user in the UI; the real, deduplicated count is reported live while generating.
     */
    fun mangleUpperBound(words: List<String>, opts: Mangle = Mangle()): Long {
        val n = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct().size.toLong()
        if (n == 0L) return 0
        var variantsPerWord = 2L // word + lowercase (deduped later, this is an upper bound)
        if (opts.upper) variantsPerWord++
        if (opts.capitalize) variantsPerWord++
        if (opts.leet) variantsPerWord *= 2
        var suffixes = 1L
        if (opts.appendNumbers) suffixes += NUMBERS.size
        if (opts.appendYears && opts.yearFrom <= opts.yearTo) suffixes += (opts.yearTo - opts.yearFrom + 1) * 2L
        if (opts.appendSpecial) suffixes += SPECIALS.size
        var total = n * variantsPerWord * suffixes
        if (opts.combine && n > 1) total += n * (n - 1) * 2L * suffixes
        return total
    }

    /** Applies [mangle]'s rules to the words loaded from an existing wordlist. */
    fun transform(lines: List<String>, opts: Mangle = Mangle()): Sequence<String> =
        mangle(lines, opts.copy(combine = false)) // don't cross-join a whole file
}
