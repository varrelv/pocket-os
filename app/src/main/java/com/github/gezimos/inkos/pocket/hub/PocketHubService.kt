package com.github.gezimos.inkos.pocket.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.github.gezimos.inkos.R
import java.net.Inet4Address
import java.net.InetAddress

/** Foreground service that owns the Pocket Hub server while (and only while) the user has it switched on. */
class PocketHubService : Service() {
    companion object {
        private const val CHANNEL = "pocket_hub"
        private const val NOTIF_ID = 4201
        const val ACTION_STOP = "pocket.hub.STOP"
    }

    private var server: HubServer? = null
    private var mdns: HubMdns? = null
    private var cpuLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val main = Handler(Looper.getMainLooper())
    /** Every 30 s: bring the server back if it is down and Wi-Fi is up, and follow IP changes the callbacks missed. */
    private val watchdog = object : Runnable {
        override fun run() { onNetworkChanged(); main.postDelayed(this, 30_000) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        HubAuth.init(this)
        if (intent?.action == ACTION_STOP) {
            PocketHub.setEnabled(this, false)
            startInForeground("Stopping…")
            stopSelf(); return START_NOT_STICKY
        }
        // A null intent is Android restarting the service after it ended the process: only honour it while Pocket Hub is still switched on.
        if (intent == null && !PocketHub.isEnabled(this)) { stopSelf(); return START_NOT_STICKY }
        PocketHub.setEnabled(this, true)
        PocketHub.set { it.copy(enabled = true) }
        startInForeground("Starting…")
        acquireLocks()
        watchNetwork()
        if (server == null) launch(PocketHub.lastPort(this))
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, 30_000)
        return START_STICKY // Pocket Hub stays on until the user stops it; Android may still end it
    }

    private fun launch(preferredPort: Int = PocketHub.BASE_PORT) {
        val ip = wifiIp()
        if (ip == null) { waitForWifi(); return }
        val ports = listOf(preferredPort) + (PocketHub.BASE_PORT..PocketHub.LAST_PORT).filter { it != preferredPort }
        for (p in ports) {
            try {
                val srv = HubServer(applicationContext, ip, p)
                srv.start()
                server = srv
                PocketHub.rememberPort(this, p)
                val ok = (mdns ?: HubMdns(applicationContext).also { mdns = it }).start(ip)
                val now = System.currentTimeMillis()
                PocketHub.set { it.copy(enabled = true, running = true, starting = false, waiting = false, mdns = ok, ip = ip.hostAddress, port = p, error = null, startedAt = now, lastActivity = now) }
                if (HubAuth.pairing.value == null && HubAuth.sessions.value.isEmpty()) HubAuth.newPairing()
                startInForeground("${PocketHub.HOSTNAME}:$p · ${ip.hostAddress}")
                return
            } catch (_: Exception) {
                // port in use: try the next one
            }
        }
        PocketHub.set { it.copy(running = false, starting = false, waiting = true, error = "No free port between ${PocketHub.BASE_PORT} and ${PocketHub.LAST_PORT}. Retrying.") }
        startInForeground("Waiting for a free port")
    }

    /** No Wi-Fi: keep the service (and the browser pairings) and wait. The watchdog and network callbacks bring the server back. */
    private fun waitForWifi() {
        server?.stop(); server = null
        mdns?.stop()
        PocketHub.set { it.copy(enabled = true, running = false, starting = false, waiting = true, mdns = false, ip = null, error = null) }
        startInForeground("Waiting for Wi-Fi")
    }

    /** Wi-Fi came, went or changed address: rebind on the new address, keeping the port and the name. */
    private fun onNetworkChanged() {
        if (!PocketHub.isEnabled(this)) return
        val ip = wifiIp()
        val cur = PocketHub.state.value
        if (ip == null) { if (server != null || !cur.waiting) waitForWifi(); return }
        if (server != null && ip.hostAddress == cur.ip) return
        server?.stop(); server = null
        launch(cur.port.takeIf { it > 0 } ?: PocketHub.lastPort(this))
    }

    private fun wifiIp(): InetAddress? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && HubServer.isLocal(it) }?.let { return it }
        }
        return null
    }

    private fun watchNetwork() {
        if (netCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { main.postDelayed({ onNetworkChanged() }, 1500) }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { main.postDelayed({ onNetworkChanged() }, 1500) }
            override fun onLost(network: Network) { main.postDelayed({ onNetworkChanged() }, 1500) }
        }
        try {
            cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
            netCallback = cb
        } catch (_: Exception) {}
    }

    /** Keeps Wi-Fi and the CPU awake so the page still loads while the e-reader screen sleeps (costs battery; stops with Pocket Hub). */
    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (cpuLock == null) try {
            cpuLock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketOS:Hub").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {}
        if (wifiLock != null) return
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketOS:Hub").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {}
    }

    private fun startInForeground(text: String) {
        val n = notification(text)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIF_ID, n)
        } catch (_: Exception) {
            PocketHub.setEnabled(this, false)
            PocketHub.set { HubState(error = "Android did not allow Pocket Hub to start.") }
            stopSelf()
        }
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Pocket Hub", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 4202, Intent(this, PocketHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 4203, Intent(this, PocketHubService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Pocket Hub").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        server?.stop(); server = null
        try { wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
        try { cpuLock?.release() } catch (_: Exception) {}
        cpuLock = null
        mdns?.stop(); mdns = null
        netCallback?.let { cb -> try { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (_: Exception) {} }
        netCallback = null
        HubAuth.clearPairing()
        val err = PocketHub.state.value.error
        PocketHub.set { HubState(error = err, enabled = PocketHub.isEnabled(this)) }
        super.onDestroy()
    }
}
