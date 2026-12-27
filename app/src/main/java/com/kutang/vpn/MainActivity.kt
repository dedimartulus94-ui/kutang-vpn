val intent = Intent(this, KutangVpnService::class.java).apply {
    action = KutangVpnService.ACTION_CONNECT
    putExtra(KutangVpnService.EXTRA_HOST, host)
    putExtra(KutangVpnService.EXTRA_PORT, port)
    putExtra(KutangVpnService.EXTRA_USER, user)
    putExtra(KutangVpnService.EXTRA_PASS, pass)
}
startForegroundService(intent)