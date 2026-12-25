package com.arend.freedom.tools.netinfo

import java.net.InetAddress

/** An IPv4 range in CIDR form, e.g. 192.168.0.0/24. */
data class Subnet(val base: Int, val prefix: Int) {

    /** Addresses a device can have: all but the network and broadcast ones (/31 and /32 have neither). */
    val hosts: List<Int>
        get() {
            val size = 1 shl (32 - prefix)
            return if (size <= 2) List(size) { base + it } else List(size - 2) { base + 1 + it }
        }

    override fun toString() = "${text(base)}/$prefix"

    companion object {
        /** Up to 1022 hosts; anything larger isn't a home or office network and would take too long. */
        const val MIN_PREFIX = 22

        /** Parses "192.168.0.0/24" (any address inside the range) or a single IP; null if invalid or too big. */
        fun parse(text: String): Subnet? {
            val parts = text.trim().split('/')
            if (parts.size > 2) return null
            val ip = ipv4(parts[0].trim()) ?: return null
            val prefix = if (parts.size == 1) 32 else parts[1].trim().toIntOrNull() ?: return null
            return if (prefix in MIN_PREFIX..32) around(ip, prefix) else null
        }

        /** The range to suggest for a device at [ip]: its own network, or its /24 when that is too big. */
        fun suggest(ip: Int, prefix: Int) = around(ip, if (prefix < MIN_PREFIX) 24 else prefix)

        private fun around(ip: Int, prefix: Int) = Subnet(ip and (-1 shl (32 - prefix)), prefix)

        fun ipv4(text: String): Int? {
            val parts = text.split('.')
            if (parts.size != 4) return null
            return parts.fold(0) { acc, part ->
                if (part.length !in 1..3 || part.any { it !in '0'..'9' } || part.toInt() > 255) return null
                (acc shl 8) or part.toInt()
            }
        }

        fun text(ip: Int) = bytes(ip).joinToString(".") { (it.toInt() and 0xFF).toString() }

        fun address(ip: Int): InetAddress = InetAddress.getByAddress(bytes(ip))

        private fun bytes(ip: Int) = ByteArray(4) { (ip ushr (24 - 8 * it)).toByte() }
    }
}
