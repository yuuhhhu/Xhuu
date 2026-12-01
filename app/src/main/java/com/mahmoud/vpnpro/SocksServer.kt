package com.mahmoud.vpnpro

import net.schmizz.sshj.SSHClient
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** خادم SOCKS5 بسيط (TCP CONNECT فقط) يمرر كل اتصال عبر قناة SSH direct-tcpip. */
class SocksServer(private val ssh: SSHClient, private val port: Int = 1080) {
    private var server: ServerSocket? = null
    @Volatile private var running = false

    fun start() {
        val s = ServerSocket(port, 128, InetAddress.getByName("127.0.0.1"))
        server = s; running = true
        thread(isDaemon = true) {
            while (running) {
                try { val c = s.accept(); thread(isDaemon = true) { handle(c) } } catch (_: Exception) { break }
            }
        }
    }

    fun stop() { running = false; runCatching { server?.close() } }

    private fun reply(o: OutputStream, code: Int) {
        o.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)); o.flush()
    }

    private fun handle(c: Socket) {
        try {
            val i = DataInputStream(c.getInputStream()); val o = c.getOutputStream()
            if (i.readUnsignedByte() != 5) return
            i.readFully(ByteArray(i.readUnsignedByte()))
            o.write(byteArrayOf(5, 0)); o.flush()
            i.readUnsignedByte(); val cmd = i.readUnsignedByte(); i.readUnsignedByte()
            val host: String = when (i.readUnsignedByte()) {
                1 -> { val b = ByteArray(4); i.readFully(b); InetAddress.getByAddress(b).hostAddress ?: return }
                3 -> { val b = ByteArray(i.readUnsignedByte()); i.readFully(b); String(b) }
                4 -> { val b = ByteArray(16); i.readFully(b); InetAddress.getByAddress(b).hostAddress ?: return }
                else -> return
            }
            val dport = i.readUnsignedShort()
            if (cmd != 1) { reply(o, 7); return }
            val conn = try { ssh.newDirectConnection(host, dport) } catch (e: Exception) { reply(o, 5); return }
            reply(o, 0)
            thread(isDaemon = true) { pipe(i, conn.outputStream); runCatching { conn.close() } }
            pipe(conn.inputStream, o)
            runCatching { conn.close() }
        } catch (_: Exception) {
        } finally { runCatching { c.close() } }
    }

    private fun pipe(a: InputStream, b: OutputStream) {
        val buf = ByteArray(16384)
        try { while (true) { val n = a.read(buf); if (n < 0) break; b.write(buf, 0, n); b.flush() } } catch (_: Exception) {}
    }
}
