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

    suspend fun up(ctx: Context, conf: String, user: String, pass: String) = withContext(Dispatchers.IO) {
        VpnState.error.value = null
        VpnState.status.value = Status.Connecting
        try {
            OvpnBackend.up(ctx, conf, user, pass)
        } catch (e: Throwable) {
            VpnState.error.value = e.message ?: "خطأ OpenVPN"
            VpnState.status.value = Status.Disconnected
        }
    }

    fun down(ctx: Context) {
        runCatching { OvpnBackend.down(ctx) }
        VpnState.status.value = Status.Disconnected
    }
}
