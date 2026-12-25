package com.arend.freedom.tools.encoder

import org.json.JSONException
import org.json.JSONObject

/** The readable parts of a JSON Web Token. Dates are in seconds since 1970. */
data class Jwt(
    val header: String,
    /** Null when the token is encrypted (JWE). */
    val payload: String?,
    val signature: String,
    val issued: Long? = null,
    val notBefore: Long? = null,
    val expires: Long? = null,
) {
    companion object {
        /** Reads a token without checking its signature; null when it is not a JWT. */
        fun parse(text: String): Jwt? {
            val token = text.filterNot { it.isWhitespace() }.let {
                if (it.startsWith("Bearer", ignoreCase = true)) it.drop("Bearer".length) else it
            }
            val parts = token.split('.')
            val header = json(parts[0]) ?: return null
            return when (parts.size) {
                5 -> Jwt(pretty(header.first), null, "")
                3 -> {
                    val (source, claims) = json(parts[1]) ?: return null
                    Jwt(
                        pretty(header.first), pretty(source), parts[2],
                        issued = claims.seconds("iat"),
                        notBefore = claims.seconds("nbf"),
                        expires = claims.seconds("exp"),
                    )
                }
                else -> null
            }
        }

        private fun json(part: String): Pair<String, JSONObject>? {
            val source = Codecs.fromBase64(part)?.let(Codecs::utf8) ?: return null
            return try {
                source to JSONObject(source)
            } catch (_: JSONException) {
                null
            }
        }

        private fun JSONObject.seconds(name: String): Long? = (opt(name) as? Number)?.toLong()

        /**
         * Indents JSON without changing anything else. JSONObject.toString would rewrite large
         * numbers, escape slashes and drop repeated keys, which matter when examining a token.
         */
        internal fun pretty(json: String): String = buildString {
            var depth = 0
            var inString = false
            var i = 0
            fun newLine() { append('\n'); repeat(depth) { append("  ") } }
            while (i < json.length) {
                val ch = json[i++]
                when {
                    inString -> {
                        append(ch)
                        if (ch == '\\' && i < json.length) append(json[i++])
                        else if (ch == '"') inString = false
                    }
                    ch == '"' -> { append(ch); inString = true }
                    ch.isWhitespace() -> {}
                    ch == '{' || ch == '[' -> {
                        append(ch)
                        while (i < json.length && json[i].isWhitespace()) i++
                        if (i < json.length && json[i] == (if (ch == '{') '}' else ']')) append(json[i++])
                        else { depth++; newLine() }
                    }
                    ch == '}' || ch == ']' -> { depth = maxOf(0, depth - 1); newLine(); append(ch) }
                    ch == ',' -> { append(ch); newLine() }
                    ch == ':' -> append(": ")
                    else -> append(ch)
                }
            }
        }
    }
}
