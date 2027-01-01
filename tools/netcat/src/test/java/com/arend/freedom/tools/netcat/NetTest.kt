package com.arend.freedom.tools.netcat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetTest {
    @Test fun parsesValidPorts() {
        assertEquals(3333, Net.parsePort("3333"))
        assertEquals(1, Net.parsePort("1"))
        assertEquals(65535, Net.parsePort("65535"))
        assertEquals(80, Net.parsePort("  80 "))
    }

    @Test fun rejectsInvalidPorts() {
        assertNull(Net.parsePort(""))
        assertNull(Net.parsePort("0"))
        assertNull(Net.parsePort("65536"))
        assertNull(Net.parsePort("-1"))
        assertNull(Net.parsePort("80a"))
        assertNull(Net.parsePort("http"))
    }

    @Test fun flagsPrivilegedPorts() {
        assertTrue(Net.isPrivileged(80))
        assertTrue(Net.isPrivileged(1023))
        assertFalse(Net.isPrivileged(1024))
        assertFalse(Net.isPrivileged(3333))
    }

    @Test fun cleansHost() {
        assertEquals("example.com", Net.cleanHost(" example.com "))
        assertEquals("example.com", Net.cleanHost("http://example.com/path"))
        assertEquals("example.com", Net.cleanHost("https://example.com"))
        assertEquals("10.10.0.5", Net.cleanHost("10.10.0.5/"))
        // IPv6 colons are left untouched.
        assertEquals("fe80::1", Net.cleanHost("fe80::1"))
    }

    @Test fun lineEndingsAppendTheRightSuffix() {
        assertEquals("\n", LineEnding.LF.suffix)
        assertEquals("\r\n", LineEnding.CRLF.suffix)
        assertEquals("", LineEnding.NONE.suffix)
    }
}
