package com.arend.freedom.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SitesTest {
    @Test fun normalize() {
        assertEquals("https://example.com", Sites.normalizeUrl(" example.com "))
        assertEquals("http://a.b/c", Sites.normalizeUrl("http://a.b/c"))
        assertNull(Sites.normalizeUrl("javascript:alert(1)"))
        assertNull(Sites.normalizeUrl("file:///sdcard/x"))
        assertNull(Sites.normalizeUrl("not a url"))
        assertNull(Sites.normalizeUrl("nodot"))
    }

    @Test fun host() = assertEquals("example.com", Sites.hostOf("https://user@example.com:8080/p?q"))

    @Test fun tags() {
        assertEquals(listOf("capture the flag", "hacker", "training"), WebAppStore.parseTags("capture the flag, hacker ,  training"))
        assertEquals(emptyList<String>(), WebAppStore.parseTags(null))
        assertEquals(emptyList<String>(), WebAppStore.parseTags("  , ,"))
    }
}
