package com.arend.freedom.tools.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class TextOpsTest {
    @Test fun lines() {
        assertEquals(1, TextOps.lineCount(""))
        assertEquals(3, TextOps.lineCount("a\nb\nc"))
    }

    @Test fun findWrapsAndIgnoresCase() {
        val t = "Freedom free FREE"
        assertEquals(0, TextOps.findNext(t, "free", 0))
        assertEquals(8, TextOps.findNext(t, "free", 1))
        assertEquals(13, TextOps.findNext(t, "free", 9))
        assertEquals(0, TextOps.findNext(t, "free", 14))
        assertEquals(-1, TextOps.findNext(t, "xyz", 0))
    }

    @Test fun names() {
        assertEquals("a.txt", TextOps.displayName("primary:Freedom/home/a.txt"))
        assertEquals("b.md", TextOps.displayName("b.md"))
    }
}
