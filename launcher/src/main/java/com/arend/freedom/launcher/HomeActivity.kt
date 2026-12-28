package com.arend.freedom.launcher

import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import com.arend.freedom.core.FreedomLocale
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.FreedomApps
import com.arend.freedom.core.FreedomCategory
import com.arend.freedom.core.FreedomPerformance
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.WebApp
import com.arend.freedom.core.WebAppStore
import com.arend.freedom.core.enterImmersive
import com.arend.freedom.core.theme.FreedomColors
import com.arend.freedom.core.theme.FreedomTheme
import com.arend.freedom.core.theme.FreedomThemes
import com.arend.freedom.core.ui.BuiltinWallpapers
import java.io.File

private const val WALLPAPER_MIGRATED_KEY = "wallpaper_migrated"

class HomeActivity : ComponentActivity() {

    private var apps by mutableStateOf<List<FreedomApp>>(emptyList())
    private var colors by mutableStateOf<FreedomColors>(FreedomThemes.Eagle)
    private var hasStorage by mutableStateOf(false)
    private var isDefaultHome by mutableStateOf(true)
    private var menuOpen by mutableStateOf(false)
    private var refreshKey by mutableStateOf(0)
    private var lite by mutableStateOf(false)
    private var locked by mutableStateOf(false)

