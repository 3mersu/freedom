package com.arend.freedom.tools.bluetooth

import java.util.UUID

/** One field of a BLE advertisement, as it was sent. */
class AdField(val type: Int, val data: ByteArray)

/** What an iBeacon says, inside Apple's manufacturer data. */
data class IBeacon(val uuid: String, val major: Int, val minor: Int, val powerAt1m: Int)

/** Reads the raw bytes of a BLE advertisement (Bluetooth Core Specification Supplement, part A). */
object Advert {
    const val FLAGS = 0x01
    const val SHORT_NAME = 0x08
    const val FULL_NAME = 0x09
    const val TX_POWER = 0x0A
    const val APPEARANCE = 0x19
    const val URI = 0x24
    const val MANUFACTURER = 0xFF

    /** Field type to the size of the UUIDs that it lists. */
    private val SERVICE_LISTS = mapOf(0x02 to 2, 0x03 to 2, 0x04 to 4, 0x05 to 4, 0x06 to 16, 0x07 to 16)

    /** Field type to the size of the UUID that its data starts with. */
    private val SERVICE_DATA = mapOf(0x16 to 2, 0x20 to 4, 0x21 to 16)

    private const val BASE_UUID = "-0000-1000-8000-00805f9b34fb"

    /** A field cut short by the end of the packet is kept with the bytes that came. */
    fun parse(bytes: ByteArray): List<AdField> = buildList {
        var i = 0
        while (i < bytes.size) {
            val length = bytes.u8(i++)
            // Zeros are padding, and Android may leave them between the advertisement and the scan response.
            if (length == 0 || i == bytes.size) continue
            val end = minOf(i + length, bytes.size)
            add(AdField(bytes.u8(i), bytes.copyOfRange(i + 1, end)))
            i = end
        }
    }

    /** Without the zeros that Android adds up to the size of its buffer. */
    fun trim(bytes: ByteArray): ByteArray {
        var end = 0
        while (end < bytes.size && bytes[end] != 0.toByte()) end += bytes.u8(end) + 1
        // Something else after the first zero: keep everything.
        val rest = (end until bytes.size).any { bytes[it] != 0.toByte() }
        return if (rest) bytes else bytes.copyOf(minOf(end, bytes.size))
    }

    fun name(fields: List<AdField>): String? =
        (fields.firstOrNull { it.type == FULL_NAME } ?: fields.firstOrNull { it.type == SHORT_NAME })
            ?.let { text(it.data) }?.takeIf { it.isNotBlank() }

    fun text(data: ByteArray) = String(data, Charsets.UTF_8).trimEnd('\u0000')

    /** Every service that the advertisement mentions, including the ones it only sends data of. */
    fun services(fields: List<AdField>): List<String> = fields.flatMap { field ->
        val listed = SERVICE_LISTS[field.type]
        when {
            listed != null -> (0..field.data.size - listed step listed).map { uuid(field.data, it, listed) }
            else -> listOfNotNull(serviceData(field)?.first)
        }
    }.distinct()

    fun isServiceList(field: AdField) = field.type in SERVICE_LISTS

    /** The service and the data that belongs to it, or null if the field is something else. */
    fun serviceData(field: AdField): Pair<String, ByteArray>? {
        val size = SERVICE_DATA[field.type] ?: return null
        if (field.data.size < size) return null
        return uuid(field.data, 0, size) to field.data.copyOfRange(size, field.data.size)
    }

    /** The company id and its data, or null if the field is something else. */
    fun manufacturer(field: AdField): Pair<Int, ByteArray>? {
        if (field.type != MANUFACTURER || field.data.size < 2) return null
        return (field.data.u8(0) or (field.data.u8(1) shl 8)) to field.data.copyOfRange(2, field.data.size)
    }

    fun iBeacon(company: Int, data: ByteArray): IBeacon? {
        if (company != 0x004C || data.size < 23 || data.u8(0) != 0x02 || data.u8(1) != 0x15) return null
        val uuid = longUuid(data.copyOfRange(2, 18))
        return IBeacon(uuid, data.u8(18) shl 8 or data.u8(19), data.u8(20) shl 8 or data.u8(21), data[22].toInt())
    }

    /** Short ids as "180F" and the others in full, so the same service always reads the same. */
    fun short(uuid: String): String {
        val text = uuid.lowercase()
        if (!text.endsWith(BASE_UUID)) return text
        return text.substringBefore('-').uppercase().let { if (it.startsWith("0000")) it.drop(4) else it }
    }

    /** UUIDs travel with the last byte first. */
    private fun uuid(data: ByteArray, at: Int, size: Int): String {
        val bytes = data.copyOfRange(at, at + size).reversedArray()
        return short(if (size == 16) longUuid(bytes) else bytes.hex("").padStart(8, '0') + BASE_UUID)
    }

    private fun longUuid(bytes: ByteArray): String {
        fun long(from: Int) = (from until from + 8).fold(0L) { acc, i -> (acc shl 8) or bytes.u8(i).toLong() }
        return UUID(long(0), long(8)).toString()
    }
}

internal fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF

internal fun ByteArray.hex(separator: String = " ") = joinToString(separator) { "%02X".format(it) }
