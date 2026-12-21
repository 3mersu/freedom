package com.arend.freedom.updater

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arend.freedom.core.Catalog
import com.arend.freedom.core.CatalogApp
import com.arend.freedom.core.FreedomApps
import com.arend.freedom.core.FreedomCategory
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.PackageInstall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** An app on this phone that the store can manage. */
class InstalledApp(
    val packageName: String,
    val label: String,
    val versionCode: Long,
    val versionName: String,
    val launch: Intent?,
)

/** Where an install or update is. Finished jobs are removed: the installed list tells the rest. */
sealed interface Job {
    data object Queued : Job

    /** [percent] is null when the server doesn't tell the size. */
    data class Downloading(val percent: Int?) : Job
    data object Installing : Job

    /** Waiting for the person on Android's own screen, which [intent] opens. */
    data class Confirm(val intent: Intent) : Job
    data class Failed(val message: String) : Job
}

/** Keeps the catalog and the downloads alive when Android recreates the screen. */
class StoreModel(private val app: Application) : AndroidViewModel(app) {
    var catalog by mutableStateOf<List<CatalogApp>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var failedCatalogs by mutableStateOf(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var installed by mutableStateOf<Map<String, InstalledApp>>(emptyMap())
        private set

    /** Jobs by package name. */
    val jobs = mutableStateMapOf<String, Job>()
    private val queue = ArrayDeque<CatalogApp>()
    private var working = false

    val updates: List<CatalogApp>
        get() = catalog.orEmpty().filter { stateOf(it) == Catalog.State.UPDATE }

    init { reload() }

    fun stateOf(app: CatalogApp) = Catalog.state(app, installed[app.packageName]?.versionCode ?: -1L)

    /** True while the job is queued or running, so its buttons must wait. */
    fun isBusy(packageName: String): Boolean = jobs[packageName].let { it != null && it !is Job.Failed }

    fun reload() {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Catalog.fetchAll(Catalog.parseUrls(FreedomStorage.readConfig(Catalog.CATALOGS_KEY))) }
            }.onSuccess {
                catalog = it.apps
                failedCatalogs = it.failedCatalogs
                installed = withContext(Dispatchers.IO) { findInstalled(it.apps) }
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
            loading = false
        }
    }

    /** Looks at the phone again, e.g. after an install or an uninstall. */
    fun refreshInstalled() {
        viewModelScope.launch { updateInstalled() }
    }

    private suspend fun updateInstalled() {
        val apps = catalog.orEmpty()
        installed = withContext(Dispatchers.IO) { findInstalled(apps) }
    }

    /** Catalog apps plus any other Freedom app on the phone; the user's Android apps stay out. */
    private fun findInstalled(apps: List<CatalogApp>): Map<String, InstalledApp> {
        val menu = runCatching { FreedomApps.query(app) }.getOrDefault(emptyList())
            .filter { !it.isExtra && it.category != FreedomCategory.WEBAPPS }
            .associateBy { it.packageName }
        val pm = app.packageManager
        return (apps.map { it.packageName } + menu.keys).distinct().mapNotNull { pkg ->
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            InstalledApp(
                packageName = pkg,
                label = info.applicationInfo?.loadLabel(pm)?.toString() ?: pkg,
                versionCode = info.code(),
                versionName = info.versionName.orEmpty(),
                launch = if (pkg == app.packageName) null else menu[pkg]?.launchIntent() ?: pm.getLaunchIntentForPackage(pkg),
            )
        }.associateBy { it.packageName }
    }

    /** Adds apps to the install queue; ones already in it are ignored. */
    fun install(apps: List<CatalogApp>) {
        for (a in Store.updateOrder(apps, app.packageName)) {
            if (isBusy(a.packageName)) continue
            jobs[a.packageName] = Job.Queued
            queue += a
        }
        if (working) return
        working = true
        viewModelScope.launch {
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                val failure = runCatching { process(next) }.exceptionOrNull()
                updateInstalled()
                if (failure == null) jobs.remove(next.packageName)
                else jobs[next.packageName] = Job.Failed(failure.message ?: failure.javaClass.simpleName)
            }
            working = false
        }
    }

    private suspend fun process(target: CatalogApp) {
        val pkg = target.packageName
        jobs[pkg] = Job.Downloading(null)
        // Community ids are free text, so they never become part of a file name.
        val apk = File(app.cacheDir, "download-${pkg.hashCode().toUInt()}.apk")
        try {
            withContext(Dispatchers.IO) { download(target.apkUrl, apk) { jobs[pkg] = Job.Downloading(it) } }
            val found = withContext(Dispatchers.IO) { app.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName }
            check(found == pkg) { app.getString(R.string.wrong_package, found ?: "?") }
            jobs[pkg] = Job.Installing
            val result = PackageInstall.install(app, apk) { confirm ->
                jobs[pkg] = Job.Confirm(confirm)
                openConfirmation(confirm)
            }
            if (result is PackageInstall.Result.Failure) error(result.message)
        } finally {
            withContext(Dispatchers.IO) { apk.delete() }
        }
    }

    /** Android ignores this while the store is in the background; the row then offers a button. */
    fun openConfirmation(intent: Intent) {
        runCatching { app.startActivity(intent) }
    }

    private fun download(url: String, to: File, onPercent: (Int) -> Unit) {
        val conn = Catalog.get(url)
        try {
            val total = conn.contentLengthLong
            var done = 0L
            var last = -1
            conn.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else -1
                        if (percent != last) { last = percent; onPercent(percent) }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}

private fun PackageInfo.code(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode
    else @Suppress("DEPRECATION") versionCode.toLong()
