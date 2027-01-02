package com.arend.freedom.tools.apkanalyzer

import java.security.MessageDigest

/**
 * The pure (no Android) analysis building blocks. Everything here works on bytes, strings and entry
 * names, so it is fully unit-tested; [ApkAnalyzer] feeds it what it reads from the real APK.
 */

/** Classifies Android permissions, marking the ones users should pay attention to. */
object Permissions {
    /**
     * Short names of the runtime-dangerous and otherwise sensitive permissions. These are the ones
     * worth highlighting: location, camera, microphone, contacts, SMS/calls, storage, and the
     * "special" permissions that grant broad reach (install packages, draw over apps, see all apps…).
     */
    val SENSITIVE: Set<String> = setOf(
        // Location
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        // Camera & microphone
        "CAMERA", "RECORD_AUDIO",
        // Contacts & accounts
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS",
        // Calendar
        "READ_CALENDAR", "WRITE_CALENDAR",
        // Phone & call log
        "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS",
        "READ_CALL_LOG", "WRITE_CALL_LOG", "ADD_VOICEMAIL", "USE_SIP", "PROCESS_OUTGOING_CALLS",
        // SMS / MMS
        "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS",
        // Sensors & activity
        "BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION",
        // Storage & media
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
        "ACCESS_MEDIA_LOCATION", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
        // Bluetooth & nearby
        "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES",
        // Broad-reach special permissions
        "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "QUERY_ALL_PACKAGES",
        "PACKAGE_USAGE_STATS", "BIND_ACCESSIBILITY_SERVICE", "BIND_DEVICE_ADMIN",
        "BIND_NOTIFICATION_LISTENER_SERVICE", "WRITE_SETTINGS", "WRITE_SECURE_SETTINGS",
    )

    fun short(name: String): String = name.substringAfterLast('.')

    fun entry(name: String): Permission {
        val short = short(name)
        return Permission(name = name, short = short, dangerous = short in SENSITIVE)
    }

    /** Sensitive permissions first (then alphabetical), so the risky ones are easy to spot. */
    fun classify(names: Collection<String>): List<Permission> =
        names.distinct().map { entry(it) }.sortedWith(compareByDescending<Permission> { it.dangerous }.thenBy { it.short })
}

/** Pulls human-readable ASCII strings out of raw bytes, the way the Unix `strings` tool does. */
object Strings {
    /**
     * Returns the runs of printable ASCII (space..~) at least [minLen] long found in [bytes].
     * [limit] caps how many are returned so a huge dex can't flood memory.
     */
    fun extract(bytes: ByteArray, minLen: Int = 6, limit: Int = 50_000): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) {
                sb.append(c.toChar())
            } else {
                if (sb.length >= minLen) {
                    out.add(sb.toString())
                    if (out.size >= limit) return out
                }
                sb.setLength(0)
            }
        }
        if (sb.length >= minLen && out.size < limit) out.add(sb.toString())
        return out
    }
}

/** Finds URLs, IP addresses and likely secrets inside a collection of extracted strings. */
object Findings {
    private val URL = Regex("""https?://[^\s"'<>)\]}]+""")
    private val IP = Regex("""\b(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})\b""")

    /** Hosts that are noise, not findings: loopback, the "any" address and the usual placeholders. */
    private val BORING_IPS = setOf("127.0.0.1", "0.0.0.0", "255.255.255.255", "1.2.3.4", "8.8.8.8", "8.8.4.4")

