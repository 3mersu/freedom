package com.arend.freedom.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShellTest {
    private lateinit var home: File
    private lateinit var shell: Shell
    private var exited = false
    private var edited: String? = null
    private var termuxRan: Pair<String, Boolean>? = null
    private var simPwd = "/data/data/com.termux/files/home"

    @Before
    fun setUp() {
        home = Files.createTempDirectory("freedom-home").toFile().canonicalFile
        shell = Shell(home, object : ShellHost {
            override fun listApps() = listOf("Terminal")
            override fun openApp(name: String) = if (name == "terminal") "Terminal" else null
            override fun themes() = listOf("eagle", "ember")
            override fun activeTheme() = "eagle"
            override fun setTheme(name: String) = name in themes()
            override fun exit() { exited = true }
            override fun clear() {}
            override fun edit(path: String): Boolean { edited = path; return true }
            override fun termuxInstalled() = true
            override fun termux(script: String, session: Boolean): List<Line> {
                termuxRan = script to session
                val base = listOf(Line("ok"))
                // Simulate Termux echoing its working directory back for the shell-mode marker.
                return if (script.contains("__FDPWD__")) base + Line("__FDPWD__$simPwd") else base
            }
        })
    }

    private fun out(cmd: String) = shell.run(cmd).map { it.text }

    @Test fun pwdStartsAtHome() = assertEquals(listOf(home.path), out("pwd"))

    @Test fun mkdirCdAndBack() {
        out("mkdir -p a/b")
        out("cd a/b")
        assertEquals("~/a/b", shell.promptPath())
        out("cd ..")
        assertEquals("~/a", shell.promptPath())
        out("cd -")
        assertEquals("~/a/b", shell.promptPath())
        out("cd ~")
        assertEquals("~", shell.promptPath())
    }

    @Test fun lsHidesDotFilesUnlessLa() {
        out("touch visible .hidden")
        assertEquals(listOf("visible"), out("ls"))
        assertTrue(out("la").containsAll(listOf(".", "..", ".hidden", "visible")))
    }

    @Test fun echoRedirectAndCat() {
        out("echo hello world > f.txt")
        out("echo second >> f.txt")
        assertEquals(listOf("hello world", "second"), out("cat f.txt"))
    }

    @Test fun rmNeedsRecursiveForDirs() {
        out("mkdir d")
        assertTrue(out("rm d").first().contains("Is a directory"))
        assertTrue(out("rm -r d").isEmpty())
        assertFalse(File(home, "d").exists())
    }

    @Test fun rmRefusesHome() = assertTrue(out("rm -rf ~").first().contains("refusing"))

    @Test fun cpAndMv() {
        out("echo x > a.txt")
        out("cp a.txt b.txt")
        out("mv b.txt c.txt")
        assertEquals(listOf("a.txt", "c.txt"), out("ls"))
    }

    @Test fun quotesAreOneArgument() {
        out("mkdir \"my folder\"")
        assertTrue(File(home, "my folder").isDirectory)
    }

    @Test fun unknownCommand() = assertTrue(out("foo").first().contains("command not found"))

    @Test fun exitCallsHost() { out("exit"); assertTrue(exited) }

    @Test fun openAndTheme() {
        assertEquals(listOf("opening Terminal…"), out("open terminal"))
        assertEquals(listOf("* eagle", "  ember"), out("theme"))
        assertTrue(out("theme nope").first().contains("unknown"))
    }

    @Test fun editOpensResolvedPath() {
        out("mkdir notes")
        assertTrue(out("nano notes/todo.txt").isEmpty())
        assertEquals(File(home, "notes/todo.txt").path, edited)
        assertTrue(out("edit notes").first().contains("Is a directory"))
    }

    @Test fun termuxRunsWordsInCurrentFolder() {
        assertEquals(listOf("ok"), out("tx apt install -y python"))
        assertEquals("cd '${home.path}' 2>/dev/null; apt install -y python" to false, termuxRan)
        out("termux -t echo 'a b'")
        assertEquals("cd '${home.path}' 2>/dev/null; echo 'a b'" to true, termuxRan)
    }

    @Test fun unknownCommandSuggestsTermux() {
        assertEquals(listOf("python: command not found. Type 'help'.", "Run it in Termux with: tx python -V"), out("python -V"))
    }

    @Test fun termuxStartEntersShellMode() {
        val r = out("termux start")
        assertTrue(r.any { it.contains("freedom@termux") })
        assertEquals("termux", shell.hostname)
        assertEquals(simPwd, shell.promptPath())
    }

    @Test fun txStartAlsoEnters() {
        out("tx start")
        assertEquals("termux", shell.hostname)
    }

    @Test fun termuxModeRoutesCommandsAndTracksCwd() {
        out("termux start")
        simPwd = "/data/data/com.termux/files/home/proj"
        val r = out("ls -la")
        assertEquals(listOf("ok"), r) // the pwd marker line is stripped from the output
        assertEquals("/data/data/com.termux/files/home/proj", shell.promptPath())
        // Routed to Termux in the folder it was in before this command, non-interactive.
        assertTrue(termuxRan!!.first.startsWith("cd '/data/data/com.termux/files/home' "))
        assertFalse(termuxRan!!.second)
    }

    @Test fun termuxModeExitReturnsToAndroid() {
        out("termux start")
        val r = out("exit")
        assertTrue(r.any { it.contains("freedom@android") })
        assertEquals("android", shell.hostname)
        assertFalse(exited) // exit leaves the mode, it does not close the terminal
    }

    @Test fun termuxModeBlocksInteractivePrograms() {
        out("termux start")
        termuxRan = null
        val r = out("nano file.txt")
        assertTrue(r.first().contains("needs a real terminal"))
        assertEquals(null, termuxRan) // not routed to Termux
    }

    @Test fun termuxModeAllowsScriptsButBlocksBarePython() {
        out("termux start")
        assertTrue(out("python").first().contains("needs a real terminal"))
        termuxRan = null
        assertEquals(listOf("ok"), out("python script.py"))
        assertTrue(termuxRan!!.first.contains("python script.py"))
    }
}
