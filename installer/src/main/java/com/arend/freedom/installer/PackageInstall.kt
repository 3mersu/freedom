package com.arend.freedom.installer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Installs an APK with Android's PackageInstaller. Without root Android always shows its own
 * confirmation screen; [onNeedsConfirmation] is called with the intent that opens it.
 */
object PackageInstall {
    private const val ACTION = "com.arend.freedom.installer.INSTALL_RESULT"

    sealed interface Result {
        data object Success : Result
        data class Failure(val message: String) : Result
    }

    suspend fun install(context: Context, apk: File, onNeedsConfirmation: (Intent) -> Unit): Result {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Updates of apps we installed can then skip the confirmation (Android 12+).
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = withContext(Dispatchers.IO) {
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            }
            id
        }

        val result = CompletableDeferred<Result>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != sessionId) return
                when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = if (Build.VERSION.SDK_INT >= 33) {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        } else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                        if (confirm != null) onNeedsConfirmation(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        else result.complete(Result.Failure("no confirmation screen"))
                    }
                    PackageInstaller.STATUS_SUCCESS -> result.complete(Result.Success)
                    else -> result.complete(
                        Result.Failure(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"),
                    )
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val callback = PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(ACTION).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            installer.openSession(sessionId).use { it.commit(callback.intentSender) }
            return result.await()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
}
