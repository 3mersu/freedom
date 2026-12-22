package com.arend.freedom.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build

data class FreedomApp(
    val label: String,
    val packageName: String,
    val activityName: String,
    val category: FreedomCategory,
    val icon: Drawable,
    /** True for regular Android apps the user added to the menu. */
    val isExtra: Boolean = false,
    private val action: String = FreedomContract.ACTION_APP,
    /** Extra string values passed to the launched activity (used by web-app entries). */
    private val launchExtras: Map<String, String> = emptyMap(),
    /** Opaque identifier for special entries (the web app's slug), used by the launcher. */
    val tag: String? = null,
    /** Extra words this entry matches in search, besides its label and package (e.g. web-app tags). */
    val keywords: List<String> = emptyList(),
    /** Distinct intent data, so entries sharing an activity (web apps) get their own task. */
    private val launchData: String? = null,
    /** Launch as its own document/task (web apps), so each opens and recents separately. */
    private val newDocument: Boolean = false,
) {
    val isOfficial: Boolean get() = packageName.startsWith(FreedomContract.OFFICIAL_PREFIX)

    /**
     * Identifies this entry on the desktop and the taskbar. Normally the package name; web apps
     * all share the WebApp tool's package, so theirs also carries the slug ([tag]).
     */
    val key: String get() = tag?.let { "$packageName|$it" } ?: packageName

    fun launchIntent(): Intent = Intent(action)
        .apply { if (action == Intent.ACTION_MAIN) addCategory(Intent.CATEGORY_LAUNCHER) }
        .setComponent(ComponentName(packageName, activityName))
        .apply { launchData?.let { setData(android.net.Uri.parse(it)) } }
        .apply { launchExtras.forEach { (k, v) -> putExtra(k, v) } }
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        // A distinct document per data value: opening a web app returns its own task (or starts it)
        // instead of whatever web app was open last — they all share one activity. No MULTIPLE_TASK,
        // so reopening the same web app returns its existing task rather than duplicating it.
        .apply { if (newDocument) addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT) }
}

/**
 * Builds the Freedom menu. It contains, without duplicates:
 *  1. apps that implement [FreedomContract] (official or third-party);
 *  2. every launchable app whose package starts with `com.arend.`;
 *  3. regular Android apps the user chose to add (e.g. Termux).
 */
object FreedomApps {

    private const val EXTRA_KEY = "extra_apps"

    fun query(context: Context): List<FreedomApp> {
        val pm = context.packageManager
        val extras = extraPackages(context)

        val contract = resolve(pm, Intent(FreedomContract.ACTION_APP)).map { ri ->
            val ai = ri.activityInfo
            val category = ai.metaData?.getString(FreedomContract.META_CATEGORY)
                ?: ai.applicationInfo.metaData?.getString(FreedomContract.META_CATEGORY)
            ri.toApp(pm, FreedomCategory.fromId(category), FreedomContract.ACTION_APP)
        }
        val seen = contract.map { it.packageName }.toMutableSet()

        val others = launchable(pm)
            .filter { it.activityInfo.packageName != context.packageName }
            .filter { it.activityInfo.packageName !in seen }
            .mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                when {
                    pkg.startsWith(FreedomContract.AUTO_PREFIX) ->
                        ri.toApp(pm, FreedomCategory.OTHER, Intent.ACTION_MAIN)
                    pkg in extras ->
                        ri.toApp(pm, FreedomCategory.ANDROID, Intent.ACTION_MAIN, isExtra = true)
                    else -> null
                }
            }
            .distinctBy { it.packageName }

        return (contract + others + webApps(context)).sortedBy { it.label.lowercase() }
    }

    /**
     * The user's saved web apps (each a folder under Freedom/webapps), as their own menu entries
     * that open the WebApp browser straight at that address. Shown under the "Web apps" category.
     */
    private fun webApps(context: Context): List<FreedomApp> {
        val apps = WebAppStore.list()
        if (apps.isEmpty()) return emptyList()
        val fallback = runCatching { context.packageManager.getApplicationIcon(FreedomContract.PKG_WEBAPP) }
            .getOrNull() ?: context.packageManager.defaultActivityIcon
        return apps.map { app ->
            FreedomApp(
                label = app.name,
                packageName = FreedomContract.PKG_WEBAPP,
                activityName = FreedomContract.ACT_WEBAPP,
                category = FreedomCategory.WEBAPPS,
                icon = siteIcon(context, app) ?: fallback,
                action = FreedomContract.ACTION_APP,
                launchExtras = mapOf(FreedomContract.EXTRA_WEBAPP_URL to app.url),
                tag = app.slug,
                keywords = app.tags + Sites.hostOf(app.url),
                launchData = "freedomwebapp://${app.slug}",
                newDocument = true,
            )
        }
    }

    private fun siteIcon(context: Context, app: WebApp): Drawable? {
        val f = app.icon() ?: return null
        return runCatching {
            val bmp = android.graphics.BitmapFactory.decodeFile(f.path) ?: return null
            android.graphics.drawable.BitmapDrawable(context.resources, bmp)
        }.getOrNull()
    }

    /** Every app with an icon in Android's normal launcher, for the "Add apps" picker. */
    fun allInstalled(context: Context): List<FreedomApp> {
        val pm = context.packageManager
        val extras = extraPackages(context)
        return launchable(pm)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                ri.toApp(pm, FreedomCategory.ANDROID, Intent.ACTION_MAIN, ri.activityInfo.packageName in extras)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Opens an app by (partial, case-insensitive) name or package. Returns the app opened, or null. */
    fun open(context: Context, query: String): FreedomApp? {
        val q = query.trim().lowercase()
        val apps = query(context)
        val app = apps.firstOrNull {
            it.label.lowercase() == q || it.packageName == q || it.packageName.endsWith(".$q")
        } ?: apps.firstOrNull { it.label.lowercase().startsWith(q) }
        app?.let { context.startActivity(it.launchIntent()) }
        return app
    }

    // ---- user-added apps ----
    // Stored in Freedom/config/extra_apps (one package per line) so every Freedom app
    // shares the same list; falls back to private preferences without storage access.

    fun extraPackages(context: Context): Set<String> {
        val raw = FreedomStorage.readConfig(EXTRA_KEY)
            ?: prefs(context).getString(EXTRA_KEY, null)
            ?: return emptySet()
        return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun setExtra(context: Context, packageName: String, added: Boolean) {
        val current = extraPackages(context).toMutableSet()
        if (added) current += packageName else current -= packageName
        val text = current.sorted().joinToString("\n")
        prefs(context).edit().putString(EXTRA_KEY, text).apply()
        FreedomStorage.writeConfig(EXTRA_KEY, text)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("freedom", Context.MODE_PRIVATE)

    // ---- helpers ----

    private fun launchable(pm: PackageManager): List<ResolveInfo> =
        resolve(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))

    private fun resolve(pm: PackageManager, intent: Intent): List<ResolveInfo> {
        val flags = PackageManager.GET_META_DATA
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, flags)
        }
    }

    private fun ResolveInfo.toApp(
        pm: PackageManager,
        category: FreedomCategory,
        action: String,
        isExtra: Boolean = false,
    ) = FreedomApp(
        label = loadLabel(pm).toString(),
        packageName = activityInfo.packageName,
        activityName = activityInfo.name,
        category = category,
        icon = loadIcon(pm),
        isExtra = isExtra,
        action = action,
    )
}