    /** Turning the screen off locks Freedom (when the lock screen is enabled). */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!FreedomExtras.lockEnabled()) return
            locked = true
            menuOpen = false
            // Come back to the front so the lock is what the user sees. Android may refuse this
            // while another app is open; then the lock shows the next time Freedom is opened.
            runCatching {
                startActivity(Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /**
     * Apps opened from Freedom, shown in the taskbar only when the user turns that on in
     * Settings (off by default: just the favorites). Android does not let a normal app see
     * what other apps are running, so Freedom keeps its own list (long-press removes one).
     */
    private var running by mutableStateOf<List<FreedomApp>>(emptyList())
    private var showRunning by mutableStateOf(false)
    private var desktop by mutableStateOf(Desktop())
    private val desktopFolder = DesktopFolder(FreedomStorage.desktop)
    private var capacity by mutableStateOf(16)
    private var homePresses by mutableStateOf(0)
    private var desktopLoaded = false
    private var pickerApps by mutableStateOf<List<FreedomApp>?>(null)
    /** Web-app add/edit dialog: null = closed, a Pair(open, app) where app is null for a new one. */
    private var webAppDialog by mutableStateOf<Pair<Boolean, WebApp?>?>(null)

    private val roleRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    /** Refresh the app list whenever apps are installed, updated or removed. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    private var appliedLanguage = FreedomLocale.SYSTEM

    override fun attachBaseContext(newBase: Context) {
        appliedLanguage = FreedomLocale.current()
        super.attachBaseContext(FreedomLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersive()

        // On the home screen "back" only closes the menu; it never leaves Freedom.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (locked) return
                when {
                    webAppDialog != null -> webAppDialog = null
                    pickerApps != null -> pickerApps = null
                    else -> menuOpen = false
                }
            }
        })

        registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })

        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))

        setContent {
            FreedomTheme(colors) {
                HomeScreen(
                    apps = apps,
                    menuOpen = menuOpen,
                    onMenuOpenChange = { menuOpen = it },
                    hasStorage = hasStorage,
                    refreshKey = refreshKey,
                    lite = lite,
                    isDefaultHome = isDefaultHome,
                    themeName = colors.name,
                    onLaunch = { app ->
                        menuOpen = false
                        if (runCatching { startActivity(app.launchIntent()) }.isSuccess) {
                            // Newest first, at most 8 so the bar stays short.
                            running = (listOf(app) + running.filter { it.key != app.key }).take(8)
                        }
                    },
                    running = if (showRunning) running else emptyList(),
                    desktop = desktop,
                    onDesktopChange = ::saveDesktop,
                    desktopFolder = desktopFolder,
                    onCapacity = { capacity = it },
                    capacity = capacity,
                    homePresses = homePresses,
                    onCloseRunning = { app -> running = running.filter { it.key != app.key } },
                    onRequestStorage = { FreedomStorage.requestAccess(this) },
                    onRequestDefault = ::requestDefaultHome,
                    onNextTheme = ::nextTheme,
                    onAndroidSettings = { startActivity(Intent(Settings.ACTION_SETTINGS)) },
                    onOpenIntent = { intent ->
                        // Fresh task so a deep link (file, setting, command) is not swallowed
                        // by an already-open copy of that app.
                        val ok = runCatching {
                            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        }.isSuccess
                        if (!ok) android.widget.Toast.makeText(this, R.string.search_missing_app, android.widget.Toast.LENGTH_SHORT).show()
                    },
                    onExit = ::exitFreedom,
                    onAddApps = {
                        menuOpen = false
                        pickerApps = FreedomApps.allInstalled(this)
                    },
                    onAddWebApp = { webAppDialog = true to null },
                    onEditWebApp = { app -> webAppDialog = true to app.tag?.let(WebAppStore::get) },
                )
                webAppDialog?.let { (_, app) ->
                    WebAppDialog(
                        editing = app,
                        onDismiss = { webAppDialog = null },
                        onSaved = { apps = FreedomApps.query(this); refreshKey++ },
                    )
                }
                pickerApps?.let { list ->
                    AddAppsScreen(
                        apps = list,
                        onToggle = { app, added ->
                            FreedomApps.setExtra(this, app.packageName, added)
                            pickerApps = FreedomApps.allInstalled(this)
                            apps = FreedomApps.query(this)
                        },
                        onClose = { pickerApps = null },
                    )
                }
                if (locked) LockScreen(onUnlock = { locked = false })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Language changed in Settings while we were in the background: reload texts.
        if (FreedomLocale.current() != appliedLanguage) { recreate(); return }
        enterImmersive()
        refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing the Home button while already home closes the menu, or goes to the first page.
        // Coming home from another app (no focus yet) stays on the page the user left.
        if (menuOpen) menuOpen = false
        else if (hasWindowFocus() && intent.hasCategory(Intent.CATEGORY_HOME)) homePresses++
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        unregisterReceiver(screenReceiver)
        super.onDestroy()
    }

    /**
     * One-time cleanup for devices from the first builds, where the Freedom wallpapers were
     * copied into Freedom/wallpapers as files. They are built-in now (bundled and rendered from
     * the app), so remove those copies; if one was selected, switch to the matching built-in.
     */
    private fun migrateWallpapers() {
        if (FreedomStorage.readConfig(WALLPAPER_MIGRATED_KEY) == "1") return
        runCatching {
            val current = FreedomStorage.readConfig("wallpaper")
            FreedomStorage.wallpapers
                .listFiles { f -> f.isFile && f.name.startsWith("freedom-") && f.extension.lowercase() == "webp" }
                ?.forEach { f ->
                    if (current == f.name) {
                        val id = f.nameWithoutExtension.removePrefix("freedom-")
                        FreedomStorage.writeConfig("wallpaper", BuiltinWallpapers.PREFIX + id)
                    }
                    f.delete()
                }
        }
        FreedomStorage.writeConfig(WALLPAPER_MIGRATED_KEY, "1")
    }

    private fun refresh() {
        hasStorage = FreedomStorage.hasAccess()
        FreedomStorage.ensureLayout()
        if (hasStorage) {
            migrateWallpapers()
            FreedomStorage.migrateDesktop()
            WebAppStore.migrate()
            WebAppStore.seedDefaults()
        }
        colors = FreedomThemes.active()
        apps = FreedomApps.query(this)
        // Drop apps that were uninstalled or removed from the menu.
        val present = apps.map { it.key }.toSet()
        running = running.filter { it.key in present }
        showRunning = FreedomExtras.showRunning()
        loadDesktop(present)
        isDefaultHome = checkDefaultHome()
        refreshKey++
        lite = FreedomPerformance.isLite(this)
    }

    /** Loads Freedom/config/desktop.json; the first time, the official apps go on the desktop. */
    private fun loadDesktop(installed: Set<String>) {
        val saved = Desktop.parse(FreedomStorage.readConfig(Desktop.CONFIG_KEY))
        val d = saved ?: if (desktopLoaded) desktop else apps.filter { it.isOfficial && it.category != FreedomCategory.WEBAPPS }
            .fold(Desktop()) { acc, app -> acc.add(app.key, capacity) }
        desktopLoaded = true
        desktopFolder.reload()
        val pruned = desktopFolder.sync(d.prune(installed))
        desktop = pruned
        if (saved == null || pruned != saved) FreedomStorage.writeConfig(Desktop.CONFIG_KEY, pruned.toJson())
    }

    private fun saveDesktop(d: Desktop) {
        desktop = d
        FreedomStorage.writeConfig(Desktop.CONFIG_KEY, d.toJson())
    }

    private fun checkDefaultHome(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            return rm?.isRoleHeld(RoleManager.ROLE_HOME) == true
        }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, 0)?.activityInfo?.packageName == packageName
    }

    private fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                roleRequest.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private fun nextTheme() {
        val all = FreedomThemes.available()
        val next = all[(all.indexOf(colors.name) + 1) % all.size]
        FreedomThemes.setActive(next)
        colors = FreedomThemes.load(next)
    }

    /** Always-available way back to Android: opens the system "Default home app" screen. */
    private fun exitFreedom() {
        menuOpen = false
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}
