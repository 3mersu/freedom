package com.arend.freedom.tools.nfc

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** An NDEF record as it is on the tag. Plain bytes, so all of this runs in tests without Android. */
class Record(val tnf: Int, val type: ByteArray, val payload: ByteArray, val id: ByteArray = ByteArray(0)) {
    val typeName: String get() = String(type, Charsets.US_ASCII)

    companion object {
        const val EMPTY = 0
        const val WELL_KNOWN = 1
        const val MIME = 2
        const val ABSOLUTE_URI = 3
        const val EXTERNAL = 4
    }
}

/** What a [Record] means. */
sealed interface Content {
    data object Empty : Content
    data class Text(val language: String, val text: String) : Content
    data class Link(val uri: String) : Content
    data class SmartPoster(val uri: String?, val titles: List<String>) : Content
    data class Contact(val card: String) : Content
    data class Wifi(val networks: List<WifiNetwork>) : Content
    data class App(val packageName: String) : Content
    data class Data(val type: String, val text: String?) : Content

    /** Unknown, or malformed: only the raw bytes are shown. */
    data object Unknown : Content
}

/** [auth] is the number written on the tag, as defined by Wi-Fi Simple Configuration. */
data class WifiNetwork(val ssid: String, val key: String, val auth: Int?) {
    val authName: String?
        get() = when (auth) {
            null -> null
            OPEN -> "Open"
            0x02 -> "WPA"
            0x04 -> "WEP"
            0x08 -> "WPA Enterprise"
            0x10 -> "WPA2 Enterprise"
            0x20 -> "WPA2"
            WPA_WPA2 -> "WPA/WPA2"
            else -> "0x%04X".format(auth)
        }

    companion object {
        const val OPEN = 0x01
        const val WPA_WPA2 = 0x22
    }
}

object NdefContent {
    private const val WIFI_TYPE = "application/vnd.wfa.wsc"
    private const val APP_TYPE = "android.com:pkg"
    private val contactTypes = setOf("text/vcard", "text/x-vcard")

    /** First byte of a URI record: the start of the address, shortened to a number. */
    private val uriPrefixes = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://", "dav://",
        "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:", "btspp://", "btl2cap://",
        "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:",
        "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )

    fun text(text: String, language: String): Record {
        val lang = language.toByteArray(Charsets.US_ASCII).take(63).toByteArray()
        return Record(Record.WELL_KNOWN, "T".toByteArray(), byteArrayOf(lang.size.toByte()) + lang + text.toByteArray())
    }

    fun link(uri: String): Record {
        val code = uriPrefixes.indices.filter { uri.startsWith(uriPrefixes[it]) }.maxBy { uriPrefixes[it].length }
        return Record(
            Record.WELL_KNOWN, "U".toByteArray(),
            byteArrayOf(code.toByte()) + uri.substring(uriPrefixes[code].length).toByteArray(),
        )
    }

    /** What was typed as a full address ("exemplo.com" becomes https), or null if it can't be one. */
    fun cleanLink(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        // In "exemplo.com:8080" what comes before the colon is a host, not a scheme.
        val scheme = Regex("([A-Za-z][A-Za-z0-9+.-]*):(.+)").matchEntire(text)
        val isHostAndPort = scheme != null && Regex("\\d+(/.*)?").matches(scheme.groupValues[2]) &&
            (scheme.groupValues[1].contains('.') || scheme.groupValues[1].equals("localhost", ignoreCase = true))
        return when {
            scheme != null && !isHostAndPort -> scheme.groupValues[1].lowercase() + ":" + scheme.groupValues[2]
            text.startsWith(":") || text.endsWith(":") -> null
            else -> "https://$text"
        }
    }

    fun contact(name: String, phone: String, email: String, organization: String): Record {
        fun escape(s: String) = s.trim().replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")
        val card = buildList {
            add("BEGIN:VCARD")
            add("VERSION:3.0")
            add("N:;${escape(name)};;;")
            add("FN:${escape(name)}")
            if (organization.isNotBlank()) add("ORG:${escape(organization)}")
            if (phone.isNotBlank()) add("TEL:${escape(phone)}")
            if (email.isNotBlank()) add("EMAIL:${escape(email)}")
            add("END:VCARD")
        }
        return Record(Record.MIME, "text/vcard".toByteArray(), card.joinToString("\r\n", postfix = "\r\n").toByteArray())
    }

    /** An empty [key] is an open network. */
    fun wifi(ssid: String, key: String): Record {
        val open = key.isEmpty()
        val credential = field(0x1026, byteArrayOf(1)) + // network index, always 1
            field(0x1045, ssid.toByteArray()) +
            field(0x1003, short(if (open) WifiNetwork.OPEN else WifiNetwork.WPA_WPA2)) +
            field(0x100F, short(if (open) 0x01 else 0x0C)) + // encryption: none, or TKIP/AES
            field(0x1027, key.toByteArray()) +
            field(0x1020, ByteArray(6) { -1 }) // any device
        return Record(Record.MIME, WIFI_TYPE.toByteArray(), field(0x100E, credential))
    }

