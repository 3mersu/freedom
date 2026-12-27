package com.arend.freedom.tools.nfc

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcBarcode
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import java.io.IOException

/** The NDEF area of a tag: where texts, links and so on are kept. Sizes in bytes. */
class NdefInfo(
    val format: String,
    val used: Int,
    val capacity: Int,
    val writable: Boolean,
    val lockable: Boolean,
    val records: List<Record>,
)

class TagReport(
    val uid: ByteArray,
    val model: Model,
    val maker: String?,
    val techs: List<String>,
    /** Technical values, with the names that the standards give them. */
    val details: List<Pair<String, String>>,
    val ndef: NdefInfo?,
    /** Has no NDEF yet, but the phone can prepare it. */
    val formattable: Boolean,
    val memory: MemoryState,
)

sealed interface Model {
    data class Named(val name: String) : Model

    /** A MIFARE Classic in a phone whose NFC chip can't talk to it. */
    data object ClassicUnsupported : Model
    data object SmartCard : Model
    data object Unknown : Model
}

sealed interface MemoryState {
    data object NotAsked : MemoryState
    data object Unsupported : MemoryState

    /** The tag left before the end. */
    data object Interrupted : MemoryState
    data class Read(val sections: List<MemorySection>) : MemoryState
}

sealed interface WriteResult {
    /** [verified]: read back and equal. Null when the tag has to be touched again to check. */
    data class Written(val size: Int, val capacity: Int?, val verified: Boolean?) : WriteResult
    data class TooBig(val size: Int, val capacity: Int) : WriteResult
    data object ReadOnly : WriteResult
    data object Unsupported : WriteResult
    data object Failed : WriteResult
}

enum class LockResult { LOCKED, ALREADY, UNSUPPORTED, FAILED }

/** Everything that talks to a tag. All of it blocks, and only one technology is connected at a time. */
object TagReader {

    fun read(tag: Tag, withMemory: Boolean): TagReport {
        val a = NfcA.get(tag)
        val iso = IsoDep.get(tag)
        val classic = MifareClassic.get(tag)
        val isType2 = a != null && a.sak.toInt() == 0 && iso == null

        var type2Model: Type2Model? = null
        var memory: MemoryState = if (withMemory) MemoryState.Unsupported else MemoryState.NotAsked
        try {
            if (isType2) a.use {
                a.connect()
                val chip = Type2(a::transceive) { a.close(); a.connect() }
                type2Model = chip.model()
                if (withMemory) memory = MemoryState.Read(listOf(MemorySection(null, chip.dump(type2Model))))
            } else if (withMemory && classic != null) classic.use {
                classic.connect()
                memory = MemoryState.Read(Classic.dump(AndroidClassic(classic)))
            }
        } catch (_: IOException) {
            if (withMemory) memory = MemoryState.Interrupted
        } catch (_: SecurityException) { // Android refuses a tag that already left
            if (withMemory) memory = MemoryState.Interrupted
        }

        return TagReport(
            uid = tag.id,
            model = model(tag, type2Model, a, classic, iso),
            maker = maker(tag),
            techs = tag.techList.map { it.substringAfterLast('.') },
            details = details(tag, a, iso),
            ndef = Ndef.get(tag)?.let(::ndefInfo),
            formattable = NdefFormatable.get(tag) != null,
            memory = memory,
        )
    }

    fun write(tag: Tag, record: Record): WriteResult = attempt(WriteResult.Failed) {
        val message = NdefMessage(NdefRecord(record.tnf.toShort(), record.type, record.id, record.payload))
        val size = message.byteArrayLength
        val ndef = Ndef.get(tag)
        val blank = NdefFormatable.get(tag)
        when {
            ndef != null -> ndef.use {
                ndef.connect()
                when {
                    !ndef.isWritable -> WriteResult.ReadOnly
                    size > ndef.maxSize -> WriteResult.TooBig(size, ndef.maxSize)
                    else -> {
                        ndef.writeNdefMessage(message)
                        // From here on the tag was written, even if it leaves before the check.
                        val verified = attempt(null) { ndef.ndefMessage == message }
                        WriteResult.Written(size, ndef.maxSize, verified)
                    }
                }
            }
            blank != null -> blank.use {
                blank.connect()
                blank.format(message)
                WriteResult.Written(size, null, null)
            }
            else -> WriteResult.Unsupported
        }
    }

    /** Makes the tag read-only, for good. */
    fun lock(tag: Tag): LockResult = attempt(LockResult.FAILED) {
        val ndef = Ndef.get(tag) ?: return@attempt LockResult.UNSUPPORTED
        ndef.use {
            ndef.connect()
            when {
                !ndef.isWritable -> LockResult.ALREADY
                !ndef.canMakeReadOnly() -> LockResult.UNSUPPORTED
                ndef.makeReadOnly() -> LockResult.LOCKED
                else -> LockResult.FAILED
            }
        }
    }

