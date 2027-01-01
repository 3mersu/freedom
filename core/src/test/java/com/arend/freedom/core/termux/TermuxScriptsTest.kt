package com.arend.freedom.core.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxScriptsTest {
    @Test fun buildsAPackageCheck() {
        assertEquals("command -v 'nmap' >/dev/null 2>&1 && echo ok", Termux.Scripts.has("nmap"))
    }

    @Test fun buildsANonInteractiveInstall() {
        val script = Termux.Scripts.install("nmap")
        assertTrue(script.contains("pkg install -y 'nmap'"))
        assertTrue(script.contains("DEBIAN_FRONTEND=noninteractive"))
    }

    @Test fun quotesArgumentsSafely() {
        // A package name with a quote cannot break out of the single quotes.
        assertTrue(Termux.Scripts.has("a'b").contains("""'a'\''b'"""))
    }
}
