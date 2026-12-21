package com.arend.freedom.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {
    @Test
    fun parsesTheRepositoryCatalog() {
        // The real catalog shipped in this repository must always parse.
        val json = File("../repo/index.json").readText()
        val apps = Catalog.parse(json)
        assertTrue(apps.isNotEmpty())
        val launcher = apps.first { it.id == "launcher" }
        assertEquals("com.arend.freedom.launcher", launcher.packageName)
        assertTrue(launcher.required)
        assertTrue(apps.all { it.apkUrl.startsWith("https://") && it.packageName.startsWith("com.arend.freedom.") })
    }

    @Test
    fun everyOfficialAppHasAnIcon() {
        for (app in Catalog.parse(File("../repo/index.json").readText())) {
            val file = app.iconUrl.orEmpty().substringAfter("/main/repo/", "")
            assertTrue("${app.id}: missing repo/$file", file.isNotEmpty() && File("../repo/$file").isFile)
        }
    }

    @Test
    fun onlyHttpsIconsAreKept() {
        fun icon(url: String) =
            Catalog.parse("""{"apps":[{"id":"x","package":"p","apk":"https://a/b.apk","icon":"$url"}]}""").single().iconUrl
        assertEquals("https://a/i.png", icon("https://a/i.png"))
        assertEquals(null, icon("http://a/i.png"))
        assertEquals(null, icon("file:///sdcard/i.png"))
    }

    @Test
    fun namesFallBackToEnglish() {
        val app = Catalog.parse(
            """{"apps":[{"id":"x","package":"p","name":{"en":"Tool"},"apk":"https://a/b.apk"}]}""",
        ).single()
        assertEquals("Tool", app.name("pt"))
        assertEquals(false, app.required)
        assertEquals("", app.description("pt"))
    }

    @Test
    fun versionsDecideUpdates() {
        val app = Catalog.parse(
            """{"apps":[{"id":"x","package":"p","apk":"https://a/b.apk","version":12}]}""",
        ).single()
        assertEquals(12L, app.version)
        assertEquals(Catalog.State.NOT_INSTALLED, Catalog.state(app, -1))
        assertEquals(Catalog.State.UPDATE, Catalog.state(app, 10))
        assertEquals(Catalog.State.CURRENT, Catalog.state(app, 12))
        val noVersion = Catalog.parse("""{"apps":[{"id":"x","package":"p","apk":"https://a/b.apk"}]}""").single()
        assertEquals(Catalog.State.CURRENT, Catalog.state(noVersion, 1))
    }

    @Test
    fun essentialFlagParses() {
        val apps = Catalog.parse(File("../repo/index.json").readText())
        val essential = apps.filter { it.essential }.map { it.id }.toSet()
        assertEquals(setOf("launcher", "settings", "updater"), essential)
        val plain = Catalog.parse("""{"apps":[{"id":"x","package":"p","apk":"https://a/b.apk"}]}""").single()
        assertEquals(false, plain.essential)
    }
}
