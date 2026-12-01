package com.mahmoud.vpnpro

import android.content.Context

/** بديل مؤقت: يُستخدم عندما لا يكون مجلد openvpn/ (مكتبة ics-openvpn) موجوداً في جذر المشروع. */
object OvpnBackend {
    fun up(ctx: Context, conf: String, user: String, pass: String): Unit =
        throw IllegalStateException("محرك OpenVPN غير مضاف: ضع مجلد openvpn (ics-openvpn) في جذر المشروع")
    fun down(ctx: Context) {}
}
