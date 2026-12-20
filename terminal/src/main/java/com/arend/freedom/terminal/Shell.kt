package com.arend.freedom.terminal

import com.arend.freedom.core.Search
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One line printed by the shell. */
data class Line(val text: String, val kind: Kind = Kind.OUT) {
    enum class Kind { OUT, ERR, CMD, DIR }
}

/** Things the shell asks its host (the Android activity) to do. */
interface ShellHost {
    fun listApps(): List<String>
    fun openApp(name: String): String?
    fun themes(): List<String>
    fun activeTheme(): String
    fun setTheme(name: String): Boolean
    fun exit()
    fun clear()
    /** Opens [path] in the Freedom editor; returns false when the editor is not installed. */
    fun edit(path: String): Boolean = false

    /** True when Termux (com.termux) is installed. */
    fun termuxInstalled(): Boolean = false
    /** Opens the Termux app; false when it could not be opened. */
    fun openTermux(): Boolean = false
    /**
     * Runs [script] with Termux's bash. With [session] it opens in a new Termux session (for
     * interactive programs) and returns at once; otherwise it runs in the background and the
     * call blocks until Termux sends the output back.
     */
    fun termux(script: String, session: Boolean): List<Line> = listOf(Line("termux: not available", Line.Kind.ERR))
}

/**
 * Freedom's built-in shell. Pure Kotlin, no Android dependency, so it can be unit-tested.
 * Paths are real files: by default the home (~) is Freedom/home in internal storage.
 */
