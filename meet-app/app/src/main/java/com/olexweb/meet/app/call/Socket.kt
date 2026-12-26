package com.olexweb.meet.app.call

import android.util.Base64
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.security.SecureRandom
import javax.net.ssl.SSLSocketFactory

/**
 * A plain WebSocket (RFC 6455) to the meeting point, like the browser's: text messages in and out, the close code
 * when it ends (4001 joined elsewhere, 4003 removed, 4004 ended, 4009 full; 1006 when the line just dropped).
 */
/** a line to a meeting point: Cloudflare's (a WebSocket) or Meet's own second one (SitePoint.kt) */
interface Point { val isOpen: Boolean; fun send(text: String): Boolean; fun close(code: Int, reason: String) }

class Socket(url: String, private val onOpen: (Point) -> Unit, private val onText: (Point, String) -> Unit, private val onClosed: (Point, Int) -> Unit) : Point {
    private val uri = URI(url)
    @Volatile private var out: OutputStream? = null
    @Volatile private var sock: java.net.Socket? = null
    @Volatile private var done = false
    private val rnd = SecureRandom()

    init { Thread({ run() }, "meet-point").apply { isDaemon = true; start() } }

    private fun run() {
        var code = 1006
        try {
            val tls = uri.scheme == "wss" || uri.scheme == "https"
            val port = if (uri.port > 0) uri.port else if (tls) 443 else 80
            val raw = java.net.Socket().apply { connect(InetSocketAddress(uri.host, port), 10_000); soTimeout = 0; tcpNoDelay = true }
            val s = if (tls) (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, uri.host, port, true).also { (it as javax.net.ssl.SSLSocket).startHandshake() } else raw
            sock = s
            val key = Base64.encodeToString(ByteArray(16).also { rnd.nextBytes(it) }, Base64.NO_WRAP)
            val path = (uri.rawPath.ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" } ?: "")
            val o = s.getOutputStream(); out = o
            o.write(("GET $path HTTP/1.1\r\nHost: ${uri.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nUser-Agent: OlexwebMeetApp\r\n\r\n").toByteArray())
            o.flush()
            val inp = DataInputStream(s.getInputStream().buffered())
            val status = line(inp)
            if (!status.contains(" 101")) throw IllegalStateException(status)
            while (line(inp).isNotEmpty()) {}
            if (done) return
            ready = true
            onOpen(this)
            val msg = java.io.ByteArrayOutputStream(); var msgOp = 0
            while (!done) {
                val b0 = inp.readUnsignedByte(); val b1 = inp.readUnsignedByte()
                val fin = b0 and 0x80 != 0; val op = b0 and 0x0f
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = inp.readUnsignedShort().toLong() else if (len == 127L) len = inp.readLong()
                if (len > 4_000_000) throw IllegalStateException("too big")
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also { inp.readFully(it) } else null
                val data = ByteArray(len.toInt()); inp.readFully(data)
                if (mask != null) for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (op) {
                    0x8 -> { code = if (data.size >= 2) ((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff) else 1005; frame(0x8, data.copyOf(minOf(2, data.size))); break }
                    0x9 -> frame(0xA, data)
                    0xA -> {}
                    0x1, 0x2, 0x0 -> {
                        if (op != 0) { msg.reset(); msgOp = op }
                        msg.write(data)
                        if (fin) { if (msgOp == 1) onText(this, msg.toString("UTF-8")); msg.reset() }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { sock?.close() }
            if (!done) { done = true; onClosed(this, code) } else onClosed(this, code)
        }
    }
    private fun line(i: DataInputStream): String { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0) throw java.io.EOFException(); if (c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }; return b.toString() }

    @Synchronized private fun frame(op: Int, data: ByteArray) {
        val o = out ?: return
        val h = java.io.ByteArrayOutputStream()
        h.write(0x80 or op)
        when { data.size < 126 -> h.write(0x80 or data.size); data.size < 65536 -> { h.write(0x80 or 126); h.write(data.size shr 8); h.write(data.size and 0xff) }
               else -> { h.write(0x80 or 127); for (k in 7 downTo 0) h.write(((data.size.toLong() shr (8 * k)) and 0xff).toInt()) } }
        val m = ByteArray(4).also { rnd.nextBytes(it) }; h.write(m)
        val body = ByteArray(data.size) { (data[it].toInt() xor m[it % 4].toInt()).toByte() }
        o.write(h.toByteArray() + body); o.flush()
    }
    /** false when the line isn't open */
    @Volatile private var ready = false
    override val isOpen get() = ready && !done
    override fun send(text: String): Boolean = if (done || out == null) false else runCatching { frame(0x1, text.toByteArray()) }.isSuccess
    override fun close(code: Int, reason: String) {
        if (done) return
        runCatching { frame(0x8, byteArrayOf((code shr 8).toByte(), code.toByte()) + reason.toByteArray()) }
        done = true
        Thread { Thread.sleep(500); runCatching { sock?.close() } }.start()
    }
}