    /** label -> pattern. Ordered most-specific first; the generic rule is last and marked "possible". */
    private val SECRET_PATTERNS: List<Pair<String, Regex>> = listOf(
        "Private key" to Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
        "Google API key" to Regex("""AIza[0-9A-Za-z_\-]{35}"""),
        "AWS access key" to Regex("""AKIA[0-9A-Z]{16}"""),
        "GitHub token" to Regex("""gh[pousr]_[0-9A-Za-z]{36,}"""),
        "Slack token" to Regex("""xox[baprs]-[0-9A-Za-z-]{10,48}"""),
        "Google OAuth client" to Regex("""[0-9]+-[0-9A-Za-z_]+\.apps\.googleusercontent\.com"""),
        "Stripe key" to Regex("""[rs]k_(live|test)_[0-9A-Za-z]{16,}"""),
        "JWT" to Regex("""eyJ[0-9A-Za-z_\-]{8,}\.eyJ[0-9A-Za-z_\-]{8,}\.[0-9A-Za-z_\-]{8,}"""),
        "Possible key/secret" to Regex("""(?i)(api[_-]?key|secret|passwd|password|token|auth)["'= :]{1,3}[0-9A-Za-z_\-+/]{12,}"""),
    )

    fun urls(strings: Collection<String>, limit: Int = 200): List<String> =
        strings.asSequence().flatMap { URL.findAll(it).map { m -> m.value.trimEnd('.', ',', ';') } }
            .distinct().take(limit).toList()

    fun ips(strings: Collection<String>, limit: Int = 100): List<String> =
        strings.asSequence().flatMap { s ->
            IP.findAll(s).mapNotNull { m ->
                val ok = (1..4).all { m.groupValues[it].toInt() in 0..255 }
                if (ok) m.value else null
            }
        }.filter { it !in BORING_IPS }.distinct().take(limit).toList()

    /** Likely secrets, deduped by their truncated sample. Samples are shortened so nothing long leaks. */
    fun secrets(strings: Collection<String>, limit: Int = 80): List<Secret> {
        val seen = LinkedHashMap<String, Secret>()
        for (s in strings) {
            for ((label, pattern) in SECRET_PATTERNS) {
                for (m in pattern.findAll(s)) {
                    val sample = truncate(m.value)
                    seen.putIfAbsent("$label:$sample", Secret(label, sample))
                    if (seen.size >= limit) return seen.values.toList()
                }
            }
        }
        return seen.values.toList()
    }

    private fun truncate(value: String, keep: Int = 42): String =
        if (value.length <= keep) value else value.take(keep) + "…"
}

/** Groups the bundled native libraries (the `lib/<abi>/` entries ending in `.so`) by architecture. */
object Abi {
    private val LIB = Regex("""^lib/([^/]+)/(.+\.so)$""")

    fun group(entryNames: Collection<String>): List<AbiLibs> {
        val byAbi = LinkedHashMap<String, MutableList<String>>()
        for (name in entryNames) {
            val m = LIB.matchEntire(name) ?: continue
            byAbi.getOrPut(m.groupValues[1]) { mutableListOf() }.add(m.groupValues[2].substringAfterLast('/'))
        }
        return byAbi.entries.sortedBy { it.key }.map { AbiLibs(it.key, it.value.distinct().sorted()) }
    }
}

/** Works out which APK signature schemes an APK carries. */
object Signing {
    // Block IDs inside the APK Signing Block (documented in Android's apksig).
    const val BLOCK_V2 = 0x7109871aL
    const val BLOCK_V3 = 0xf05368c0L
    const val BLOCK_V3_1 = 0x1b93ad61L

    /**
     * [metaInf] are the entry names under META-INF/ (for the v1 / JAR signature); [blockIds] are the
     * IDs found in the APK Signing Block (for v2/v3). Returns the schemes in order, e.g. ["v1","v2"].
     */
    fun schemes(metaInf: Collection<String>, blockIds: Collection<Long>): List<String> {
        val out = mutableListOf<String>()
        val v1 = metaInf.any {
            val u = it.uppercase()
            u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")
        }
        if (v1) out.add("v1")
        if (BLOCK_V2 in blockIds) out.add("v2")
        if (BLOCK_V3 in blockIds) out.add("v3")
        if (BLOCK_V3_1 in blockIds) out.add("v3.1")
        return out
    }
}

/** SHA-256 helpers. MessageDigest is plain JVM, so this is unit-tested too. */
object Hashing {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
