package com.marufmod.network

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class LocalVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var proxy: DirectSocks5Proxy? = null
    private val stopping = AtomicBoolean(false)
    @Volatile private var tunnelStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            sendState(STATE_OFF)
            return START_NOT_STICKY
        }
        if (tunnelStarted) return START_STICKY
        startNotification()
        sendState(STATE_STARTING)
        startTunnel()
        return START_STICKY
    }

    private fun startNotification() {
        val channel = "maruf_local_vpn"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "MARUF Local VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LocalVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("MARUF Local VPN")
            .setContentText("Local traffic forwarding is active")
            .setOngoing(true)
            .addAction(0, "Stop VPN", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(71, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(71, notification)
        }
    }

    private fun startTunnel() {
        stopping.set(false)
        Thread {
            try {
                val cm = getSystemService(ConnectivityManager::class.java)
                val active = cm.activeNetwork
                val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
                val upstream = if (
                    active != null &&
                    activeCaps != null &&
                    activeCaps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !activeCaps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                ) {
                    active
                } else {
                    cm.allNetworks.firstOrNull { network ->
                        val caps = cm.getNetworkCapabilities(network)
                        caps != null &&
                            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                            !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                    } ?: throw IllegalStateException("No validated underlying Internet network")
                }
                if (stopping.get()) return@Thread
                if (!cm.bindProcessToNetwork(upstream)) {
                    throw IllegalStateException("Cannot bind direct Internet network")
                }

                val builder = Builder()
                    .setSession("MARUF Local VPN")
                    .setMtu(1500)
                    .addAddress("198.18.0.1", 32)
                    .addAddress("fc00::1", 128)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("2606:4700:4700::1111")
                    .addRoute("0.0.0.0", 0)
                    .addRoute("::", 0)

                if (Build.VERSION.SDK_INT >= 33) {
                    listOf(
                        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16",
                        "169.254.0.0/16", "fc00::/7", "fe80::/10"
                    ).forEach { route ->
                        val parts = route.split("/")
                        builder.excludeRoute(
                            android.net.IpPrefix(InetAddress.getByName(parts[0]), parts[1].toInt())
                        )
                    }
                }

                tun = builder.establish()
                    ?: throw IllegalStateException("Android did not establish the VPN interface")
                if (stopping.get()) {
                    tun?.close()
                    tun = null
                    return@Thread
                }

                proxy = DirectSocks5Proxy(this).also { it.start() }
                val config = File(cacheDir, "hev-local.yml")
                config.writeText(
                    """
                    tunnel:
                      mtu: 1500
                      ipv4: 198.18.0.1
                      ipv6: 'fc00::1'
                      icmp: 'reply'
                    socks5:
                      address: 127.0.0.1
                      port: 10808
                      udp: 'udp'
                    misc:
                      log-level: warn
                    """.trimIndent()
                )

                tunnelStarted = TProxyService.TProxyStartService(config.absolutePath, tun!!.fd)
                if (!tunnelStarted) {
                    throw IllegalStateException("TUN forwarding engine failed to start")
                }
                getSharedPreferences("maruf_state", MODE_PRIVATE)
                    .edit().putBoolean("vpn_on", true).apply()
                sendState(STATE_ON)
            } catch (error: Throwable) {
                val message = error.message ?: error.javaClass.simpleName
                stopTunnel()
                sendState(STATE_ERROR, message)
            }
        }.start()
    }

    private fun stopTunnel() {
        if (stopping.getAndSet(true) && !tunnelStarted && tun == null) return
        runCatching { if (TProxyService.TProxyIsRunning()) TProxyService.TProxyStopService() }
        tunnelStarted = false
        getSharedPreferences("maruf_state", MODE_PRIVATE)
            .edit().putBoolean("vpn_on", false).apply()
        proxy?.stop()
        proxy = null
        runCatching { getSystemService(ConnectivityManager::class.java).bindProcessToNetwork(null) }
        runCatching { tun?.close() }
        tun = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        stopSelf()
    }

    private fun sendState(state: String, message: String? = null) {
        sendBroadcast(
            Intent(ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(EXTRA_STATE, state)
                .putExtra(EXTRA_MESSAGE, message)
        )
    }

    override fun onRevoke() {
        stopTunnel()
        sendState(STATE_OFF)
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = super.onBind(intent)

    companion object {
        const val ACTION_START = "com.marufmod.network.VPN_START"
        const val ACTION_STOP = "com.marufmod.network.VPN_STOP"
        const val ACTION_STATUS = "com.marufmod.network.VPN_STATUS"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val STATE_STARTING = "starting"
        const val STATE_ON = "on"
        const val STATE_OFF = "off"
        const val STATE_ERROR = "error"
    }
}
