package com.arend.freedom.tools.dirbuster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PathsTest {

    @Test
    fun cleanBaseAddsHttpAndTrailingSlash() {
        assertEquals("http://10.10.10.10/", Paths.cleanBase("10.10.10.10"))
        assertEquals("http://example.com/", Paths.cleanBase("  example.com  "))
        assertEquals("https://example.com/", Paths.cleanBase("https://example.com"))
        assertEquals("http://host/", Paths.cleanBase("http://host/"))
    }

    @Test
    fun cleanBaseDropsQueryAndFragment() {
        assertEquals("http://host/", Paths.cleanBase("http://host/?a=1#top"))
        assertEquals("http://host/", Paths.cleanBase("host#frag"))
    }

    @Test
    fun cleanBaseRejectsEmptyOrHostless() {
        assertNull(Paths.cleanBase(""))
        assertNull(Paths.cleanBase("   "))
        assertNull(Paths.cleanBase("http://"))
        assertNull(Paths.cleanBase("http:///just-a-path"))
    }

    @Test
    fun joinUrlAvoidsDoubleSlash() {
        assertEquals("http://host/login.php", Paths.joinUrl("http://host/", "login.php"))
        assertEquals("http://host/login.php", Paths.joinUrl("http://host/", "/login.php"))
        assertEquals("http://host/a/b", Paths.joinUrl("http://host", "a/b"))
    }

    @Test
    fun parseListCleansAndDedupes() {
        val list = Paths.parseList("login\n/admin\n# a comment\n\nlogin\nrobots.txt, sitemap.xml")
        assertEquals(listOf("login", "admin", "robots.txt", "sitemap.xml"), list)
    }

    @Test
    fun parseExtensionsStripsDots() {
        assertEquals(listOf("php", "html", "txt"), Paths.parseExtensions("php, .html ,TXT"))
        assertEquals(listOf("php", "txt"), Paths.parseExtensions("php php .txt"))
        assertTrue(Paths.parseExtensions("  ,. ").isEmpty())
    }

    @Test
    fun expandAddsExtensionsWithoutDuplicating() {
        val out = Paths.expand(listOf("login", "index.php", "assets/"), listOf("php", "html"))
        assertEquals(
            listOf("login", "login.php", "login.html", "index.php", "index.php.html", "assets/"),
            out,
        )
    }

    @Test
    fun expandKeepsBareWordWhenNoExtensions() {
        assertEquals(listOf("robots.txt", "admin"), Paths.expand(listOf("robots.txt", "admin"), emptyList()))
    }

    @Test
    fun classifyMapsStatusCodes() {
        assertEquals(Hit.OK, Paths.classify(200))
        assertEquals(Hit.REDIRECT, Paths.classify(301))
        assertEquals(Hit.FORBIDDEN, Paths.classify(403))
        assertEquals(Hit.FORBIDDEN, Paths.classify(401))
        assertEquals(Hit.MISSING, Paths.classify(404))
        assertEquals(Hit.MISSING, Paths.classify(410))
        assertEquals(Hit.OTHER, Paths.classify(500))
        assertEquals(Hit.ERROR, Paths.classify(0))
    }

    @Test
    fun isFindingHidesMissingAndError() {
        assertTrue(Paths.isFinding(200))
        assertTrue(Paths.isFinding(301))
        assertTrue(Paths.isFinding(403))
        assertTrue(Paths.isFinding(500))
        assertFalse(Paths.isFinding(404))
        assertFalse(Paths.isFinding(0))
    }
}
