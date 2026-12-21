package com.arend.freedom.updater

import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.FreedomCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTest {
    private fun app(id: String, name: String, category: String, description: String = "", essential: Boolean = false, source: String? = null) =
        CatalogApp(id, "com.example.$id", mapOf("en" to name), mapOf("en" to description), category, false, "https://a/$id.apk", 1, essential, source)

    private val apps = listOf(
        app("scan", "Antivírus", "system", "Finds malware"),
        app("web", "Web Audit", "web"),
        app("editor", "Editor", "utilities", source = "Ana's tools"),
        app("zip", "arquivos", "utilities"),
        app("odd", "Odd", "not-a-category"),
    )

    private fun ids(query: String = "", category: FreedomCategory? = null) =
        Store.sections(apps, query, category, "en").map { s -> s.category to s.apps.map { it.id } }

    @Test fun groupsByCategoryInMenuOrder() {
        assertEquals(
            listOf(
                FreedomCategory.WEB to listOf("web"),
                FreedomCategory.UTILITIES to listOf("zip", "editor"),
                FreedomCategory.SYSTEM to listOf("scan"),
                FreedomCategory.OTHER to listOf("odd"),
            ),
            ids(),
        )
        assertEquals(ids().map { it.first }, Store.categories(apps))
    }

    @Test fun filtersByCategory() =
        assertEquals(listOf(FreedomCategory.UTILITIES to listOf("zip", "editor")), ids(category = FreedomCategory.UTILITIES))

    @Test fun searchIgnoresCaseAndAccentsAndNeedsEveryWord() {
        assertEquals(listOf(FreedomCategory.SYSTEM to listOf("scan")), ids("ANTIVIRUS  malware"))
        assertEquals(listOf(FreedomCategory.UTILITIES to listOf("editor")), ids("ana"))
        assertTrue(ids("editor malware").isEmpty())
    }

    @Test fun systemAppsCannotBeUninstalled() {
        val own = "com.arend.freedom.updater"
        assertTrue(Store.isSystem("com.arend.freedom.launcher", null, own)) // even offline
        assertTrue(Store.isSystem(own, null, own))
        assertTrue(Store.isSystem("x", app("x", "X", "system", essential = true), own))
        assertFalse(Store.isSystem("com.example.web", apps[1], own))
        assertFalse(Store.isSystem("io.gone.app", null, own))
    }

    @Test fun ownUpdateGoesLast() =
        assertEquals(listOf("web", "editor", "scan"), Store.updateOrder(listOf(apps[0], apps[1], apps[2]), "com.example.scan").map { it.id })
}
