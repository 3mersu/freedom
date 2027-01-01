package com.arend.freedom.tools.portscanner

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
 * Runs an nmap scan through Termux as a foreground service. An nmap `-sV` scan can take minutes, so
 * this keeps Freedom's process alive (with a persistent notification) while the user switches apps,
 * instead of letting Android kill it and lose the result. Status and output go to [NmapScanHub];
 * the screen only reads them.
 */
class NmapScanService : Service() {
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
        // startForegroundService obliges us to call startForeground within a few seconds.
        startForegroundSafely(getString(R.string.nmap_note_running))

        if (intent?.action == ACTION_STOP) {
            stopScan()
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_NOT_STICKY

        val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
        val command = intent?.getStringExtra(EXTRA_COMMAND).orEmpty()
        if (host.isEmpty() || command.isEmpty()) {
            finish()
            return START_NOT_STICKY
        }

        startedAt = SystemClock.elapsedRealtime()
        NmapScanHub.start(host, command)
        worker = Thread({ runScan(command) }, "nmap").apply { start() }
        // A finished scan can't be recreated from a null intent, so don't let Android restart us.
        return START_NOT_STICKY
    }

    private fun runScan(command: String) {
        val result = Termux.run(applicationContext, command)
        // Stop interrupts the wait: leave the STOPPED state the stop handler already set.
        if (Thread.currentThread().isInterrupted || result.error == "stopped") { finish(); return }

        val output = listOf(result.stdout, result.stderr).filter { it.isNotBlank() }.joinToString("\n")
        val rows = Nmap.parse(result.stdout)
        NmapScanHub.update {
            if (!it.running) it else if (!result.reached || result.error != null) {
                it.copy(phase = NmapPhase.FAILED, output = output, error = friendly(result), elapsedMs = elapsed())
            } else {
                it.copy(phase = NmapPhase.DONE, rows = rows, output = output, elapsedMs = elapsed())
            }
        }
        finish()
    }

    private fun stopScan() {
        NmapScanHub.update { if (it.running) it.copy(phase = NmapPhase.STOPPED, elapsedMs = elapsed()) else it }
        worker?.interrupt()
        finish()
    }

    private fun friendly(r: Termux.Output): String = when {
        !r.reached -> getString(R.string.nmap_err_unreachable)
        r.error != null -> getString(R.string.nmap_err_termux, r.error)
        else -> getString(R.string.nmap_err_generic)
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
            this, 1, Intent(this, NmapScanService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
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
        private const val CHANNEL = "nmap-scan"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "com.arend.freedom.tools.portscanner.STOP_NMAP"
        private const val EXTRA_HOST = "host"
        private const val EXTRA_COMMAND = "command"

        fun start(context: Context, host: String, command: String) {
            val intent = Intent(context, NmapScanService::class.java)
                .putExtra(EXTRA_HOST, host)
                .putExtra(EXTRA_COMMAND, command)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, NmapScanService::class.java).setAction(ACTION_STOP),
                )
            }
        }
    }
}
