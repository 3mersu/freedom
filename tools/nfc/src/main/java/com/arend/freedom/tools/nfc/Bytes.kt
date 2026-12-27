package com.arend.freedom.tools.nfc

/** Bytes as "04 A2 1F". */
internal fun ByteArray.hex(separator: String = " "): String = joinToString(separator) { "%02X".format(it) }

internal fun Byte.u(): Int = toInt() and 0xFF

/** The printable ASCII characters, with a dot in place of each of the others. */
internal fun ByteArray.ascii(): String = map { if (it in 0x20..0x7E) it.toInt().toChar() else '.' }.joinToString("")

/** Hex and text side by side, 8 bytes per line. */
internal fun ByteArray.hexDump(): String =
    asList().chunked(8).joinToString("\n") { it.toByteArray().run { hex().padEnd(25) + ascii() } }
