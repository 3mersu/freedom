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

    @Test fun roundTrip() {
        val sites = listOf(Site("A", "https://a.com"), Site("B", "https://b.org/x"))
        assertEquals(sites, Sites.parse(Sites.serialize(sites)))
    }

    @Test fun iconRoundTrips() {
        val sites = listOf(Site("A", "https://a.com", "/sdcard/Freedom/icons/a.png"))
        val back = Sites.parse(Sites.serialize(sites))
        assertEquals("/sdcard/Freedom/icons/a.png", back.single().icon)
    }

    @Test fun badJsonFallsBackAndBadEntriesAreDropped() {
        assertEquals(Sites.defaults, Sites.parse("{oops"))
        assertEquals(listOf(Site("ok.com", "https://ok.com")), Sites.parse("""[{"url":"ok.com"},{"name":"x","url":"ftp://y"}]"""))
    }

    @Test fun host() = assertEquals("example.com", Sites.hostOf("https://user@example.com:8080/p?q"))
}
