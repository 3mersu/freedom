package com.arend.freedom.launcher

import org.json.JSONArray
import org.json.JSONObject

/** Something placed on the desktop grid, at a cell index (row * columns + column). */
sealed interface DesktopItem {
    val cell: Int

    data class App(val pkg: String, override val cell: Int) : DesktopItem
    data class Folder(val name: String, val pkgs: List<String>, override val cell: Int) : DesktopItem

    /** A real file or folder inside Freedom/Desktop, by name. */
    data class Entry(val name: String, override val cell: Int) : DesktopItem
}

/**
 * The desktop layout and the apps pinned to the taskbar. Immutable: every change returns a
 * new copy, which the launcher saves to Freedom/config/desktop.json. No Android dependency.
 */
data class Desktop(
    val items: List<DesktopItem> = emptyList(),
    val pinned: List<String> = emptyList(),
    val widgets: List<String> = emptyList(),
) {

    /** Turns a desktop widget on (added at the bottom) or off. Unknown ids are ignored. */
    fun toggleWidget(id: String): Desktop = when {
        id in widgets -> copy(widgets = widgets - id)
        id in WIDGETS -> copy(widgets = widgets + id)
        else -> this
    }

    /** Moves a widget one place up; the first one wraps to the bottom. */
    fun moveWidgetUp(id: String): Desktop {
        val i = widgets.indexOf(id)
        if (i < 0 || widgets.size < 2) return this
        val list = widgets.toMutableList()
        list.removeAt(i)
        if (i == 0) list.add(id) else list.add(i - 1, id)
        return copy(widgets = list)
    }

    fun at(cell: Int): DesktopItem? = items.firstOrNull { it.cell == cell }

    fun contains(pkg: String): Boolean = items.any {
        when (it) {
            is DesktopItem.App -> it.pkg == pkg
            is DesktopItem.Folder -> pkg in it.pkgs
            is DesktopItem.Entry -> false
        }
    }

    fun firstFree(capacity: Int): Int? = (0 until capacity).firstOrNull { at(it) == null }

    /** Adds an app shortcut in the first free cell. Unchanged if it is already there or the grid is full. */
    fun add(pkg: String, capacity: Int): Desktop {
        if (contains(pkg)) return this
        val cell = firstFree(capacity) ?: return this
        return copy(items = items + DesktopItem.App(pkg, cell))
    }

    /**
     * Drops the item at [from] on [to]:
     * empty cell → moves there; app on app → new folder; app on folder → into the folder;
     * anything else → the two swap places.
     */
    fun drop(from: Int, to: Int, newFolderName: String): Desktop {
        if (from == to) return this
        val moving = at(from) ?: return this
        val target = at(to)
        val rest = items.filter { it.cell != from && it.cell != to }
        return when {
            target == null -> copy(items = rest + moving.moveTo(to))
            moving is DesktopItem.App && target is DesktopItem.App ->
                copy(items = rest + DesktopItem.Folder(newFolderName, listOf(target.pkg, moving.pkg), to))
            moving is DesktopItem.App && target is DesktopItem.Folder ->
                copy(items = rest + target.copy(pkgs = (target.pkgs + moving.pkg).distinct()))
            else -> copy(items = rest + moving.moveTo(to) + target.moveTo(from))
        }
    }

    /**
     * Matches the desktop to the [names] now in Freedom/Desktop: files that are gone leave the
     * grid, new ones take the first free cells (the grid scrolls, so there is always room).
     */
    fun syncFiles(names: List<String>): Desktop {
        val present = names.toSet()
        val kept = items.filter { it !is DesktopItem.Entry || it.name in present }
        val placed = kept.filterIsInstance<DesktopItem.Entry>().map { it.name }.toSet()
        val used = kept.map { it.cell }.toMutableSet()
        var cell = 0
        val added = names.distinct().filter { it !in placed }.take((MAX_ENTRIES - placed.size).coerceAtLeast(0)).map { name ->
            while (!used.add(cell)) cell++
            DesktopItem.Entry(name, cell)
        }
        return copy(items = kept + added)
    }

    /** Keeps a renamed file in the same cell. */
    fun renameEntry(old: String, new: String): Desktop =
        copy(items = items.map { if (it is DesktopItem.Entry && it.name == old) it.copy(name = new) else it })

    fun removeAt(cell: Int): Desktop = copy(items = items.filter { it.cell != cell })

    fun renameFolder(cell: Int, name: String): Desktop =
        copy(items = items.map { if (it.cell == cell && it is DesktopItem.Folder) it.copy(name = name) else it })

    /** Takes an app out of a folder; a folder left with one app turns back into that app. */
    fun removeFromFolder(cell: Int, pkg: String): Desktop = copy(
        items = items.map { item ->
            if (item.cell != cell || item !is DesktopItem.Folder) item
            else {
                val left = item.pkgs - pkg
                if (left.size == 1) DesktopItem.App(left[0], cell) else item.copy(pkgs = left)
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
                        1 -> DesktopItem.App(left[0], item.cell)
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
                is DesktopItem.App -> JSONObject().put("type", "app").put("pkg", item.pkg).put("cell", item.cell)
                is DesktopItem.Folder -> JSONObject().put("type", "folder").put("name", item.name)
                    .put("pkgs", JSONArray(item.pkgs)).put("cell", item.cell)
                is DesktopItem.Entry -> JSONObject().put("type", "file").put("name", item.name).put("cell", item.cell)
            }
        }))
        .put("pinned", JSONArray(pinned))
        .put("widgets", JSONArray(widgets))
        .toString(2)

    companion object {
        const val CONFIG_KEY = "desktop.json"

        /** Desktop widgets, in the order the picker lists them. */
        val WIDGETS = listOf("clock", "calendar", "weather", "system", "note")

        /** Most files drawn on the desktop; the rest stay in the folder, reachable in Files. */
        const val MAX_ENTRIES = 120

        /** Parses a saved desktop; returns null when there is none or it is unreadable. */
        fun parse(json: String?): Desktop? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(json)
                val arr = root.optJSONArray("items") ?: JSONArray()
                val seen = mutableSetOf<Int>()
                val items = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.getJSONObject(i)
                    val cell = o.optInt("cell", -1)
                    if (cell < 0 || !seen.add(cell)) return@mapNotNull null
                    when (o.optString("type")) {
                        "app" -> DesktopItem.App(o.getString("pkg"), cell)
                        "folder" -> {
                            val p = o.optJSONArray("pkgs") ?: JSONArray()
                            DesktopItem.Folder(o.optString("name", "Folder"), (0 until p.length()).map { p.getString(it) }, cell)
                        }
                        "file" -> DesktopItem.Entry(o.getString("name"), cell)
                        else -> null
                    }
                }
                val pins = root.optJSONArray("pinned") ?: JSONArray()
                val w = root.optJSONArray("widgets") ?: JSONArray()
                Desktop(
                    items,
                    (0 until pins.length()).map { pins.getString(it) },
                    (0 until w.length()).map { w.getString(it) }.filter { it in WIDGETS }.distinct(),
                )
            }.getOrNull()
        }
    }
}

private fun DesktopItem.moveTo(cell: Int): DesktopItem = when (this) {
    is DesktopItem.App -> copy(cell = cell)
    is DesktopItem.Folder -> copy(cell = cell)
    is DesktopItem.Entry -> copy(cell = cell)
}
