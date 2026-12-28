package com.arend.freedom.tools.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.arend.freedom.core.FreedomLocale
import com.arend.freedom.tools.vpn.engine.Credentials
import com.arend.freedom.tools.vpn.engine.Failure
import com.arend.freedom.tools.vpn.engine.Profile
import com.arend.freedom.tools.vpn.engine.TunnelConfig
import com.arend.freedom.tools.vpn.engine.VpnException

/** Keeps the VPN up while the app is closed. */
class TunnelService : VpnService() {
    private lateinit var store: ProfileStore
    private val main = Handler(Looper.getMainLooper())
    private var connector: Connector? = null
    private var network: Network? = null
    /** Counts the starts, so what an old connection still reports doesn't touch the new one. */
    private var turn = 0

    private val networks = object : ConnectivityManager.NetworkCallback() {
        // This app stays out of its own VPN, so the default network here is the real one.
        override fun onAvailable(available: Network) {
            main.post {
                val changed = network != null && network != available
                network = available
                if (changed) connector?.reconnect()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(FreedomLocale.wrap(newBase))

    override fun onCreate() {
        super.onCreate()
        store = ProfileStore(this)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        }
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networks)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopVpn(); return START_NOT_STICKY }
        // Without a name it is Android starting it: "always-on VPN", or after it ended the app to free memory.
        val name = intent?.getStringExtra(EXTRA_PROFILE) ?: store.last
        val status = VpnStatus(Phase.CONNECTING, name)
        val shown = runCatching {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
            ServiceCompat.startForeground(this, NOTIFICATION, notification(status), type)
        }
        val profile = try {
            // Android only lets a VPN app with the user's consent do this.
            shown.exceptionOrNull()?.let { throw VpnException(Failure.TUNNEL, it.message.orEmpty(), it) }
            name?.let { store.load(it) } ?: throw VpnException(Failure.BAD_FILE, name.orEmpty())
        } catch (e: VpnException) {
            VpnHub.set(VpnStatus(Phase.FAILED, name, error = e))
            stopVpn(keepStatus = true)
            return START_NOT_STICKY
        }
        val typed = intent?.getStringExtra(EXTRA_USER)?.let { Credentials(it, intent.getStringExtra(EXTRA_PASSWORD).orEmpty()) }
        val inline = profile.inlinePassword?.let { Credentials(profile.inlineUser.orEmpty(), it) }
        start(name, profile, if (profile.needsPassword) typed ?: inline ?: store.credentials(name) ?: Credentials("", "") else null)
        store.last = name
        return START_STICKY
    }

    private fun start(name: String, profile: Profile, credentials: Credentials?) {
        val old = connector
        val mine = ++turn
        VpnHub.clear()
        VpnHub.set(VpnStatus(Phase.CONNECTING, name))
        if (profile.ignored.isNotEmpty()) VpnHub.log("Not used from the file: ${profile.ignored.joinToString()}")
        if (!profile.requireServerCertificate) VpnHub.log("Warning: the file has no \"remote-cert-tls server\"")
        val next = Connector(
            name, profile, credentials,
            openTun = { config, onPacket -> openTun(name, config, onPacket) },
            protectUdp = { protect(it) },
            protectTcp = { protect(it) },
            onStatus = { status -> main.post { if (mine == turn) show(status) } },
        )
        connector = next
        // Ending a connection uses the network, and the new one waits for it.
        Thread({ old?.stop(); next.start() }, "vpn-start").start()
    }

    private fun show(status: VpnStatus) {
        VpnHub.set(status)
        when (status.phase) {
            Phase.FAILED -> stopVpn(keepStatus = true)
            Phase.OFF -> stopVpn()
            else -> getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(status))
        }
    }

    private fun openTun(name: String, config: TunnelConfig, onPacket: (ByteArray, Int) -> Unit): Tun {
        try {
            val builder = Builder().setSession(name).setMtu(config.mtu).setBlocking(false).setConfigureIntent(openApp())
            config.addresses.forEach { builder.addAddress(it.address, it.prefix) }
            for (route in config.routes) {
                // One strange route isn't worth losing the others.
                runCatching { builder.addRoute(route.address, route.prefix) }.onFailure { VpnHub.log("Android refused the route $route: ${it.message}") }
            }
            config.dns.forEach { builder.addDnsServer(it) }
            config.domains.forEach { builder.addSearchDomain(it) }
            // Android blocks a kind of address that the VPN doesn't have. That is right when everything goes through
            // it, but otherwise it would only cut the IPv6 of the other apps.
            if (!config.everything) { builder.allowFamily(OsConstants.AF_INET); builder.allowFamily(OsConstants.AF_INET6) }
            builder.addDisallowedApplication(packageName)
            if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
            val fd = builder.establish() ?: throw VpnException(Failure.TUNNEL, "no permission")
            return Tun(fd, config, onPacket)
        } catch (e: VpnException) {
            throw e
        } catch (e: Exception) {
            throw VpnException(Failure.TUNNEL, e.message.orEmpty(), e)
        }
    }

    private fun stopVpn(keepStatus: Boolean = false) {
        turn++
        val old = connector
        connector = null
        Thread({ old?.stop() }, "vpn-stop").start()
        if (!keepStatus) VpnHub.set(VpnStatus())
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** The user turned on another VPN, or removed the permission of this one. */
    override fun onRevoke() = stopVpn()

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networks)
        if (connector != null) stopVpn()
        super.onDestroy()
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(status: VpnStatus): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, TunnelService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val text = when (status.phase) {
            Phase.CONNECTED -> getString(R.string.notification_up, status.config?.addresses?.firstOrNull()?.address?.hostAddress.orEmpty())
            Phase.WAITING -> getString(R.string.waiting)
            else -> getString(R.string.connecting)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_vpn)
            .setContentTitle(status.profile ?: getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(0, getString(R.string.disconnect), stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "vpn"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "com.arend.freedom.tools.vpn.STOP"
        private const val EXTRA_PROFILE = "profile"
        private const val EXTRA_USER = "user"
        private const val EXTRA_PASSWORD = "password"

        /** Call it only after VpnService.prepare says that the user allowed it. */
        fun connect(context: Context, profile: String, credentials: Credentials?) {
            val intent = Intent(context, TunnelService::class.java).putExtra(EXTRA_PROFILE, profile)
                .putExtra(EXTRA_USER, credentials?.user).putExtra(EXTRA_PASSWORD, credentials?.password)
            ContextCompat.startForegroundService(context, intent)
        }

        fun disconnect(context: Context) {
            context.startService(Intent(context, TunnelService::class.java).setAction(ACTION_STOP))
        }
    }
}
