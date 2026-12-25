package com.kutang.vpn

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startKutangVpn()
        } else {
            sendStatusToWeb("DISCONNECTED", "Izin VPN ditolak pengguna")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            webViewClient = WebViewClient()
            addJavascriptInterface(VpnBridge(), "AndroidVPN")
            loadUrl("file:///android_asset/kutang_vpn.html")
        }
        setContentView(webView)
    }

    private fun startKutangVpn() {
        val intent = Intent(this, KutangVpnService::class.java).apply {
            action = KutangVpnService.ACTION_CONNECT
        }
        startForegroundService(intent)
        sendStatusToWeb("CONNECTED", "Tunnel VpnService aktif")
    }

    private fun stopKutangVpn() {
        val intent = Intent(this, KutangVpnService::class.java).apply {
            action = KutangVpnService.ACTION_DISCONNECT
        }
        startService(intent)
        sendStatusToWeb("DISCONNECTED", "Tunnel dihentikan")
    }

    private fun sendStatusToWeb(state: String, message: String) {
        val safeMsg = message.replace("'", "\\'")
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onVpnStatus && window.onVpnStatus('$state', '$safeMsg');",
                null
            )
        }
    }

    inner class VpnBridge {
        @JavascriptInterface
        fun connect() {
            val prepareIntent = VpnService.prepare(this@MainActivity)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                startKutangVpn()
            }
        }

        @JavascriptInterface
        fun disconnect() {
            stopKutangVpn()
        }
    }
}
