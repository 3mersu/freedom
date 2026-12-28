package com.arend.freedom.tools.vpn.engine

/** One address to try. */
data class Remote(val host: String, val port: Int, val tcp: Boolean)

/** How the control channel is protected before TLS. */
enum class ControlKey { NONE, TLS_AUTH, TLS_CRYPT, TLS_CRYPT_V2 }

/** What an .ovpn file says, already checked. Create it with [Profile.parse]. */
class Profile(
    val remotes: List<Remote>,
    val ca: String,
    val cert: String?,
    val key: String?,
    val controlKey: ControlKey,
    val controlKeyText: String?,
    /** `key-direction`, or null when the file has none (both sides use the same half of the key). */
    val keyDirection: Int?,
    /** The digest of the control channel's tls-auth and of the data channel when it isn't AEAD. */
    val auth: String,
    /** Used only when the server doesn't choose one. */
    val fallbackCipher: String?,
    val dataCiphers: List<String>,
    val needsPassword: Boolean,
    /** `<auth-user-pass>` written in the file. */
    val inlineUser: String?,
    val inlinePassword: String?,
    val requireServerCertificate: Boolean,
    /** The type and the name of `verify-x509-name`. */
    val serverName: Pair<String, String>?,
    val renegSeconds: Int,
    /** Options that the server can also push: routes, DNS, ping, compression. */
    val options: List<List<String>>,
    /** Accept or ignore rules for what the server pushes, in order. */
    val pullFilters: List<Pair<String, String>>,
    val routeNoPull: Boolean,
    /** Directives that this client doesn't know, for the log. */
    val ignored: List<String>,
) {
    companion object {
        /** No real profile comes near this: it stops someone from opening a video by mistake. */
        const val MAX_SIZE = 512 * 1024

        private val LOCAL_OPTIONS = setOf(
            "route", "route-ipv6", "redirect-gateway", "dhcp-option", "dns", "ping", "ping-restart", "ping-exit", "keepalive",
            "comp-lzo", "compress", "tun-mtu", "topology", "ifconfig", "ifconfig-ipv6", "route-gateway", "explicit-exit-notify",
        )
        private val UNSUPPORTED = setOf("secret", "http-proxy", "socks-proxy", "fragment", "pkcs12", "pkcs11-id", "static-challenge", "scramble")
        /** Common ones that change nothing here, so the log doesn't warn about them. */
        private val HARMLESS = setOf(
            "client", "tls-client", "pull", "nobind", "persist-key", "persist-tun", "resolv-retry", "verb", "mute", "sndbuf", "rcvbuf",
            "mute-replay-warnings", "mssfix", "float", "auth-nocache", "auth-retry", "script-security", "user", "group", "fast-io",
            "remote-random", "connect-retry", "connect-timeout", "server-poll-timeout", "hand-window", "tls-version-min", "setenv", "dev-type",
            "block-outside-dns", "allow-compression", "ncp-disable", "lport", "keysize", "tran-window", "route-delay", "route-method",
        )

        fun parse(text: String): Profile {
            if (text.length > MAX_SIZE) bad("the file is too big to be an .ovpn")
            val directives = mutableListOf<List<String>>()
            val blocks = mutableMapOf<String, String>()
            read(text, directives, blocks)

            fun last(name: String) = directives.lastOrNull { it[0] == name }
            fun has(name: String) = directives.any { it[0] == name }

            if (directives.isEmpty() && blocks.isEmpty()) bad("this is not an .ovpn file")
            directives.firstOrNull { it[0] in UNSUPPORTED }?.let { unsupported(it[0]) }
            blocks.keys.firstOrNull { it in UNSUPPORTED }?.let { unsupported(it) }
            if (has("server") || has("tls-server") || (has("mode") && last("mode")?.getOrNull(1) == "server")) unsupported("server mode")
            val device = last("dev-type")?.getOrNull(1) ?: last("dev")?.getOrNull(1) ?: "tun"
            if (!device.startsWith("tun")) unsupported("dev $device")

            val port = last("port")?.number(1) ?: last("rport")?.number(1) ?: 1194
            val proto = last("proto")?.getOrNull(1) ?: "udp"
            val remotes = directives.filter { it[0] == "remote" }.map {
                Remote(it.getOrNull(1) ?: bad("remote without a server"), if (it.size > 2) it.number(2) else port, isTcp(it.getOrNull(3) ?: proto))
            }
            if (remotes.isEmpty()) bad("there is no \"remote\" line with the server's address")
            remotes.firstOrNull { it.port !in 1..65535 }?.let { bad("port ${it.port}") }

            fun block(name: String): String? = blocks[name] ?: last(name)?.let {
                if (it.getOrNull(1) == "[inline]") bad("the <$name> block is missing") else bad("$name is in another file (${it.getOrNull(1)})")
            }

            val controlKeys = listOf(ControlKey.TLS_CRYPT_V2 to "tls-crypt-v2", ControlKey.TLS_CRYPT to "tls-crypt", ControlKey.TLS_AUTH to "tls-auth")
            val control = controlKeys.firstNotNullOfOrNull { (kind, name) -> block(name)?.let { kind to it } }
            val direction = last("key-direction")?.number(1) ?: last("tls-auth")?.takeIf { it.size > 2 }?.number(2)
            if (direction != null && direction !in 0..1) bad("key-direction $direction")

            val cert = block("cert")
            val key = block("key")
            if ((cert == null) != (key == null)) bad("it needs both <cert> and <key>")
            val login = blocks["auth-user-pass"]?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
            val needsPassword = login != null || has("auth-user-pass")
            if (cert == null && !needsPassword) bad("it has no <cert> and no auth-user-pass")

            val cipher = last("data-ciphers-fallback")?.getOrNull(1) ?: last("cipher")?.getOrNull(1)
            val list = last("data-ciphers") ?: last("ncp-ciphers")
            return Profile(
                remotes = remotes,
                ca = block("ca") ?: bad("the <ca> block is missing"),
                cert = cert,
                key = key,
                controlKey = control?.first ?: ControlKey.NONE,
                controlKeyText = control?.second,
                keyDirection = direction,
                auth = last("auth")?.getOrNull(1) ?: "SHA1",
                fallbackCipher = cipher,
                dataCiphers = list?.getOrNull(1)?.split(':')?.map { it.removePrefix("?") }?.filter { it.isNotEmpty() && it != "DEFAULT" }.orEmpty(),
                needsPassword = needsPassword,
                inlineUser = login?.getOrNull(0),
                inlinePassword = login?.getOrNull(1),
                requireServerCertificate = directives.any { it[0] == "remote-cert-tls" && it.getOrNull(1) == "server" } ||
                    directives.any { it[0] == "ns-cert-type" && it.getOrNull(1) == "server" } || has("remote-cert-eku"),
                serverName = last("verify-x509-name")?.let { (it.getOrNull(2) ?: "subject") to (it.getOrNull(1) ?: bad("verify-x509-name without a name")) },
                renegSeconds = last("reneg-sec")?.number(1) ?: 3600,
                options = directives.filter { it[0] in LOCAL_OPTIONS },
                pullFilters = directives.filter { it[0] == "pull-filter" && it.size > 2 }.map { it[1] to it[2] },
                routeNoPull = has("route-nopull"),
                ignored = directives.map { it[0] }.distinct().filter { it !in LOCAL_OPTIONS && it !in HARMLESS && it !in USED },
            )
        }

        private val USED = setOf(
            "remote", "port", "rport", "proto", "dev", "ca", "cert", "key", "tls-auth", "tls-crypt", "tls-crypt-v2", "key-direction", "auth",
            "cipher", "data-ciphers", "data-ciphers-fallback", "ncp-ciphers", "auth-user-pass", "remote-cert-tls", "ns-cert-type",
            "remote-cert-eku", "verify-x509-name", "reneg-sec", "pull-filter", "route-nopull",
        )

        private fun read(text: String, directives: MutableList<List<String>>, blocks: MutableMap<String, String>) {
            val lines = text.removePrefix("\uFEFF").lines().iterator()
            while (lines.hasNext()) {
                val line = lines.next().trim()
                val tag = Regex("<([a-z0-9-]+)>").matchEntire(line)?.groupValues?.get(1)
                if (tag == null) {
                    // A control character means that this isn't a text file.
                    if (line.any { it < ' ' && it != '\t' }) bad("this is not an .ovpn file")
                    words(line).takeIf { it.isNotEmpty() }?.let { directives += listOf(it[0].removePrefix("--")) + it.drop(1) }
                    continue
                }
                val body = StringBuilder()
                var closed = false
                while (!closed && lines.hasNext()) {
                    val inner = lines.next()
                    if (inner.trim() == "</$tag>") closed = true else body.append(inner).append('\n')
                }
                if (!closed) bad("<$tag> has no end: the file seems to be cut")
                // Each <connection> is one more server to try.
                if (tag == "connection") {
                    val own = mutableListOf<List<String>>()
                    read(body.toString(), own, blocks)
                    fun value(name: String) = own.lastOrNull { it[0] == name }?.getOrNull(1)
                    val r = own.lastOrNull { it[0] == "remote" } ?: bad("<connection> without a remote")
                    val rest = listOfNotNull(r.getOrNull(2) ?: value("port") ?: "1194", r.getOrNull(3) ?: value("proto"))
                    directives += r.take(2) + rest
                    directives += own.filter { it[0] in UNSUPPORTED }
                } else {
                    blocks[tag] = body.toString()
                }
            }
        }

        /** Splits a line like OpenVPN does: quotes keep spaces, a backslash escapes, # and ; start a comment. */
        internal fun words(line: String): List<String> {
            val out = mutableListOf<String>()
            var word: StringBuilder? = null
            var quote: Char? = null
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    quote == '\'' && ch != '\'' -> word!!.append(ch)
                    ch == '\\' && i + 1 < line.length -> { word = (word ?: StringBuilder()).append(line[i + 1]); i++ }
                    quote != null -> if (ch == quote) quote = null else word!!.append(ch)
                    ch == '"' || ch == '\'' -> { quote = ch; word = word ?: StringBuilder() }
                    ch.isWhitespace() -> { word?.let { out += it.toString() }; word = null }
                    (ch == '#' || ch == ';') && word == null -> return out
                    else -> word = (word ?: StringBuilder()).append(ch)
                }
                i++
            }
            word?.let { out += it.toString() }
            return out
        }

        private fun isTcp(proto: String) = when {
            proto.startsWith("tcp") -> true
            proto.startsWith("udp") -> false
            else -> bad("proto $proto")
        }

        private fun List<String>.number(index: Int): Int = getOrNull(index)?.toIntOrNull() ?: bad(joinToString(" "))

        private fun bad(what: String): Nothing = throw VpnException(Failure.BAD_FILE, what)
        private fun unsupported(what: String): Nothing = throw VpnException(Failure.UNSUPPORTED, what)
    }
}
