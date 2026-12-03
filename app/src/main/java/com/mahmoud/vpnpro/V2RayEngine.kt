package com.mahmoud.vpnpro

import android.content.Context
import android.net.VpnService
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Xray (ملف تنفيذي arm64 مضمّن كـ libxray.so) -> SOCKS5 محلي 127.0.0.1:10808 -> hev-socks5-tunnel.
 * الإعداد (رابط vless/vmess/trojan/ss) يُحفظ في SharedPreferences "v2ray" المفتاح "uri".
 */
class V2RayEngine : TunnelEngine {
    private var proc: Process? = null

    override fun configure(b: VpnService.Builder, ctx: Context) {
        b.setMtu(1500)
            .addAddress("198.18.0.1", 32).addAddress("fd00:198:18::1", 128)
            .addRoute("0.0.0.0", 0).addRoute("::", 0)
            .addDnsServer("198.18.0.2")
            .addDisallowedApplication(ctx.packageName)
    }

    private fun alive(p: Process) = try { p.exitValue(); false } catch (e: IllegalThreadStateException) { true }

    override fun start(service: VpnService, tun: ParcelFileDescriptor, server: Server) {
        val link = service.getSharedPreferences("v2ray", 0).getString("uri", "").orEmpty()
        if (link.isBlank()) throw IllegalStateException("لا يوجد إعداد V2Ray")
        val bin = File(service.applicationInfo.nativeLibraryDir, "libxray.so")
        if (!bin.exists()) throw IllegalStateException("محرك Xray غير مضمّن في هذا الإصدار (يتطلب جهاز arm64)")
        val cfg = File(service.filesDir, "xray.json")
        cfg.writeText(V2Ray.toXrayConfig(link))

        val pb = ProcessBuilder(bin.absolutePath, "run", "-c", cfg.absolutePath).redirectErrorStream(true)
        pb.directory(service.filesDir)
        val p = pb.start()
        proc = p
        val log = StringBuilder()
        Thread {
            runCatching {
                p.inputStream.bufferedReader().forEachLine {
                    synchronized(log) { log.appendLine(it); if (log.length > 2000) log.delete(0, log.length - 2000) }
                }
            }
        }.apply { isDaemon = true }.start()

        var up = false
        for (i in 0 until 100) {
            if (!alive(p)) break
            up = runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", V2Ray.PORT), 200) }; true }.getOrDefault(false)
            if (up) break
            Thread.sleep(100)
        }
        if (!up) {
            val l = synchronized(log) { log.toString().takeLast(300) }.trim()
            stop()
            throw IllegalStateException("فشل تشغيل Xray: " + l.ifBlank { "لا مخرجات" })
        }

        val t = File(service.filesDir, "tproxy.yml")
        t.writeText("""
            tunnel:
              mtu: 1500
              ipv4: 198.18.0.1
            socks5:
              port: ${V2Ray.PORT}
              address: 127.0.0.1
              udp: 'udp'
            mapdns:
              address: 198.18.0.2
              port: 53
              network: 100.64.0.0
              netmask: 255.192.0.0
              cache-size: 10000
        """.trimIndent())
        // تحميل مكتبة النفق صراحةً لنعرف سبب الفشل الحقيقي (dlopen) بدل رسالة اسم الكلاس فقط
        try {
            System.loadLibrary("hev-socks5-tunnel")
        } catch (e: Throwable) {
            val libs = File(service.applicationInfo.nativeLibraryDir).list()?.sorted()?.joinToString(", ") ?: "?"
            stop()
            throw IllegalStateException("تعذّر تحميل مكتبة النفق hev: " + e.message + " | المجلد: " + libs)
        }
        try {
            TProxyService.TProxyStartService(t.absolutePath, tun.fd)
        } catch (e: Throwable) {
            stop()
            throw IllegalStateException("فشل بدء النفق: " + e.javaClass.simpleName + ": " + e.message, e)
        }
    }

    override fun stop() {
        runCatching { TProxyService.TProxyStopService() }
        runCatching { proc?.destroy() }
        proc = null
    }
}
