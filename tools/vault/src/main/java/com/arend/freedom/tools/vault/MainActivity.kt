package com.arend.freedom.tools.vault

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import kotlinx.coroutines.delay
import java.io.File
import java.util.Date

private enum class Page { LOCKED, LIST, EDIT, SETTINGS }

class MainActivity : FreedomActivity() {

    private val file by lazy { File(filesDir, "vault.fvlt") }
    private val handler = Handler(Looper.getMainLooper())

    private var page by mutableStateOf(Page.LOCKED)
    private var vault by mutableStateOf(Vault())
    private var session: VaultCrypto.Session? = null
    private var editing by mutableStateOf<Entry?>(null)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var failures = 0
    private var lockedUntil by mutableStateOf(0L)
    private var lastActivity = SystemClock.elapsedRealtime()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No screenshots, no previews in the recent-apps screen.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setFreedomContent {
            // Locks itself after 5 minutes without use.
            LaunchedEffect(page) {
                while (page != Page.LOCKED) {
                    delay(15_000)
                    if (SystemClock.elapsedRealtime() - lastActivity > 5 * 60_000) lock()
                }
            }
            BackHandler(enabled = page == Page.EDIT || page == Page.SETTINGS) { page = Page.LIST; editing = null }
            when (page) {
                Page.LOCKED -> Locked()
                Page.LIST -> ListPage()
                Page.EDIT -> EditPage()
                Page.SETTINGS -> SettingsPage()
            }
        }
    }

    /** Leaving the app locks the vault: nothing stays decrypted in the background. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lock()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastActivity = SystemClock.elapsedRealtime()
    }

    private fun lock() {
        session?.wipe()
        session = null
        vault = Vault()
        editing = null
        page = Page.LOCKED
    }

    private fun save(v: Vault) {
        vault = v
        val s = session ?: return
        val data = v.toJson()
        Thread {
            val tmp = File(file.path + ".tmp")
            runCatching {
                tmp.writeBytes(s.seal(data))
                if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
            }.onFailure { runOnUiThread { message = getString(R.string.save_failed) } }
        }.start()
    }

    private fun unlock(password: CharArray) {
        if (SystemClock.elapsedRealtime() < lockedUntil) return
        busy = true
        message = ""
        Thread {
            val result = runCatching { VaultCrypto.open(file.readBytes(), password) }
            password.fill(' ')
            runOnUiThread {
                busy = false
                result.onSuccess { (plain, s) ->
                    failures = 0
                    session = s
                    vault = runCatching { Vault.fromJson(plain) }.getOrDefault(Vault())
                    plain.fill(0)
                    page = Page.LIST
                }.onFailure {
                    failures++
                    // Each wrong try waits longer: 1, 2, 4… up to 60 s.
                    lockedUntil = SystemClock.elapsedRealtime() + (1000L shl minOf(failures - 1, 6)).coerceAtMost(60_000)
                    message = getString(R.string.wrong_password)
                }
            }
        }.start()
    }

    private fun create(password: CharArray) {
        busy = true
        Thread {
            val s = VaultCrypto.newSession(password)
            password.fill(' ')
            runOnUiThread {
                busy = false
                session = s
                page = Page.LIST
                save(Vault())
            }
        }.start()
    }

    /** Copies to the clipboard, marked sensitive, and clears it after 30 s. */
    private fun copy(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= 24) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
            }
        }
        cm.setPrimaryClip(clip)
        message = getString(R.string.copied, label)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            runCatching {
                if (cm.primaryClip?.getItemAt(0)?.text?.toString() == text) {
                    if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }, 30_000)
    }

    // ---------------- pages ----------------

    @Composable
    private fun Locked() {
        val c = LocalFreedomColors.current
        val exists = remember { file.exists() }
        var pw by remember { mutableStateOf("") }
        var pw2 by remember { mutableStateOf("") }
        var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(lockedUntil) { while (SystemClock.elapsedRealtime() < lockedUntil) { delay(500); now = SystemClock.elapsedRealtime() }; now = SystemClock.elapsedRealtime() }
        val waiting = now < lockedUntil
        ToolScreen(stringResource(R.string.app_name), stringResource(if (exists) R.string.locked_subtitle else R.string.create_subtitle)) {
            ToolLabel(stringResource(R.string.master_password))
            ToolField(pw, { pw = it }, "••••••••", password = true)
            if (!exists) {
                ToolField(pw2, { pw2 = it }, stringResource(R.string.repeat_password), password = true)
                val bits = PasswordGenerator.entropyBits(pw)
                Text(stringResource(R.string.strength, strengthLabel(bits)), color = c.textDim, fontSize = 12.sp)
                Text(stringResource(R.string.master_warning), color = c.accent, fontSize = 12.sp)
                ToolButton(stringResource(R.string.create_vault), enabled = !busy && pw.length >= 8 && pw == pw2) { create(pw.toCharArray()); pw = ""; pw2 = "" }
                if (pw.isNotEmpty() && pw.length < 8) Text(stringResource(R.string.too_short), color = c.textDim, fontSize = 12.sp)
            } else {
                ToolButton(stringResource(if (busy) R.string.opening else R.string.unlock), enabled = !busy && !waiting && pw.isNotEmpty()) {
                    unlock(pw.toCharArray()); pw = ""
                }
            }
            if (message.isNotEmpty()) Text(message, color = c.accent)
            if (waiting) Text(stringResource(R.string.wait_seconds, (lockedUntil - now) / 1000 + 1), color = c.textDim, fontSize = 12.sp)
            Text(stringResource(R.string.about_crypto), color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
        }
    }

    @Composable
    private fun ListPage() {
        val c = LocalFreedomColors.current
        var query by remember { mutableStateOf("") }
        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.entries_count, vault.entries.size)) {
            ToolButtons {
                ToolButton(stringResource(R.string.add)) { editing = Entry(title = ""); page = Page.EDIT }
                ToolButton(stringResource(R.string.settings), primary = false) { page = Page.SETTINGS }
                ToolButton(stringResource(R.string.lock), primary = false) { lock() }
            }
            ToolField(query, { query = it }, stringResource(R.string.search))
            if (message.isNotEmpty()) Text(message, color = c.accent, fontSize = 13.sp)
            val list = vault.search(query)
            if (vault.entries.isEmpty()) Text(stringResource(R.string.empty), color = c.textDim)
            list.forEach { e ->
                Column(Modifier.fillMaxWidth().clickable { editing = e; page = Page.EDIT }.padding(vertical = 8.dp)) {
                    Text(e.title.ifBlank { "—" }, color = c.text, fontWeight = FontWeight.Bold)
                    if (e.username.isNotBlank() || e.url.isNotBlank()) {
                        Text(listOf(e.username, e.url).filter { it.isNotBlank() }.joinToString(" · "), color = c.textDim, fontSize = 12.sp)
                    }
                    ToolButtons {
                        if (e.username.isNotBlank()) ToolButton(stringResource(R.string.copy_user), primary = false) { copy(getString(R.string.username), e.username) }
                        if (e.password.isNotEmpty()) ToolButton(stringResource(R.string.copy_password), primary = false) { copy(getString(R.string.password), e.password) }
                    }
                }
            }
        }
    }

    @Composable
    private fun EditPage() {
        val c = LocalFreedomColors.current
        val original = editing ?: return
        var title by remember(original.id) { mutableStateOf(original.title) }
        var user by remember(original.id) { mutableStateOf(original.username) }
        var pass by remember(original.id) { mutableStateOf(original.password) }
        var url by remember(original.id) { mutableStateOf(original.url) }
        var notes by remember(original.id) { mutableStateOf(original.notes) }
        var show by remember { mutableStateOf(false) }
        var length by remember { mutableStateOf(18f) }
        var symbols by remember { mutableStateOf(true) }
        var confirmDelete by remember { mutableStateOf(false) }
        val isNew = vault.entries.none { it.id == original.id }

        ToolScreen(stringResource(if (isNew) R.string.new_entry else R.string.edit_entry)) {
            ToolLabel(stringResource(R.string.title)); ToolField(title, { title = it }, "GitHub")
            ToolLabel(stringResource(R.string.username)); ToolField(user, { user = it }, "nome@exemplo.com")
            ToolLabel(stringResource(R.string.password))
            ToolField(pass, { pass = it }, "••••••••", password = !show)
            Text(stringResource(R.string.strength, strengthLabel(PasswordGenerator.entropyBits(pass))), color = c.textDim, fontSize = 12.sp)
            ToolCheck(stringResource(R.string.show_password), show) { show = it }
            Text(stringResource(R.string.length, length.toInt()), color = c.text, fontFamily = TerminalFont, fontSize = 13.sp)
            Slider(
                value = length, onValueChange = { length = it }, valueRange = 8f..64f,
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent),
            )
            ToolCheck(stringResource(R.string.use_symbols), symbols) { symbols = it }
            ToolButton(stringResource(R.string.generate), primary = false) { pass = PasswordGenerator.generate(length.toInt(), symbols = symbols); show = true }
            ToolLabel(stringResource(R.string.url)); ToolField(url, { url = it }, "https://")
            ToolLabel(stringResource(R.string.notes)); ToolField(notes, { notes = it }, "", singleLine = false)
            ToolButtons {
                ToolButton(stringResource(R.string.save_entry), enabled = title.isNotBlank()) {
                    save(vault.upsert(original.copy(title = title.trim(), username = user.trim(), password = pass, url = url.trim(), notes = notes, updated = System.currentTimeMillis())))
                    editing = null; page = Page.LIST
                }
                ToolButton(stringResource(R.string.cancel), primary = false) { editing = null; page = Page.LIST }
            }
            if (!isNew) {
                if (!confirmDelete) ToolButton(stringResource(R.string.delete), primary = false) { confirmDelete = true }
                else ToolButton(stringResource(R.string.delete_confirm)) { save(vault.remove(original.id)); editing = null; page = Page.LIST }
                Text(stringResource(R.string.updated_on, DateFormat.getDateFormat(this@MainActivity).format(Date(original.updated))), color = c.textDim, fontSize = 12.sp)
            }
        }
    }

    @Composable
    private fun SettingsPage() {
        val c = LocalFreedomColors.current
        var newPw by remember { mutableStateOf("") }
        var newPw2 by remember { mutableStateOf("") }
        var importPw by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf<ByteArray?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) pending = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        }
        ToolScreen(stringResource(R.string.settings)) {
            ToolLabel(stringResource(R.string.change_master))
            ToolField(newPw, { newPw = it }, stringResource(R.string.new_password), password = true)
            ToolField(newPw2, { newPw2 = it }, stringResource(R.string.repeat_password), password = true)
            ToolButton(stringResource(R.string.change_master), enabled = !busy && newPw.length >= 8 && newPw == newPw2) {
                val chars = newPw.toCharArray(); newPw = ""; newPw2 = ""
                busy = true
                Thread {
                    val s = VaultCrypto.newSession(chars); chars.fill(' ')
                    runOnUiThread { session?.wipe(); session = s; busy = false; save(vault); message = getString(R.string.master_changed) }
                }.start()
            }

            ToolLabel(stringResource(R.string.backup))
            Text(stringResource(R.string.backup_explain), color = c.textDim, fontSize = 12.sp)
            ToolButton(stringResource(R.string.export_backup), enabled = FreedomStorage.hasAccess()) {
                message = runCatching {
                    val dir = File(FreedomStorage.root, "backups").apply { mkdirs() }
                    val out = File(dir, "vault-" + DateFormat.format("yyyyMMdd-HHmmss", Date()) + ".fvlt")
                    file.copyTo(out, overwrite = true)
                    getString(R.string.exported, out.path)
                }.getOrElse { getString(R.string.save_failed) }
            }
            ToolButton(stringResource(R.string.import_backup), primary = false) { picker.launch(arrayOf("*/*")) }
            if (pending != null) {
                ToolField(importPw, { importPw = it }, stringResource(R.string.backup_password), password = true)
                ToolButton(stringResource(R.string.import_now), enabled = importPw.isNotEmpty()) {
                    val data = pending ?: return@ToolButton
                    val chars = importPw.toCharArray(); importPw = ""
                    message = runCatching {
                        val other = Vault.fromJson(VaultCrypto.decrypt(data, chars))
                        save(other.entries.fold(vault) { acc, e -> acc.upsert(e) })
                        pending = null
                        getString(R.string.imported, other.entries.size)
                    }.getOrElse { getString(R.string.wrong_password) }
                    chars.fill(' ')
                }
            }
            if (message.isNotEmpty()) Text(message, color = c.accent, fontSize = 13.sp)
            ToolButton(stringResource(R.string.back), primary = false) { page = Page.LIST }
        }
    }

    private fun strengthLabel(bits: Int) = getString(
        when {
            bits < 40 -> R.string.weak
            bits < 70 -> R.string.ok_strength
            bits < 100 -> R.string.strong
            else -> R.string.very_strong
        },
    )
}
