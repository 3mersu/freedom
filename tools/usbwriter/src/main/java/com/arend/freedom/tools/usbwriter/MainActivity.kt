package com.arend.freedom.tools.usbwriter

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import java.io.IOException

private const val ACTION_PERMISSION = "com.arend.freedom.tools.usbwriter.USB_PERMISSION"

/** A USB drive found on the OTG port: its mass-storage interface and bulk endpoints. */
private class Drive(val device: UsbDevice, val iface: UsbInterface, val input: UsbEndpoint, val output: UsbEndpoint) {
    val label: String
        get() = listOfNotNull(device.manufacturerName, device.productName).joinToString(" ").ifBlank { device.deviceName }
}

private class AndroidPipe(
    private val conn: UsbDeviceConnection,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
) : UsbPipe {
    override fun send(buf: ByteArray, off: Int, len: Int) = conn.bulkTransfer(output, buf, off, len, 20_000)
    override fun receive(buf: ByteArray, off: Int, len: Int) = conn.bulkTransfer(input, buf, off, len, 20_000)
    override fun clearHalt(input: Boolean) {
        val ep = if (input) this.input else output
        // CLEAR_FEATURE(ENDPOINT_HALT) to the endpoint.
        conn.controlTransfer(0x02, 0x01, 0, ep.address, null, 0, 2_000)
    }
}

private enum class Phase { IDLE, WRITING, VERIFYING, DONE, FAILED }

