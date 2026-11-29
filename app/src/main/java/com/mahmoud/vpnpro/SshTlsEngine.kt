package com.mahmoud.vpnpro

import android.content.Context
import android.net.VpnService
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.net.InetAddress
import java.io.IOException
import java.net.Socket
import java.net.SocketAddress
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * SSH (عبر TLS إن كان المنفذ 443) -> SOCKS5 محلي 127.0.0.1:1080 -> hev-socks5-tunnel (tun2socks).
 * بيانات الحساب تُقرأ من SharedPreferences "ssh" (تُحفظ من الحافظة) ولا توجد في الكود.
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
            .addDisallowedApplication(ctx.packageName) // اتصال SSH نفسه يخرج خارج النفق
    }

    override fun start(service: VpnService, tun: ParcelFileDescriptor, server: Server) {
        val p = service.getSharedPreferences("ssh", 0)
        val host = p.getString("host", null) ?: throw IllegalStateException("لا يوجد حساب SSH محفوظ")
        val port = p.getInt("port", 443)
        Security.removeProvider("BC"); Security.insertProviderAt(BouncyCastleProvider(), 1)

        val c = SSHClient()
        c.addHostKeyVerifier(PromiscuousVerifier())
        c.connectTimeout = 15000
        if (port == 443) c.setSocketFactory(tlsFactory())
        else if (port == 80) c.setSocketFactory(wsFactory(host, p.getString("payload", null)))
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

    private fun tlsFactory(): SocketFactory {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        val sc = SSLContext.getInstance("TLS"); sc.init(null, arrayOf(trustAll), SecureRandom())
        val f = sc.socketFactory
        return object : SocketFactory() {
            override fun createSocket(): Socket = f.createSocket()
            override fun createSocket(h: String?, p: Int): Socket = f.createSocket(h, p)
            override fun createSocket(h: String?, p: Int, la: InetAddress?, lp: Int): Socket = f.createSocket(h, p, la, lp)
            override fun createSocket(a: InetAddress?, p: Int): Socket = f.createSocket(a, p)
            override fun createSocket(a: InetAddress?, p: Int, la: InetAddress?, lp: Int): Socket = f.createSocket(a, p, la, lp)
        }
    }

    /** وضع WebSocket/Payload: يرسل طلب HTTP Upgrade ثم يكمل SSH على نفس الاتصال. */
    private fun wsFactory(host: String, custom: String?): SocketFactory {
        val payload = (custom ?: "GET / HTTP/1.1[crlf]Host: [host][crlf]Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]")
            .replace("[crlf]", "\r\n").replace("[host]", host)
        return object : SocketFactory() {
            override fun createSocket(): Socket = PayloadSocket(payload)
            override fun createSocket(h: String?, p: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(h: String?, p: Int, la: InetAddress?, lp: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(a: InetAddress?, p: Int): Socket = throw UnsupportedOperationException()
            override fun createSocket(a: InetAddress?, p: Int, la: InetAddress?, lp: Int): Socket = throw UnsupportedOperationException()
        }
    }
}

private class PayloadSocket(private val payload: String) : Socket() {
    override fun connect(ep: SocketAddress, timeout: Int) {
        super.connect(ep, timeout)
        val o = getOutputStream(); o.write(payload.toByteArray()); o.flush()
        val i = getInputStream(); val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = i.read()
            if (b < 0) throw IOException("الخادم أغلق الاتصال")
            sb.append(b.toChar())
            if (sb.length > 8192) throw IOException("رد HTTP طويل جداً")
        }
        val status = sb.lines().first()
        if (!status.contains(" 101") && !status.contains(" 200")) throw IOException("رد غير متوقع: $status")
    }
}
