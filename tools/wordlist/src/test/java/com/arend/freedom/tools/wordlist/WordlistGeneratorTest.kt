package com.arend.freedom.tools.wordlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the pure generation rules, independent of Android and of any file I/O. */
class WordlistGeneratorTest {

    // ---- Combinatorial ----

    @Test fun charsetBuildsInStableOrder() {
        assertEquals(WordlistGenerator.LOWER + WordlistGenerator.DIGITS, WordlistGenerator.Charset(lower = true, digits = true).chars())
        assertEquals(WordlistGenerator.DIGITS, WordlistGenerator.Charset(lower = false, digits = true).chars())
        assertEquals("", WordlistGenerator.Charset(lower = false, upper = false, digits = false, special = false).chars())
    }

    @Test fun combinatorialCountSumsPowers() {
        // digits, length 1..2 = 10 + 100 = 110.
        assertEquals(110L, WordlistGenerator.combinatorialCount(10, 1, 2))
        // length 3..3 of a 10-char set = 1000.
        assertEquals(1000L, WordlistGenerator.combinatorialCount(10, 3, 3))
        assertEquals(0L, WordlistGenerator.combinatorialCount(0, 1, 2))
        assertEquals(0L, WordlistGenerator.combinatorialCount(10, 3, 2))
    }

    @Test fun combinatorialCountCapsHugeAtMinusOne() {
        assertEquals(-1L, WordlistGenerator.combinatorialCount(95, 1, 20))
    }

    @Test fun combinatorialProducesEveryCombination() {
        val all = WordlistGenerator.combinatorial("ab", 1, 2).toList()
        assertEquals(listOf("a", "b", "aa", "ab", "ba", "bb"), all)
        assertEquals(6, all.size)
    }

    @Test fun combinatorialCountMatchesActualOutput() {
        val chars = "abc"
        val expected = WordlistGenerator.combinatorialCount(chars.length, 1, 3)
        assertEquals(expected, WordlistGenerator.combinatorial(chars, 1, 3).count().toLong())
    }

    @Test fun combinatorialEmptyForBadRange() {
        assertTrue(WordlistGenerator.combinatorial("abc", 3, 2).toList().isEmpty())
        assertTrue(WordlistGenerator.combinatorial("", 1, 3).toList().isEmpty())
    }

    // ---- Leet / mangling ----

    @Test fun leetSubstitutesKnownLetters() {
        assertEquals("p@\$\$w0rd", WordlistGenerator.leet("password"))
        assertEquals("L33T", WordlistGenerator.leet("LEET"))
    }

    @Test fun mangleKeepsBaseWordAndCaseVariants() {
        val out = WordlistGenerator.mangle(
            listOf("john"),
            WordlistGenerator.Mangle(leet = false, capitalize = true, upper = true, appendNumbers = false, appendYears = false, appendSpecial = false, combine = false),
        ).toList()
        assertTrue(out.contains("john"))
        assertTrue(out.contains("John"))
        assertTrue(out.contains("JOHN"))
    }

    @Test fun mangleAppliesLeetAndSuffixes() {
        val out = WordlistGenerator.mangle(
            listOf("pass"),
            WordlistGenerator.Mangle(leet = true, capitalize = false, upper = false, appendNumbers = true, appendYears = false, appendSpecial = true, combine = false),
        ).toList()
        assertTrue(out.contains("pass"))
        assertTrue(out.contains("p@$\$")) // leet of "pass" (a->@, s->$)
        assertTrue(out.contains("pass123"))
        assertTrue(out.contains("pass!"))
    }

    @Test fun mangleCombinesPairsWhenEnabled() {
        val out = WordlistGenerator.mangle(
            listOf("ab", "cd"),
            WordlistGenerator.Mangle(leet = false, capitalize = false, upper = false, appendNumbers = false, appendYears = false, appendSpecial = false, combine = true),
        ).toList()
        assertTrue(out.contains("abcd"))
        assertTrue(out.contains("cdab"))
    }

    @Test fun mangleIsDeduplicatedAndSkipsBlanks() {
        val out = WordlistGenerator.mangle(
            listOf("x", "x", " ", ""),
            WordlistGenerator.Mangle(leet = false, capitalize = false, upper = false, appendNumbers = false, appendYears = false, appendSpecial = false, combine = false),
        ).toList()
        assertEquals(out.size, out.distinct().size)
        assertFalse(out.contains(""))
    }

    @Test fun mangleEmptyForNoWords() {
        assertTrue(WordlistGenerator.mangle(emptyList()).toList().isEmpty())
        assertTrue(WordlistGenerator.mangle(listOf("   ", "")).toList().isEmpty())
    }

    @Test fun mangleUpperBoundIsNotBelowRealCount() {
        val words = listOf("alpha", "beta")
        val opts = WordlistGenerator.Mangle()
        val bound = WordlistGenerator.mangleUpperBound(words, opts)
        val real = WordlistGenerator.mangle(words, opts).count().toLong()
        assertTrue("bound=$bound real=$real", bound >= real)
    }

    @Test fun transformDoesNotCrossJoinTheFile() {
        val lines = listOf("one", "two")
        val out = WordlistGenerator.transform(
            lines,
            WordlistGenerator.Mangle(leet = false, capitalize = false, upper = false, appendNumbers = false, appendYears = false, appendSpecial = false, combine = true),
        ).toList()
        // combine is forced off in transform, so no "onetwo".
        assertFalse(out.contains("onetwo"))
        assertTrue(out.contains("one"))
        assertTrue(out.contains("two"))
    }
}
