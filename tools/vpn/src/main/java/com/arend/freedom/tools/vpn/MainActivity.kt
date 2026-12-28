package com.arend.freedom.tools.vpn

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Failure
import com.arend.freedom.tools.vpn.engine.Profile
import com.arend.freedom.tools.vpn.engine.VpnException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The result of an import, until the next action. */
sealed interface ImportResult {
    data class Done(val name: String) : ImportResult
    data class Refused(val error: VpnException) : ImportResult
}

class ProfilesModel(app: android.app.Application) : AndroidViewModel(app) {
    val store = ProfileStore(app)
    val profiles = MutableStateFlow<List<SavedProfile>?>(null)
    val imported = MutableStateFlow<ImportResult?>(null)

    init { refresh() }

    private fun refresh() = viewModelScope.launch(Dispatchers.IO) { profiles.value = store.list() }

    fun import(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        imported.value = try {
            ImportResult.Done(store.add(nameOf(uri), read(uri)).name)
        } catch (e: VpnException) {
            ImportResult.Refused(e)
        } catch (e: Exception) {
            // Other apps can throw anything when they give a file.
            ImportResult.Refused(VpnException(Failure.BAD_FILE, e.message.orEmpty(), e))
        }
        profiles.value = store.list()
    }

    private fun read(uri: Uri): String {
        val input = getApplication<android.app.Application>().contentResolver.openInputStream(uri) ?: throw IOException()
        val bytes = ByteArray(Profile.MAX_SIZE + 1)
        var n = 0
        input.use { while (n < bytes.size) { val r = it.read(bytes, n, bytes.size - n); if (r < 0) break; n += r } }
        return String(bytes, 0, n, Charsets.UTF_8)
    }

    private fun nameOf(uri: Uri): String {
        val shown = runCatching {
            getApplication<android.app.Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return shown ?: uri.lastPathSegment?.substringAfterLast('/') ?: "vpn"
    }

    fun remove(name: String) = viewModelScope.launch(Dispatchers.IO) {
        store.remove(name)
        imported.value = null
        profiles.value = store.list()
    }
}

/**
 * Freedom "VPN Client": imports .ovpn files and connects to OpenVPN servers, like the ones of TryHackMe.
 * The protocol is in the engine package, [TunnelService] keeps it running, and the screens are in Screens.kt.
 */
class MainActivity : FreedomActivity() {
    private val model: ProfilesModel by viewModels()

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.import(it) } }
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val (name, credentials) = pending ?: return@registerForActivityResult
        pending = null
        if (result.resultCode == RESULT_OK) TunnelService.connect(this, name, credentials)
        else VpnHub.set(VpnStatus(Phase.FAILED, name, error = VpnException(Failure.TUNNEL, "no permission")))
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askConsent() }
    /** What to connect once the user answers Android's questions. */
    private var pending: Pair<String, Credentials?>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) open(intent)
        setFreedomContent {
            val status by VpnHub.status.collectAsState()
            val log by VpnHub.log.collectAsState()
            val profiles by model.profiles.collectAsState()
            val imported by model.imported.collectAsState()
            VpnScreen(
                status, log, profiles, imported,
                // Many file managers don't know the type of an .ovpn, so any file can be picked and is checked after.
                onImport = { runCatching { pick.launch(arrayOf("*/*")) } },
                onConnect = ::connect,
                onDisconnect = { TunnelService.disconnect(this) },
                onRemove = { model.remove(it) },
                savedLogin = { model.store.credentials(it) },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let { model.import(it) }
    }

    private fun connect(name: String, credentials: Credentials?, remember: Boolean) {
        model.imported.value = null
        if (credentials != null) model.store.saveCredentials(name, credentials.takeIf { remember })
        pending = name to credentials
        // The VPN works without it, only with no notification to turn it off.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else askConsent()
    }

    private fun askConsent() {
        val (name, credentials) = pending ?: return
        // Null when the user already allowed this app to be a VPN.
        val question = VpnService.prepare(this)
        if (question != null) { consent.launch(question); return }
        pending = null
        TunnelService.connect(this, name, credentials)
    }
}
