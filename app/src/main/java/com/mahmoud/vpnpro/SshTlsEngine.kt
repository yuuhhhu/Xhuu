package com.mahmoud.vpnpro

import android.content.Context
import android.net.VpnService
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.IOException
import java.io.InputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

internal const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
internal const val DEFAULT_PAYLOAD = "GET / HTTP/1.1[crlf]Host: [host][crlf]Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]"

/**
 * SSH -> SOCKS5 محلي 127.0.0.1:1080 -> hev-socks5-tunnel.
 * أوضاع النقل: SSL/TLS (443)، WebSocket/Payload (80)، HTTP Proxy + Payload، SSL SNI.
 * تحذير: شهادة TLS ومفتاح SSH غير مُتحقَّق منهما (مطلوب لحسابات المزودين المجانية).
 */
class SshTlsEngine : TunnelEngine {
    private var ssh: SSHClient? = null
    private var socks: SocksServer? = null

    override fun configure(b: VpnService.Builder, ctx: Context) {
        b.setMtu(1500)
            .addAddress("198.18.0.1", 32).addAddress("fd00:198:18::1", 128)
            .addRoute("0.0.0.0", 0).addRoute("::", 0)
            .addDnsServer("198.18.0.2")
            .addDisallowedApplication(ctx.packageName)
    }

    override fun start(service: VpnService, tun: ParcelFileDescriptor, server: Server) {
        val p = service.getSharedPreferences("ssh", 0)
        val net = service.getSharedPreferences("net", 0)
        val host = p.getString("host", null) ?: throw IllegalStateException("لا يوجد حساب SSH محفوظ")
        var port = p.getInt("port", 443)
        val mode = (net.getString("mode", "") ?: "").lowercase()
        Security.removeProvider("BC"); Security.insertProviderAt(BouncyCastleProvider(), 1)

        val c = SSHClient()
        c.addHostKeyVerifier(PromiscuousVerifier())
        c.connectTimeout = 15000
        when {
            mode.contains("proxy") -> {
                val proxy = net.getString("proxy", "") ?: ""
                val pp = net.getInt("pport", 0)
                val raw = (net.getString("payload", "") ?: "").ifBlank { p.getString("payload", "") ?: "" }.ifBlank { DEFAULT_PAYLOAD }
                c.setSocketFactory(payloadFactory(host, port, raw, if (proxy.isNotBlank() && pp > 0) InetSocketAddress(proxy, pp) else null))
            }
            mode.contains("sni") -> {
                port = p.getInt("sslport", 0).takeIf { it > 0 } ?: 443
                c.setSocketFactory(sniFactory(net.getString("sni", "") ?: ""))
            }
            port == 443 -> c.setSocketFactory(sniFactory(""))
            port == 80 -> c.setSocketFactory(payloadFactory(host, port, p.getString("payload", null) ?: DEFAULT_PAYLOAD, null))
        }
        c.connect(host, port)
        c.authPassword(p.getString("user", ""), p.getString("pass", ""))
        c.connection.keepAlive.keepAliveInterval = 15
        ssh = c

        socks = SocksServer(c).also { it.start() }

        val cfg = File(service.filesDir, "tproxy.yml")
        cfg.writeText("""
            tunnel:
              mtu: 1500
              ipv4: 198.18.0.1
            socks5:
              port: 1080
              address: 127.0.0.1
            mapdns:
              address: 198.18.0.2
              port: 53
              network: 100.64.0.0
              netmask: 255.192.0.0
              cache-size: 10000
        """.trimIndent())
        TProxyService.TProxyStartService(cfg.absolutePath, tun.fd)
    }

    override fun stop() {
        runCatching { TProxyService.TProxyStopService() }
        runCatching { socks?.stop() }
        runCatching { ssh?.disconnect() }
        socks = null; ssh = null
    }

    private fun trustAllContext(): SSLContext {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        return SSLContext.getInstance("TLS").also { it.init(null, arrayOf(trustAll), SecureRandom()) }
    }

    private abstract class OneSocketFactory : SocketFactory() {
        override fun createSocket(h: String?, p: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, la: InetAddress?, lp: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(a: InetAddress?, p: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(a: InetAddress?, p: Int, la: InetAddress?, lp: Int): Socket = throw UnsupportedOperationException()
    }

    /** TLS (مع اسم SNI اختياري). sni فارغ = بدون تحديد اسم. */
    private fun sniFactory(sni: String): SocketFactory {
        val sf = trustAllContext().socketFactory
        return object : OneSocketFactory() { override fun createSocket(): Socket = SniSocket(sni, sf) }
    }

    private fun subst(s: String, host: String, port: Int) = s
        .replace("[crlf]", "\r\n").replace("[cr]", "\r").replace("[lf]", "\n")
        .replace("\\r", "\r").replace("\\n", "\n")
        .replace("[host_port]", "$host:$port").replace("[host]", host)
        .replace("[port]", port.toString()).replace("[ua]", UA)

    /** HTTP Payload (اختياري عبر بروكسي) ثم SSH على نفس الاتصال. [split] يرسل الأجزاء تباعاً. */
    private fun payloadFactory(host: String, port: Int, raw: String, via: InetSocketAddress?): SocketFactory {
        val parts = raw.split("[split]").map { subst(it, host, port) }
        return object : OneSocketFactory() { override fun createSocket(): Socket = PayloadSocket(parts, via) }
    }
}

internal class SniSocket(private val sni: String, private val factory: SSLSocketFactory) : Socket() {
    private var ssl: SSLSocket? = null
    override fun connect(ep: SocketAddress, timeout: Int) {
        super.connect(ep, timeout)
        val ia = ep as InetSocketAddress
        val s = factory.createSocket(this, sni.ifBlank { ia.hostString }, ia.port, false) as SSLSocket
        s.startHandshake()
        ssl = s
    }
    override fun getInputStream(): InputStream = ssl?.inputStream ?: super.getInputStream()
    override fun getOutputStream() = ssl?.outputStream ?: super.getOutputStream()
    override fun close() { runCatching { ssl?.close() }; super.close() }
}

internal class PayloadSocket(private val parts: List<String>, private val via: InetSocketAddress?) : Socket() {
    private fun readHeaders(i: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = i.read()
            if (b < 0) throw IOException("الخادم أغلق الاتصال")
            sb.append(b.toChar())
            if (sb.length > 16384) throw IOException("رد HTTP طويل جداً")
        }
        return sb.lines().first()
    }

    override fun connect(ep: SocketAddress, timeout: Int) {
        super.connect(via ?: ep, timeout)
        val o = getOutputStream(); val i = getInputStream()
        parts.forEachIndexed { idx, p ->
            val last = idx == parts.lastIndex
            o.write(p.toByteArray(Charsets.ISO_8859_1)); o.flush()
            soTimeout = if (last) 15000 else 4000
            val status = try { readHeaders(i) } catch (e: SocketTimeoutException) {
                if (last) throw IOException("انتهت مهلة رد الخادم"); null
            }
            if (last && (status == null || !(status.contains(" 101") || status.contains(" 200"))))
                throw IOException("رد غير متوقع: $status")
        }
        soTimeout = 0
    }
}
