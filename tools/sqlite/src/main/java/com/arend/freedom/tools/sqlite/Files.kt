package com.arend.freedom.tools.sqlite

/** What a chosen file is, by its first bytes (no Android dependency, unit-tested). */
enum class Part {
    DATABASE,
    /** The "-wal" file that goes with a database: changes not yet moved into it. */
    WAL,
    OTHER;

    companion object {
        const val HEAD = 20
        private val magic = "SQLite format 3\u0000".encodeToByteArray()

        fun of(head: ByteArray): Part = when {
            head.size >= magic.size && magic.indices.all { head[it] == magic[it] } -> DATABASE
            head.size >= 4 && head[0] == 0x37.toByte() && head[1] == 0x7f.toByte() && head[2] == 0x06.toByte() &&
                (head[3] == 0x82.toByte() || head[3] == 0x83.toByte()) -> WAL
            else -> OTHER
        }

        /** The database works together with a "-wal" file, which may hold its latest changes. */
        fun usesWal(head: ByteArray): Boolean = head.size >= HEAD && (head[18] == 2.toByte() || head[19] == 2.toByte())
    }
}
