package com.arend.freedom.updater

import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.FreedomCategory
import com.arend.freedom.core.FreedomContract
import java.text.Normalizer

/** The store's rules, kept free of Android classes so they can be unit tested. */
object Store {
    class Section(val category: FreedomCategory, val apps: List<CatalogApp>)

    private val marks = Regex("\\p{Mn}+")

    private fun fold(s: String) = marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

    /** Categories that have at least one app, in the order of the Freedom menu. */
    fun categories(apps: List<CatalogApp>): List<FreedomCategory> =
        apps.map { FreedomCategory.fromId(it.category) }.distinct().sorted()

    /**
     * Apps grouped by category and sorted by name. Every word of [query] must appear in the
     * name, description or source; upper case and accents are ignored.
     */
    fun sections(apps: List<CatalogApp>, query: String, category: FreedomCategory?, lang: String): List<Section> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        return apps
            .filter { app ->
                val text = fold("${app.name(lang)} ${app.description(lang)} ${app.source.orEmpty()}")
                words.all { it in text }
            }
            .groupBy { FreedomCategory.fromId(it.category) }
            .filterKeys { category == null || it == category }
            .toSortedMap()
            .map { (cat, list) -> Section(cat, list.sortedBy { fold(it.name(lang)) }) }
    }

    /** Apps the system can't run without, so the store doesn't offer to uninstall them. */
    fun isSystem(packageName: String, app: CatalogApp?, ownPackage: String): Boolean =
        app?.required == true || app?.essential == true ||
            packageName == FreedomContract.PKG_LAUNCHER ||
            packageName == FreedomContract.PKG_SETTINGS ||
            packageName == ownPackage

    /** Android closes the store when it updates itself, so its own update goes last. */
    fun updateOrder(apps: List<CatalogApp>, ownPackage: String): List<CatalogApp> =
        apps.sortedBy { it.packageName == ownPackage }
}
