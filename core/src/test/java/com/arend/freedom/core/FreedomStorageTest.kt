package com.arend.freedom.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreedomStorageTest {
    @Test fun configKeysCannotEscapeTheFolder() {
        assertTrue(FreedomStorage.isSafeName("theme"))
        assertTrue(FreedomStorage.isSafeName("webapps.json"))
        assertTrue(FreedomStorage.isSafeName("extra_apps"))
        assertFalse(FreedomStorage.isSafeName("../secret"))
        assertFalse(FreedomStorage.isSafeName(".."))
        assertFalse(FreedomStorage.isSafeName("a/b"))
        assertFalse(FreedomStorage.isSafeName(""))
    }
}