    /** WPA takes passwords of 8 to 63 characters, or the 64 hex digits of the key itself. */
    fun validWifi(ssid: String, key: String): Boolean = ssid.toByteArray().size in 1..32 &&
        (key.isEmpty() || key.toByteArray().size in 8..63 || Regex("[0-9A-Fa-f]{64}").matches(key))

    fun decode(record: Record): Content {
        val payload = record.payload
        val type = record.typeName
        val content = when (record.tnf) {
            Record.EMPTY -> Content.Empty
            Record.WELL_KNOWN -> when (type) {
                "T" -> text(payload)
                "U" -> uri(payload)?.let { Content.Link(it) }
                "Sp" -> smartPoster(payload)
                else -> null
            }
            Record.MIME -> when (val mime = type.lowercase()) {
                WIFI_TYPE -> networks(payload)?.let { Content.Wifi(it) }
                in contactTypes -> utf8(payload)?.let { Content.Contact(it) }
                else -> Content.Data(type, utf8(payload)?.takeIf { mime.startsWith("text/") || it.none(::isBinary) })
            }
            Record.ABSOLUTE_URI -> Content.Link(String(record.type))
            Record.EXTERNAL ->
                if (type == APP_TYPE) Content.App(String(payload))
                else Content.Data(type, utf8(payload)?.takeIf { it.none(::isBinary) })
            else -> null
        }
        return content ?: Content.Unknown
    }

    /** Reads a whole NDEF message; null if it is cut short or malformed. */
    fun parse(message: ByteArray): List<Record>? {
        val records = mutableListOf<Record>()
        var at = 0
        fun take(count: Int): ByteArray? =
            if (count < 0 || count > message.size - at) null else message.copyOfRange(at, at + count).also { at += count }
        while (at < message.size) {
            val header = message[at++].u()
            if (header and 0x20 != 0) return null // chunked records never appear inside another record
            val typeLength = take(1)?.get(0)?.u() ?: return null
            val payloadLength = take(if (header and 0x10 != 0) 1 else 4)?.fold(0) { n, b -> (n shl 8) or b.u() } ?: return null
            val idLength = if (header and 0x08 != 0) take(1)?.get(0)?.u() ?: return null else 0
            val type = take(typeLength) ?: return null
            val id = take(idLength) ?: return null
            val payload = take(payloadLength) ?: return null
            records += Record(header and 0x07, type, payload, id)
        }
        return records
    }

    private fun text(payload: ByteArray): Content? {
        val status = payload.firstOrNull()?.u() ?: return null
        val start = 1 + (status and 0x3F)
        if (start > payload.size) return null
        val charset = if (status and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
        return Content.Text(String(payload, 1, start - 1, Charsets.US_ASCII), String(payload, start, payload.size - start, charset))
    }

    private fun uri(payload: ByteArray): String? {
        val prefix = uriPrefixes.getOrNull(payload.firstOrNull()?.u() ?: return null) ?: return null
        return prefix + String(payload, 1, payload.size - 1)
    }

    private fun smartPoster(payload: ByteArray): Content? {
        val inside = (parse(payload) ?: return null).map(::decode)
        return Content.SmartPoster(
            inside.firstNotNullOfOrNull { (it as? Content.Link)?.uri },
            inside.mapNotNull { (it as? Content.Text)?.text },
        )
    }

    private fun networks(payload: ByteArray): List<WifiNetwork>? = fields(payload)
        ?.filter { it.first == 0x100E }
        ?.map { (_, credential) ->
            val fields = fields(credential)?.toMap() ?: return null
            WifiNetwork(
                ssid = String(fields[0x1045] ?: return null),
                key = String(fields[0x1027] ?: ByteArray(0)),
                auth = fields[0x1003]?.takeIf { it.size == 2 }?.let { (it[0].u() shl 8) or it[1].u() },
            )
        }
        ?.takeIf { it.isNotEmpty() }

    private fun fields(data: ByteArray): List<Pair<Int, ByteArray>>? {
        val buffer = ByteBuffer.wrap(data)
        val fields = mutableListOf<Pair<Int, ByteArray>>()
        while (buffer.hasRemaining()) {
            if (buffer.remaining() < 4) return null
            val id = buffer.short.toInt() and 0xFFFF
            val size = buffer.short.toInt() and 0xFFFF
            if (size > buffer.remaining()) return null
            fields += id to ByteArray(size).also(buffer::get)
        }
        return fields
    }

    private fun field(id: Int, value: ByteArray) = short(id) + short(value.size) + value
    private fun short(n: Int) = byteArrayOf((n shr 8).toByte(), n.toByte())

    private fun isBinary(c: Char) = c.isISOControl() && c !in "\r\n\t"

    /** Null when the bytes aren't text. */
    private fun utf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
