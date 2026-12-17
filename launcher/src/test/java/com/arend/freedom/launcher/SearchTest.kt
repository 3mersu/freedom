package com.arend.freedom.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SearchTest {
    @Test fun scoresIgnoreCaseAndAccents() {
        assertEquals(3, Search.score("conf", "Configurações"))
        assertEquals(3, Search.score("configuracoes", "Configurações"))
        assertEquals(2, Search.score("par", "Papel de parede"))
        assertEquals(1, Search.score("ede", "Papel de parede"))
        assertNull(Search.score("xyz", "Terminal"))
        assertNull(Search.score("  ", "Terminal"))
    }

    @Test fun keywordsCountLessThanLabel() {
        assertEquals(2, Search.scoreAny("wall", "Papel de parede", listOf("wallpaper")))
        assertEquals(3, Search.scoreAny("pap", "Papel de parede", listOf("wallpaper")))
    }

    @Test fun findsFilesBestFirstSkippingHidden() {
        val root = Files.createTempDirectory("search").toFile()
        File(root, "notes").mkdirs()
        File(root, "notes/todo.txt").writeText("x")
        File(root, "notes/old-todo.md").writeText("x")
        File(root, ".hidden").mkdirs()
        File(root, ".hidden/todo.txt").writeText("x")
        val found = Search.findFiles(listOf(root), "todo")
        assertEquals(listOf("todo.txt", "old-todo.md"), found.map { it.name })
        assertTrue(Search.findFiles(listOf(root), "t").isEmpty())
        assertTrue(Search.isText(found[0]))
    }
}
