package com.mahmoud.vpnpro

import org.json.JSONArray
import org.json.JSONObject

data class Server(val id: String, val country: String, val flag: String, val name: String,
                  val protocol: String, val host: String, val port: Int,
                  val user: String = "", val pass: String = "", val payload: String = "", val sslPort: Int = 0, val ovpn: String = "", val v2: String = "")

data class NetConfig(val id: String, val name: String, val flag: String, val carrier: String,
                     val plan: String, val type: String, val recommended: Boolean,
                     val sni: String = "", val payload: String = "", val proxyHost: String = "",
                     val proxyPort: Int = 0, val mode: String = "", val v2ray: String = "") {
    /** المحرك الحالي يدعم SSH عبر HTTP Proxy/Payload أو SSL SNI فقط. */
    fun supported() = (type == "SSH" && (mode.contains("proxy", true) || mode.contains("sni", true))) || (type == "V2Ray" && v2ray.isNotBlank())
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

    fun flagEmoji(raw: String): String {
        val code = if (raw.trim().equals("uk", true)) "gb" else raw.trim()
        return if (code.length == 2 && code.all { it.isLetter() })
            code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
        else "🌐"
    }

    private fun clean(s: String) = if (s.contains("REDACTED")) "" else s.trim()

    /** يصلح JSON ملصوقاً ناقص القوس الخارجي (يبدأ بـ "Version": أو "Servers": ...) ويزيل BOM. */
    fun fixBraces(raw: String): String {
        var s = raw.trim().removePrefix("\uFEFF").trim()
        if (s.startsWith("\"")) s = "{" + s
        if (s.startsWith("{") && !s.endsWith("}")) s += "}"
        return s
    }

    /** هل النص JSON تحديث؟ { "Servers": [...] } و/أو { "Networks": [...] } (يكفي أحدهما). */
    fun isUpdate(json: String): Boolean = runCatching {
        val o = JSONObject(json.trim())
        o.arr("Servers") != null || o.arr("Networks", "Hosts") != null
    }.getOrDefault(false)

    /** Protocol رقمي في صيغة التطبيقات الأخرى: 0=OpenVPN 1=SSH 2=SlowDNS 3=UDP 4=V2Ray */
    private fun protoName(p: String) = when (p.trim()) {
        "", "1" -> "SSH"; "0" -> "OpenVPN"; "2" -> "SlowDNS"; "3" -> "UDP"; "4" -> "V2Ray"
        else -> p.trim()
    }

    /** "a.com;b.com~c.com" -> قائمة هوستات (وتنظيف علامات الاقتباس الزائدة). */
    fun hostList(s: String): List<String> =
        s.split(';', '~', ',', ' ', '\n').map { it.trim().trim('"') }.filter { it.isNotBlank() }

    /** يقرأ السيرفرات من الـ JSON المحفوظ. أسماء الحقول غير حساسة لحالة الأحرف ولها بدائل. */
    fun importedServers(json: String): List<Server> {
        val a = JSONObject(json).arr("Servers") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            a.getJSONObject(i).run {
                // Protocol رقمي (صيغة التطبيقات الأخرى): 0 = OpenVPN، 1 = SSH؛ البقية (DNS/UDP/V2ray) غير مدعومة وتُتجاوز
                val rawProto = field("Protocol", "Protocal")
                val proto = when {
                    rawProto.isBlank() -> "SSH"
                    rawProto.toIntOrNull() != null -> when (rawProto.toInt()) { 0 -> "OpenVPN"; 1 -> "SSH"; 3 -> "V2Ray"; else -> return@mapNotNull null }
                    rawProto.equals("OpenVPN", true) || rawProto.equals("OVPN", true) -> "OpenVPN"
                    else -> rawProto
                }
                if (optBoolean("isKeyAuth", false)) return@mapNotNull null // تسجيل بالمفتاح غير مدعوم
                val hosts = hostList(clean(field("ServerIP", "ServerIPHost", "Host", "IP", "Address")))
                if (hosts.isEmpty()) return@mapNotNull null
                val ovpn = field("OpenVPNCertificate", "Ovpn", "OvpnConfig")
                if (proto == "OpenVPN" && ovpn.isBlank()) return@mapNotNull null
                val v2 = if (proto == "V2Ray") optJSONObject("V2Ray")?.toString().orEmpty() else ""
                if (proto == "V2Ray" && v2.isBlank()) return@mapNotNull null
                val name = field("Name").ifBlank { hosts.first() }
                Server("imp-" + name.lowercase(), field("Subname").ifBlank { "Imported" }, flagEmoji(field("Flag")), name,
                    proto, hosts.joinToString(";"),
                    field("SSHPort", "Port", "TCPPort").toIntOrNull() ?: if (proto == "OpenVPN") 1194 else 22,
                    clean(field("Username", "User")), clean(field("Password", "Pass")),
                    field("Payload"), field("SSHSSLPort", "SSLPort").toIntOrNull() ?: 0, ovpn, v2)
            }
        }
    }

    /** يقرأ الشبكات (الهوستات: SNI / Payload / Proxy) من الـ JSON المحفوظ. */
    fun importedNetworks(json: String): List<NetConfig> {
        val a = JSONObject(json).arr("Networks", "Hosts") ?: return emptyList()
        return (0 until a.length()).map { i ->
            a.getJSONObject(i).run {
                var type = field("Protocal", "Protocol", "Type")
                var mode = field("SelectedProtocal", "SelectedProtocol", "Mode")
                var sni = field("Sni", "Host", "SNIHost")
                var payload = field("Payload")
                var proxy = clean(field("SquidProxy", "ProxyHost", "Proxy"))
                var pport = field("SquidPort", "ProxyPort").toIntOrNull() ?: 0
                var v2 = ""
                // صيغة التطبيقات الأخرى: TunnelType رقمي + ProxySettings
                if (type.isBlank()) {
                    val ps = optJSONObject("ProxySettings")
                    val sq = ps?.optString("Squid").orEmpty().trim()
                    val sp = ps?.optString("Port").orEmpty().trim()
                    when (field("TunnelType")) {
                        "3" -> { type = "SSH"; mode = "SNI" }
                        "2" -> { type = "SSH"; mode = "Proxy"
                            if (sq.isNotBlank() && !sq.startsWith("[")) proxy = sq
                            pport = sp.toIntOrNull() ?: 80 }
                        "9" -> { type = "V2Ray"; mode = "V2Ray"
                            val vo = optJSONObject("V2Ray")
                            v2 = listOf(vo?.optString("CustomV2RAYConfig").orEmpty(), vo?.optString("SNIHost").orEmpty()).firstOrNull { it.contains("://") }.orEmpty() }
                        "8" -> { type = "UDP"; mode = "UDP/Hysteria" }
                        "11" -> { type = "UDP"; mode = "UDPX" }
                        "1" -> { type = "Payload"; mode = "Payload" }
                        "6", "7" -> { type = "WS"; mode = "WebSocket" }
                        else -> { type = "?"; mode = "TunnelType " + field("TunnelType") }
                    }
                    // SNI ديناميكي: [rotate=a;b;c] -> أول مضيف، [rlb] -> فارغ (يستخدم مضيف السيرفر)
                    if (sni.startsWith("[rotate=")) sni = sni.removePrefix("[rotate=").removeSuffix("]").split(';').firstOrNull().orEmpty().trim()
                    else if (sni.contains("[")) sni = ""
                }
                val name = field("Name")
                NetConfig("imp-" + name.lowercase(), name, flagEmoji(field("Flag")), field("Info").ifBlank { field("Flag").uppercase() },
                    mode, type, type == "SSH" || (type == "V2Ray" && v2.isNotBlank()), sni, payload, proxy, pport, mode, v2)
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
