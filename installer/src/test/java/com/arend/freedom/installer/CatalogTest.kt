package com.arend.freedom.installer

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
    fun namesFallBackToEnglish() {
        val app = Catalog.parse(
            """{"apps":[{"id":"x","package":"p","name":{"en":"Tool"},"apk":"https://a/b.apk"}]}""",
        ).single()
        assertEquals("Tool", app.name("pt"))
        assertEquals(false, app.required)
        assertEquals("", app.description("pt"))
    }
}
