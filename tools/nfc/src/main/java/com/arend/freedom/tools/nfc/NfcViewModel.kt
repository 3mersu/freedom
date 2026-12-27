package com.arend.freedom.tools.nfc

import android.nfc.Tag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Mode { READ, WRITE, LOCK }

enum class WriteKind { TEXT, LINK, CONTACT, WIFI, ERASE }

/** What the user asked for and will happen, once, to the next tag. */
sealed interface Order {
    class Write(val record: Record) : Order
    data object Lock : Order
}

sealed interface ReadState {
    data object Waiting : ReadState
    data object Reading : ReadState
    data class Done(val report: TagReport) : ReadState
}

/** The state of the screen, so rotating the phone doesn't lose it. Tags only change after an [Order]. */
class NfcViewModel : ViewModel() {
    var mode by mutableStateOf(Mode.READ)
        private set
    var withMemory by mutableStateOf(false)
    var read by mutableStateOf<ReadState>(ReadState.Waiting)
        internal set

    var kind by mutableStateOf(WriteKind.TEXT)
        private set
    var text by mutableStateOf("")
    var link by mutableStateOf("")
    var name by mutableStateOf("")
    var phone by mutableStateOf("")
    var email by mutableStateOf("")
    var organization by mutableStateOf("")
    var ssid by mutableStateOf("")
    var wifiKey by mutableStateOf("")
    var understood by mutableStateOf(false)

    var order by mutableStateOf<Order?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var written by mutableStateOf<WriteResult?>(null)
        internal set
    var locked by mutableStateOf<LockResult?>(null)
        internal set

    fun show(mode: Mode) {
        cancel()
        this.mode = mode
    }

    fun choose(kind: WriteKind) {
        cancel()
        this.kind = kind
        written = null
    }

    /** What the form would write, or null while it isn't complete. */
    fun record(language: String): Record? = when (kind) {
        WriteKind.TEXT -> text.takeIf { it.isNotEmpty() }?.let { NdefContent.text(it, language) }
        WriteKind.LINK -> NdefContent.cleanLink(link)?.let(NdefContent::link)
        WriteKind.CONTACT -> if (name.isBlank()) null else NdefContent.contact(name, phone, email, organization)
        WriteKind.WIFI -> if (NdefContent.validWifi(ssid, wifiKey)) NdefContent.wifi(ssid, wifiKey) else null
        WriteKind.ERASE -> Record(Record.EMPTY, ByteArray(0), ByteArray(0))
    }

    fun orderWrite(record: Record) {
        written = null
        order = Order.Write(record)
    }

    fun orderLock() {
        locked = null
        order = Order.Lock
    }

    fun cancel() {
        order = null
        understood = false
    }

    /** Called on the main thread. A tag that arrives while another one is being handled is ignored. */
    fun onTag(tag: Tag) {
        if (busy) return
        val order = order
        if (order == null && mode != Mode.READ) return
        busy = true
        cancel()
        viewModelScope.launch {
            try {
                when (order) {
                    is Order.Write -> written = withContext(Dispatchers.IO) { TagReader.write(tag, order.record) }
                    Order.Lock -> locked = withContext(Dispatchers.IO) { TagReader.lock(tag) }
                    null -> {
                        read = ReadState.Reading
                        val memory = withMemory
                        read = ReadState.Done(withContext(Dispatchers.IO) { TagReader.read(tag, memory) })
                    }
                }
            } finally {
                busy = false
            }
        }
    }
}
