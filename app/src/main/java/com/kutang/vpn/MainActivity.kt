package com.kutang.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private var pendingHost = ""
    private var pendingPort = 22
    private var pendingUser = ""
    private var pendingPass = ""

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                launchVpnService(pendingHost, pendingPort, pendingUser, pendingPass)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            addJavascriptInterface(Bridge(), "AndroidBridge")
            loadUrl("file:///android_asset/kutang_vpn.html")
        }
        setContentView(webView)
    }

    private fun startVpnWithPermission(host: String, port: Int, user: String, pass: String) {
        pendingHost = host
        pendingPort = port
        pendingUser = user
        pendingPass = pass

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            launchVpnService(host, port, user, pass)
        }
    }

    private fun launchVpnService(host: String, port: Int, user: String, pass: String) {
        val intent = Intent(this, KutangVpnService::class.java).apply {
            action = KutangVpnService.ACTION_CONNECT
            putExtra(KutangVpnService.EXTRA_HOST, host)
            putExtra(KutangVpnService.EXTRA_PORT, port)
            putExtra(KutangVpnService.EXTRA_USER, user)
            putExtra(KutangVpnService.EXTRA_PASS, pass)
        }
        startForegroundService(intent)
    }

    private fun stopVpnService() {
        val intent = Intent(this, KutangVpnService::class.java).apply {
            action = KutangVpnService.ACTION_DISCONNECT
        }
        startService(intent)
    }

    inner class Bridge {
        @JavascriptInterface
        fun connect(host: String, port: Int, user: String, pass: String) {
            runOnUiThread { startVpnWithPermission(host, port, user, pass) }
        }

        @JavascriptInterface
        fun disconnect() {
            runOnUiThread { stopVpnService() }
        }
    }
}