package com.kutang.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.Properties
import java.util.concurrent.Executors

class KutangVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var sshSession: Session? = null
    private var tunProcess: Process? = null
    private val executor = Executors.newSingleThreadExecutor()

    companion object {
        const val ACTION_CONNECT = "com.kutang.vpn.CONNECT"
        const val ACTION_DISCONNECT = "com.kutang.vpn.DISCONNECT"
        const val EXTRA_HOST = "extra_host"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_USER = "extra_user"
        const val EXTRA_PASS = "extra_pass"

        private const val TAG = "KutangVpn"
        private const val CHANNEL_ID = "kutang_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val SOCKS_PORT = 1080
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val host = intent.getStringExtra(EXTRA_HOST) ?: ""
                val port = intent.getIntExtra(EXTRA_PORT, 22)
                val user = intent.getStringExtra(EXTRA_USER) ?: ""
                val pass = intent.getStringExtra(EXTRA_PASS) ?: ""

                startForeground(NOTIFICATION_ID, buildNotification("Menghubungkan ke SSH..."))
                startTunnel(host, port, user, pass)
            }
            ACTION_DISCONNECT -> {
                closeVpn()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startTunnel(host: String, port: Int, user: String, pass: String) {
        executor.execute {
            try {
                if (host.isBlank() || user.isBlank()) {
                    Log.e(TAG, "Host atau username SSH kosong")
                    updateNotification("Gagal: Host/User kosong")
                    return@execute
                }

                // 1. Koneksi SSH dengan protect(socket) agar tidak loop
                val jsch = JSch()
                val session = jsch.getSession(user, host, port)
                session.setPassword(pass)

                val config = Properties()
                config["StrictHostKeyChecking"] = "no"
                session.setConfig(config)

                session.socketFactory = object : SocketFactory {
                    override fun createSocket(host: String?, port: Int): Socket {
                        val socket = Socket(host, port)
                        protect(socket)
                        return socket
                    }

                    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
                    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
                }

                session.connect(15000)
                // Buka SOCKS5 proxy lokal di 127.0.0.1:1080
                session.setPortForwardingD("127.0.0.1", SOCKS_PORT)
                sshSession = session
                Log.i(TAG, "SSH terhubung & SOCKS5 aktif di 127.0.0.1:$SOCKS_PORT")

                // 2. Bangun antarmuka TUN
                val builder = Builder()
                    .setSession("KUTANG VPN")
                    .setMtu(1500)
                    .addAddress("10.0.0.2", 32)
                    .addDnsServer("1.1.1.1")
                    .addRoute("0.0.0.0", 0)
                    .addDisallowedApplication(packageName)

                val pfd = builder.establish() ?: run {
                    Log.e(TAG, "Gagal membuat vpnInterface")
                    updateNotification("Gagal membuat TUN")
                    return@execute
                }
                vpnInterface = pfd

                // 3. Buat file konfigurasi hev-socks5-tunnel (YAML)
                val configFile = File(filesDir, "hev_tun.yml")
                val yamlConfig = """
                    tunnel:
                      name: tun0
                      mtu: 1500
                    socks5:
                      port: $SOCKS_PORT
                      address: 127.0.0.1
                      udp: 'udp'
                    misc:
                      task-stack-size: 81920
                      log-level: warn
                """.trimIndent()
                configFile.writeText(yamlConfig)

                // 4. Jalankan libtun2socks.so dengan detachFd()
                val tunBinary = File(applicationInfo.nativeLibraryDir, "libtun2socks.so")
                if (!tunBinary.exists()) {
                    Log.e(TAG, "Binary tidak ditemukan di: ${tunBinary.absolutePath}")
                    updateNotification("Error: libtun2socks.so hilang")
                    return@execute
                }

                val fd = pfd.detachFd()
                val process = ProcessBuilder(
                    tunBinary.absolutePath,
                    configFile.absolutePath,
                    "--tun-fd",
                    fd.toString()
                )
                    .redirectErrorStream(true)
                    .start()

                tunProcess = process
                updateNotification("KUTANG VPN Terhubung")
                Log.i(TAG, "hev-socks5-tunnel berjalan dengan fd=$fd")

                // Baca log output dari engine
                process.inputStream.bufferedReader().forEachLine { line ->
                    Log.d(TAG, "tun2socks: $line")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error saat memulai tunnel: ${e.message}", e)
                updateNotification("Gagal: ${e.message}")
                closeVpn()
            }
        }
    }

    private fun closeVpn() {
        try {
            tunProcess?.destroy()
            tunProcess = null
        } catch (_: Exception) {}

        try {
            sshSession?.disconnect()
            sshSession = null
        } catch (_: Exception) {}

        try {
            vpnInterface?.close()
            vpnInterface = null
        } catch (_: Exception) {}
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KUTANG VPN Status",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setContentTitle("KUTANG VPN")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
    }

    override fun onDestroy() {
        closeVpn()
        executor.shutdownNow()
        super.onDestroy()
    }
}