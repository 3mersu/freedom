package com.arend.freedom.tools.scanner

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Known-malware SHA-256 hashes, kept as a sorted array of their first 64 bits: 8 bytes per
 * hash, so a million signatures take 8 MB (fine on old phones) and lookups are a binary search.
 * A false match on 64 bits is around 1 in 10^13 for a million entries.
 */
class Signatures(private val prefixes: LongArray) {
    val size: Int get() = prefixes.size

    fun contains(sha256: ByteArray): Boolean = prefixes.binarySearch(prefixOf(sha256)) >= 0

    fun merge(more: LongArray): Signatures =
        Signatures((prefixes + more).also { it.sort() }.distinctSorted())

    fun save(file: File) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(prefixes.size)
            prefixes.forEach(out::writeLong)
        }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
    }

    companion object {
        private const val MAGIC = 0x46534731 // "FSG1"

        /** EICAR anti-virus test file: lets anyone check the scanner works, harmlessly. */
        const val EICAR_SHA256 = "275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f"

        val builtIn: Signatures get() = Signatures(longArrayOf(prefixOf(hex(EICAR_SHA256))))

        fun load(file: File): Signatures = runCatching {
            DataInputStream(file.inputStream().buffered()).use { inp ->
                require(inp.readInt() == MAGIC)
                val n = inp.readInt()
                require(n in 0..20_000_000)
                Signatures(LongArray(n) { inp.readLong() })
            }
        }.getOrDefault(Signatures(LongArray(0))).merge(builtIn.prefixes)

        fun prefixOf(sha256: ByteArray): Long {
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (sha256[i].toLong() and 0xFF)
            return v
        }

        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        private val HEX64 = Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{64}(?![0-9a-fA-F])")

        /**
         * Every SHA-256 found in a text list, a CSV export, or a .zip of those: works with
         * MalwareBazaar exports and with plain "one hash per line" lists.
         */
        fun extract(input: InputStream): LongArray {
            val buffered = BufferedInputStream(input)
            buffered.mark(4)
            val head = ByteArray(2)
            val n = buffered.read(head)
            buffered.reset()
            val out = LongList()
            if (n == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
                val zip = ZipInputStream(buffered)
                while (zip.nextEntry != null) scanText(zip, out)
            } else {
                scanText(buffered, out)
            }
            return out.toArray().also { it.sort() }.distinctSorted()
        }

        private fun scanText(input: InputStream, out: LongList) {
            // Not closed here: it may be a zip entry.
            val reader = input.bufferedReader()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.startsWith("#")) continue
                HEX64.findAll(line).forEach { out.add(prefixOf(hex(it.value))) }
            }
        }

        private fun LongArray.distinctSorted(): LongArray {
            if (isEmpty()) return this
            var w = 1
            for (i in 1 until size) if (this[i] != this[w - 1]) this[w++] = this[i]
            return copyOf(w)
        }
    }
}

/** Growable LongArray without boxing. */
private class LongList {
    private var data = LongArray(1024)
    private var size = 0
    fun add(v: Long) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }
    fun toArray(): LongArray = data.copyOf(size)
}