class Shell(
    val home: File,
    private val host: ShellHost,
    val user: String = "freedom",
    private val baseHostname: String = "android",
) {
    var cwd: File = home
        private set
    private var previous: File = home
    val history = mutableListOf<String>()

    /** When on, every typed line is sent to Termux and the prompt shows freedom@termux. */
    private var termuxMode = false
    /** The working directory inside Termux, tracked between commands so `cd` sticks. */
    private var termuxCwd = "~"

    /** Hostname shown in the prompt: "termux" while in Termux shell mode, else the base. */
    val hostname: String get() = if (termuxMode) "termux" else baseHostname

    private val commands: Map<String, (List<String>) -> List<Line>> = mapOf(
        "help" to ::help,
        "pwd" to { _ -> listOf(Line(cwd.path)) },
        "cd" to ::cd,
        "ls" to { a -> ls(a) },
        "l" to { a -> ls(listOf("-C") + a) },
        "la" to { a -> ls(listOf("-a") + a) },
        "ll" to { a -> ls(listOf("-la") + a) },
        "mkdir" to ::mkdir,
        "rm" to ::rm,
        "rmdir" to ::rmdir,
        "touch" to ::touch,
        "cat" to ::cat,
        "echo" to { a -> listOf(Line(a.joinToString(" "))) },
        "cp" to ::cp,
        "mv" to ::mv,
        "clear" to { _ -> host.clear(); emptyList() },
        "history" to { _ -> history.mapIndexed { i, h -> Line("%4d  %s".format(i + 1, h)) } },
        "whoami" to { _ -> listOf(Line(user)) },
        "hostname" to { _ -> listOf(Line(hostname)) },
        "uname" to ::uname,
        "date" to { _ -> listOf(Line(SimpleDateFormat("EEE MMM d HH:mm:ss yyyy", Locale.US).format(Date()))) },
        "exit" to { _ -> host.exit(); emptyList() },
        "apps" to { _ -> host.listApps().map { Line(it) } },
        "open" to ::open,
        "theme" to ::theme,
        "sh" to ::sh,
        "edit" to ::edit,
        "nano" to ::edit,
        "find" to ::find,
        "termux" to ::termux,
        "tx" to ::termux,
    )

    val commandNames: Set<String> get() = commands.keys

    /** Short form of the current directory for the prompt (~ for home). */
    fun promptPath(): String {
        if (termuxMode) return termuxCwd
        val p = cwd.path
        val h = home.path
        return when {
            p == h -> "~"
            p.startsWith("$h/") -> "~" + p.removePrefix(h)
            else -> p
        }
    }

    fun run(input: String): List<Line> {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return emptyList()
        history += trimmed
        if (termuxMode) return runInTermuxMode(trimmed)

        // Simple output redirection: cmd > file, cmd >> file
        val redirect = Regex("""^(.*?)\s*(>>|>)\s*(\S+)$""").find(trimmed)
        val (cmdLine, mode, target) =
            if (redirect != null && !trimmed.startsWith("sh ")) Triple(redirect.groupValues[1], redirect.groupValues[2], redirect.groupValues[3])
            else Triple(trimmed, null, null)

        val args = tokenize(cmdLine)
        if (args.isEmpty()) return emptyList()
        val name = args[0]
        val fn = commands[name] ?: return listOf(
            Line("$name: command not found. Type 'help'.", Line.Kind.ERR),
        ) + if (host.termuxInstalled()) listOf(Line("Run it in Termux with: tx $cmdLine", Line.Kind.DIR)) else emptyList()
        val out = try {
            fn(args.drop(1))
        } catch (e: Exception) {
            listOf(Line("$name: ${e.message ?: e.javaClass.simpleName}", Line.Kind.ERR))
        }
        if (mode != null && target != null) {
            val f = resolve(target)
            val text = out.filter { it.kind != Line.Kind.ERR }.joinToString("") { it.text + "\n" }
            if (mode == ">>") f.appendText(text) else f.writeText(text)
            return out.filter { it.kind == Line.Kind.ERR }
        }
        return out
    }

    // ---- helpers ----

    fun resolve(path: String): File {
        val expanded = when {
            path == "~" -> home.path
            path.startsWith("~/") -> home.path + path.substring(1)
            else -> path
        }
        val f = File(expanded)
        return (if (f.isAbsolute) f else File(cwd, expanded)).normalizeSafe()
    }

    private fun File.normalizeSafe(): File = runCatching { canonicalFile }.getOrElse { absoluteFile.normalize() }

    private fun err(msg: String) = Line(msg, Line.Kind.ERR)

    /** Splits a command line into words, honouring 'single' and "double" quotes and backslash escapes. */
    fun tokenize(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var hasToken = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quote != null && ch == quote -> quote = null
                quote != null -> cur.append(ch)
                ch == '\\' && i + 1 < line.length -> { cur.append(line[++i]); hasToken = true }
                ch == '"' || ch == '\'' -> { quote = ch; hasToken = true }
                ch.isWhitespace() -> {
                    if (hasToken || cur.isNotEmpty()) out += cur.toString()
                    cur.clear(); hasToken = false
                }
                else -> { cur.append(ch); hasToken = true }
            }
            i++
        }
        if (hasToken || cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun flagsAndPaths(args: List<String>): Pair<Set<Char>, List<String>> {
        val flags = mutableSetOf<Char>()
        val paths = mutableListOf<String>()
        args.forEach { a -> if (a.startsWith("-") && a.length > 1) flags += a.drop(1).toSet() else paths += a }
        return flags to paths
    }

    // ---- commands ----

    private fun help(args: List<String>): List<Line> = listOf(
        "Freedom shell — built-in commands",
        "",
        "  pwd                 print current directory",
        "  cd [dir|~|..|-]     change directory",
        "  ls [-a] [-l] [dir]  list files   (l, la, ll are shortcuts)",
        "  mkdir [-p] dir      create directory",
        "  rm [-r] [-f] path   remove files or directories",
        "  rmdir dir           remove empty directory",
        "  touch file          create empty file",
        "  cat file            show file contents",
        "  echo text [> file]  print text (> overwrite, >> append)",
        "  cp [-r] src dst     copy",
        "  mv src dst          move / rename",
        "  clear               clear the screen",
        "  history             list previous commands",
        "  whoami, hostname, uname [-a], date",
        "",
        "  apps                list Freedom apps",
        "  open <app>          open a Freedom app",
        "  theme [name]        show or change the Freedom theme",
        "  edit <file>         open a file in the Freedom editor (also: nano)",
        "  find [-n|-c|-r] txt search text in files here (-n name, -c content, -r regex)",
        "  sh <command>        run a command in Android's shell",
        "",
        "  tx <command>        run a command in Termux (also: termux)",
        "  tx -t <command>     run it in a Termux session (nano, htop, apt…)",
        "  termux start        enter the Termux shell (prompt → freedom@termux; exit to leave)",
        "  termux              open Termux     termux setup   how to connect it",
        "  exit                close the terminal",
    ).map { Line(it) }

    private fun cd(args: List<String>): List<Line> {
        val target = when (val a = args.firstOrNull()) {
            null, "~" -> home
            "-" -> previous
            else -> resolve(a)
        }
        if (!target.exists()) return listOf(err("cd: ${args.firstOrNull()}: No such file or directory"))
        if (!target.isDirectory) return listOf(err("cd: ${args.firstOrNull()}: Not a directory"))
        if (!target.canRead()) return listOf(err("cd: ${args.firstOrNull()}: Permission denied"))
        previous = cwd
        cwd = target
        return emptyList()
    }

    private fun ls(args: List<String>): List<Line> {
        val (flags, paths) = flagsAndPaths(args)
        val all = 'a' in flags
        val long = 'l' in flags
        val targets = paths.ifEmpty { listOf(".") }
        val out = mutableListOf<Line>()
        for (p in targets) {
            val dir = resolve(p)
            if (!dir.exists()) { out += err("ls: cannot access '$p': No such file or directory"); continue }
            if (targets.size > 1) out += Line("$p:")
            val entries = if (dir.isDirectory) {
                (dir.listFiles()?.toList() ?: run { out += err("ls: cannot open '$p': Permission denied"); emptyList() })
                    .filter { all || !it.name.startsWith(".") }
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            } else listOf(dir)
            if (long) {
                if (all && dir.isDirectory) {
                    out += Line(longLine(dir, "."), Line.Kind.DIR)
                    dir.parentFile?.let { out += Line(longLine(it, ".."), Line.Kind.DIR) }
                }
                entries.forEach { out += Line(longLine(it, it.name), if (it.isDirectory) Line.Kind.DIR else Line.Kind.OUT) }
            } else {
                val names = (if (all && dir.isDirectory) listOf(".", "..") else emptyList()) + entries.map { it.name }
                val dirs = entries.filter { it.isDirectory }.map { it.name }.toSet() + setOf(".", "..")
                names.forEach { out += Line(it, if (it in dirs) Line.Kind.DIR else Line.Kind.OUT) }
            }
        }
        return out
    }

    private fun longLine(f: File, name: String): String {
        val perms = (if (f.isDirectory) "d" else "-") +
            (if (f.canRead()) "r" else "-") + (if (f.canWrite()) "w" else "-") + (if (f.canExecute()) "x" else "-")
        val size = if (f.isDirectory) 4096 else f.length()
        val date = SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date(f.lastModified()))
        return "%s  %-8s %9d  %s  %s".format(perms, user, size, date, name)
    }

    private fun mkdir(args: List<String>): List<Line> {
        val (flags, paths) = flagsAndPaths(args)
        if (paths.isEmpty()) return listOf(err("mkdir: missing operand"))
        return paths.mapNotNull { p ->
            val f = resolve(p)
            when {
                f.exists() && 'p' !in flags -> err("mkdir: cannot create directory '$p': File exists")
                f.exists() -> null
                ('p' in flags && f.mkdirs()) || f.mkdir() -> null
                else -> err("mkdir: cannot create directory '$p'")
            }
        }
    }

    private fun rm(args: List<String>): List<Line> {
        val (flags, paths) = flagsAndPaths(args)
        val recursive = 'r' in flags || 'R' in flags
        val force = 'f' in flags
        if (paths.isEmpty()) return if (force) emptyList() else listOf(err("rm: missing operand"))
        return paths.mapNotNull { p ->
            val f = resolve(p)
            when {
                f == home || f.path == "/" -> err("rm: refusing to remove '$p'")
                !f.exists() -> if (force) null else err("rm: cannot remove '$p': No such file or directory")
                f.isDirectory && !recursive -> err("rm: cannot remove '$p': Is a directory")
                (if (f.isDirectory) f.deleteRecursively() else f.delete()) -> {
                    if (cwd.path.startsWith(f.path)) cwd = f.parentFile ?: home
                    null
                }
                else -> err("rm: cannot remove '$p': Permission denied")
            }
        }
    }

    private fun rmdir(args: List<String>): List<Line> = args.mapNotNull { p ->
        val f = resolve(p)
        when {
            !f.isDirectory -> err("rmdir: failed to remove '$p': Not a directory")
            !f.list().isNullOrEmpty() -> err("rmdir: failed to remove '$p': Directory not empty")
            f.delete() -> null
            else -> err("rmdir: failed to remove '$p'")
        }
    }

    private fun touch(args: List<String>): List<Line> = args.mapNotNull { p ->
        val f = resolve(p)
        if (f.exists()) { f.setLastModified(System.currentTimeMillis()); null }
        else if (runCatching { f.createNewFile() }.getOrDefault(false)) null
        else err("touch: cannot touch '$p'")
    }

    private fun cat(args: List<String>): List<Line> {
        if (args.isEmpty()) return listOf(err("cat: missing file"))
        return args.flatMap { p ->
            val f = resolve(p)
            when {
                !f.exists() -> listOf(err("cat: $p: No such file or directory"))
                f.isDirectory -> listOf(err("cat: $p: Is a directory"))
                f.length() > 1_000_000 -> listOf(err("cat: $p: file too large (>1 MB)"))
                else -> f.readLines().map { Line(it) }
            }
        }
    }

    private fun cp(args: List<String>): List<Line> {
        val (flags, paths) = flagsAndPaths(args)
        if (paths.size != 2) return listOf(err("cp: usage: cp [-r] source dest"))
        val src = resolve(paths[0])
        var dst = resolve(paths[1])
        if (!src.exists()) return listOf(err("cp: cannot stat '${paths[0]}': No such file or directory"))
        if (dst.isDirectory) dst = File(dst, src.name)
        if (src.isDirectory) {
            if ('r' !in flags && 'R' !in flags) return listOf(err("cp: -r not specified; omitting directory '${paths[0]}'"))
            src.copyRecursively(dst, overwrite = true)
        } else src.copyTo(dst, overwrite = true)
        return emptyList()
    }

    private fun mv(args: List<String>): List<Line> {
        if (args.size != 2) return listOf(err("mv: usage: mv source dest"))
        val src = resolve(args[0])
        var dst = resolve(args[1])
        if (!src.exists()) return listOf(err("mv: cannot stat '${args[0]}': No such file or directory"))
        if (dst.isDirectory) dst = File(dst, src.name)
        if (!src.renameTo(dst)) {
            src.copyRecursively(dst, overwrite = true)
            src.deleteRecursively()
        }
        return emptyList()
    }

    private fun uname(args: List<String>): List<Line> =
        if ("-a" in args) listOf(Line("Freedom $hostname ${System.getProperty("os.version") ?: ""} ${System.getProperty("os.arch") ?: ""}".trim()))
        else listOf(Line("Freedom"))

    private fun open(args: List<String>): List<Line> {
        if (args.isEmpty()) return listOf(err("open: usage: open <app>  (see 'apps')"))
        val name = args.joinToString(" ")
        val opened = host.openApp(name) ?: return listOf(err("open: $name: app not found"))
        return listOf(Line("opening $opened…"))
    }

    private fun theme(args: List<String>): List<Line> {
        if (args.isEmpty()) {
            val active = host.activeTheme()
            return host.themes().map { Line(if (it == active) "* $it" else "  $it") }
        }
        return if (host.setTheme(args[0])) listOf(Line("theme set to ${args[0]}"))
        else listOf(err("theme: ${args[0]}: unknown theme"))
    }

    private fun edit(args: List<String>): List<Line> {
        if (args.isEmpty()) return listOf(err("edit: usage: edit <file>"))
        val f = resolve(args[0])
        if (f.isDirectory) return listOf(err("edit: ${args[0]}: Is a directory"))
        return if (host.edit(f.path)) emptyList()
        else listOf(err("edit: Freedom Editor is not installed"))
    }

    private val textExts = setOf(
        "txt", "md", "log", "csv", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "sh",
        "c", "h", "cpp", "yml", "yaml", "ini", "conf", "cfg", "properties", "toml", "sql", "lst", "env",
        "gradle", "kts", "rb", "go", "rs", "php", "ts", "tsx", "jsx", "bat", "ps1",
    )

    private fun isTextFile(f: File) =
        f.extension.lowercase() in textExts || (f.extension.isEmpty() && f.length() < 256 * 1024)

    /** Searches the current folder for text inside files (and file names), like the Localizar app. */
    private fun find(args: List<String>): List<Line> {
        var mode = Search.Mode.BOTH
        var ignoreCase = true
        var regex = false
        val rest = mutableListOf<String>()
        for (a in args) when (a) {
            "-n" -> mode = Search.Mode.NAME
            "-c" -> mode = Search.Mode.CONTENT
            "-r" -> regex = true
            "-s" -> ignoreCase = false
            else -> rest += a
        }
        val query = rest.joinToString(" ")
        if (query.isEmpty()) return listOf(err("find: usage: find [-n|-c] [-r] [-s] <text>"))
        val out = mutableListOf<Line>()
        val options = Search.Options(query, mode, ignoreCase, regex, maxResults = 500)
        try {
            Search.run(cwd, options, ::isTextFile) { hit ->
                val rel = hit.path.removePrefix(cwd.path).removePrefix("/").ifEmpty { hit.name }
                out += if (hit.matches > 0) Line("$rel:${hit.line}: ${hit.snippet}")
                else Line(rel, Line.Kind.DIR)
            }
        } catch (e: Search.BadQuery) {
            return listOf(err("find: invalid search: ${e.message}"))
        }
        return out.ifEmpty { listOf(Line("find: no match", Line.Kind.DIR)) }
    }

    /** Runs a real command through Android's /system/bin/sh (toybox: ls, ps, ping, ip, getprop…). */
    private fun sh(args: List<String>): List<Line> {
        if (args.isEmpty()) return listOf(err("sh: usage: sh <command>"))
        val proc = ProcessBuilder("/system/bin/sh", "-c", args.joinToString(" "))
            .directory(cwd)
            .redirectErrorStream(true)
            .start()
        // Watchdog instead of waitFor(timeout), which needs API 26 (Freedom supports Android 7).
        // It also stops commands that never end (e.g. ping without -c) after 30 s.
        val watchdog = Thread {
            try { Thread.sleep(30_000); proc.destroy() } catch (_: InterruptedException) {}
        }.apply { isDaemon = true; start() }
        val output = proc.inputStream.bufferedReader().readLines()
        proc.waitFor()
        watchdog.interrupt()
        return output.map { Line(it) }
    }

    /** Termux integration: real Linux packages (apt, python, git…) without root. */
    private fun termux(args: List<String>): List<Line> {
        if (!host.termuxInstalled()) return listOf(
            err("termux: Termux is not installed."),
            Line("Get it from F-Droid or github.com/termux/termux-app (the Play Store version is outdated)."),
        )
        if (args.isEmpty()) {
            return if (host.openTermux()) listOf(Line("opening Termux…")) else listOf(err("termux: could not open Termux"))
        }
        if (args == listOf("setup")) return TERMUX_SETUP.map { Line(it) }
        if (args[0] == "start" || args[0] == "shell") return enterTermux()
        val session = args[0] == "-t"
        val words = if (session) args.drop(1) else args
        if (words.isEmpty()) return listOf(err("termux: usage: tx [-t] <command>"))
        return host.termux(termuxScript(words, cwd.path), session)
    }

    /** Enters the Termux shell mode: the prompt becomes freedom@termux until `exit`. */
    private fun enterTermux(): List<Line> {
        // Probe Termux once to confirm it is reachable and to learn the home directory.
        val out = host.termux("cd \"\$HOME\" 2>/dev/null; echo $PWD_MARKER\"\$PWD\"", false)
        val home = out.firstNotNullOfOrNull { l -> l.text.takeIf { it.startsWith(PWD_MARKER) }?.removePrefix(PWD_MARKER) }
            ?: return out.ifEmpty { listOf(err("termux: could not reach Termux. Run 'termux setup' first.")) }
        termuxMode = true
        termuxCwd = home
        return listOf(
            Line("Entered the Termux shell. The prompt is now freedom@termux.", Line.Kind.DIR),
            Line("Type 'exit' to return. Full-screen apps (nano, htop, vim) need 'tx -t <cmd>'.", Line.Kind.DIR),
        )
    }

    /** Handles a line while in Termux shell mode: routes it to Termux and tracks the folder. */
    private fun runInTermuxMode(line: String): List<Line> {
        when (line) {
            "exit", "logout" -> { termuxMode = false; return listOf(Line("Back to ${user}@$baseHostname.", Line.Kind.DIR)) }
            "clear" -> { host.clear(); return emptyList() }
        }
        val firstWord = line.substringBefore(' ')
        val prog = firstWord.substringAfterLast('/')
        val noArgs = line.trim() == firstWord
        if (prog in ALWAYS_TUI || (noArgs && prog in REPL_PROGRAMS)) return listOf(
            err("$prog needs a real terminal."),
            Line("Run it in a Termux session: exit, then 'tx -t $line'.", Line.Kind.DIR),
        )
        // Run in the tracked folder, then print the new folder so `cd` persists between commands.
        val script = "cd ${bashQuote(termuxCwd)} 2>/dev/null; $line\n__rc=\$?; echo $PWD_MARKER\"\$PWD\"; exit \$__rc"
        val out = host.termux(script, false).toMutableList()
        val pwdLine = out.indexOfLast { it.text.startsWith(PWD_MARKER) }
        if (pwdLine >= 0) {
            termuxCwd = out[pwdLine].text.removePrefix(PWD_MARKER)
            out.removeAt(pwdLine)
        }
        return out
    }

    companion object {
        /** Re-quotes the words for bash and starts in the same folder when Termux can reach it. */
        fun termuxScript(words: List<String>, cwd: String): String =
            "cd ${bashQuote(cwd)} 2>/dev/null; " + words.joinToString(" ") { w ->
                if (w.isNotEmpty() && w.all { it.isLetterOrDigit() || it in "-_./=:,+@%~*?|<>&;$" }) w else bashQuote(w)
            }

        private fun bashQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

        /** Marker line used to read Termux's working directory back after each command. */
        private const val PWD_MARKER = "__FDPWD__"

        /** Full-screen programs that cannot run inline (no PTY) — always need a Termux session. */
        private val ALWAYS_TUI = setOf(
            "nano", "vim", "vi", "nvim", "emacs", "htop", "top", "less", "more", "man", "mc", "tmux", "screen", "vis",
        )

        /** REPLs/shells that need a terminal only when started with no arguments. */
        private val REPL_PROGRAMS = setOf("python", "python3", "node", "ruby", "irb", "bash", "sh", "zsh", "fish")

        val TERMUX_SETUP = listOf(
            "Connect Termux to Freedom (once):",
            "",
            "  1. Install Termux from F-Droid or GitHub and open it once.",
            "  2. In Termux, run:",
            "       mkdir -p ~/.termux",
            "       echo allow-external-apps=true >> ~/.termux/termux.properties",
            "       termux-reload-settings",
            "  3. Optional, so Termux can see Freedom/home:  termux-setup-storage",
            "  4. Back here, run 'tx echo ok' and allow the permission.",
            "",
            "For 'tx -t' on Android 10+, also allow Termux to 'Display over other apps'.",
        )
    }
}
