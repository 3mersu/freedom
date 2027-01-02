package com.arend.freedom.tools.apkanalyzer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** An installed app the user can pick to analyze, pointing at its on-disk base APK. */
data class InstalledApp(
    val label: String,
    val packageName: String,
    val sourcePath: String,
    val system: Boolean,
)

/**
 * Lists installed apps so the user can analyze one without finding its APK file. It relies on the
 * launcher package-visibility query that every Freedom app already declares in core, so it shows the
 * apps the user can actually launch — no broad QUERY_ALL_PACKAGES permission needed.
 */
object InstalledApps {
    fun list(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        return runCatching {
            pm.getInstalledApplications(0).mapNotNull { app ->
                val path = app.sourceDir ?: return@mapNotNull null
                InstalledApp(
                    label = app.loadLabel(pm)?.toString()?.ifBlank { app.packageName } ?: app.packageName,
                    packageName = app.packageName,
                    sourcePath = path,
                    system = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }.sortedWith(compareBy<InstalledApp> { it.system }.thenBy { it.label.lowercase() })
        }.getOrDefault(emptyList())
    }
}
