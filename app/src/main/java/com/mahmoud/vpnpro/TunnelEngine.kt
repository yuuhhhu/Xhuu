package com.mahmoud.vpnpro

import android.content.Context
import android.net.VpnService
import android.os.ParcelFileDescriptor

interface TunnelEngine {
    /** يضبط واجهة الـ VPN (العناوين، المسارات، DNS) قبل establish(). */
    fun configure(b: VpnService.Builder, ctx: Context) {}
    fun start(service: VpnService, tun: ParcelFileDescriptor, server: Server)
    fun stop()
}

object Engines {
    private val registry = mutableMapOf<String, () -> TunnelEngine>()
    init { register("SSH") { SshTlsEngine() }; register("V2Ray") { V2RayEngine() } }
    fun register(protocol: String, factory: () -> TunnelEngine) { registry[protocol] = factory }
    fun create(protocol: String): TunnelEngine? = registry[protocol]?.invoke()
}
