package com.arend.freedom.terminal

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Talks to Termux through its documented RUN_COMMAND service
 * (github.com/termux/termux-app/wiki/RUN_COMMAND-Intent). Termux must have
 * allow-external-apps=true in ~/.termux/termux.properties; the user grants
 * com.termux.permission.RUN_COMMAND to Freedom.
 */
object Termux {
    const val PACKAGE = "com.termux"
    private const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION = "com.termux.RUN_COMMAND"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"
    private const val RESULT_ACTION = "com.arend.freedom.terminal.TERMUX_RESULT"
    private const val TIMEOUT_MIN = 30L
    private val ids = AtomicInteger(1)

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    }.getOrDefault(false)

    fun open(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun requestPermission(activity: Activity) {
        runCatching { activity.requestPermissions(arrayOf(PERMISSION), 7001) }
    }

    /** Blocking: call off the main thread. */
    fun run(context: Context, script: String, session: Boolean): List<Line> {
        val base = Intent(ACTION).setClassName(PACKAGE, SERVICE)
            .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script))
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", !session)
        if (session) {
            // "0": open Termux on the new session.
            base.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            return if (start(context, base)) listOf(Line("opened in Termux"))
            else listOf(Line("termux: could not reach Termux. Type 'termux setup'.", Line.Kind.ERR))
        }

        val id = ids.getAndIncrement()
        val action = "$RESULT_ACTION.$id"
        val latch = CountDownLatch(1)
        var result: Bundle? = null
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                result = intent.getBundleExtra("result")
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
            if (!start(context, base)) {
                return listOf(Line("termux: could not reach Termux. Type 'termux setup'.", Line.Kind.ERR))
            }
            if (!latch.await(TIMEOUT_MIN, TimeUnit.MINUTES)) {
                return listOf(Line("termux: no answer after $TIMEOUT_MIN min (it may still be running)", Line.Kind.ERR))
            }
        } finally {
            runCatching { app.unregisterReceiver(receiver) }
        }
        return toLines(result)
    }

    private fun start(context: Context, intent: Intent): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
    }.isSuccess

    private fun toLines(b: Bundle?): List<Line> {
        if (b == null) return listOf(Line("termux: empty answer", Line.Kind.ERR))
        val out = mutableListOf<Line>()
        b.getString("stdout").orEmpty().trimEnd('\n').takeIf { it.isNotEmpty() }?.lines()?.forEach { out += Line(it) }
        b.getString("stderr").orEmpty().trimEnd('\n').takeIf { it.isNotEmpty() }?.lines()?.forEach { out += Line(it, Line.Kind.ERR) }
        val err = b.getInt("err", -1)
        val errmsg = b.getString("errmsg").orEmpty()
        // err > 0 (Activity.RESULT_OK is -1) means Termux itself refused, e.g. allow-external-apps is off.
        if (err > 0 && errmsg.isNotBlank()) {
            out += Line("termux: " + errmsg.lines().first { it.isNotBlank() }, Line.Kind.ERR)
            out += Line("Type 'termux setup' for help.")
        }
        val code = b.getInt("exitCode", 0)
        if (code != 0) out += Line("[exit $code]", Line.Kind.CMD)
        return out
    }
}
