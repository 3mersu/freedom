package com.arend.freedom.tools.hash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HashesTest {
    @Test fun knownValues() {
        val r = Hashes.ofText("abc")
        assertEquals("900150983cd24fb0d6963f7d28e17f72", r["MD5"])
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", r["SHA-1"])
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", r["SHA-256"])
    }

    @Test fun compare() {
        val r = Hashes.ofText("abc")
        assertEquals("MD5", Hashes.matching(r, " 900150983CD24FB0D6963F7D28E17F72 "))
        assertNull(Hashes.matching(r, "deadbeef"))
    }
}
