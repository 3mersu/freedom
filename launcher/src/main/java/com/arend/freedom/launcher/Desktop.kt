package com.arend.freedom.launcher

import org.json.JSONArray
import org.json.JSONObject

/** Something placed on a desktop page, at a cell index (row * columns + column) of its grid. */
sealed interface DesktopItem {
    val cell: Int

    /** 0 = the first page. */
    val page: Int

    data class App(val pkg: String, override val cell: Int, override val page: Int = 0) : DesktopItem
    data class Folder(val name: String, val pkgs: List<String>, override val cell: Int, override val page: Int = 0) : DesktopItem

    /** A real file or folder inside Freedom/Desktop, by name. */
    data class Entry(val name: String, override val cell: Int, override val page: Int = 0) : DesktopItem
}

/**
 * The layout of the desktop pages and the apps pinned to the taskbar. Immutable: every change returns a
 * new copy, which the launcher saves to Freedom/config/desktop.json. No Android dependency.
 */
data class Desktop(
    val items: List<DesktopItem> = emptyList(),
    val pinned: List<String> = emptyList(),
    /** The widgets of each page, always [PAGES] lists. */
    val widgets: List<List<String>> = NO_WIDGETS,
) {

    /** Turns a widget of a page on (added at the bottom) or off. Unknown ids are ignored. */
    fun toggleWidget(id: String, page: Int = 0): Desktop = when {
        id in widgets[page] -> withWidgets(page, widgets[page] - id)
        id in WIDGETS -> withWidgets(page, widgets[page] + id)
        else -> this
    }

    /** Moves a widget one place up; the first one wraps to the bottom. */
    fun moveWidgetUp(id: String, page: Int = 0): Desktop {
        val i = widgets[page].indexOf(id)
        if (i < 0 || widgets[page].size < 2) return this
        val list = widgets[page].toMutableList()
        list.removeAt(i)
        if (i == 0) list.add(id) else list.add(i - 1, id)
        return withWidgets(page, list)
    }

    /** Sends a widget to the bottom of another page. If that page already has it, only one stays. */
    fun moveWidget(id: String, from: Int, to: Int): Desktop {
        if (from == to || id !in widgets[from]) return this
        return withWidgets(from, widgets[from] - id).withWidgets(to, widgets[to] - id + id)
    }

    private fun withWidgets(page: Int, ids: List<String>): Desktop =
        copy(widgets = widgets.mapIndexed { i, old -> if (i == page) ids else old })

    fun at(cell: Int, page: Int = 0): DesktopItem? = items.firstOrNull { it.isAt(cell, page) }

    fun contains(pkg: String): Boolean = items.any {
        when (it) {
            is DesktopItem.App -> it.pkg == pkg
            is DesktopItem.Folder -> pkg in it.pkgs
            is DesktopItem.Entry -> false
        }
    }

    fun firstFree(capacity: Int, page: Int = 0): Int? = (0 until capacity).firstOrNull { at(it, page) == null }

    /**
     * Adds an app shortcut in the first free cell of a page. Unchanged if it is already on the
     * desktop (any page) or the page is full.
     */
    fun add(pkg: String, capacity: Int, page: Int = 0): Desktop {
        if (contains(pkg)) return this
        val cell = firstFree(capacity, page) ?: return this
        return copy(items = items + DesktopItem.App(pkg, cell, page))
    }

    /**
     * Drops the item at [from] on [to], which may be on another page:
     * empty cell → moves there; app on app → new folder; app on folder → into the folder;
     * anything else → the two swap places.
     */
    fun drop(from: Int, to: Int, newFolderName: String, fromPage: Int = 0, toPage: Int = fromPage): Desktop {
        if (from == to && fromPage == toPage) return this
        val moving = at(from, fromPage) ?: return this
        val target = at(to, toPage)
        val rest = items.filter { it != moving && it != target }
        return when {
            target == null -> copy(items = rest + moving.moveTo(to, toPage))
            moving is DesktopItem.App && target is DesktopItem.App ->
                copy(items = rest + DesktopItem.Folder(newFolderName, listOf(target.pkg, moving.pkg), to, toPage))
            moving is DesktopItem.App && target is DesktopItem.Folder ->
                copy(items = rest + target.copy(pkgs = (target.pkgs + moving.pkg).distinct()))
            else -> copy(items = rest + moving.moveTo(to, toPage) + target.moveTo(from, fromPage))
        }
    }

    /**
     * Matches the desktop to the [names] now in Freedom/Desktop: files that are gone leave the
     * grid, new ones take the first free cells of [page] (it scrolls, so there is always room).
     */
    fun syncFiles(names: List<String>, page: Int = 0): Desktop {
        val present = names.toSet()
        val kept = items.filter { it !is DesktopItem.Entry || it.name in present }
        val placed = kept.filterIsInstance<DesktopItem.Entry>().map { it.name }.toSet()
        val used = kept.filter { it.page == page }.map { it.cell }.toMutableSet()
        var cell = 0
        val added = names.distinct().filter { it !in placed }.take((MAX_ENTRIES - placed.size).coerceAtLeast(0)).map { name ->
            while (!used.add(cell)) cell++
            DesktopItem.Entry(name, cell, page)
        }
        return copy(items = kept + added)
    }

    /** Keeps a renamed file in the same cell. */
    fun renameEntry(old: String, new: String): Desktop =
        copy(items = items.map { if (it is DesktopItem.Entry && it.name == old) it.copy(name = new) else it })

    fun removeAt(cell: Int, page: Int = 0): Desktop = copy(items = items.filter { !it.isAt(cell, page) })

    fun renameFolder(cell: Int, name: String, page: Int = 0): Desktop =
        copy(items = items.map { if (it.isAt(cell, page) && it is DesktopItem.Folder) it.copy(name = name) else it })

    /** Takes an app out of a folder; a folder left with one app turns back into that app. */
    fun removeFromFolder(cell: Int, pkg: String, page: Int = 0): Desktop = copy(
        items = items.map { item ->
            if (!item.isAt(cell, page) || item !is DesktopItem.Folder) item
            else {
                val left = item.pkgs - pkg
                if (left.size == 1) DesktopItem.App(left[0], cell, page) else item.copy(pkgs = left)
            }
        }.filter { it !is DesktopItem.Folder || it.pkgs.isNotEmpty() },
    )

    fun pin(pkg: String): Desktop = if (pkg in pinned) this else copy(pinned = pinned + pkg)
    fun unpin(pkg: String): Desktop = copy(pinned = pinned - pkg)

    /** Drops apps that are no longer installed (folders shrink; a one-app folder becomes that app). */
    fun prune(installed: Set<String>): Desktop {
        val cleaned = items.mapNotNull { item ->
            when (item) {
                is DesktopItem.App -> item.takeIf { it.pkg in installed }
                is DesktopItem.Entry -> item
                is DesktopItem.Folder -> {
                    val left = item.pkgs.filter { it in installed }
                    when (left.size) {
                        0 -> null
                        1 -> DesktopItem.App(left[0], item.cell, item.page)
                        else -> item.copy(pkgs = left)
                    }
                }
            }
        }
        return Desktop(cleaned, pinned.filter { it in installed }, widgets)
    }

    fun toJson(): String = JSONObject()
        .put("items", JSONArray(items.map { item ->
            when (item) {
                is DesktopItem.App -> JSONObject().put("type", "app").put("pkg", item.pkg)
                is DesktopItem.Folder -> JSONObject().put("type", "folder").put("name", item.name)
                    .put("pkgs", JSONArray(item.pkgs))
                is DesktopItem.Entry -> JSONObject().put("type", "file").put("name", item.name)
            }.put("cell", item.cell).put("page", item.page)
        }))
        .put("pinned", JSONArray(pinned))
        .put("widgets", JSONArray(widgets.map { JSONArray(it) }))
        .toString(2)

    companion object {
        const val CONFIG_KEY = "desktop.json"

        /** How many pages the desktop has. */
        const val PAGES = 3

        private val NO_WIDGETS = List(PAGES) { emptyList<String>() }

        /** Desktop widgets, in the order the picker lists them. */
        val WIDGETS = listOf("clock", "calendar", "weather", "system", "note")

        /** Most files drawn on the desktop; the rest stay in the folder, reachable in Files. */
        const val MAX_ENTRIES = 120

        /**
         * Parses a saved desktop; returns null when there is none or it is unreadable. Files from
         * before the pages have no "page" and one flat widget list: all of it is the first page.
         */
        fun parse(json: String?): Desktop? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(json)
                val arr = root.optJSONArray("items") ?: JSONArray()
                val seen = mutableSetOf<Pair<Int, Int>>()
                val items = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.getJSONObject(i)
                    val cell = o.optInt("cell", -1)
                    val page = o.optInt("page", 0).coerceIn(0, PAGES - 1)
                    if (cell < 0 || !seen.add(page to cell)) return@mapNotNull null
                    when (o.optString("type")) {
                        "app" -> DesktopItem.App(o.getString("pkg"), cell, page)
                        "folder" -> {
                            val p = o.optJSONArray("pkgs") ?: JSONArray()
                            DesktopItem.Folder(o.optString("name", "Folder"), (0 until p.length()).map { p.getString(it) }, cell, page)
                        }
                        "file" -> DesktopItem.Entry(o.getString("name"), cell, page)
                        else -> null
                    }
                }
                val pins = root.optJSONArray("pinned") ?: JSONArray()
                val w = root.optJSONArray("widgets") ?: JSONArray()
                Desktop(
                    items,
                    (0 until pins.length()).map { pins.getString(it) },
                    if (w.optJSONArray(0) == null) listOf(widgetIds(w)) + NO_WIDGETS.drop(1)
                    else List(PAGES) { widgetIds(w.optJSONArray(it)) },
                )
            }.getOrNull()
        }

        private fun widgetIds(a: JSONArray?): List<String> =
            (0 until (a?.length() ?: 0)).map { a!!.optString(it) }.filter { it in WIDGETS }.distinct()
    }
}

private fun DesktopItem.isAt(cell: Int, page: Int) = this.cell == cell && this.page == page

private fun DesktopItem.moveTo(cell: Int, page: Int): DesktopItem = when (this) {
    is DesktopItem.App -> copy(cell = cell, page = page)
    is DesktopItem.Folder -> copy(cell = cell, page = page)
    is DesktopItem.Entry -> copy(cell = cell, page = page)
}