class MainActivity : FreedomActivity() {

    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }

    private var isoUri by mutableStateOf<Uri?>(null)
    private var isoName by mutableStateOf("")
    private var isoSize by mutableStateOf(0L)
    private var isoBootable by mutableStateOf(true)
    private var drives by mutableStateOf<List<Drive>>(emptyList())
    private var selected by mutableStateOf<Drive?>(null)
    private var driveInfo by mutableStateOf<UsbDriveInfo?>(null)
    private var verify by mutableStateOf(true)
    private var phase by mutableStateOf(Phase.IDLE)
    private var progress by mutableStateOf(0f)
    private var detail by mutableStateOf("")
    private var message by mutableStateOf("")
    private var confirm by mutableStateOf(false)
    @Volatile private var writer: ImageWriter? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refreshDrives()
            if (intent.action == ACTION_PERMISSION) selected?.let { if (usb.hasPermission(it.device)) readInfo(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter().apply {
            addAction(ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        setFreedomContent { Screen() }
    }

    override fun onDestroy() {
        writer?.cancelled = true
        runCatching { unregisterReceiver(receiver) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshDrives()
        // The permission dialog pauses us: check again when we come back.
        selected?.let { if (driveInfo == null && usb.hasPermission(it.device)) readInfo(it) }
    }

    private fun refreshDrives() {
        drives = usb.deviceList.values.mapNotNull(::massStorage)
        val sel = selected
        if (sel != null && drives.none { it.device.deviceName == sel.device.deviceName } && phase != Phase.WRITING && phase != Phase.VERIFYING) {
            selected = null
            driveInfo = null
        }
    }

    private fun massStorage(device: UsbDevice): Drive? {
        for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            // Mass storage, SCSI transparent command set, Bulk-Only Transport.
            if (itf.interfaceClass != UsbConstants.USB_CLASS_MASS_STORAGE || itf.interfaceSubclass != 6 || itf.interfaceProtocol != 0x50) continue
            var input: UsbEndpoint? = null
            var output: UsbEndpoint? = null
            for (e in 0 until itf.endpointCount) {
                val ep = itf.getEndpoint(e)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_IN) input = ep else output = ep
            }
            if (input != null && output != null) return Drive(device, itf, input, output)
        }
        return null
    }

    private fun choose(d: Drive) {
        selected = d
        driveInfo = null
        message = ""
        if (usb.hasPermission(d.device)) readInfo(d)
        else {
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(this, 0, Intent(ACTION_PERMISSION).setPackage(packageName), flags)
            usb.requestPermission(d.device, pi)
        }
    }

    /** Opens the drive just to read its name and size. */
    private fun readInfo(d: Drive) {
        Thread {
            val result = runCatching { withDrive(d) { it.open() } }
            runOnUiThread {
                result.onSuccess { driveInfo = it }
                    .onFailure { message = getString(R.string.err_open, it.message ?: it.javaClass.simpleName) }
            }
        }.start()
    }

    private fun <T> withDrive(d: Drive, block: (ScsiDrive) -> T): T {
        val conn = usb.openDevice(d.device) ?: throw IOException(getString(R.string.err_no_access))
        try {
            // force = true: takes the drive from Android's own storage driver (unmounts it).
            if (!conn.claimInterface(d.iface, true)) throw IOException(getString(R.string.err_claim))
            try {
                return block(ScsiDrive(AndroidPipe(conn, d.input, d.output)))
            } finally {
                conn.releaseInterface(d.iface)
            }
        } finally {
            conn.close()
        }
    }

    private fun pickIso(uri: Uri) {
        isoUri = uri
        isoName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        isoSize = 0L
        message = ""
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { isoName = it }
                    if (!c.isNull(1)) isoSize = c.getLong(1)
                }
            }
        }
        if (isoSize <= 0) isoSize = runCatching { contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L }.getOrDefault(0L)
        isoBootable = runCatching {
            contentResolver.openInputStream(uri)?.use { s ->
                val head = ByteArray(512)
                var n = 0
                while (n < 512) { val r = s.read(head, n, 512 - n); if (r < 0) break; n += r }
                ImageWriter.looksBootable(head)
            } ?: false
        }.getOrDefault(false)
    }

    private fun startWrite() {
        val d = selected ?: return
        val uri = isoUri ?: return
        val size = isoSize
        phase = Phase.WRITING
        progress = 0f
        message = ""
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            var outcome: String
            var ok = false
            try {
                withDrive(d) { drive ->
                    drive.open()
                    val w = ImageWriter(drive).also { writer = it }
                    val started = SystemClock.elapsedRealtime()
                    contentResolver.openInputStream(uri)!!.use { input ->
                        w.write(input, size) { done, total -> report(Phase.WRITING, done, total, started) }
                    }
                    if (verify) {
                        runOnUiThread { phase = Phase.VERIFYING }
                        val vStart = SystemClock.elapsedRealtime()
                        val bad = contentResolver.openInputStream(uri)!!.use { input ->
                            w.verify(input, size) { done, total -> report(Phase.VERIFYING, done, total, vStart) }
                        }
                        if (bad != null) throw IOException(getString(R.string.err_verify, bad))
                    }
                }
                ok = true
                outcome = getString(R.string.done_message)
            } catch (_: ImageWriter.Cancelled) {
                outcome = getString(R.string.cancelled)
            } catch (e: Exception) {
                outcome = getString(R.string.err_write, e.message ?: e.javaClass.simpleName)
            }
            writer = null
            runOnUiThread {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                phase = if (ok) Phase.DONE else Phase.FAILED
                message = outcome
            }
        }.start()
    }

    private var lastReport = 0L

    private fun report(p: Phase, done: Long, total: Long, started: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastReport < 500 && done < total) return
        lastReport = now
        val secs = ((now - started) / 1000.0).coerceAtLeast(0.5)
        val speed = done / secs
        val left = if (speed > 0) ((total - done) / speed).toLong() else 0L
        val text = getString(
            R.string.progress_detail,
            Formatter.formatShortFileSize(this, done),
            Formatter.formatShortFileSize(this, total),
            Formatter.formatShortFileSize(this, speed.toLong()),
            if (left >= 60) "${left / 60} min" else "$left s",
        )
        runOnUiThread {
            phase = p
            progress = (done.toDouble() / total).toFloat()
            detail = text
        }
    }

    @androidx.compose.runtime.Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::pickIso) }
        val busy = phase == Phase.WRITING || phase == Phase.VERIFYING

        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            ToolLabel(stringResource(R.string.step_iso))
            if (isoUri != null) {
                Text("$isoName · ${Formatter.formatShortFileSize(this@MainActivity, isoSize)}", color = c.text)
                if (!isoBootable) Text(stringResource(R.string.warn_not_hybrid), color = c.accent, fontSize = 13.sp)
            }
            ToolButton(stringResource(R.string.choose_iso), enabled = !busy, primary = isoUri == null) { picker.launch(arrayOf("*/*")) }

            ToolLabel(stringResource(R.string.step_drive))
            if (drives.isEmpty()) Text(stringResource(R.string.no_drive), color = c.textDim, fontSize = 13.sp)
            drives.forEach { d ->
                val isSel = selected?.device?.deviceName == d.device.deviceName
                Column(
                    Modifier.fillMaxWidth()
                        .background(if (isSel) c.accent.copy(alpha = 0.15f) else Color.Transparent, RoundedCornerShape(4.dp))
                        .clickable(enabled = !busy) { choose(d) }
                        .padding(10.dp),
                ) {
                    Text(d.label, color = c.text, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                    val info = driveInfo
                    if (isSel && info != null) {
                        Text("${info.vendor} ${info.product} · ${Formatter.formatShortFileSize(this@MainActivity, info.bytes)}", color = c.textDim, fontSize = 13.sp)
                    } else if (isSel) {
                        Text(stringResource(R.string.waiting_permission), color = c.textDim, fontSize = 13.sp)
                    }
                }
            }
            ToolButton(stringResource(R.string.refresh), enabled = !busy, primary = false) { refreshDrives() }

            ToolLabel(stringResource(R.string.step_write))
            ToolCheck(stringResource(R.string.verify), verify) { if (!busy) verify = it }
            val info = driveInfo
            val tooBig = info != null && isoSize > info.bytes
            if (tooBig) Text(stringResource(R.string.err_too_big), color = c.accent, fontSize = 13.sp)
            if (busy) {
                Text(stringResource(if (phase == Phase.WRITING) R.string.writing else R.string.verifying), color = c.text)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = c.accent,
                    trackColor = c.textDim.copy(alpha = 0.25f),
                )
                Text(detail, color = c.textDim, fontSize = 13.sp)
                Text(stringResource(R.string.keep_open), color = c.textDim, fontSize = 12.sp)
                ToolButton(stringResource(R.string.cancel), primary = false) { writer?.cancelled = true }
            } else {
                ToolButtons {
                    ToolButton(
                        stringResource(R.string.write),
                        enabled = isoUri != null && isoSize > 0 && info != null && !tooBig,
                    ) { confirm = true }
                }
            }
            if (message.isNotEmpty()) {
                Text(message, color = if (phase == Phase.FAILED) c.accent else c.text, modifier = Modifier.padding(top = 8.dp))
            }
            Text(stringResource(R.string.help), color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
        }

        if (confirm) {
            val d = selected
            val info = driveInfo
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.confirm_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.confirm_message,
                            listOfNotNull(info?.vendor, info?.product).joinToString(" ").ifBlank { d?.label.orEmpty() },
                            info?.let { Formatter.formatShortFileSize(this@MainActivity, it.bytes) }.orEmpty(),
                            isoName,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { confirm = false; startWrite() }) {
                        Text(stringResource(R.string.confirm_erase), color = c.accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel), color = c.textDim) } },
                containerColor = c.surface,
                titleContentColor = c.accent,
            )
        }
    }
}
