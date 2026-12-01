package com.mahmoud.vpnpro

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.IOpenVPNServiceInternal
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VPNLaunchHelper
import de.blinkt.openvpn.core.VpnStatus
import java.io.StringReader

/** الربط الحقيقي مع مكتبة ics-openvpn (OpenVPN for Android). */
object OvpnBackend {
    private var listening = false
    private val listener = object : VpnStatus.StateListener {
        override fun updateState(state: String?, logmessage: String?, localizedResId: Int, level: ConnectionStatus?, intent: Intent?) {
            when (level) {
                null -> {}
                ConnectionStatus.LEVEL_CONNECTED -> {
                    if (VpnState.status.value != Status.Connected) VpnState.since.value = System.currentTimeMillis()
                    VpnState.status.value = Status.Connected
                }
                ConnectionStatus.LEVEL_NOTCONNECTED -> if (VpnState.status.value == Status.Connected) VpnState.status.value = Status.Disconnected
                ConnectionStatus.LEVEL_AUTH_FAILED -> { VpnState.error.value = "فشلت المصادقة"; VpnState.status.value = Status.Disconnected }
                else -> if (VpnState.status.value != Status.Disconnected || level != ConnectionStatus.LEVEL_NONETWORK) VpnState.status.value = Status.Connecting
            }
        }
        override fun setConnectedVPN(uuid: String?) {}
    }

    fun up(ctx: Context, conf: String, user: String, pass: String) {
        val app = ctx.applicationContext
        if (!listening) { VpnStatus.addStateListener(listener); listening = true }
        val cp = ConfigParser()
        cp.parseConfig(StringReader(conf))
        val vp = cp.convertProfile()
        vp.mName = "MAHMOUD VPN PRO"
        if (user.isNotBlank()) { vp.mUsername = user; vp.mPassword = pass }
        // التطبيق نفسه خارج النفق (اتصالات الجسر المحلي OvpnForwarder يجب ألا تدخل في VPN)
        vp.mAllowedAppsVpnAreDisallowed = true
        vp.mAllowedAppsVpn.add(app.packageName)
        ProfileManager.setTemporaryProfile(app, vp)
        VPNLaunchHelper.startOpenVpn(vp, app, "MAHMOUD VPN PRO", true)
    }

    fun down(ctx: Context) {
        val app = ctx.applicationContext
        val i = Intent(app, OpenVPNService::class.java).apply { action = OpenVPNService.START_SERVICE }
        app.bindService(i, object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
                runCatching { IOpenVPNServiceInternal.Stub.asInterface(b).stopVPN(false) }
                runCatching { app.unbindService(this) }
            }
            override fun onServiceDisconnected(n: ComponentName?) {}
        }, Context.BIND_AUTO_CREATE)
    }
}
