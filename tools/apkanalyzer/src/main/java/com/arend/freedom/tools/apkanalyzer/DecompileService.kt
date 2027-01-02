package com.arend.freedom.tools.apkanalyzer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.core.termux.Termux

/**
 * Runs a decompile/diff through Termux as a foreground service. jadx or apktool can take minutes on
 * a big APK, so this keeps Freedom's process alive (with a persistent notification) while the user
 * switches apps, instead of letting Android kill it and lose the result. Status and output go to
 * [DecompileHub]; the screen only reads them. Mirrors the Port Scanner's scan service.
 */
class DecompileService : Service() {
    @Volatile private var worker: Thread? = null
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(FreedomLocale.wrap(newBase))

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafely(getString(R.string.dx_note_running))

        if (intent?.action == ACTION_STOP) {
            stopRun()
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_NOT_STICKY

        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        val command = intent?.getStringExtra(EXTRA_COMMAND).orEmpty()
        if (command.isEmpty()) {
            finish()
            return START_NOT_STICKY
        }

        startedAt = SystemClock.elapsedRealtime()
        DecompileHub.start(label)
        worker = Thread({ runCommand(command) }, "decompile").apply { start() }
        return START_NOT_STICKY
    }

    private fun runCommand(command: String) {
        val result = Termux.run(applicationContext, command)
        if (Thread.currentThread().isInterrupted || result.error == "stopped") { finish(); return }

        val output = listOf(result.stdout, result.stderr).filter { it.isNotBlank() }.joinToString("\n")
        DecompileHub.update {
            if (!it.running) it else if (!result.reached || result.error != null) {
                it.copy(phase = DecompilePhase.FAILED, output = output, error = friendly(result), elapsedMs = elapsed())
            } else {
                it.copy(phase = DecompilePhase.DONE, output = output, elapsedMs = elapsed())
            }
        }
        finish()
    }

    private fun stopRun() {
        DecompileHub.update { if (it.running) it.copy(phase = DecompilePhase.STOPPED, elapsedMs = elapsed()) else it }
        worker?.interrupt()
        finish()
    }

    private fun friendly(r: Termux.Output): String = when {
        !r.reached -> getString(R.string.dx_err_unreachable)
        r.error != null -> getString(R.string.dx_err_termux, r.error)
        else -> getString(R.string.dx_err_generic)
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - startedAt

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        worker?.interrupt()
        super.onDestroy()
    }

    private fun startForegroundSafely(text: String) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification(text), type) }
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, DecompileService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "apk-decompile"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "com.arend.freedom.tools.apkanalyzer.STOP_DECOMPILE"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_COMMAND = "command"

        fun start(context: Context, label: String, command: String) {
            val intent = Intent(context, DecompileService::class.java)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_COMMAND, command)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DecompileService::class.java).setAction(ACTION_STOP),
                )
            }
        }
    }
}
