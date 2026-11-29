package com.mahmoud.vpnpro

import android.content.Context
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** محرك WireGuard الحقيقي (مكتبة wireguard-android الرسمية). */
object WgController {
    private var backend: GoBackend? = null
    private val tunnel = object : Tunnel {
        override fun getName() = "mahmoud"
        override fun onStateChange(newState: Tunnel.State) {
            VpnState.status.value = if (newState == Tunnel.State.UP) Status.Connected else Status.Disconnected
        }
    }

    suspend fun up(ctx: Context, conf: String) = withContext(Dispatchers.IO) {
        VpnState.error.value = null
        VpnState.status.value = Status.Connecting
        try {
            val b = backend ?: GoBackend(ctx.applicationContext).also { backend = it }
            val cfg = Config.parse(conf.byteInputStream())
            b.setState(tunnel, Tunnel.State.UP, cfg)
            VpnState.since.value = System.currentTimeMillis()
            VpnState.status.value = Status.Connected
        } catch (e: Exception) {
            VpnState.error.value = e.message ?: "خطأ WireGuard"
            VpnState.status.value = Status.Disconnected
        }
    }

    suspend fun down(ctx: Context) = withContext(Dispatchers.IO) {
        try { backend?.setState(tunnel, Tunnel.State.DOWN, null) } catch (_: Exception) {}
        VpnState.status.value = Status.Disconnected
    }
}
