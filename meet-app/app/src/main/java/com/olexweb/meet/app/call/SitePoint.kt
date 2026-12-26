package com.olexweb.meet.app.call

import com.olexweb.meet.app.net.Api
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue

/**
 * p2p/sitePoint.js: the second meeting point. When Cloudflare's doesn't answer or its free day is used up, devices are
 * introduced through Meet's own address instead (/api/meet/point). Same notes, same rules: notes come in as a stream
 * (server-sent events) and go out in small posts, in order. It behaves like the WebSocket, so the engine doesn't mind.
 */
class SitePoint(private val api: Api, url: String, private val onOpen: (Point) -> Unit, private val onText: (Point, String) -> Unit, private val onClosed: (Point, Int) -> Unit) : Point {
    private val full = if (url.startsWith("http")) url else api.base + url
    private val post = full.substringBefore('?')
    private val q = Regex("[?&](room|t)=([^&]*)").findAll(full).associate { it.groupValues[1] to java.net.URLDecoder.decode(it.groupValues[2], "UTF-8") }
    @Volatile private var state = 0                                    // 0 opening, 1 open, 3 closed
    @Volatile private var sid: String? = null
    @Volatile private var conn: HttpURLConnection? = null
    private val out = LinkedBlockingQueue<String>()
    override val isOpen get() = state == 1

    init {
        Thread({ read() }, "meet-site-point").apply { isDaemon = true; start() }
        Thread({ write() }, "meet-site-post").apply { isDaemon = true; start() }
    }

    private fun read() {
        try {
            val c = URL(full).openConnection() as HttpURLConnection; conn = c
            c.connectTimeout = 10_000; c.readTimeout = 0
            c.setRequestProperty("Accept", "text/event-stream"); c.setRequestProperty("Origin", api.base); c.setRequestProperty("x-olexweb-app", "1")
            api.token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
            if (c.responseCode != 200) return done(1006)
            val r = c.inputStream.bufferedReader(Charsets.UTF_8)
            var ev = "message"; val data = StringBuilder()
            while (state != 3) {
                val line = r.readLine() ?: break
                if (line.isEmpty()) {                                    // one event
                    if (data.isNotEmpty()) {
                        val d = data.toString().removeSuffix("\n")
                        when (ev) {
                            "open-as" -> { sid = d; state = 1; onOpen(this) }
                            "close-as" -> return done(d.toIntOrNull() ?: 1006)
                            else -> if (state == 1) onText(this, d)
                        }
                    }
                    ev = "message"; data.setLength(0); continue
                }
                if (line.startsWith(":")) continue
                val k = line.substringBefore(':'); val v = line.substringAfter(':', "").removePrefix(" ")
                if (k == "event") ev = v else if (k == "data") data.append(v).append('\n')
            }
            done(1006)
        } catch (_: Throwable) { done(1006) }
    }
    private fun write() {
        while (state != 3) {
            val first = runCatching { out.take() }.getOrNull() ?: break
            if (state == 3) break
            while (sid == null && state == 0) Thread.sleep(20)
            Thread.sleep(20)
            val m = ArrayList<String>(); m += first; var size = first.length
            while (m.size < 100 && size < 200_000) { val x = out.peek() ?: break; size += x.length; m += out.poll()!! }
            val ok = runCatching {
                val c = URL(post).openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.connectTimeout = 10_000; c.readTimeout = 20_000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Origin", api.base); c.setRequestProperty("x-olexweb-app", "1")
                api.token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
                c.outputStream.use { it.write(JSONObject().put("room", q["room"]).put("t", q["t"]).put("sid", sid).put("m", JSONArray(m)).toString().toByteArray()) }
                c.responseCode in 200..299
            }.getOrDefault(false)
            if (!ok && state != 3) { done(1006); break }
        }
    }
    private fun done(code: Int) { if (state == 3) return; state = 3; runCatching { conn?.disconnect() }; out.offer(""); onClosed(this, code) }
    override fun send(text: String): Boolean { if (state != 1) return false; out.offer(text); return true }
    override fun close(code: Int, reason: String) {
        if (state == 3) return
        if (code == 1000 && state == 1) out.offer(JSONObject().put("t", "bye").toString())
        Thread { Thread.sleep(400); runCatching { conn?.disconnect() } }.start()
        state = 3; onClosed(this, code)
    }
}
