package com.mahmoud.vpnpro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** الشبكة المختارة (Payload / SNI / Proxy) يقرؤها محرك SSH عند الاتصال. */
object NetSel {
    fun name(ctx: Context): String? = ctx.getSharedPreferences("net", 0).getString("name", null)
    fun select(ctx: Context, n: NetConfig?) {
        val e = ctx.getSharedPreferences("net", 0).edit()
        if (n == null) e.clear()
        else e.putString("name", n.name).putString("mode", n.mode).putString("sni", n.sni)
            .putString("payload", n.payload).putString("proxy", n.proxyHost).putInt("pport", n.proxyPort)
            .putString("v2ray", n.v2ray)
        e.apply()
    }
}

data class MergeResult(val sAdd: Int, val sUpd: Int, val sDel: Int, val nAdd: Int, val nUpd: Int, val nDel: Int)

/**
 * سيرفرات + شبكات (هوستات) تُحدَّث عبر JSON وتُحفظ على الجهاز.
 * التحديث دمج بالاسم: الجديد يُضاف، الموجود تُحدَّث حقوله، و "delete": true يحذف.
 * "replace": true في جذر الـ JSON يستبدل القائمة الموجودة في الملف بالكامل.
 */
object Imported {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("import", 0)
    private fun raw(ctx: Context) = prefs(ctx).getString("raw", null)
    fun save(ctx: Context, json: String) { prefs(ctx).edit().putString("raw", json).apply() }
    fun servers(ctx: Context): List<Server> = raw(ctx)?.let { runCatching { Parser.importedServers(it) }.getOrNull() } ?: emptyList()
    fun networks(ctx: Context): List<NetConfig> = raw(ctx)?.let { runCatching { Parser.importedNetworks(it) }.getOrNull() } ?: emptyList()

    /** رابط التحديث التلقائي (https) — يُجلب عند كل تشغيل للتطبيق. */
    fun url(ctx: Context): String? = prefs(ctx).getString("url", null) ?: BuildConfig.UPDATE_URL.ifBlank { null }

    /** يحوّل رابط صفحة GitHub (blob) إلى الرابط الخام raw ليُقرأ كملف JSON. */
    fun normalizeUrl(u: String): String {
        val m = Regex("""^https://github\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$""").matchEntire(u.trim())
        return if (m != null) "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}" else u.trim()
    }
    fun setUrl(ctx: Context, u: String?) { prefs(ctx).edit().apply { if (u == null) remove("url") else putString("url", u) }.apply() }

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(normalizeUrl(url)).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Cache-Control", "no-cache")
        c.inputStream.bufferedReader().use { it.readText() }
    }

    fun merge(ctx: Context, json: String): MergeResult {
        val inc = JSONObject(json.trim())
        inc.arr("Servers")?.let { a -> // شهادات OpenVPN والمفاتيح كبيرة وغير مستخدمة هنا: لا تُحفظ
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { it.remove("OpenVPNCertificate"); it.remove("PrivateKey") }
        }
        val replace = inc.optBoolean("replace", false) || inc.optBoolean("Replace", false)
        val cur = raw(ctx)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val (sArr, sc) = mergeArr(cur.arr("Servers"), inc.arr("Servers"), replace) {
            it.field("Name").ifBlank { it.field("ServerIP", "ServerIPHost", "Host", "IP", "Address") }.lowercase()
        }
        val (nArr, nc) = mergeArr(cur.arr("Networks", "Hosts"), inc.arr("Networks", "Hosts"), replace) {
            it.field("Name").lowercase()
        }
        save(ctx, JSONObject().put("Servers", sArr).put("Networks", nArr).toString())
        return MergeResult(sc[0], sc[1], sc[2], nc[0], nc[1], nc[2])
    }

    private fun mergeArr(old: JSONArray?, inc: JSONArray?, replace: Boolean, key: (JSONObject) -> String): Pair<JSONArray, IntArray> {
        if (inc == null) return (old ?: JSONArray()) to intArrayOf(0, 0, 0)
        val map = LinkedHashMap<String, JSONObject>()
        if (!replace && old != null) for (i in 0 until old.length()) old.optJSONObject(i)?.let { map[key(it)] = it }
        var add = 0; var upd = 0; var del = 0
        for (i in 0 until inc.length()) {
            val n = inc.optJSONObject(i) ?: continue
            val k = key(n)
            if (k.isBlank()) continue
            if (n.optBoolean("delete", false)) { if (map.remove(k) != null) del++; continue }
            val ex = map[k]
            if (ex == null) { map[k] = JSONObject(n.toString()); add++ }
            else {
                for (nk in n.keys().asSequence().toList()) {
                    val v = n.opt(nk)
                    if (nk.equals("delete", true)) continue
                    if (v is String && v.contains("REDACTED")) continue // لا تمسح كلمة مرور صحيحة بقيمة مخفية
                    ex.keys().asSequence().toList().firstOrNull { it.equals(nk, true) }?.let { ex.remove(it) }
                    ex.put(nk, v)
                }
                upd++
            }
        }
        return JSONArray(map.values.toList()) to intArrayOf(add, upd, del)
    }
}
