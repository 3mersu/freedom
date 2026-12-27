package com.arend.freedom.tools.exif

import android.content.Context
import android.content.pm.PackageManager
import com.arend.freedom.tools.exif.FileReport.Companion.factsOf
import java.io.File
import java.io.InputStream

/** What Android itself reads from an app that is not installed. */
object ApkReader {
    fun read(context: Context, input: InputStream): FileReport? {
        // Android only examines apps that are files of ours.
        val copy = File.createTempFile("examined", ".apk", context.cacheDir)
        try {
            copy.outputStream().use { input.copyTo(it) }
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(copy.path, PackageManager.GET_PERMISSIONS) ?: return null
            val app = info.applicationInfo?.apply { sourceDir = copy.path; publicSourceDir = copy.path }
            val permissions = info.requestedPermissions.orEmpty().map { it.substringAfterLast('.') to it }
            return FileReport(
                facts = factsOf(Fact.TITLE to app?.loadLabel(pm)?.toString()),
                groups = listOf(
                    TagGroup(
                        "APK",
                        listOfNotNull(
                            "Package" to info.packageName,
                            info.versionName?.let { "Version" to it },
                            app?.let { "Minimum Android (API)" to it.minSdkVersion.toString() },
                            app?.let { "Target Android (API)" to it.targetSdkVersion.toString() },
                        ),
                    ),
                    TagGroup("APK permissions", permissions),
                ).filter { it.tags.isNotEmpty() },
            )
        } finally {
            copy.delete()
        }
    }
}