    private fun <T> attempt(onError: T, action: () -> T): T = try {
        action()
    } catch (_: IOException) {
        onError
    } catch (_: FormatException) {
        onError
    } catch (_: SecurityException) {
        onError // Android refuses a tag that already left
    }

    private fun ndefInfo(ndef: Ndef): NdefInfo {
        // Android already read it when the tag was found.
        val message = ndef.cachedNdefMessage
        return NdefInfo(
            format = when (ndef.type) {
                Ndef.NFC_FORUM_TYPE_1 -> "NFC Forum Type 1"
                Ndef.NFC_FORUM_TYPE_2 -> "NFC Forum Type 2"
                Ndef.NFC_FORUM_TYPE_3 -> "NFC Forum Type 3"
                Ndef.NFC_FORUM_TYPE_4 -> "NFC Forum Type 4"
                Ndef.MIFARE_CLASSIC -> "MIFARE Classic"
                else -> ndef.type
            },
            used = message?.byteArrayLength ?: 0,
            capacity = ndef.maxSize,
            writable = ndef.isWritable,
            lockable = ndef.isWritable && ndef.canMakeReadOnly(),
            records = message?.records.orEmpty().map { Record(it.tnf.toInt(), it.type, it.payload, it.id) },
        )
    }

    private fun model(tag: Tag, type2: Type2Model?, a: NfcA?, classic: MifareClassic?, iso: IsoDep?): Model = when {
        type2 != null -> Model.Named(type2.name)
        classic != null -> Model.Named(
            when (classic.size) {
                MifareClassic.SIZE_MINI -> "MIFARE Classic Mini"
                MifareClassic.SIZE_1K -> "MIFARE Classic 1K"
                MifareClassic.SIZE_2K -> "MIFARE Classic 2K"
                MifareClassic.SIZE_4K -> "MIFARE Classic 4K"
                else -> "MIFARE Classic"
            },
        )
        // SAK bit 0x08 is how a MIFARE Classic presents itself.
        a != null && iso == null && a.sak.toInt() and 0x08 != 0 -> Model.ClassicUnsupported
        MifareUltralight.get(tag) != null -> Model.Named(
            if (MifareUltralight.get(tag).type == MifareUltralight.TYPE_ULTRALIGHT_C) "MIFARE Ultralight C" else "MIFARE Ultralight / NTAG",
        )
        iso != null -> Model.SmartCard
        NfcF.get(tag) != null -> Model.Named("FeliCa")
        NfcV.get(tag) != null -> Model.Named("ISO 15693 (NFC-V)")
        NfcBarcode.get(tag) != null -> Model.Named("Kovio / Thinfilm")
        else -> Model.Unknown
    }

    /** Only UIDs of 7 bytes or more, and those of NFC-V, say who made the chip. */
    private fun maker(tag: Tag): String? = when {
        NfcV.get(tag) != null && tag.id.size == 8 -> makers[tag.id[6].u()] // NFC-V sends the UID backwards
        NfcA.get(tag) != null && tag.id.size >= 7 -> makers[tag.id[0].u()]
        else -> null
    }

    private val makers = mapOf(
        0x02 to "STMicroelectronics", 0x04 to "NXP", 0x05 to "Infineon", 0x07 to "Texas Instruments",
        0x16 to "EM Microelectronic", 0x1D to "Shanghai Fudan",
    )

    private fun details(tag: Tag, a: NfcA?, iso: IsoDep?): List<Pair<String, String>> = buildList {
        // Android gives the ATQA with the bytes swapped.
        a?.let { add("ATQA" to it.atqa.reversedArray().hex()); add("SAK" to "%02X".format(it.sak)) }
        NfcB.get(tag)?.let { add("Application data" to it.applicationData.orEmpty().hex()); add("Protocol info" to it.protocolInfo.orEmpty().hex()) }
        iso?.historicalBytes?.takeIf { it.isNotEmpty() }?.let { add("ATS (historical)" to it.hex()) }
        iso?.hiLayerResponse?.takeIf { it.isNotEmpty() }?.let { add("ATTRIB" to it.hex()) }
        NfcF.get(tag)?.let { add("System code" to it.systemCode.orEmpty().hex()); add("PMm" to it.manufacturer.orEmpty().hex()) }
        NfcV.get(tag)?.let { add("DSFID" to "%02X".format(it.dsfId)) }
    }

    private fun ByteArray?.orEmpty(): ByteArray = this ?: ByteArray(0)

    private class AndroidClassic(private val card: MifareClassic) : ClassicCard {
        override val sectors get() = card.sectorCount
        override fun firstBlock(sector: Int) = card.sectorToBlock(sector)
        override fun blocks(sector: Int) = card.getBlockCountInSector(sector)
        override fun open(sector: Int, key: ByteArray, keyB: Boolean) =
            if (keyB) card.authenticateSectorWithKeyB(sector, key) else card.authenticateSectorWithKeyA(sector, key)
        override fun read(block: Int): ByteArray = card.readBlock(block)
        override fun reconnect() { card.close(); card.connect() }
    }
}
