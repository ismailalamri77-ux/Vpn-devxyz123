package com.devxyz123.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File

class SocksVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopTunnel()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1002, notification())
        val builder = Builder()
            .setSession("DevXYZ Tunnel Pro")
            .setMtu(8500)
            .addAddress("198.18.0.1", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("1.0.0.1")
        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {}
        tun = builder.establish()
        val fd = tun?.fd ?: return START_NOT_STICKY
        val config = File(filesDir, "hev-socks5-tunnel.yml")
        config.writeText(
            """
            tunnel:
              mtu: 8500
              ipv4: 198.18.0.1
            socks5:
              port: 1080
              address: 127.0.0.1
              udp: 'tcp'
            misc:
              task-stack-size: 20480
              connect-timeout: 5000
              read-write-timeout: 60000
              limit-nofile: 65535
            """.trimIndent()
        )
        Thread {
            try {
                hev.sockstun.TProxyService.TProxyStartService(config.absolutePath, fd)
            } catch (_: Exception) {}
        }.start()
        return START_STICKY
    }

    private fun notification(): Notification {
        val channelId = "devxyz_tunnel_pro_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(channelId, "DevXYZ Tunnel Pro", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, channelId)
            .setContentTitle("DevXYZ Tunnel Pro Terhubung")
            .setContentText("VPN SSH aktif, koneksi kamu terlindungi")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun stopTunnel() {
        try { hev.sockstun.TProxyService.TProxyStopService() } catch (_: Exception) {}
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        stopForeground(true)
    }

    override fun onRevoke() {
        stopTunnel()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

}
