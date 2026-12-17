package com.arend.freedom.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SearchTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun isText(f: File) = f.extension.lowercase() in setOf("txt", "conf", "env", "log") || f.extension.isEmpty()

    private fun collect(root: File, o: Search.Options): List<Search.Hit> =
        mutableListOf<Search.Hit>().also { out -> Search.run(root, o, ::isText) { out.add(it) } }

    @Test fun findsStringInsideFiles() {
        tmp.newFile("a.txt").writeText("hello\nlogin=admin\nbye")
        tmp.newFile("b.txt").writeText("nothing here")
        val hits = collect(tmp.root, Search.Options("login=", mode = Search.Mode.CONTENT))
        assertEquals(1, hits.size)
        assertEquals("a.txt", hits[0].name)
        assertEquals(2, hits[0].line)
        assertEquals(1, hits[0].matches)
        assertEquals("login=admin", hits[0].snippet)
    }

    @Test fun findsFilesByName() {
        tmp.newFile("login.txt").writeText("x")
        tmp.newFile("other.txt").writeText("login=1")
        val hits = collect(tmp.root, Search.Options("login", mode = Search.Mode.NAME))
        assertEquals(listOf("login.txt"), hits.map { it.name })
        assertTrue(hits[0].nameMatch)
    }

    @Test fun bothModeMatchesNameOrContent() {
        tmp.newFile("login.txt").writeText("x")
        tmp.newFile("other.txt").writeText("login here")
        val names = collect(tmp.root, Search.Options("login", mode = Search.Mode.BOTH)).map { it.name }.sorted()
        assertEquals(listOf("login.txt", "other.txt"), names)
    }

    @Test fun ignoreCaseByDefaultAndRespectsCaseWhenOff() {
        tmp.newFile("c.txt").writeText("TOKEN=abc")
        assertEquals(1, collect(tmp.root, Search.Options("token=", mode = Search.Mode.CONTENT)).size)
        assertEquals(0, collect(tmp.root, Search.Options("token=", mode = Search.Mode.CONTENT, ignoreCase = false)).size)
    }

    @Test fun recursesIntoSubfolders() {
        val sub = tmp.newFolder("sub")
        File(sub, "deep.conf").writeText("key=value")
        val hits = collect(tmp.root, Search.Options("key=", mode = Search.Mode.CONTENT))
        assertEquals("deep.conf", hits.single().name)
    }

    @Test fun extensionFilterLimitsContentSearch() {
        tmp.newFile("a.txt").writeText("secret")
        tmp.newFile("b.conf").writeText("secret")
        val hits = collect(tmp.root, Search.Options("secret", mode = Search.Mode.CONTENT, extensions = setOf("conf")))
        assertEquals(listOf("b.conf"), hits.map { it.name })
    }

    @Test fun regexMatches() {
        tmp.newFile("a.txt").writeText("id: 12345\nid: xx")
        val hits = collect(tmp.root, Search.Options("id: [0-9]+", mode = Search.Mode.CONTENT, regex = true))
        assertEquals(1, hits.single().matches)
    }

    @Test fun emptyQueryIsRejected() {
        var threw = false
        try { collect(tmp.root, Search.Options("")) } catch (e: Search.BadQuery) { threw = true }
        assertTrue(threw)
    }

    @Test fun invalidRegexIsRejected() {
        var threw = false
        try { collect(tmp.root, Search.Options("(", regex = true)) } catch (e: Search.BadQuery) { threw = true }
        assertTrue(threw)
    }

    @Test fun resultCapIsHonoured() {
        repeat(10) { tmp.newFile("f$it.txt").writeText("hit") }
        val hits = collect(tmp.root, Search.Options("hit", mode = Search.Mode.CONTENT, maxResults = 4))
        assertEquals(4, hits.size)
    }
}
