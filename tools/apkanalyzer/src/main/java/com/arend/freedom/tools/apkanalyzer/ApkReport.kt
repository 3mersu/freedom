package com.arend.freedom.tools.apkanalyzer

/**
 * Everything the native (Kotlin, no root, no Termux) analysis finds about an APK. Built by
 * [ApkAnalyzer] from the file, then shown by the screen. Kept as plain data so the rendering and
 * the analysis stay separate.
 */
data class ApkReport(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val packageName: String,
    val label: String?,
    val versionName: String?,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val debuggable: Boolean,
    val allowBackup: Boolean,
    /** Cleartext HTTP is allowed by default only when the app targets API < 28. */
    val cleartextByDefault: Boolean,
    val permissions: List<Permission>,
    val exportedComponents: List<Component>,
    /** Signing schemes found: "v1", "v2", "v3", "v3.1". */
    val signingSchemes: List<String>,
    val certificates: List<Certificate>,
    val abis: List<AbiLibs>,
    val fileCount: Int,
    val dexCount: Int,
    val urls: List<String>,
    val ips: List<String>,
    val secrets: List<Secret>,
) {
    val dangerousPermissions: List<Permission> get() = permissions.filter { it.dangerous }
}

/** A requested permission. [short] is the last dotted segment (e.g. "CAMERA"). */
data class Permission(val name: String, val short: String, val dangerous: Boolean)

/** An exported component (reachable by other apps). [type] is Activity/Service/Receiver/Provider. */
data class Component(val type: String, val name: String)

/** A signing certificate: who it belongs to and its SHA-256 fingerprint. */
data class Certificate(val subject: String, val sha256: String)

/** The native libraries bundled for one CPU architecture (ABI). */
data class AbiLibs(val abi: String, val libs: List<String>)

/** A possible secret found in the APK's bytes: what it looks like and a short, truncated sample. */
data class Secret(val label: String, val sample: String)
