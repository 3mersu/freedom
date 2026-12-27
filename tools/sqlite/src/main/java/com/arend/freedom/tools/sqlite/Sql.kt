package com.arend.freedom.tools.sqlite

/** What a statement does, as far as this app cares. */
enum class Kind {
    /** Only reads, and can be cut into pages. */
    QUERY,
    /** Only reads, or asks SQLite about itself: PRAGMA and EXPLAIN. */
    INFO,
    /** Changes rows. */
    CHANGE,
    /** Changes the structure or the whole file. */
    STRUCTURE,
    /** BEGIN, COMMIT and the like: the app controls these. */
    TRANSACTION,
}

/** How much a statement can destroy. */
enum class Danger { NONE, LOSES_DATA, WHOLE_TABLE }

/** One SQL statement, without the final semicolon. [words] are its keywords and names outside parentheses, in upper case. */
class Statement(val sql: String, private val words: List<String>) {
    private val first = words.firstOrNull().orEmpty()

    /** For "WITH … DELETE", the DELETE. */
    private val verb = if (first == "WITH") words.firstOrNull { it in afterWith }.orEmpty() else first

    val kind: Kind = when (verb) {
        "SELECT", "VALUES" -> Kind.QUERY
        "PRAGMA", "EXPLAIN" -> Kind.INFO
        "INSERT", "UPDATE", "DELETE", "REPLACE" -> Kind.CHANGE
        "BEGIN", "COMMIT", "END", "ROLLBACK", "SAVEPOINT", "RELEASE" -> Kind.TRANSACTION
        else -> Kind.STRUCTURE
    }

    val danger: Danger = when {
        verb == "DELETE" || verb == "UPDATE" -> if ("WHERE" in words) Danger.LOSES_DATA else Danger.WHOLE_TABLE
        verb == "DROP" -> if (words.getOrNull(1) == "TABLE") Danger.WHOLE_TABLE else Danger.LOSES_DATA
        verb == "ALTER" && "DROP" in words -> Danger.LOSES_DATA
        verb == "REPLACE" || verb == "INSERT" && words.getOrNull(words.indexOf("INSERT") + 1) == "OR" && "REPLACE" in words -> Danger.LOSES_DATA
        else -> Danger.NONE
    }

    /** "PRAGMA x(1)" can write too, but almost all of that form only read. */
    val mayWrite: Boolean = when (kind) {
        Kind.QUERY -> false
        Kind.INFO -> verb == "PRAGMA" && '=' in sql
        else -> true
    }

    private companion object {
        val afterWith = setOf("SELECT", "VALUES", "INSERT", "UPDATE", "DELETE", "REPLACE")
    }
}

/** Reads SQL text just enough to split and classify it (no Android dependency, unit-tested). */
object Sql {
    fun quote(name: String) = "\"" + name.replace("\"", "\"\"") + "\""

    /** Android runs only the first statement of a text and ignores the others, so they are separated here. */
    fun split(text: String): List<Statement> {
        val found = mutableListOf<Statement>()
        var words = mutableListOf<String>()
        var start = 0
        var depth = 0
        var i = 0
        // The body of a trigger has its own semicolons, until its END. CASE has an END too.
        var body = false
        var cases = 0
        var hasContent = false

        fun finish(end: Int) {
            if (hasContent) found += Statement(text.substring(start, end).trim(), words)
            words = mutableListOf()
            depth = 0
            body = false
            cases = 0
            hasContent = false
        }

        while (i < text.length) {
            val ch = text[i]
            when {
                text.startsWith("--", i) -> i = text.indexOf('\n', i).let { if (it < 0) text.length else it + 1 }
                text.startsWith("/*", i) -> i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                ch == '\'' || ch == '"' || ch == '`' || ch == '[' -> {
                    // A doubled quote ends one string and starts another, which gives the same result here.
                    val close = if (ch == '[') ']' else ch
                    i = text.indexOf(close, i + 1).let { if (it < 0) text.length else it + 1 }
                    hasContent = true
                }
                ch.isLetter() || ch == '_' -> {
                    val from = i
                    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '$')) i++
                    val word = text.substring(from, i).uppercase()
                    if (body) {
                        if (word == "CASE") cases++
                        if (word == "END") if (cases > 0) cases-- else body = false
                    } else if (word == "BEGIN" && words.firstOrNull() == "CREATE" && "TRIGGER" in words.take(4)) {
                        body = true
                    }
                    if (depth == 0) words += word
                    hasContent = true
                }
                ch == ';' && !body -> {
                    finish(i)
                    i++
                    start = i
                }
                else -> {
                    if (ch == '(') depth++
                    if (ch == ')') depth--
                    if (!ch.isWhitespace() && ch != ';') hasContent = true
                    i++
                }
            }
        }
        finish(text.length)
        return found
    }

    /**
     * One page of [query], which gives [columns] columns. Each cell comes as two columns: the value, cut to
     * [cut] characters or bytes plus one, and its full size. Cutting inside SQLite is what lets rows with
     * huge values open: Android can't move more than 2 MB at a time.
     */
    fun page(query: String, columns: Int, limit: Int, offset: Long, cut: Int): String {
        val names = (0 until columns).joinToString(",") { "c$it" }
        val cells = (0 until columns).joinToString(",") {
            "CASE WHEN typeof(c$it) IN ('text','blob') THEN substr(c$it,1,${cut + 1}) ELSE c$it END,length(c$it)"
        }
        // The line break ends a "--" comment that the query may finish with.
        return "WITH freedom_page($names) AS (\n$query\n) SELECT $cells FROM freedom_page LIMIT $limit OFFSET $offset"
    }

    /** Android's message carries the error code and the whole query; only the reason matters. */
    fun reason(message: String?): String =
        message.orEmpty().substringBefore(", while compiling:")
            .replace(Regex("""\s*\((?:Sqlite )?code \d+[^)]*\).*""", RegexOption.DOT_MATCHES_ALL), "").trim()
}
