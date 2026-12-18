package com.arend.freedom.tools.devweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebToolsTest {

    @Test fun normalizeAddsHttpsToDomains() {
        assertEquals("https://example.com", WebTools.normalizeInput("example.com"))
        assertEquals("https://example.com", WebTools.normalizeInput("  example.com  "))
    }

    @Test fun normalizeKeepsFullUrls() {
        assertEquals("http://foo.local/x", WebTools.normalizeInput("http://foo.local/x"))
        assertEquals("https://a.b/c", WebTools.normalizeInput("https://a.b/c"))
    }

    @Test fun normalizeSearchesPlainText() {
        assertTrue(WebTools.normalizeInput("hello world").startsWith("https://duckduckgo.com/?q="))
        assertTrue(WebTools.normalizeInput("hello world").contains("hello+world"))
    }

    @Test fun hostIsExtracted() {
        assertEquals("example.com", WebTools.hostOf("https://example.com/a/b?c=1"))
        assertEquals("sub.example.com", WebTools.hostOf("http://sub.example.com:8080/x"))
    }

    @Test fun shortTypeFromMime() {
        assertEquals("html", WebTools.shortType("text/html; charset=utf-8", "https://x/"))
        assertEquals("js", WebTools.shortType("application/javascript", "https://x/a"))
        assertEquals("img", WebTools.shortType("image/png", "https://x/a"))
        assertEquals("media", WebTools.shortType("video/mp4", "https://x/a"))
    }

    @Test fun shortTypeFromExtensionWhenNoMime() {
        assertEquals("css", WebTools.shortType(null, "https://x/style.css"))
        assertEquals("img", WebTools.shortType(null, "https://x/pic.jpg?v=2"))
        assertEquals("media", WebTools.shortType(null, "https://x/clip.mp4"))
        assertEquals("other", WebTools.shortType(null, "https://x/thing"))
    }

    @Test fun fileNameFromUrl() {
        assertEquals("pic.jpg", WebTools.fileNameFor("https://x/a/pic.jpg?v=1"))
        assertEquals("index.html", WebTools.fileNameFor("https://x/a/index.html"))
    }

    @Test fun fileNameAddsExtensionFromMime() {
        assertEquals("photo.png", WebTools.fileNameFor("https://x/a/photo", "image/png"))
    }

    @Test fun sanitizeStripsBadChars() {
        assertEquals("a_b_c.txt", WebTools.sanitize("a b/c.txt"))
    }
}
