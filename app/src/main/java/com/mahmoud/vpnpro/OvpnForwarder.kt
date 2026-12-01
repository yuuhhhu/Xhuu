package com.mahmoud.vpnpro

import android.content.Context
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * جسر محلي لـ OpenVPN: يستمع على 127.0.0.1:<منفذ عشوائي> ويمرّر كل اتصال إلى السيرفر
 * حسب الشبكة المختارة: SNI (TLS إلى SSLPort) أو HTTP Payload/Proxy أو TCP مباشر.
 * ملف OpenVPN يتصل بالجسر بدل السيرفر (انظر OvpnController.rewriteRemote).
 */
object OvpnForwarder {
    private var server: ServerSocket? = null
    @Volatile private var running = false

    private val tls by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        SSLContext.getInstance("TLS").also { it.init(null, arrayOf(trustAll), SecureRandom()) }.socketFactory
    }

    private fun subst(s: String, host: String, port: Int) = s
        .replace("[crlf]", "\r\n").replace("[cr]", "\r").replace("[lf]", "\n")
        .replace("\\r", "\r").replace("\\n", "\n")
        .replace("[host_port]", "$host:$port").replace("[host]", host)
        .replace("[port]", port.toString()).replace("[ua]", UA)

    /** يبدأ الجسر ويعيد المنفذ المحلي. */
    @Synchronized
    fun start(ctx: Context, s: Server): Int {
        stop()
        val net = ctx.getSharedPreferences("net", 0)
        val mode = (net.getString("mode", "") ?: "").lowercase()
        val sni = net.getString("sni", "") ?: ""
        val proxy = net.getString("proxy", "") ?: ""
        val pport = net.getInt("pport", 0)
        val payload = (net.getString("payload", "") ?: "").ifBlank { s.payload }.ifBlank { DEFAULT_PAYLOAD }
        val hosts = Parser.hostList(s.host)
        if (hosts.isEmpty()) throw IOException("لا يوجد هوست للسيرفر")
        val tcpPort = if (s.port > 0) s.port else 1194
        val sslPort = if (s.sslPort > 0) s.sslPort else 443

        fun open(): Socket {
            var last: Exception? = null
            for (h in hosts.shuffled()) {
                try {
                    return when {
                        mode.contains("proxy") -> {
                            val parts = payload.split("[split]").map { subst(it, h, tcpPort) }
                            val via = if (proxy.isNotBlank() && pport > 0) InetSocketAddress(proxy, pport) else null
                            PayloadSocket(parts, via).also { it.connect(InetSocketAddress(h, tcpPort), 15000) }
                        }
                        mode.contains("sni") ->
                            SniSocket(sni, tls).also { it.connect(InetSocketAddress(h, sslPort), 15000) }
                        else -> Socket().also { it.connect(InetSocketAddress(h, tcpPort), 15000) }
                    }
                } catch (e: Exception) { last = e }
            }
            throw last ?: IOException("تعذّر الاتصال بالسيرفر")
        }

        val ss = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        server = ss; running = true
        thread(isDaemon = true, name = "ovpn-fwd") {
            while (running) {
                val c = try { ss.accept() } catch (e: Exception) { break }
                thread(isDaemon = true, name = "ovpn-conn") {
                    val up = try { open() } catch (e: Exception) { runCatching { c.close() }; return@thread }
                    runCatching { c.tcpNoDelay = true; up.tcpNoDelay = true }
                    val t = thread(isDaemon = true) { copy(c.getInputStream(), up.getOutputStream()); runCatching { c.close() }; runCatching { up.close() } }
                    copy(up.getInputStream(), c.getOutputStream())
                    runCatching { c.close() }; runCatching { up.close() }
                    runCatching { t.join(1000) }
                }
            }
        }
        return ss.localPort
    }

    private fun copy(i: InputStream, o: OutputStream) {
        val buf = ByteArray(16384)
        try { while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); o.flush() } } catch (_: Exception) {}
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
    }
}
