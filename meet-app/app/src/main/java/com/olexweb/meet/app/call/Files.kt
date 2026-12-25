package com.olexweb.meet.app.call

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Files in chat (FileShare.jsx, part for part): the host or a co-host shares a document, PDF, picture or video during a
 * call, and people open or save it. Nothing is stored by Olexweb: the file stays on the sender's phone, and each person
 * who taps Download gets their own copy straight from it, over a link of its own (set up through the meeting point
 * with 'fx' notes). When the sender leaves or the call ends, it's gone. At most 3 downloads go out at once.
 */
class Files(private val ctx: Context, private val call: Engine, private val onChange: (List<Item>) -> Unit) {
    data class Item(val id: String, val name: String, val size: Long, val type: String, val from: String, val fromName: String, val mine: Boolean,
                    val state: String = "", val pct: Int = 0, val file: File? = null, val uri: Uri? = null, val why: String = "")
    companion object {
        const val MAX_UP = 3; const val HIGH = 4L shl 20; const val ASK_SIZE = 20_000_000L
        fun fsize(n: Long): String = if (n >= 1e9) String.format("%.1f GB", n / 1e9) else if (n >= 1e6) String.format("%.1f MB", n / 1e6) else "${maxOf(1, Math.round(n / 1e3).toInt())} KB"
        private val SAFE = Regex("^(image/(png|jpe?g|gif|webp|avif|bmp)|application/pdf|video/(mp4|webm|ogg|quicktime)|audio/(mpeg|mp4|aac|ogg|opus|wav|webm|x-m4a)|text/plain)$", RegexOption.IGNORE_CASE)
        /** what a received file may open as: pictures, PDFs, video, sound and plain text; anything else is saved only */
        fun safeType(t: String?) = t?.trim()?.takeIf { SAFE.matches(it) }?.lowercase() ?: "application/octet-stream"
        fun clean(x: String?, n: Int) = (x ?: "").replace(Regex("[\\u0000-\\u001f]"), " ").trim().take(n)
        fun rid() = (1..10).map { "abcdefghijklmnopqrstuvwxyz0123456789"[(Math.random() * 36).toInt()] }.joinToString("")
        fun kindOf(f: Item) = if (f.type.startsWith("image/")) "Picture" else if (f.type.startsWith("video/")) "Video" else if (f.type.startsWith("audio/")) "Audio" else if (f.type.contains("pdf") || f.name.lowercase().endsWith(".pdf")) "PDF" else "File"
    }
    private class Mine(val uri: Uri, val name: String, val size: Long, val type: String)
    private inner class X(val s: String, val to: String) {
        val pc: PeerConnection; val pend = ArrayList<IceCandidate>(); var remote = false; val out = JSONArray(); var outSoon = false; var over = false; var open = false
        var fail: () -> Unit = {}; var no: () -> Unit = {}; var stop: () -> Unit = {}; var id = ""; var wait: Runnable? = null
        var dc: DataChannel? = null; var sink: FileOutputStream? = null; var got = 0L; var shown = -1; var tmp: File? = null
        init {
            val cfg = PeerConnection.RTCConfiguration(call.iceServers).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
            pc = Rtc.factory.createPeerConnection(cfg, object : PeerConnection.Observer {
                override fun onIceCandidate(c: IceCandidate) = ui {
                    out.put(JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex))
                    if (!outSoon) { outSoon = true; main.postDelayed({ outSoon = false; if (out.length() > 0 && !over) { val a = JSONArray(); while (out.length() > 0 && a.length() < 20) { a.put(out.get(0)); out.remove(0) }; call.noteTo(to, JSONObject().put("kind", "fx").put("t", "c").put("s", s).put("c", a)) } }, 120) }
                }
                override fun onConnectionChange(st: PeerConnection.PeerConnectionState) = ui { if (st == PeerConnection.PeerConnectionState.FAILED) fail() }
                override fun onDataChannel(d: DataChannel) = ui { gotChannel(this@X, d) }
                override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
                override fun onIceConnectionReceivingChange(p0: Boolean) {}
                override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
                override fun onAddStream(p0: MediaStream?) {}
                override fun onRemoveStream(p0: MediaStream?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
            })!!
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private fun ui(f: () -> Unit) { main.post { runCatching { f() } } }
    var items: List<Item> = emptyList(); private set
    private val mine = LinkedHashMap<String, Mine>(); private val ups = HashMap<String, X>(); private val downs = HashMap<String, X>()
    private val waiting = ArrayList<Triple<String, String, String>>()
    private val dir = File(ctx.cacheDir, "meet-files").apply { deleteRecursively(); mkdirs() }
    private fun set(l: List<Item>) { items = l; onChange(l) }
    private fun patch(id: String, f: (Item) -> Item) = set(items.map { if (it.id == id) f(it) else it })
    private fun card(id: String, m: Mine) = JSONObject().put("id", id).put("name", m.name).put("size", m.size).put("type", m.type)
    private fun listOf() = JSONArray(mine.map { (id, m) -> card(id, m) })
    private fun shut(x: X?) { if (x == null) return; x.wait?.let { main.removeCallbacks(it) }; runCatching { x.sink?.close() }; runCatching { x.dc?.close() }; runCatching { x.pc.close() } }

    private val sdpNoop = object : SdpObserver { override fun onCreateSuccess(p0: SessionDescription?) {}; override fun onSetSuccess() {}; override fun onCreateFailure(p0: String?) {}; override fun onSetFailure(p0: String?) {} }
    private fun make(x: X, offer: Boolean, then: (SessionDescription?) -> Unit) {
        val o = object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription) { x.pc.setLocalDescription(object : SdpObserver by sdpNoop { override fun onSetSuccess() = ui { then(x.pc.localDescription) }; override fun onSetFailure(p0: String?) = ui { then(null) } }, d) }
            override fun onCreateFailure(p0: String?) = ui { then(null) }
            override fun onSetSuccess() {}; override fun onSetFailure(p0: String?) {}
        }
        if (offer) x.pc.createOffer(o, MediaConstraints()) else x.pc.createAnswer(o, MediaConstraints())
    }
    private fun setRemote(x: X, d: SessionDescription, then: (Boolean) -> Unit) {
        x.pc.setRemoteDescription(object : SdpObserver by sdpNoop {
            override fun onSetSuccess() = ui { x.remote = true; for (c in x.pend) x.pc.addIceCandidate(c); x.pend.clear(); then(true) }
            override fun onSetFailure(p0: String?) = ui { then(false) }
        }, d)
    }

