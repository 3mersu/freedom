package com.arend.freedom.tools.netcat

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.arend.freedom.core.FreedomLocale
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors

/**
 * Freedom "Netcat": holds the raw socket so the listener keeps running — and the reverse shell stays
 * connected — while the user switches to another app. It is a foreground service with a persistent
 * notification exactly so Android does not kill it to free memory. Status and the transcript go to
 * [NetcatHub]; the screen only reads them and sends through [NetcatHub.send].
 */
class NetcatService : Service() {
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var tcp: Socket? = null
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var udpTarget: InetSocketAddress? = null
    /** True once we are tearing down on purpose, so a socket closing isn't reported as an error. */
    @Volatile private var closing = false
    private var worker: Thread? = null
    private val writer = Executors.newSingleThreadExecutor()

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
        if (intent?.action == ACTION_STOP) {
            if (NetcatHub.status.value.busy) info(getString(R.string.log_stopped))
            teardown(Phase.CLOSED)
            return START_NOT_STICKY
        }
        // startForegroundService obliges us to call startForeground within a few seconds, so do it
        // first thing — even on the guarded path below, to keep that promise.
        startForegroundSafely(getString(R.string.note_working))
        // The UI disables Start while busy; this guards against a stray second start anyway.
        if (worker?.isAlive == true) return START_NOT_STICKY

        val mode = if (intent?.getStringExtra(EXTRA_MODE) == Mode.CONNECT.name) Mode.CONNECT else Mode.LISTEN
        val protocol = if (intent?.getStringExtra(EXTRA_PROTOCOL) == Protocol.UDP.name) Protocol.UDP else Protocol.TCP
        val host = intent?.getStringExtra(EXTRA_HOST).orEmpty()
        val port = intent?.getIntExtra(EXTRA_PORT, 0) ?: 0

        closing = false
        NetcatHub.reset(
            NetStatus(
                phase = Phase.CONNECTING,
                mode = mode,
                protocol = protocol,
                localPort = if (mode == Mode.LISTEN) port else 0,
                remoteHost = host,
                remotePort = if (mode == Mode.CONNECT) port else 0,
            ),
        )
        NetcatHub.attachSink(::enqueue)

