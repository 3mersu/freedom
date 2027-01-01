package com.arend.freedom.core.termux

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reusable app↔Termux bridge for every Freedom tool.
 *
 * Termux (github.com/termux/termux-app) is a full Linux environment without root. Freedom uses it
 * as an optional "backend": the tool builds a command, Termux runs it, and the tool formats the
 * output it gets back. The channel is Termux's documented RUN_COMMAND service
 * (github.com/termux/termux-app/wiki/RUN_COMMAND-Intent):
 *
 *  - Termux must have `allow-external-apps=true` in `~/.termux/termux.properties`.
 *  - Freedom must hold the `com.termux.permission.RUN_COMMAND` permission (granted once by the user).
 *
 * This is the pattern that each tool reuses; see [com.arend.freedom.core.ui.TermuxOption] for the
 * shared "Use Termux" UI and [Scripts] for building the commands that install a tool's package.
 */
object Termux {
    const val PACKAGE = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION = "com.termux.RUN_COMMAND"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"
    private const val RESULT_ACTION = "com.arend.freedom.core.termux.RESULT"

    /** Some commands (package installs, long scans) take a while, so wait generously. */
    const val DEFAULT_TIMEOUT_MIN = 30L

    /** Official install page. The Play Store build is frozen and does not support RUN_COMMAND. */
    const val INSTALL_URL = "https://f-droid.org/packages/com.termux/"

    private val ids = AtomicInteger(1)

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    }.getOrDefault(false)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Asks the user for the RUN_COMMAND permission. The result arrives in the activity's callback. */
    fun requestPermission(activity: Activity, requestCode: Int = 7401) {
        runCatching { activity.requestPermissions(arrayOf(PERMISSION), requestCode) }
    }

    /** Opens the Termux app; false when it is not installed or could not be opened. */
    fun open(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Opens the Termux install page in a browser or store; false when nothing can open it. */
    fun openInstallPage(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(INSTALL_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /** What a Termux command produced. [reached] is false when Termux could not even be contacted. */
    data class Output(
        val stdout: String = "",
        val stderr: String = "",
        val exitCode: Int = 0,
        val error: String? = null,
        val reached: Boolean = true,
    ) {
        /** The command ran and finished cleanly. */
        val ok: Boolean get() = reached && error == null && exitCode == 0
    }

    /**
     * Runs [script] with Termux's bash and blocks until Termux sends the output back (or [timeout]
     * elapses). Call off the main thread. Interrupting the thread aborts the wait and returns an
     * error; the command may keep running inside Termux.
     */
    fun run(context: Context, script: String, timeout: Long = DEFAULT_TIMEOUT_MIN, unit: TimeUnit = TimeUnit.MINUTES): Output {
        val base = Intent(ACTION).setClassName(PACKAGE, SERVICE)
            .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script))
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)

        val id = ids.getAndIncrement()
        val action = "$RESULT_ACTION.$id"
        val latch = CountDownLatch(1)
        var bundle: Bundle? = null
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                bundle = intent.getBundleExtra("result")
                latch.countDown()
            }
        }
        val app = context.applicationContext
        ContextCompat.registerReceiver(app, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            // Mutable: Termux fills in the output. Explicit (setPackage), as Android 14+ requires.
            val flags = PendingIntent.FLAG_ONE_SHOT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(app, id, Intent(action).setPackage(app.packageName), flags)
            base.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
            val started = runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(base) else context.startService(base)
            }.isSuccess
            if (!started) return Output(error = UNREACHABLE, reached = false)
            if (!latch.await(timeout, unit)) return Output(error = "no answer after $timeout $unit", reached = true)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return Output(error = "stopped", reached = true)
        } finally {
            runCatching { app.unregisterReceiver(receiver) }
        }
        return parse(bundle)
    }

    const val UNREACHABLE = "could not reach Termux — is it installed and is allow-external-apps on?"

    private fun parse(b: Bundle?): Output {
        if (b == null) return Output(error = "empty answer from Termux")
        val stdout = b.getString("stdout").orEmpty().trimEnd('\n')
        val stderr = b.getString("stderr").orEmpty().trimEnd('\n')
        val err = b.getInt("err", -1)
        val errmsg = b.getString("errmsg").orEmpty()
        // err > 0 (Activity.RESULT_OK is -1) means Termux itself refused, e.g. allow-external-apps is off.
        if (err > 0) {
            val message = errmsg.lines().firstOrNull { it.isNotBlank() } ?: UNREACHABLE
            return Output(stdout = stdout, stderr = stderr, error = message, reached = true)
        }
        return Output(stdout = stdout, stderr = stderr, exitCode = b.getInt("exitCode", 0))
    }

    /** Ready-made scripts every tool can reuse to check for and install its Linux package. */
    object Scripts {
        /** Prints `ok` when [binary] is on the PATH inside Termux, nothing otherwise. */
        fun has(binary: String): String = "command -v ${shArg(binary)} >/dev/null 2>&1 && echo ok"

        /**
         * Updates the package lists and installs [pkg]. `pkg install` answers prompts itself with
         * `-y`; `DEBIAN_FRONTEND=noninteractive` keeps it from stopping on a config question.
         */
        fun install(pkg: String): String =
            "export DEBIAN_FRONTEND=noninteractive; yes | pkg install -y ${shArg(pkg)}"

        private fun shArg(s: String) = "'" + s.replace("'", "'\\''") + "'"
    }
}
