package com.mahmoud.vpnpro

import org.json.JSONArray
import org.json.JSONObject

data class Server(val id: String, val country: String, val flag: String, val name: String,
                  val protocol: String, val host: String, val port: Int,
                  val user: String = "", val pass: String = "", val payload: String = "", val sslPort: Int = 0)

data class NetConfig(val id: String, val name: String, val flag: String, val carrier: String,
                     val plan: String, val type: String, val recommended: Boolean,
                     val sni: String = "", val payload: String = "", val proxyHost: String = "",
                     val proxyPort: Int = 0, val mode: String = "") {
    /** المحرك الحالي يدعم SSH عبر HTTP Proxy/Payload أو SSL SNI فقط. */
    fun supported() = type == "SSH" && (mode.contains("proxy", true) || mode.contains("sni", true))
}

object Parser {
    fun servers(json: String): List<Server> = JSONArray(json).let { a ->
        (0 until a.length()).map { a.getJSONObject(it).run {
            Server(getString("id"), getString("country"), optString("flag"), getString("name"),
                getString("protocol"), getString("host"), getInt("port"),
                optString("username"), optString("password"), optString("payload")) }
        }
    }

    fun configs(json: String): List<NetConfig> = JSONArray(json).let { a ->
        (0 until a.length()).map { a.getJSONObject(it).run {
            NetConfig(getString("id"), getString("name"), optString("flag"), optString("carrier"),
                optString("plan"), optString("type"), optBoolean("recommended")) }
        }
    }

    fun flagEmoji(code: String): String =
        if (code.length == 2 && code.all { it.isLetter() })
            code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
        else "🌐"

    private fun clean(s: String) = if (s.contains("REDACTED")) "" else s.trim()

    /** هل النص JSON تحديث؟ { "Servers": [...] } و/أو { "Networks": [...] } (يكفي أحدهما). */
    fun isUpdate(json: String): Boolean = runCatching {
        val o = JSONObject(json.trim())
        o.arr("Servers") != null || o.arr("Networks", "Hosts") != null
    }.getOrDefault(false)

    /** يقرأ السيرفرات من الـ JSON المحفوظ. أسماء الحقول غير حساسة لحالة الأحرف ولها بدائل. */
    fun importedServers(json: String): List<Server> {
        val a = JSONObject(json).arr("Servers") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            a.getJSONObject(i).run {
                val ip = clean(field("ServerIP", "Host", "IP", "Address"))
                if (ip.isBlank()) return@mapNotNull null
                val name = field("Name").ifBlank { ip }
                Server("imp-" + name.lowercase(), "Imported", flagEmoji(field("Flag")), name,
                    field("Protocol", "Protocal").ifBlank { "SSH" }, ip,
                    field("SSHPort", "Port").toIntOrNull() ?: 22,
                    clean(field("Username", "User")), clean(field("Password", "Pass")),
                    field("Payload"), field("SSHSSLPort", "SSLPort").toIntOrNull() ?: 0)
            }
        }
    }

    /** يقرأ الشبكات (الهوستات: SNI / Payload / Proxy) من الـ JSON المحفوظ. */
    fun importedNetworks(json: String): List<NetConfig> {
        val a = JSONObject(json).arr("Networks", "Hosts") ?: return emptyList()
        return (0 until a.length()).map { i ->
            a.getJSONObject(i).run {
                val type = field("Protocal", "Protocol", "Type")
                val mode = field("SelectedProtocal", "SelectedProtocol", "Mode")
                val name = field("Name")
                NetConfig("imp-" + name.lowercase(), name, flagEmoji(field("Flag")), field("Flag").uppercase(),
                    mode, type, type == "SSH", field("Sni", "Host"), field("Payload"),
                    clean(field("SquidProxy", "ProxyHost", "Proxy")),
                    field("SquidPort", "ProxyPort").toIntOrNull() ?: 0, mode)
            }
        }
    }
}

/** أول قيمة غير فارغة من الأسماء المعطاة (بدون حساسية لحالة الأحرف). */
internal fun JSONObject.field(vararg names: String): String {
    for (n in names) {
        val k = keys().asSequence().firstOrNull { it.equals(n, true) } ?: continue
        val v = opt(k)
        if (v != null && v != JSONObject.NULL && v.toString().isNotBlank()) return v.toString().trim()
    }
    return ""
}

/** أول مصفوفة موجودة من الأسماء المعطاة (بدون حساسية لحالة الأحرف). */
internal fun JSONObject.arr(vararg names: String): JSONArray? {
    for (n in names) {
        val k = keys().asSequence().firstOrNull { it.equals(n, true) } ?: continue
        optJSONArray(k)?.let { return it }
    }
    return null
}
