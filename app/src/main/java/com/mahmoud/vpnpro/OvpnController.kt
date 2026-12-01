package com.mahmoud.vpnpro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** إدارة اتصال OpenVPN: حفظ ملف .ovpn وتشغيله/إيقافه عبر OvpnBackend. */
object OvpnController {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ovpn", 0)
    fun saved(ctx: Context): String? = prefs(ctx).getString("conf", null)
    fun save(ctx: Context, conf: String) { prefs(ctx).edit().putString("conf", conf).apply() }
    fun clear(ctx: Context) { prefs(ctx).edit().clear().apply() }

    /** هل النص ملف OpenVPN؟ */
    fun looksLikeOvpn(t: String): Boolean {
        val lines = t.lineSequence().map { it.trim() }
        return lines.any { it.startsWith("remote ") } &&
            (t.contains("<ca>") || lines.any { it == "client" || it.startsWith("dev ") || it.startsWith("proto ") })
    }

    suspend fun up(ctx: Context, conf: String, user: String, pass: String): Boolean = withContext(Dispatchers.IO) {
        VpnState.error.value = null
        VpnState.status.value = Status.Connecting
        try {
            OvpnBackend.up(ctx, conf, user, pass)
            true
        } catch (e: Throwable) {
            VpnState.error.value = e.message ?: "خطأ OpenVPN"
            VpnState.status.value = Status.Disconnected
            false
        }
    }

    /** يوجّه سطر remote إلى الجسر المحلي ويحذف port ويضمن proto tcp. */
    fun rewriteRemote(conf: String, port: Int): String {
        val out = ArrayList<String>()
        var done = false
        for (l in conf.lines()) {
            val t = l.trim()
            when {
                t.startsWith("remote ") -> if (!done) { out.add("remote 127.0.0.1 $port"); done = true }
                t.startsWith("port ") || t.startsWith("lport ") -> {}
                else -> out.add(l)
            }
        }
        if (!done) out.add(0, "remote 127.0.0.1 $port")
        if (out.none { it.trim().startsWith("proto ") }) out.add(0, "proto tcp")
        return out.joinToString("\n")
    }

    /** اتصال بسيرفر OpenVPN من القائمة: جسر محلي حسب الشبكة المختارة ثم تشغيل المحرك. */
    suspend fun upServer(ctx: Context, s: Server) = withContext(Dispatchers.IO) {
        try {
            val port = OvpnForwarder.start(ctx, s)
            if (!up(ctx, rewriteRemote(s.ovpn, port), s.user, s.pass)) OvpnForwarder.stop()
        } catch (e: Throwable) {
            OvpnForwarder.stop()
            VpnState.error.value = e.message ?: "تعذّر تشغيل جسر OpenVPN"
            VpnState.status.value = Status.Disconnected
        }
    }

    fun down(ctx: Context) {
        runCatching { OvpnBackend.down(ctx) }
        OvpnForwarder.stop()
        VpnState.status.value = Status.Disconnected
    }
}
