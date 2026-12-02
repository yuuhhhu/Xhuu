package com.mahmoud.vpnpro

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** يحوّل روابط vless/vmess/trojan/ss إلى إعداد Xray (SOCKS محلي على 127.0.0.1:10808). */
object V2Ray {
    const val PORT = 10808

    /**
     * يملأ [id] و[path] و[server] في قالب الشبكة من بيانات سيرفر V2Ray المختار.
     * template فارغ = سيرفر V2Ray وحده (vless + ws + tls على 443). يعيد null إن نقصت البيانات.
     */
    fun resolve(template: String, s: Server?): String? {
        val srv = s?.takeIf { it.protocol == "V2Ray" }
        val v = srv?.v2?.let { runCatching { JSONObject(it) }.getOrNull() }
        val host = v?.optString("V2RayHost").orEmpty().ifBlank { srv?.host.orEmpty().substringBefore(";") }
        val id = v?.optString("UUID").orEmpty()
        val path = v?.optString("PATH").orEmpty().ifBlank { "/" }
        if (template.isBlank()) {
            if (id.isBlank() || host.isBlank()) return null
            return "vless://$id@$host:443?type=ws&security=tls&path=${Uri.encode(path)}&host=$host&sni=$host#srv"
        }
        var t = template.trim()
        if (t.contains("[id]") || t.contains("[path]") || t.contains("[server]")) {
            if (id.isBlank() || host.isBlank()) return null
            t = t.replace("[id]", id).replace("[path]", Uri.encode(path)).replace("[server]", host)
        }
        return t
    }

