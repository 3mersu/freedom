package com.arend.freedom.tools.hash

/**
 * What a pasted hash may be. [certain] is true when the text carries its own mark (such as $6$);
 * otherwise only the size is known, and [names] goes from the most to the least common.
 */
data class HashGuess(val names: List<String>, val certain: Boolean, val hexDigits: Int? = null)

/** Recognizes hashes by prefix, alphabet and length (no Android dependency, unit-tested). */
object HashId {
    private const val B64 = "[A-Za-z0-9+/]"
    private const val CRYPT = "[./A-Za-z0-9]"

    private val marked = listOf(
        "\\$2[abxy]?\\$\\d\\d\\$$CRYPT{53}" to "bcrypt",
        "\\\$wp\\$2y\\$\\d\\d\\$$CRYPT{53}" to "WordPress 6.8+ (bcrypt + SHA-384)",
        "\\\$argon2id\\$.+" to "Argon2id",
        "\\\$argon2i\\$.+" to "Argon2i",
        "\\\$argon2d\\$.+" to "Argon2d",
        "\\\$y\\$.+" to "yescrypt (Linux)",
        "\\\$gy\\$.+" to "gost-yescrypt (Linux)",
        "\\$7\\$.+" to "scrypt (crypt)",
        "\\$1\\$[^$]{0,8}\\$$CRYPT{22}" to "md5crypt (Linux, Cisco)",
        "\\\$apr1\\$[^$]{0,8}\\$$CRYPT{22}" to "Apache MD5 (apr1)",
        "\\$5\\$(rounds=\\d+\\$)?[^$]{0,16}\\$$CRYPT{43}" to "sha256crypt (Linux)",
        "\\$6\\$(rounds=\\d+\\$)?[^$]{0,16}\\$$CRYPT{86}" to "sha512crypt (Linux)",
        "\\$[PH]\\$$CRYPT{31}" to "phpass (WordPress, phpBB)",
        "\\\$S\\$$CRYPT{52}" to "Drupal 7 (SHA-512)",
        "\\\$pbkdf2(-sha\\d+)?\\$.+" to "PBKDF2 (passlib)",
        "\\\$krb5tgs\\$.+" to "Kerberos TGS-REP",
        "\\\$krb5asrep\\$.+" to "Kerberos AS-REP",
        "pbkdf2_sha(1|256)\\$\\d+\\$.+" to "Django PBKDF2",
        "\\{SSHA\\}$B64+=*" to "LDAP SSHA (SHA-1 + salt)",
        "\\{SHA\\}$B64{27}=" to "LDAP SHA (SHA-1)",
        "\\{SSHA(256|512)\\}$B64+=*" to "LDAP SSHA-2 (+ salt)",
        "\\*[0-9A-Fa-f]{40}" to "MySQL 4.1+",
        "0x0100[0-9A-Fa-f]{48}([0-9A-Fa-f]{40})?" to "SQL Server 2000/2005",
        "0x0200[0-9A-Fa-f]{136}" to "SQL Server 2012+",
        "md5[0-9a-f]{32}" to "PostgreSQL MD5",
        "SCRAM-SHA-256\\$.+" to "PostgreSQL SCRAM-SHA-256",
        "([^:]*:\\d+:)?[0-9A-Fa-f]{32}:[0-9A-Fa-f]{32}(:::)?" to "Windows LM:NTLM",
    ).map { (pattern, name) -> Regex(pattern) to name }

    /** Hexadecimal digits to algorithms with that output, the most common first. */
    private val bySize = mapOf(
        8 to listOf("CRC-32", "Adler-32"),
        16 to listOf("MySQL 3.x", "CRC-64", "xxHash64", "LM (1/2)"),
        32 to listOf("MD5", "NTLM", "MD4", "LM", "RIPEMD-128"),
        40 to listOf("SHA-1", "RIPEMD-160", "MySQL 4.1+"),
        48 to listOf("Tiger-192"),
        56 to listOf("SHA-224", "SHA3-224", "SHA-512/224"),
        64 to listOf("SHA-256", "SHA3-256", "Keccak-256", "BLAKE2s-256", "BLAKE3", "SHA-512/256"),
        96 to listOf("SHA-384", "SHA3-384"),
        128 to listOf("SHA-512", "SHA3-512", "BLAKE2b-512", "Whirlpool"),
    )

    /** Digest size in bytes of an unpadded or padded Base64 text, for the usual digest sizes. */
    private val base64Sizes = mapOf(22 to 16, 27 to 20, 43 to 32, 64 to 48, 86 to 64)

    /** Null when the format is unknown. */
    fun identify(text: String): HashGuess? {
        val hash = text.trim()
        marked.firstOrNull { (regex, _) -> regex.matches(hash) }?.let { (_, name) -> return HashGuess(listOf(name), certain = true) }

        // "aa:bb:cc" and "AA BB CC" are the same hash, only written in another way.
        val hex = if (Regex("[0-9A-Fa-f]{2}([: -][0-9A-Fa-f]{2})+").matches(hash)) hash.filter { it.isLetterOrDigit() } else hash
        if (hex.isNotEmpty() && hex.all { it in "0123456789abcdefABCDEF" }) {
            bySize[hex.length]?.let { return HashGuess(it, certain = false, hexDigits = hex.length) }
        }

        // "hash:salt", as crackers write it.
        val salted = Regex("([0-9A-Fa-f]{32,128}):(.+)").matchEntire(hash)
        if (salted != null) {
            val digits = salted.groupValues[1].length
            bySize[digits]?.let { names -> return HashGuess(names.map { "$it + salt" }, certain = false, hexDigits = digits) }
        }

        if (Regex("$B64+={0,2}").matches(hash) && (hash.length % 4 == 0 || !hash.endsWith("="))) {
            val bytes = base64Sizes[hash.trimEnd('=').length]
            if (bytes != null) return HashGuess(bySize.getValue(bytes * 2).map { "$it (Base64)" }, certain = false)
        }
        if (Regex("$CRYPT{13}").matches(hash)) return HashGuess(listOf("DES crypt (Unix)"), certain = false)
        return null
    }
}