    // ---------- the sender ----------
    private fun next() { while (ups.size < MAX_UP && waiting.isNotEmpty()) { val (from, s, id) = waiting.removeAt(0); serve(from, s, id) } }
    private fun serve(to: String, s: String, id: String) {
        val m = mine[id] ?: run { call.noteTo(to, JSONObject().put("kind", "fx").put("t", "no").put("s", s)); return }
        val x = X(s, to); ups[s] = x
        val done = { if (!x.over) { x.over = true; shut(x); ups.remove(s); next() } }
        x.fail = done
        x.wait = Runnable { if (!x.open) done() }.also { main.postDelayed(it, 45_000) }
        val dc = x.pc.createDataChannel("f", DataChannel.Init().apply { ordered = true }); x.dc = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(n: Long) {}
            override fun onStateChange() {
                when (dc.state()) {
                    DataChannel.State.OPEN -> { x.open = true; Thread { send(x, dc, id, m, done) }.start() }
                    DataChannel.State.CLOSED -> ui { done() }
                    else -> {}
                }
            }
            override fun onMessage(b: DataChannel.Buffer) { if (!b.binary) { val t = ByteArray(b.data.remaining()); b.data.get(t); if (String(t) == "ok") ui { done() } } }
        })
        make(x, true) { d -> if (d == null) done() else call.noteTo(to, JSONObject().put("kind", "fx").put("t", "offer").put("s", s).put("sdp", d.description)) }
    }
    /** reads the file and sends it in pieces, waiting whenever more than 4 MB is still queued */
    private fun send(x: X, dc: DataChannel, id: String, m: Mine, done: () -> Unit) {
        try {
            dc.send(DataChannel.Buffer(ByteBuffer.wrap(card(id, m).toString().toByteArray()), false))
            val chunk = 16_384
            ctx.contentResolver.openInputStream(m.uri).use { inp: InputStream? ->
                inp ?: throw IllegalStateException()
                val buf = ByteArray(chunk)
                while (true) {
                    if (x.over || dc.state() != DataChannel.State.OPEN) { ui(done); return }
                    while (dc.bufferedAmount() > HIGH) { Thread.sleep(20); if (x.over) return }
                    val n = inp.read(buf); if (n < 0) break
                    dc.send(DataChannel.Buffer(ByteBuffer.wrap(buf.copyOf(n)), true))
                }
            }
            dc.send(DataChannel.Buffer(ByteBuffer.wrap("end".toByteArray()), false))
        } catch (e: Exception) { ui(done) }
    }

    // ---------- the person downloading ----------
    fun get(id: String) {
        val f = items.firstOrNull { it.id == id } ?: return
        if (f.mine || f.state == "getting" || f.file != null) return
        val s = rid(); val x = X(s, f.from); x.id = id
        downs[s] = x
        patch(id) { it.copy(state = "getting", pct = 0, why = "") }
        fun fail(why: String) { if (x.over) return; x.over = true; shut(x); x.tmp?.delete(); downs.remove(s); patch(id) { it.copy(state = "error", why = why, pct = 0) } }
        x.fail = { fail("The download stopped. Try again.") }
        x.stop = { if (!x.over) { x.over = true; shut(x); x.tmp?.delete(); downs.remove(s); patch(id) { it.copy(state = "", pct = 0) } } }
        x.no = { fail("The host stopped sharing this file.") }
        x.wait = Runnable { if (!x.open) fail("The host\u2019s device didn\u2019t answer. Try again in a moment.") }.also { main.postDelayed(it, 60_000) }
        call.noteTo(f.from, JSONObject().put("kind", "fx").put("t", "get").put("id", id).put("s", s))
    }
    private fun gotChannel(x: X, dc: DataChannel) {
        if (x.id.isEmpty()) return
        val f = items.firstOrNull { it.id == x.id } ?: return
        x.dc = dc
        val tmp = File(dir, x.s + "-" + f.name.replace(Regex("[/\\\\:*?\"<>|]"), "_")); x.tmp = tmp; x.sink = FileOutputStream(tmp)
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(n: Long) {}
            override fun onStateChange() { when (dc.state()) { DataChannel.State.OPEN -> ui { x.open = true }; DataChannel.State.CLOSED -> ui { if (!x.over) x.fail() }; else -> {} } }
            override fun onMessage(b: DataChannel.Buffer) {
                val bytes = ByteArray(b.data.remaining()); b.data.get(bytes)
                if (!b.binary) {
                    if (String(bytes) != "end") return
                    runCatching { x.sink?.close() }; x.sink = null
                    ui {
                        x.over = true; runCatching { dc.send(DataChannel.Buffer(ByteBuffer.wrap("ok".toByteArray()), false)) }
                        main.postDelayed({ shut(x) }, 1500); downs.remove(x.s)
                        patch(x.id) { it.copy(state = "done", pct = 100, file = tmp) }
                    }
                    return
                }
                runCatching { x.sink?.write(bytes) }.onFailure { ui { x.fail() }; return }
                x.got += bytes.size
                val pct = if (f.size > 0) minOf(99, ((x.got * 100) / f.size).toInt()) else 0
                if (pct != x.shown) { x.shown = pct; ui { patch(x.id) { it.copy(pct = pct) } } }
            }
        })
    }
    fun stop(id: String) { for (x in downs.values.toList()) if (x.id == id) x.stop() }

    private fun onFx(from: String, d: JSONObject) {
        val s = d.opt("s") as? String ?: return; if (s.length > 20) return
        val t = d.optString("t")
        if (t == "get") {
            val id = d.optString("id")
            if (!mine.containsKey(id)) { call.noteTo(from, JSONObject().put("kind", "fx").put("t", "no").put("s", s)); return }
            if (ups.size >= MAX_UP) { if (waiting.size < 300) waiting += Triple(from, s, id); return }
            serve(from, s, id); return
        }
        val x = ups[s] ?: downs[s] ?: return
        if (x.to != from || x.over) return
        when (t) {
            "offer" -> (d.opt("sdp") as? String)?.let { sdp -> setRemote(x, SessionDescription(SessionDescription.Type.OFFER, sdp)) { ok -> if (!ok) x.fail() else make(x, false) { a -> if (a == null) x.fail() else call.noteTo(from, JSONObject().put("kind", "fx").put("t", "answer").put("s", s).put("sdp", a.description)) } } }
            "answer" -> (d.opt("sdp") as? String)?.let { sdp -> setRemote(x, SessionDescription(SessionDescription.Type.ANSWER, sdp)) { ok -> if (!ok) x.fail() } }
            "c" -> d.optJSONArray("c")?.let { a -> for (k in 0 until minOf(20, a.length())) { val c = a.optJSONObject(k) ?: continue; val ic = IceCandidate(c.optString("sdpMid"), c.optInt("sdpMLineIndex"), c.optString("candidate")); if (x.remote) x.pc.addIceCandidate(ic) else x.pend += ic } }
            "no" -> x.no()
        }
    }

    private val dataFn: (String, Any?, JSONObject) -> Unit = { k, o, from -> if (k == "file" && o is JSONObject) ui { onData(o, from) } }
    private val fxFn: (String, JSONObject) -> Unit = { from, d -> ui { onFx(from, d) } }
    private fun onData(o: JSONObject, from: JSONObject) {
        val boss = from.optBoolean("isBoss"); val who = from.optString("identity")
        val t = o.optString("t")
        if ((t == "offer" || t == "list") && boss) {
            val add = if (t == "offer") listOfNotNull(o.optJSONObject("f")) else o.optJSONArray("files")?.let { a -> (0 until minOf(50, a.length())).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
            val have = items.map { it.id }.toSet()
            val fresh = add.filter { (it.opt("id") as? String)?.let { id -> id.length <= 20 && id !in have } == true }
                .map { Item(it.getString("id"), clean(it.optString("name"), 120).ifEmpty { "File" }, maxOf(0L, it.optLong("size")), clean(it.optString("type"), 80), who, clean(from.optString("name"), 60), false) }
            if (fresh.isNotEmpty()) set((items + fresh).takeLast(100))
        }
        if (t == "gone" && boss) set(items.filter { !(it.id == o.optString("id") && it.from == who && it.file == null) })
        if (t == "ask" && mine.isNotEmpty()) call.data("file", JSONObject().put("t", "list").put("files", listOf()), kotlin.collections.listOf(who))
    }
    fun start() {
        call.dataFns += dataFn; call.fxFns += fxFn
        main.postDelayed({ call.data("file", JSONObject().put("t", "ask")) }, 4000)   // joined late: the host's device sends what's shared
    }
    fun close() {
        call.dataFns -= dataFn; call.fxFns -= fxFn
        for (x in ups.values + downs.values) shut(x)
        dir.deleteRecursively()
    }
    /** the name and size of a picked file */
    fun describe(uri: Uri): Triple<String, Long, String> {
        var name = "File"; var size = 0L
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) { name = c.getString(0) ?: "File"; size = c.getLong(1) } }
        return Triple(clean(name, 120).ifEmpty { "File" }, size, clean(ctx.contentResolver.getType(uri), 80))
    }
    fun share(uri: Uri) {
        val (name, size, type) = describe(uri)
        val id = rid(); val m = Mine(uri, name, size, type); mine[id] = m
        set(items + Item(id, name, size, type, call.me, "You", true, "done", 100, uri = uri))
        call.data("file", JSONObject().put("t", "offer").put("f", card(id, m)))
    }
    fun unshare(id: String) { mine.remove(id); set(items.filter { it.id != id }); call.data("file", JSONObject().put("t", "gone").put("id", id)) }
    fun onJoin(id: String) { if (mine.isNotEmpty()) call.data("file", JSONObject().put("t", "list").put("files", listOf()), kotlin.collections.listOf(id)) }
}
