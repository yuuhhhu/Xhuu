package com.mahmoud.vpnpro

import android.content.Context

/** الشبكة المختارة (Payload / SNI / Proxy) يقرؤها محرك SSH عند الاتصال. */
object NetSel {
    fun name(ctx: Context): String? = ctx.getSharedPreferences("net", 0).getString("name", null)
    fun select(ctx: Context, n: NetConfig?) {
        val e = ctx.getSharedPreferences("net", 0).edit()
        if (n == null) e.clear()
        else e.putString("name", n.name).putString("mode", n.mode).putString("sni", n.sni)
            .putString("payload", n.payload).putString("proxy", n.proxyHost).putInt("pport", n.proxyPort)
        e.apply()
    }
}

/** ملف إعدادات مستورد (Servers + Networks) يُحفظ على الجهاز فقط. */
object Imported {
    private fun raw(ctx: Context) = ctx.getSharedPreferences("import", 0).getString("raw", null)
    fun save(ctx: Context, json: String) { ctx.getSharedPreferences("import", 0).edit().putString("raw", json).apply() }
    fun servers(ctx: Context): List<Server> = raw(ctx)?.let { runCatching { Parser.importedServers(it) }.getOrNull() } ?: emptyList()
    fun networks(ctx: Context): List<NetConfig> = raw(ctx)?.let { runCatching { Parser.importedNetworks(it) }.getOrNull() } ?: emptyList()
}
