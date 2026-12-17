package com.arend.freedom.installer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityCatalogTest {
    private val json = """
        {"name":"Ana's tools","apps":[
          {"id":"notes","package":"io.ana.notes","name":{"en":"Notes"},"apk":"https://ana.dev/notes.apk","required":true},
          {"id":"fake","package":"com.arend.freedom.launcher","apk":"https://evil/x.apk"},
          {"id":"http","package":"io.ana.http","apk":"http://ana.dev/plain.apk"}
        ]}
    """.trimIndent()

    @Test fun keepsSafeEntriesOnly() {
        val apps = Catalog.parseCommunity(json, "https://ana.dev/index.json")
        assertEquals(listOf("io.ana.notes"), apps.map { it.packageName })
        val notes = apps.single()
        assertEquals("Ana's tools", notes.source)
        assertTrue(notes.isCommunity)
        assertFalse(notes.required)
        assertTrue(notes.id.startsWith("c:") && notes.id.endsWith(":notes"))
    }

    @Test fun sourceFallsBackToHost() {
        val apps = Catalog.parseCommunity("""{"apps":[{"id":"a","package":"x.y","apk":"https://h/a.apk"}]}""", "https://example.org/i.json")
        assertEquals("example.org", apps.single().source)
    }

    @Test fun urlsAreHttpsUniqueAndLimited() {
        val text = (listOf("https://a/i.json", " https://a/i.json ", "http://b/i.json", "ftp://c", "https://has space/x", "") +
            (1..20).map { "https://n$it/i.json" }).joinToString("\n")
        val urls = Catalog.parseUrls(text)
        assertEquals("https://a/i.json", urls.first())
        assertEquals(Catalog.MAX_CATALOGS, urls.size)
        assertTrue(urls.all { it.startsWith("https://") })
        assertFalse(Catalog.isValidUrl("http://x"))
    }
}