    fun toXrayConfig(link: String): String {
        val out = outbound(link.trim())
        val inbound = JSONObject().put("tag", "socks").put("listen", "127.0.0.1").put("port", PORT).put("protocol", "socks")
            .put("settings", JSONObject().put("auth", "noauth").put("udp", true).put("ip", "127.0.0.1"))
        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(out).put(JSONObject().put("protocol", "freedom").put("tag", "direct")))
            .toString()
    }

    private fun outbound(link: String): JSONObject = when (link.substringBefore("://", "").lowercase()) {
        "vless" -> vlessOrTrojan(link, true)
        "trojan" -> vlessOrTrojan(link, false)
        "vmess" -> vmess(link)
        "ss" -> shadowsocks(link)
        else -> throw IllegalArgumentException("رابط V2Ray غير مدعوم")
    }

    private class Parsed(val user: String, val host: String, val port: Int, val q: Map<String, String>)

    private fun parse(link: String): Parsed {
        val rest = link.substringAfter("://").substringBefore("#")
        val main = rest.substringBefore("?")
        val qs = rest.substringAfter("?", "")
        val user = Uri.decode(main.substringBeforeLast("@", ""))
        val hp = main.substringAfterLast("@")
        val host = hp.substringBeforeLast(":")
        val port = hp.substringAfterLast(":").toIntOrNull() ?: 443
        val q = qs.split("&").filter { it.contains("=") }.associate { it.substringBefore("=") to Uri.decode(it.substringAfter("=")) }
        return Parsed(user, host, port, q)
    }

    /** يحلّ الدومين إلى IPv4 داخل التطبيق (المستثنى من النفق) كي لا يحتاج Xray إلى DNS. */
    private fun ip(host: String): String {
        if (host.isBlank() || host.contains(':') || host.none { it.isLetter() }) return host
        return runCatching { InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }?.hostAddress }.getOrNull() ?: host
    }

    private fun vlessOrTrojan(link: String, vless: Boolean): JSONObject {
        val p = parse(link)
        val addr = ip(p.host)
        val dom = if (addr != p.host) p.host else ""
        val host = p.q["host"].orEmpty().ifBlank { dom }
        val sni = p.q["sni"].orEmpty().ifBlank { p.q["peer"].orEmpty() }.ifBlank { host }
        val sec = p.q["security"].orEmpty().ifBlank { if (vless) "none" else "tls" }
        val stream = stream(p.q["type"].orEmpty(), sec, host, p.q["path"].orEmpty(), sni, p.q, addr, p.port)
        val o = JSONObject().put("tag", "proxy").put("streamSettings", stream)
        if (vless) {
            val user = JSONObject().put("id", p.user).put("encryption", p.q["encryption"].orEmpty().ifBlank { "none" })
            p.q["flow"]?.takeIf { it.isNotBlank() }?.let { user.put("flow", it) }
            o.put("protocol", "vless").put("settings", JSONObject().put("vnext",
                JSONArray().put(JSONObject().put("address", addr).put("port", p.port).put("users", JSONArray().put(user)))))
        } else {
            o.put("protocol", "trojan").put("settings", JSONObject().put("servers",
                JSONArray().put(JSONObject().put("address", addr).put("port", p.port).put("password", p.user))))
        }
        return o
    }

    private fun b64(s: String): String {
        val c = s.trim().trimEnd('=').replace('-', '+').replace('_', '/')
        return String(Base64.decode(c, Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    }

    private fun vmess(link: String): JSONObject {
        val j = JSONObject(b64(link.substringAfter("://").substringBefore("#")))
        val orig = j.optString("add")
        val addr = ip(orig)
        val dom = if (addr != orig) orig else ""
        val host = j.optString("host").ifBlank { dom }
        val sni = j.optString("sni").ifBlank { host }
        val sec = if (j.optString("tls") == "tls") "tls" else "none"
        val user = JSONObject().put("id", j.optString("id")).put("alterId", j.optString("aid").toIntOrNull() ?: 0)
            .put("security", j.optString("scy").ifBlank { "auto" })
        return JSONObject().put("tag", "proxy").put("protocol", "vmess")
            .put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().put("address", addr)
                .put("port", j.optString("port").toIntOrNull() ?: 443).put("users", JSONArray().put(user)))))
            .put("streamSettings", stream(j.optString("net"), sec, host, j.optString("path"), sni, emptyMap(), addr, j.optString("port").toIntOrNull() ?: 443))
    }

    private fun shadowsocks(link: String): JSONObject {
        val body = link.substringAfter("://").substringBefore("#").substringBefore("?")
        val method: String; val pass: String; val hp: String
        if (body.contains("@")) {
            val ui = body.substringBeforeLast("@")
            val dec = if (ui.contains(":")) Uri.decode(ui) else b64(ui)
            method = dec.substringBefore(":"); pass = dec.substringAfter(":"); hp = body.substringAfterLast("@")
        } else {
            val dec = b64(body)
            method = dec.substringBefore(":"); pass = dec.substringAfter(":").substringBeforeLast("@"); hp = dec.substringAfterLast("@")
        }
        val addr = ip(hp.substringBeforeLast(":"))
        val port = hp.substringAfterLast(":").toIntOrNull() ?: 8388
        return JSONObject().put("tag", "proxy").put("protocol", "shadowsocks")
            .put("settings", JSONObject().put("servers", JSONArray().put(JSONObject()
                .put("address", addr).put("port", port).put("method", method).put("password", pass))))
    }

    /** يجلب بصمة SHA-256 لشهادة السيرفر (بدون تحقق) ليُثبَّت في Xray بدل allowInsecure المحذوف. */
    private fun certPin(addr: String, port: Int, sni: String): String? = runCatching {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
        Socket().use { raw ->
            raw.connect(InetSocketAddress(addr, port), 6000)
            raw.soTimeout = 6000
            val ssl = ctx.socketFactory.createSocket(raw, sni.ifBlank { addr }, port, true) as SSLSocket
            ssl.startHandshake()
            val der = ssl.session.peerCertificates[0].encoded
            MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()

    private fun stream(net0: String, security: String, host: String, path: String, sni: String, q: Map<String, String>, addr: String, port: Int): JSONObject {
        val net = when (net0.lowercase()) { "", "tcp" -> "tcp"; "websocket" -> "ws"; else -> net0.lowercase() }
        val s = JSONObject().put("network", net)
        val pth = path.ifBlank { "/" }
        when (net) {
            "ws" -> s.put("wsSettings", JSONObject().put("path", pth).put("headers", JSONObject().put("Host", host.ifBlank { addr })))
            "httpupgrade" -> s.put("httpupgradeSettings", JSONObject().put("path", pth).put("host", host))
            "grpc" -> s.put("grpcSettings", JSONObject().put("serviceName", q["serviceName"] ?: path.trim('/')))
            "xhttp", "splithttp" -> s.put("network", "xhttp").put("xhttpSettings", JSONObject().put("path", pth).put("host", host))
        }
        val insecure = q["allowInsecure"] == "1" || q["insecure"] == "1"
        when (security) {
            "tls" -> {
                val t = JSONObject().put("serverName", sni)
                // allowInsecure أُزيل من Xray: نثبّت بصمة شهادة السيرفر (TOFU) بدلاً منه
                if (insecure) certPin(addr, port, sni)?.let { t.put("pinnedPeerCertSha256", JSONArray().put(it)) }
                q["fp"]?.takeIf { it.isNotBlank() }?.let { t.put("fingerprint", it) }
                q["alpn"]?.takeIf { it.isNotBlank() }?.let { a -> t.put("alpn", JSONArray(a.split(","))) }
                s.put("security", "tls").put("tlsSettings", t)
            }
            "reality" -> s.put("security", "reality").put("realitySettings", JSONObject()
                .put("serverName", sni).put("fingerprint", q["fp"].orEmpty().ifBlank { "chrome" })
                .put("publicKey", q["pbk"].orEmpty()).put("shortId", q["sid"].orEmpty()).put("spiderX", q["spx"].orEmpty()))
            else -> s.put("security", "none")
        }
        return s
    }
}
