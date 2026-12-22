package com.arend.freedom.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopTest {
    private val base = Desktop().add("a", 8).add("b", 8).add("c", 8)

    @Test fun addFillsFirstFreeCellOnce() {
        assertEquals(listOf(0, 1, 2), base.items.map { it.cell })
        assertEquals(base, base.add("a", 8))
        assertEquals(base, base.add("z", 3)) // full
    }

    @Test fun moveToEmptyCell() {
        val d = base.drop(0, 5, "F")
        assertNull(d.at(0))
        assertEquals(DesktopItem.App("a", 5), d.at(5))
    }

    @Test fun appOnAppMakesFolderAndAppOnFolderJoinsIt() {
        val d = base.drop(1, 0, "Folder").drop(2, 0, "Folder")
        val folder = d.at(0) as DesktopItem.Folder
        assertEquals(listOf("a", "b", "c"), folder.pkgs)
        assertEquals(1, d.items.size)
    }

    @Test fun folderShrinksBackToApp() {
        val d = base.drop(1, 0, "F").removeFromFolder(0, "a")
        assertEquals(DesktopItem.App("b", 0), d.at(0))
    }

    @Test fun folderOnAppSwaps() {
        val d = base.drop(1, 0, "F").drop(0, 2, "F")
        assertTrue(d.at(2) is DesktopItem.Folder)
        assertEquals(DesktopItem.App("c", 0), d.at(0))
    }

    @Test fun pruneAndPins() {
        val d = base.drop(1, 0, "F").pin("c").pin("x").prune(setOf("a", "c"))
        assertEquals(DesktopItem.App("a", 0), d.at(0))
        assertEquals(listOf("c"), d.pinned)
    }

    @Test fun webAppsArePinnedSeparately() {
        val wiki = "tool.webapp|wikipedia"
        val git = "tool.webapp|freedom"
        val d = Desktop().pin("tool.webapp").pin(wiki).pin(git).unpin(git)
        assertEquals(listOf("tool.webapp", wiki), Desktop.parse(d.toJson())?.pinned)
        assertEquals(listOf("tool.webapp"), d.prune(setOf("tool.webapp", git)).pinned)
    }

    @Test fun jsonRoundTrip() {
        val d = base.drop(1, 0, "Tools").pin("c")
        assertEquals(d, Desktop.parse(d.toJson()))
        assertNull(Desktop.parse("{broken"))
    }

    @Test fun widgetsToggleReorderAndSurviveJson() {
        val d = base.toggleWidget("clock").toggleWidget("note").toggleWidget("bogus").toggleWidget("system")
        assertEquals(listOf("clock", "note", "system"), d.widgets)
        assertEquals(listOf("note", "system", "clock"), d.moveWidgetUp("clock").widgets)
        assertEquals(listOf("note", "clock", "system"), d.moveWidgetUp("note").widgets)
        assertEquals(listOf("clock", "system"), d.toggleWidget("note").widgets)
        assertEquals(d, Desktop.parse(d.toJson()))
        assertEquals(d.widgets, d.prune(setOf("a")).widgets)
    }

    @Test fun filesFollowTheDesktopFolder() {
        val d = base.syncFiles(listOf("Docs", "a.txt"))
        assertEquals(DesktopItem.Entry("Docs", 3), d.at(3))
        assertEquals(DesktopItem.Entry("a.txt", 4), d.at(4))
        assertEquals(d, d.syncFiles(listOf("a.txt", "Docs")))
        assertEquals(d, Desktop.parse(d.toJson()))
        assertEquals(d.at(3), d.prune(setOf("a")).at(3)) // not an app: uninstalls do not touch it
        val gone = d.syncFiles(listOf("a.txt", "new"))
        assertEquals(DesktopItem.Entry("new", 3), gone.at(3))
        assertEquals(DesktopItem.Entry("a.txt", 4), gone.at(4))
        assertEquals(DesktopItem.Entry("b.txt", 4), d.renameEntry("a.txt", "b.txt").at(4))
    }

    @Test fun fileOnAppSwapsAndNeverMakesAnAppFolder() {
        val d = base.syncFiles(listOf("a.txt")).drop(3, 0, "F")
        assertEquals(DesktopItem.Entry("a.txt", 0), d.at(0))
        assertEquals(DesktopItem.App("a", 3), d.at(3))
        assertEquals(DesktopItem.Entry("a.txt", 3), d.drop(3, 0, "F").at(3))
    }

    @Test fun hugeFoldersAreCapped() {
        val d = Desktop().syncFiles((1..500).map { "f$it" })
        assertEquals(Desktop.MAX_ENTRIES, d.items.size)
        assertEquals(d, d.syncFiles((1..500).map { "f$it" }))
    }
}