        worker = Thread({
            when (mode) {
                Mode.LISTEN -> runListener(port)
                Mode.CONNECT -> if (protocol == Protocol.UDP) runUdpClient(host, port) else runTcpClient(host, port)
            }
        }, "netcat").apply { start() }
        // A dead connection can't be recreated from a null intent, so don't let Android restart us.
        return START_NOT_STICKY
    }

    // --- Listener (TCP) -------------------------------------------------------------------------

    private fun runListener(port: Int) {
        try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port)) // all interfaces (0.0.0.0)
            }
            serverSocket = server
            NetcatHub.update { it.copy(phase = Phase.LISTENING, localPort = server.localPort) }
            notifyStatus()
            info(getString(R.string.log_listening, server.localPort))
            Net.localIps().forEach { info(getString(R.string.log_reachable, it, server.localPort)) }
            val socket = server.accept() // blocks until a peer connects, or we close it
            runCatching { server.close() }
            serverSocket = null
            startTcpRelay(socket)
        } catch (e: Exception) {
            if (!closing) fail(friendly(e, port))
        }
    }

    // --- Client ---------------------------------------------------------------------------------

    private fun runTcpClient(host: String, port: Int) {
        try {
            info(getString(R.string.log_connecting, host, port))
            val socket = Socket()
            tcp = socket
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            startTcpRelay(socket)
        } catch (e: Exception) {
            if (!closing) fail(friendly(e, port))
        }
    }

    private fun runUdpClient(host: String, port: Int) {
        try {
            val address = InetAddress.getByName(host)
            val socket = DatagramSocket()
            udp = socket
            udpTarget = InetSocketAddress(address, port)
            socket.connect(address, port)
            NetcatHub.update { it.copy(phase = Phase.CONNECTED, remoteHost = address.hostAddress.orEmpty(), remotePort = port) }
            notifyStatus()
            info(getString(R.string.log_udp_ready, address.hostAddress.orEmpty(), port))
            val packet = DatagramPacket(ByteArray(UDP_BUFFER), UDP_BUFFER)
            while (true) {
                socket.receive(packet) // blocks until a datagram arrives from the peer, or we close it
                if (packet.length > 0) {
                    NetcatHub.received.addAndGet(packet.length.toLong())
                    NetcatHub.add(Dir.IN, String(packet.data, 0, packet.length, Charsets.UTF_8))
                }
            }
        } catch (e: Exception) {
            if (!closing) fail(friendly(e, port))
        }
    }

    // --- Shared relay ---------------------------------------------------------------------------

    private fun startTcpRelay(socket: Socket) {
        tcp = socket
        out = socket.getOutputStream()
        val remote = socket.inetAddress?.hostAddress.orEmpty()
        NetcatHub.update { it.copy(phase = Phase.CONNECTED, remoteHost = remote, remotePort = socket.port) }
        notifyStatus()
        info(getString(R.string.log_connected, remote, socket.port))
        readLoop(socket.getInputStream())
    }

    private fun readLoop(input: InputStream) {
        val buf = ByteArray(READ_BUFFER)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) {
                    NetcatHub.received.addAndGet(n.toLong())
                    NetcatHub.add(Dir.IN, String(buf, 0, n, Charsets.UTF_8))
                }
            }
        } catch (_: Exception) {
            // Reading a socket we are closing throws; that is the normal stop path.
        }
        if (!closing) {
            info(getString(R.string.log_closed_remote))
            teardown(Phase.CLOSED)
        }
    }

    /** Called from the UI thread; the actual socket write happens on the single writer thread, in order. */
    private fun enqueue(bytes: ByteArray) {
        writer.execute {
            try {
                val datagram = udp
                if (datagram != null) {
                    val target = udpTarget ?: return@execute
                    datagram.send(DatagramPacket(bytes, bytes.size, target.address, target.port))
                } else {
                    val stream = out ?: return@execute
                    stream.write(bytes)
                    stream.flush()
                }
                NetcatHub.sent.addAndGet(bytes.size.toLong())
                NetcatHub.add(Dir.OUT, String(bytes, Charsets.UTF_8))
            } catch (e: Exception) {
                if (!closing) NetcatHub.add(Dir.ERROR, getString(R.string.log_send_failed, e.message.orEmpty()))
            }
        }
    }

    // --- Teardown & notification ----------------------------------------------------------------

    private fun fail(message: String) {
        NetcatHub.update { it.copy(phase = Phase.FAILED, error = message) }
        NetcatHub.add(Dir.ERROR, message)
        teardown(keepStatus = true)
    }

    private fun teardown(phase: Phase = Phase.CLOSED, keepStatus: Boolean = false) {
        closing = true
        if (!keepStatus) NetcatHub.update { if (it.phase == Phase.FAILED) it else it.copy(phase = phase) }
        closeSockets()
        NetcatHub.detachSink()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun closeSockets() {
        runCatching { serverSocket?.close() }
        runCatching { tcp?.close() }
        runCatching { udp?.close() }
        serverSocket = null
        tcp = null
        udp = null
        out = null
        udpTarget = null
    }

    override fun onDestroy() {
        closing = true
        closeSockets()
        NetcatHub.detachSink()
        writer.shutdownNow()
        super.onDestroy()
    }

    private fun info(text: String) = NetcatHub.add(Dir.INFO, text)

    private fun startForegroundSafely(text: String) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION, notification(text), type) }
    }

    private fun notifyStatus() {
        val s = NetcatHub.status.value
        val text = when (s.phase) {
            Phase.LISTENING -> getString(R.string.note_listening, s.localPort)
            Phase.CONNECTED -> getString(R.string.note_connected, s.remoteHost, s.remotePort)
            else -> getString(R.string.note_working)
        }
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(text)) }
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, NetcatService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_netcat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    private fun friendly(e: Exception, port: Int): String {
        val msg = e.message.orEmpty()
        return when {
            e is UnknownHostException -> getString(R.string.err_host)
            e is SocketTimeoutException || msg.contains("ETIMEDOUT", true) -> getString(R.string.err_timeout)
            msg.contains("EACCES", true) || msg.contains("Permission denied", true) ->
                if (Net.isPrivileged(port)) getString(R.string.err_privileged, port) else getString(R.string.err_permission)
            msg.contains("EADDRINUSE", true) || msg.contains("in use", true) -> getString(R.string.err_in_use, port)
            msg.contains("ECONNREFUSED", true) || msg.contains("refused", true) -> getString(R.string.err_refused)
            msg.contains("ENETUNREACH", true) || msg.contains("unreachable", true) -> getString(R.string.err_unreachable)
            else -> getString(R.string.err_generic, msg)
        }
    }

    companion object {
        private const val CHANNEL = "netcat"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "com.arend.freedom.tools.netcat.STOP"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_PROTOCOL = "protocol"
        private const val EXTRA_HOST = "host"
        private const val EXTRA_PORT = "port"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_BUFFER = 16 * 1024
        private const val UDP_BUFFER = 64 * 1024

        /** Start listening for an incoming TCP connection on [port]. */
        fun listen(context: Context, port: Int) = start(context, Mode.LISTEN, Protocol.TCP, "", port)

        /** Connect out to [host]:[port] over TCP or UDP. */
        fun connect(context: Context, protocol: Protocol, host: String, port: Int) =
            start(context, Mode.CONNECT, protocol, host, port)

        fun stop(context: Context) =
            context.startService(Intent(context, NetcatService::class.java).setAction(ACTION_STOP))

        private fun start(context: Context, mode: Mode, protocol: Protocol, host: String, port: Int) {
            val intent = Intent(context, NetcatService::class.java)
                .putExtra(EXTRA_MODE, mode.name)
                .putExtra(EXTRA_PROTOCOL, protocol.name)
                .putExtra(EXTRA_HOST, host)
                .putExtra(EXTRA_PORT, port)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
