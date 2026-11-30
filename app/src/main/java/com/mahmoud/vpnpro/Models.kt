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

    /** صيغة ملفات التطبيقات الأخرى: { "Servers": [...], "Networks": [...] } */
    fun importedServers(json: String): List<Server> {
        val a = JSONObject(json).optJSONArray("Servers") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            a.getJSONObject(i).run {
                val ip = clean(optString("ServerIP"))
                if (ip.isBlank()) return@mapNotNull null
                Server("imp-$i", "Imported", flagEmoji(optString("Flag")), optString("Name").trim(), "SSH", ip,
                    optString("SSHPort").toIntOrNull() ?: 22, clean(optString("Username")), clean(optString("Password")),
                    "", optString("SSHSSLPort").toIntOrNull() ?: 0)
            }
        }
    }

    fun importedNetworks(json: String): List<NetConfig> {
        val a = JSONObject(json).optJSONArray("Networks") ?: return emptyList()
        return (0 until a.length()).map { i ->
            a.getJSONObject(i).run {
                val type = optString("Protocal")
                val mode = optString("SelectedProtocal")
                NetConfig("imp-$i", optString("Name").trim(), flagEmoji(optString("Flag")), optString("Flag").uppercase(),
                    mode, type, type == "SSH", optString("Sni"), optString("Payload"), clean(optString("SquidProxy")),
                    optString("SquidPort").toIntOrNull() ?: 0, mode)
            }
        }
    }
}
