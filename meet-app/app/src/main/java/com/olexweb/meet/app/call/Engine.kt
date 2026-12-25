package com.olexweb.meet.app.call

import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import com.olexweb.meet.app.net.Api
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import org.webrtc.AudioTrack
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * A peer-to-peer Meet call on the phone: components/meet/p2p/engine.js, part for part. The meeting point only
 * introduces devices and passes short notes; voices and pictures go device to device, sealed on the device (Seal.kt,
 * the same bytes as the browsers) with a meeting key the devices make themselves (Keys.kt). A phone never carries
 * other people (Hub.kt): in calls of 9 or more it links to one computer, which passes the others on.
 *
 * Everything runs on one thread of its own, so nothing is changed from two places at once. [onEvent] gets the same
 * events the website's call page gets ("changed" when the screen should be drawn again).
 */
class Engine(
    private val api: Api, val info: JSONObject, private val dev: Keys.Device, val name: String, val code: String,
    private val phoneLike: Boolean = true, fxNoise: Boolean = true,
    /** quiet: a big event's bridge room (Bridge.kt): no check-ins, never moves; lanes: always the extra lanes */
    val quiet: Boolean = false, val lanes: Boolean = false,
    private val onEvent: (String, Any?) -> Unit,
) {
    companion object {
        val ICE = listOf("stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302")
        const val MAX_WATCH_PHONE = 4
        val NOTE_KINDS = setOf("offer", "answer", "cands", "restart", "rebuild", "key", "need-key", "moved", "cmd", "fx")
        val RELAYED = setOf("state", "chat", "react", "cc", "d", "bye", "scmd")
        val AUTH = setOf("state", "d", "br", "cam", "drop", "mute", "speak", "stop-share")
        const val HOST_HOLD_MS = 10 * 60_000L
        const val FREE_CAMERAS = 5
        const val KEY_SWITCH_MS = 4000L
        val A = Hub.FWD_AUDIO; val V = Hub.FWD_VIDEO

        fun now() = System.currentTimeMillis()
        fun truthy(o: Any?): Boolean = when (o) { null, JSONObject.NULL -> false; is Boolean -> o; is Number -> o.toDouble() != 0.0; is String -> o.isNotEmpty(); else -> true }

        /** engine.js tuneOpus: in-band error recovery, mono, a bitrate for the call size; quiet sound off only in big calls */
        fun tuneOpus(sdp: String, kbps: Int): String {
            val m = Regex("a=rtpmap:(\\d+) opus/48000", RegexOption.IGNORE_CASE).find(sdp) ?: return sdp
            val pt = m.groupValues[1]
            val want = "useinbandfec=1;usedtx=${if (kbps <= 16) 1 else 0};stereo=0;sprop-stereo=0;maxaveragebitrate=${kbps * 1000}"
            val re = Regex("a=fmtp:$pt ([^\\r\\n]*)")
            re.find(sdp)?.let { r ->
                val keep = r.groupValues[1].split(';').filter { !Regex("^(useinbandfec|usedtx|stereo|sprop-stereo|maxaveragebitrate)=").containsMatchIn(it.trim()) }
                return sdp.replaceRange(r.range, "a=fmtp:$pt " + (keep + want).filter { it.isNotEmpty() }.joinToString(";"))
            }
            return sdp.replaceFirst("a=rtpmap:$pt opus/48000/2", "a=rtpmap:$pt opus/48000/2\r\na=fmtp:$pt $want")
        }
        /** a big connection offer goes squeezed (deflate-raw, base64) to fit the meeting point's note limit */
        fun packSdp(sdp: String): JSONObject {
            if (sdp.length < 9000) return JSONObject().put("sdp", sdp)
            val d = Deflater(Deflater.DEFAULT_COMPRESSION, true); d.setInput(sdp.toByteArray()); d.finish()
            val out = ByteArrayOutputStream(); val buf = ByteArray(8192); while (!d.finished()) out.write(buf, 0, d.deflate(buf)); d.end()
            return JSONObject().put("z", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }
        fun unpackSdp(d: JSONObject): String? {
            (d.opt("sdp") as? String)?.let { return it }
            val z = d.opt("z") as? String ?: return null
            if (z.length > 16_000) return null
            return runCatching {
                val inf = Inflater(true); inf.setInput(Base64.decode(z, Base64.DEFAULT))
                val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
                while (!inf.finished() && out.size() < 200_000) { val n = inf.inflate(buf); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; out.write(buf, 0, n) }
                inf.end(); out.toString("UTF-8").takeIf { it.length < 200_000 }
            }.getOrNull()
        }
        /** a key's fingerprint, as Olexweb's key log writes it */
        fun fpOf(key: String): String = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).take(22)
        /** the safety code everyone in the call can read out: the same on every device when nobody is in the middle */
        fun safetyCode(room: String, keys: List<Pair<String, String?>>): Pair<String, Int> {
            val all = keys.filter { !it.second.isNullOrEmpty() }.map { it.first + ":" + it.second }.sorted()
            val b = MessageDigest.getInstance("SHA-256").digest(("olexweb-meet safety $room\n" + all.joinToString("\n")).toByteArray())
            val g = (0 until 4).map { i -> val v = ((b[3 * i].toInt() and 0xff) shl 16) or ((b[3 * i + 1].toInt() and 0xff) shl 8) or (b[3 * i + 2].toInt() and 0xff); (v % 100000).toString().padStart(5, '0') }
            return g.joinToString(" ") to all.size
        }
        fun rnd36(n: Int = 8) = (1..n).map { "abcdefghijklmnopqrstuvwxyz0123456789"[(Math.random() * 36).toInt()] }.joinToString("")
    }

    // ---------- people, links, state ----------
    data class St(val mic: Boolean = false, val cam: Boolean = false, val screen: Boolean = false, val hand: Long = 0, val speak: Boolean = false,
                  val pic: String? = null, val ask: Boolean = false, val rec: String = "", val notes: Boolean = false, val cc: Boolean = false)

    inner class Link(val pc: PeerConnection, val s: String, val offerer: Boolean) {
        val cands = ArrayList<IceCandidate>(); val out = JSONArray(); var outSoon = false
        var badSince = 0L; val made = now(); var restarts = 0; var dead = false; var everUp = false
        var small = false; var fits = 0
        var tx: MutableList<RtpTransceiver>? = null; var dc: DataChannel? = null; val dcq = ArrayList<JSONObject>(); var slots = false
        var rmap: Pair<List<String?>, List<String?>>? = null; var unneeded = 0L; val seals = ArrayList<Seal>()
        var relayed = false; var inn = 0L; var bytes = 0L
        var fmap: Pair<List<String?>, List<String?>>? = null; var fsent = 0L
        fun dcOpen() = !dead && dc?.state() == DataChannel.State.OPEN
        fun up(): Boolean { if (dead) return false; val st = pc.connectionState(); val ice = pc.iceConnectionState(); return st == PeerConnection.PeerConnectionState.CONNECTED || ice == PeerConnection.IceConnectionState.CONNECTED || ice == PeerConnection.IceConnectionState.COMPLETED }
    }

    inner class Person(val id: String, var card: JSONObject) {
        var link: Link? = null; var st = St(); var lastState: JSONObject? = null
        var mic: AudioTrack? = null; var cam: VideoTrack? = null; var screen: VideoTrack? = null
        var wantsMyCam = false; var wantsMyScreen = true; var iWatch = false; val since = now(); var need = true; var fwdWant: List<String> = emptyList()
        var remote = false; var seen = 0L
        var iStart = false; var away = 0L; var keyOk: Boolean? = null; var keyChanged = false
        var sentWant: Boolean? = null; var iWatchScreen: Boolean? = null; var wantSent: String? = null; var everUp = false; var level = 0.0; var authSent = false
        val j get() = card.optDouble("j", 0.0)
        val host get() = truthy(card.opt("h"))
        val key get() = card.optString("k").takeIf { it.isNotEmpty() }
        val n get() = card.optString("n").takeIf { it.isNotEmpty() }
    }

    val me: String = info.getString("identity")
    val room: String = info.optString("room")
    val people = LinkedHashMap<String, Person>()
    var state = St(speak = truthy(info.opt("speaker")))
    var co: MutableSet<String> = info.optJSONArray("cohosts")?.let { a -> (0 until minOf(5, a.length())).map { a.getString(it) }.toMutableSet() } ?: HashSet()
    var camSet: MutableSet<String> = HashSet(); var videoOn = info.opt("video") != false; val banned = HashSet<String>()
    var saver = false; private set
    var pinned: String? = null; private set
    var noise = fxNoise; private set
    var wsUp = false; var closed = false; var endedWhy: String? = null
    var hostAway: Pair<String, Long>? = null; private var hostAwaySoft = false
    var myKeyOk: Boolean? = null; var bytesNow = 0L; private var bytesClosed = 0L
    val sealer = Sealer().also { it.me = me }
    private var mic: Rtc.Mic? = null; private var cam: Rtc.Cam? = null
    /** what I share: the phone's screen, or slides (any track the app draws); [screenStop] lets go of it */
    private var screenTrack: VideoTrack? = null; private var screenStop: (() -> Unit)? = null
    val myCam: VideoTrack? get() = cam?.track
    var dataFns = ArrayList<(String, Any?, JSONObject) -> Unit>(); var ccFns = ArrayList<(JSONObject) -> Unit>()
    /** notes for one-off links (Files.kt downloads), from whoever sent them */
    var fxFns = ArrayList<(String, JSONObject) -> Unit>()
    /** a short note to one person through the meeting point (any thread) */
    fun noteTo(to: String, d: JSONObject) = go { note(to, d) }
    val iceServers: List<PeerConnection.IceServer> get() = ice

    private class Relay(var ok: Boolean, var until: Long, var unsent: Double = 0.0, var total: Double = 0.0)
    private val relay = (info.optJSONObject("relay")).let { r -> Relay(r?.optJSONArray("ice") != null, r?.optLong("until") ?: 0) }
    private var ice: List<PeerConnection.IceServer> = iceList(info.optJSONObject("relay"))
    private var myJ = 0.0
    private val speaking = HashMap<String, Long>()
    private var R = Hub.roles(emptyList()); private val metas = HashMap<String, JSONObject?>()
    private val cmdAt = HashMap<String, Double>()
    private class Fwd(var mic: AudioTrack? = null, var cam: VideoTrack? = null, var screen: VideoTrack? = null, var via: String? = null, var link: Link? = null, var lane: Int = -1)
    private var fwd = HashMap<String, Fwd>()
    private val early = HashMap<String, MutableList<Pair<JSONObject, Long>>>()
    // big events (Bridge.kt): people in other cells ("remote", reached through this cell's bridge), voices and pictures the
    // bridge hands in (ext), what the bridge hands out (onOut), signed host commands already seen
    class Ext(val mic: AudioTrack?, val cam: VideoTrack?, val screen: VideoTrack?, val level: Double = 0.0)
    internal var ext = HashMap<String, Ext>(); internal var extNeed: Set<String>? = null
    internal var onOut: ((String, JSONObject, String?) -> Unit)? = null; internal var onIn: ((String, JSONObject, String?, String) -> Unit)? = null
    internal var leftFn: ((String) -> Unit)? = null
    internal var bridgeId: String? = null; private var seenSig = LinkedHashSet<String>(); private var cellsSeen = 0
    private var bridge: Bridge? = null
    /** tracks lent by the cell to its bridge room (never stopped here) */
    internal var lentMic: AudioTrack? = null; internal var lentCam: VideoTrack? = null; internal var lentScreen: VideoTrack? = null
    private var lastPick = 0L; private var startedAt = 0L; private var moving = false; private var stuckOk = 0L
    private var tries = 0; private var ws: Socket? = null; private var pongAt = 0L
    // the meeting key
    private var keyCur: Long? = null; private val keyHave = LinkedHashMap<Long, String>(); private var maxEpoch = 0L
    private var seenKeeper: String? = null; private var lastIds: Set<String>? = null; private var latest: Pair<Long, String>? = null
    private var rotateJob: Job? = null; private var sendJob: Job? = null; private var askJob: Job? = null; private var asked = 0; private var keyCheckJob: Job? = null

    private val thread = HandlerThread("meet-call").also { it.start() }
    private val main = Handler(thread.looper).asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)

    private fun go(block: suspend () -> Unit) { scope.launch { runCatching { block() }.onFailure { emit("debug", it.toString()) } } }
    private fun later(ms: Long, block: suspend () -> Unit): Job = scope.launch { delay(ms); runCatching { block() } }
    private fun every(ms: Long, fn: suspend () -> Unit) { scope.launch { while (isActive) { delay(ms); runCatching { fn() } } } }
    private fun emit(type: String, data: Any? = null) { runCatching { onEvent(type, data) } }
    private var pend = false
    fun changed() { if (closed || pend) return; pend = true; later(16) { pend = false; emit("changed") } }

    private fun iceList(pass: JSONObject?): List<PeerConnection.IceServer> {
        val out = ICE.map { PeerConnection.IceServer.builder(it).createIceServer() }.toMutableList()
        val a = pass?.optJSONArray("ice") ?: return out
        for (k in 0 until a.length()) {
            val x = a.optJSONObject(k) ?: continue
            val urls = x.opt("urls").let { u -> if (u is JSONArray) (0 until u.length()).map { u.getString(it) } else listOf(u.toString()) }.filter { Regex("^turns?:").containsMatchIn(it) }
            if (urls.isEmpty()) continue
            out += PeerConnection.IceServer.builder(urls).setUsername(x.optString("username")).setPassword(x.optString("credential")).createIceServer()
        }
        return out
    }

    // ---------- start and stop ----------
    fun start(micOn: Boolean, camOn: Boolean) = go {
        startedAt = now()
        if (micOn && state.speak) setMicNow(true)
        if (camOn && state.speak) setCamNow(true)
        if (info.optJSONObject("event") != null && !quiet) bridge = Bridge(this)
        connectSignal()
        every(500) { levels() }
        every(1000) { watchLinks() }
        every(30_000) { checkIn() }
        every(120_000) { checkKeys() }
    }
    /**
     * the phone changed network (Wi-Fi to mobile data, or back): every link restarts its route at once, and the line to
     * the meeting point is checked: a line that went quiet with the old network is replaced straight away instead of
     * waiting for it to time out
     */
    fun networkChanged() = go {
        if (closed) return@go
        restartAll()
        val w = ws
        if (w == null || !wsUp) { freshSignal(); return@go }
        val asked = now(); runCatching { w.send("ping") }
        later(4000) { if (ws === w && pongAt <= asked && !closed) freshSignal() }
    }
    private var pendingSig: Job? = null
    /** a new line to the meeting point now (the old one, if any, is closed and ignored) */
    private fun freshSignal() {
        if (closed) return
        pendingSig?.cancel(); pendingSig = null
        val old = ws; ws = null; wsUp = false; tries = 0
        old?.let { runCatching { it.close(4000, "New network") } }
        connectSignal()
    }

    fun leave(why: String = "left") = go { leaveNow(why) }
    private fun leaveNow(why: String) {
        if (closed) return
        ctlAll(JSONObject().put("t", "bye"))
        runCatching { ws?.send(JSONObject().put("t", "bye").toString()) }
        checkIn(true)
        closed = true; endedWhy = why
        val links = people.values.toList()
        later(300) { for (p in links) dropLink(p) }
        bridge?.stop(); bridge = null
        mic?.stop(); mic = null; cam?.stop(); cam = null; screenStop?.let { runCatching { it() } }; screenStop = null; screenTrack = null
        runCatching { ws?.close(1000, "Bye") }
        emit("closed", why)
        later(1500) { scope.cancel(); thread.quitSafely() }
    }

    // ---------- the meeting point ----------
    private fun connectSignal() {
        if (closed) return
        val url = "${info.getString("signal")}/room/${info.getString("room")}?t=" + URLEncoder.encode(info.getString("ticket"), "UTF-8")
        var opened = false; var ping: Job? = null
        fun gone(w: Socket, c: Int) {
            ping?.cancel(); if (ws === w) wsUp = false
            changed()
            if (closed || ws !== w) return
            when (c) { 4001 -> return leaveNow("elsewhere"); 4003 -> return leaveNow("removed"); 4004 -> return leaveNow("ended"); 4009 -> return leaveNow("full") }
            tries++
            if (!opened && tries >= 4) go { askOlexweb() }
            pendingSig = later(minOf(8000L, 300L * (1L shl minOf(tries, 5)))) { pendingSig = null; if (ws === w || ws == null) connectSignal() }
        }
        ws = Socket(url,
            onOpen = { w -> go { opened = true; tries = 0; sendMeta(w); ping = scope.launch { while (isActive) { delay(25_000); w.send("ping") } } } },
            onText = { w, text -> go {
                if (text == "pong") { pongAt = now(); return@go }
                val m = runCatching { JSONObject(text) }.getOrNull() ?: return@go
                if (ws === w) signal(m)
            } },
            onClosed = { w, c -> go { gone(w, c) } })
    }
    private suspend fun askOlexweb() {
        val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet?code=" + URLEncoder.encode(code, "UTF-8")) }.getOrNull() }
        if (r?.optString("state") == "ended") leaveNow("ended")
    }
    private fun note(to: String, d: JSONObject) { runCatching { ws?.send(JSONObject().put("t", "to").put("to", to).put("d", d).toString()) } }
    val cls get() = if (phoneLike || saver) "s" else "h"
    private fun sendMeta(w: Socket? = ws) { runCatching { w?.send(JSONObject().put("t", "meta").put("d", JSONObject().put("c", cls)).toString()) } }

    private fun signal(m: JSONObject) {
        when (m.optString("t")) {
            "hello" -> {
                wsUp = true; myJ = m.optDouble("j").takeIf { !it.isNaN() && it != 0.0 } ?: myJ.takeIf { it != 0.0 } ?: m.optDouble("now", 0.0)
                val peers = m.optJSONArray("peers") ?: JSONArray(); val seen = HashSet<String>()
                for (k in 0 until peers.length()) { val c = peers.getJSONObject(k); seen += c.optString("i"); if (c.optString("i") != me) arrive(c, true) }
                for (p in people.values.toList()) if (p.id !in seen) missing(p)
                reroute(); keysChanged(); changed()
            }
            "roster" -> {
                val add = m.optJSONArray("add") ?: JSONArray()
                for (k in 0 until add.length()) { val c = add.getJSONObject(k); if (c.optString("i") != me) arrive(c, false) }
                val gone = m.optJSONArray("gone")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
                val del = m.optJSONArray("del") ?: JSONArray()
                for (k in 0 until del.length()) { val id = del.getString(k); if (id != me) people[id]?.let { if (id in gone) depart(id, "gone") else missing(it) } }
                reroute(); keysChanged(); changed()
            }
            "meta" -> {
                val i = m.opt("i") as? String ?: return; if (i == me) return
                val d = m.optJSONObject("d"); metas[i] = d
                people[i]?.let { it.card = JSONObject(it.card.toString()).put("m", d ?: JSONObject.NULL) }
                reroute(); changed()
            }
            "from" -> { val d = m.optJSONObject("d") ?: return; if (d.optString("kind") in NOTE_KINDS) go { onNote(m.optString("f"), d) } }
            "err" -> if (m.optString("c") == "removed") leaveNow("removed")
            "ended" -> leaveNow("ended")
        }
    }

    private fun arrive(card0: JSONObject, iStart: Boolean) {
        var card = card0; val id = card.optString("i")
        if (id in banned) return
        if (card.has("m") && !card.isNull("m")) metas[id] = card.optJSONObject("m") else metas[id]?.let { card = JSONObject(card.toString()).put("m", it) }
        var p = people[id]
        if (p == null) { p = Person(id, card); people[id] = p }
        else {
            val oldK = p.key; val newK = card.optString("k").takeIf { it.isNotEmpty() }
            if (oldK != null && newK != null && oldK != newK) { p.keyChanged = true; p.keyOk = null; emit("key-changed", card.optString("n").ifEmpty { "Someone" }) }
            val j = minOf(card.optDouble("j", 0.0), p.card.optDouble("j", card.optDouble("j", 0.0)).takeIf { it != 0.0 } ?: card.optDouble("j", 0.0))
            p.card = JSONObject(card.toString()).put("j", j); p.away = 0
        }
        p.iStart = iStart
        if (truthy(card.opt("h")) && hostAway != null) { hostAway = null; emit("host-back", card.optString("n").ifEmpty { "The host" }) }
        checkKeysSoon()
        early.remove(id)?.let { held -> for ((d, at) in held) if (now() - at < 10_000) go { onNote(id, d) } }
    }
    private fun missing(p: Person) {
        val L = p.link; val up = L != null && !L.dead && L.pc.connectionState() == PeerConnection.PeerConnectionState.CONNECTED && L.dcOpen()
        if (up || (!p.need && L == null)) { if (p.away == 0L) p.away = now() } else depart(p.id)
    }
    private fun depart(id: String, why: String = "drop") {
        val p = people[id] ?: return
        if (p.host && !p.remote) hostAway = if (why == "gone") null else (p.n ?: "The host") to now()
        dropLink(p); people.remove(id); speaking.remove(id); fwd.remove(id); ext.remove(id)
        leftFn?.let { runCatching { it(id) } }
        if (pinned == id) pinned = null
        emit("left", p.n ?: "Guest"); keysChanged(); changed()
    }

    // ---------- hubs (9 to 50 people) ----------
    private fun cards(): List<Hub.Card> = view().map { Hub.Card(it.optString("i"), it.optDouble("j", 0.0), truthy(it.opt("h")), it.optJSONObject("m")?.optString("c")?.takeIf { c -> c.isNotEmpty() }) }
    private fun reroute() {
        if (closed) return
        R = Hub.roles(cards())
        val t = now()
        bridgeId = if (event) Hub.electBridge(cards()) else null
        for (p in people.values.toList()) {
            p.need = !p.remote && Hub.linked(R, me, p.id)
            val L = p.link
            if (p.need) {
                if (L != null) L.unneeded = 0
                if (p.iStart && (L == null || L.dead)) makeLink(p, true)
                else if (L != null && L.offerer && !L.slots && wideLink(p.id)) addSlots(p)
            } else {
                if (L != null && L.unneeded == 0L) L.unneeded = t
                if (boss && !p.authSent && !p.remote) { p.authSent = true; sendState(p) }
            }
        }
        pickWatch(true); forward(); mapFwd()
    }
    private val event get() = info.optJSONObject("event") != null
    // for Bridge.kt (each engine is only touched on its own thread: post hands work over)
    internal fun post(fn: () -> Unit) { scope.launch { runCatching { fn() } } }
    internal fun loop(ms: Long, fn: () -> Unit): Job = scope.launch { while (isActive) { delay(ms); runCatching { fn() } } }
    internal fun twin(i: JSONObject, ev: (String, Any?) -> Unit) = Engine(api, i, dev, name, code, phoneLike, noise, quiet = true, lanes = true, onEvent = ev)
    internal val micTrack get() = mic?.track
    internal val screenOut get() = screenTrack
    internal val cellCount get() = cells
    internal fun speakingAt(id: String) = speaking[id] ?: 0L
    internal fun heardAt(id: String, t: Long) { val was = speaking[id] ?: 0L; if (t > was) speaking[id] = t }
    internal fun speakingNow(): Map<String, Long> = HashMap(speaking)
    internal fun fwdList(): List<Pair<String, Ext>> = fwd.entries.filter { (id, _) -> people[id]?.let { it.remote || it.link == null } ?: true }.map { (id, f) -> id to Ext(f.mic, f.cam, f.screen) }
    /** a link with a carrier (or a big event's bridge): extra lanes for what it passes on */
    private fun wideLink(id: String) = lanes || Hub.slotted(R, me, id) || (event && (bridgeId == me || bridgeId == id))
    internal val amBridge get() = bridgeId != null && bridgeId == me
    private fun hop(id: String): Person? {
        val p = people[id]
        if (p != null && p.remote) {                    // someone in another cell: towards the bridge
            if (amBridge) return null
            val b = bridgeId?.let { people[it] } ?: return null; if (b.id == id) return null
            return if (linkUp(b)) b else hop(b.id)
        }
        val h = Hub.nextHop(R, me, id); return if (h != null && h != id) people[h] else null
    }
    internal fun linkUp(p: Person?) = p?.link?.dcOpen() == true
    private fun addSlots(p: Person) {
        val L = p.link ?: return; if (!L.offerer || L.slots || L.dead) return
        L.slots = true
        for (k in 0 until A + V) { val kind = if (k < A) MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO else MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO; L.tx!!.add(prepTx(L, L.pc.addTransceiver(kind, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)), p.id, false)) }
        go { offer(p) }; forward()
    }
    // ---------- carrying others (rules 2 can make this phone a carrier, like any computer) ----------
    /** where what I have of O came from: their own link, the device that passed them on, or the way towards them */
    private fun cameFrom(O: Person): String? { if (linkUp(O)) return O.id; if (O.remote && ext.containsKey(O.id)) return "x"; fwd[O.id]?.via?.let { return it }; return hop(O.id)?.id }
    /** do I pass what came from X on to my link T? Never back where it came from; between the devices at the top (linked
     *  to each other anyway) only what came up from below me */
    private fun passTo(T: String, X: String?): Boolean { if (X == null || X == T) return false; if (X == "x") return true; if (Hub.isCore(R, me) && Hub.isCore(R, T)) return R.parent[X] == me; return true }
    private fun live(t: MediaStreamTrack?) = t != null && runCatching { t.state() == MediaStreamTrack.State.LIVE }.getOrDefault(false)
    internal fun srcAudio(O: Person?): AudioTrack? {
        if (O == null) return null
        if (O.remote) ext[O.id]?.let { e -> return if (live(e.mic)) e.mic else null }
        if (linkUp(O)) { val tr = O.link?.tx?.getOrNull(0)?.receiver?.track() as? AudioTrack; return if (live(tr)) tr else null }
        return fwd[O.id]?.mic
    }
    internal fun srcVideo(item: String): VideoTrack? {
        val id = item.substringBefore(':'); val s = item.contains(':'); val O = people[id] ?: return null
        if (O.remote) ext[id]?.let { e -> val tr = if (s) e.screen else e.cam; return if (live(tr)) tr else null }
        if (linkUp(O)) { val tr = if (s) O.screen else O.cam; return if (live(tr)) tr else null }
        val f = fwd[id] ?: return null; return if (s) f.screen else f.cam
    }
    /** what goes into the extra lanes of each of my links, when this phone carries others */
    internal fun forward() {
        if (closed) return
        val t = now(); val hub = R.on || lanes || ext.isNotEmpty()
        for (T in people.values.toList()) {
            val L = T.link; val tx = L?.tx; if (L == null || L.dead || tx == null || tx.size < 3 + A + V) continue
            var voices: List<String> = emptyList(); var pics: List<String> = emptyList()
            if (hub) {
                val from = people.values.filter { O -> O.id != T.id && passTo(T.id, cameFrom(O)) }
                voices = from.filter { it.st.mic && srcAudio(it) != null }.sortedWith { a, b -> val d = (speaking[b.id] ?: 0L).compareTo(speaking[a.id] ?: 0L); if (d != 0) d else a.j.compareTo(b.j) }.map { it.id }
                val ok = from.map { it.id }.toSet()
                pics = T.fwdWant.filter { it.substringBefore(':') in ok && srcVideo(it) != null }.sortedBy { if (it.endsWith(":s")) 0 else 1 }
            }
            val old = L.fmap ?: (emptyList<String?>() to emptyList())
            val a = Hub.place(old.first, voices, A); val v = Hub.place(old.second, pics, V)
            for (k in 0 until A) { val tr = a[k]?.let { srcAudio(people[it]) }; val s = tx[3 + k].sender; if (s.track() !== tr) runCatching { s.setTrack(tr, false) } }
            for (k in 0 until V) {
                val tr = v[k]?.let { srcVideo(it) }; val s = tx[3 + A + k].sender
                if (s.track() !== tr) { runCatching { s.setTrack(tr, false) }; tuneFwd(s, v[k]?.endsWith(":s") == true) }
            }
            if (a != old.first || v != old.second || L.fsent == 0L || t - L.fsent > 10_000) {
                L.fmap = a to v; L.fsent = t
                ctl(T, JSONObject().put("t", "slots").put("a", JSONArray(a.map { it ?: JSONObject.NULL })).put("v", JSONArray(v.map { it ?: JSONObject.NULL })))
            }
        }
    }
    /** a lane that passes on a shared screen: sharp and quick; a camera: small */
    private fun tuneFwd(s: org.webrtc.RtpSender, screen: Boolean) = runCatching {
        val q = s.parameters; val e = q.encodings.firstOrNull() ?: return@runCatching
        e.maxBitrateBps = if (screen) 1_000_000 else 220_000; e.maxFramerate = if (screen) 15 else 20
        if (screen) q.degradationPreference = org.webrtc.RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
        s.parameters = q
    }
    /** a carrier passes on what one of its links said to everyone: from one it carries to all my other links, from anyone
     *  else to those I carry only (so nothing goes round in circles) */
    private fun passOn(X: String, O: String, m: JSONObject) {
        if (m.optString("t") !in RELAYED) return
        if (amBridge && X != "x") onOut?.let { it(O, m, null) }       // a big event: out to the other cells
        if (!R.on && X != "x") return
        if (m.optString("t") == "d" && isBoss(people[O]) && people[O]?.remote != true) return     // a host's poll goes sealed to everyone already
        for (T in people.values.toList()) {
            if (T.id == X || T.id == O || !linkUp(T)) continue
            if (passTo(T.id, X)) ctl(T, JSONObject().put("t", "via").put("f", O).put("m", m))
        }
    }
    /** a carrier tells a new link what everyone it passes on is doing, so a phone sees the whole call at once */
    private fun replay(T: Person) {
        if (!R.on) return
        for (O in people.values) { val st = O.lastState ?: continue; if (O.id != T.id && passTo(T.id, cameFrom(O))) ctl(T, JSONObject().put("t", "via").put("f", O.id).put("m", st)) }
    }
    /** what comes passed on to this phone, by person (from the lane maps the hub sends) */
    internal fun mapFwd() {
        val m = HashMap<String, Fwd>()
        for (X in people.values) {
            val L = X.link; if (L == null || L.dead) continue; val rm = L.rmap ?: continue; val tx = L.tx ?: continue
            rm.first.forEachIndexed { k, id -> val t = tx.getOrNull(3 + k); if (id != null && t != null) { val e = m.getOrPut(id) { Fwd() }; e.mic = t.receiver.track() as? AudioTrack; e.via = X.id; e.link = L; e.lane = 3 + k } }
            rm.second.forEachIndexed { k, it -> val t = tx.getOrNull(3 + A + k); if (it != null && t != null) { val (id, s) = it.split(':').let { p -> p[0] to (p.getOrNull(1) != null) }; val e = m.getOrPut(id) { Fwd() }; if (s) e.screen = t.receiver.track() as? VideoTrack else e.cam = t.receiver.track() as? VideoTrack; if (e.via == null) e.via = X.id } }
        }
        fwd = m
        for (p in people.values) {
            if (p.link != null && !p.link!!.dead) continue
            val e = if (p.remote) ext[p.id] else null
            if (e != null) { p.mic = e.mic; p.cam = e.cam; p.screen = e.screen } else { val f = m[p.id]; p.mic = f?.mic; p.cam = f?.cam; p.screen = f?.screen }
        }
        // a voice heard straight from the person is never played a second time through a hub
        for (X in people.values) { val L = X.link ?: continue; val tx = L.tx ?: continue; if (tx.size < 3 + A) continue
            for (k in 0 until A) { val id = L.rmap?.first?.getOrNull(k); (tx[3 + k].receiver.track() as? AudioTrack)?.setEnabled(id != null && !linkUp(people[id])) } }
        changed()
    }
    private fun needed(): Set<String> { val need = HashSet(extNeed ?: emptySet()); for (T in people.values) need += T.fwdWant; return need }
    private fun askForward(keep: Set<String>) {
        val per = HashMap<String, MutableList<String>>()
        fun add(fw: String?, x: String) { if (fw == null) return; val l = per.getOrPut(fw) { ArrayList() }; if (x !in l) l += x }
        val need = needed()                              // a carrier also asks for what its links asked for
        for (p in people.values) {
            if (linkUp(p)) continue
            val fw = hop(p.id)?.id
            if (p.st.cam && (p.id in keep || p.id in need)) add(fw, p.id)
            if (p.st.screen && (!saver || (p.id + ":s") in need)) add(fw, p.id + ":s")
        }
        for (X in people.values) {
            if (!linkUp(X)) continue
            val w = (per[X.id] ?: emptyList<String>()).take(12)
            val s = w.joinToString(",")
            if (s != (X.wantSent ?: "")) { X.wantSent = s; ctl(X, JSONObject().put("t", "want-fwd").put("w", JSONArray(w))) }
        }
    }
    private fun sealCmd(p: Person, o: JSONObject) = go {
        val k = p.key ?: return@go
        val sealed = withContext(Dispatchers.Default) { Keys.sealFor(dev, k, room, me, p.id, JSONObject().put("cmd", o).put("at", now())) }
        note(p.id, JSONObject().put("kind", "cmd").put("sealed", sealed))
    }
    private suspend fun gotCmd(from: String, d: JSONObject) {
        val p = people[from] ?: return; val k = p.key ?: return
        val got = withContext(Dispatchers.Default) { Keys.openFrom(dev, k, room, from, me, d.optString("sealed")) } ?: return
        val cmd = got.optJSONObject("cmd") ?: return; val at = got.optDouble("at", 0.0)
        if (!(at > (cmdAt[from] ?: 0.0))) return
        cmdAt[from] = at
        onCtl(p, cmd, sealed = true)
    }

    // ---------- links between two devices ----------
    private val pcObserver = { p: Person, getL: () -> Link? ->
        object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) = go { changed() }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState?) = go { changed() }
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate) = go {
                val L = getL() ?: return@go; if (L.dead) return@go
                L.out.put(JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex))
                if (!L.outSoon) { L.outSoon = true; later(80) { L.outSoon = false; if (L.out.length() > 0 && !L.dead) { val c2 = JSONArray(L.out.toString()); while (L.out.length() > 0) L.out.remove(0); note(p.id, JSONObject().put("kind", "cands").put("s", L.s).put("c", c2)) } } }
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(s: MediaStream?) {}
            override fun onRemoveStream(s: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onTrack(t: RtpTransceiver) = go { gotTrack(p, t) }
        }
    }
    private fun makeLink(p: Person, offerer: Boolean, s: String = rnd36()): Link {
        if (p.link != null) dropLink(p)
        p.sentWant = null; p.iWatchScreen = null; p.wantSent = null
        var holder: Link? = null
        val cfg = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val pc = Rtc.factory.createPeerConnection(cfg, pcObserver(p) { holder })!!
        val L = Link(pc, s, offerer); holder = L; p.link = L
        val dc = pc.createDataChannel("ctl", DataChannel.Init().apply { negotiated = true; id = 0 })
        L.dc = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(n: Long) {}
            override fun onStateChange() = go {
                if (L.dead) return@go
                when (dc.state()) {
                    DataChannel.State.OPEN -> { sendState(p); replay(p); pickWatch(true); forward(); val q = ArrayList(L.dcq); L.dcq.clear(); for (x in q) ctl(p, x); changed(); emit("peer-ready", p.id) }
                    DataChannel.State.CLOSED -> if (p.link === L && p.away != 0L) depart(p.id)
                    else -> {}
                }
            }
            override fun onMessage(b: DataChannel.Buffer) {
                val bytes = ByteArray(b.data.remaining()); b.data.get(bytes); val text = String(bytes, Charsets.UTF_8)
                go { if (!L.dead && text.length <= 6000) runCatching { JSONObject(text) }.getOrNull()?.let { onCtl(p, it) } }
            }
        })
        if (offerer) {
            L.slots = wideLink(p.id)
            val au = MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO; val vi = MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
            val kinds = listOf(au, vi, vi) + (if (L.slots) List(A) { au } + List(V) { vi } else emptyList())
            L.tx = kinds.mapIndexed { i, k -> prepTx(L, pc.addTransceiver(k, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)), p.id, i == 2) }.toMutableList()
            fillLanes(p)
            go { offer(p) }
        }
        changed()
        return L
    }
    private fun prefs(kind: MediaStreamTrack.MediaType, screen: Boolean) = runCatching {
        val c = Rtc.factory.getRtpReceiverCapabilities(kind).codecs
        if (kind == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) return@runCatching null
        val vp8 = c.filter { it.mimeType.contains("vp8", true) } + c.filter { !it.mimeType.contains("vp8", true) }
        if (!screen) vp8 else { val isVp9 = { x: org.webrtc.RtpCapabilities.CodecCapability -> x.mimeType.contains("vp9", true) && x.parameters?.get("profile-id")?.let { it == "0" } != false }; vp8.filter(isVp9) + vp8.filter { !isVp9(it) } }
    }.getOrNull()
    /** every lane is sealed and opened in the call library itself, before anything can arrive */
    private fun prepTx(L: Link, tx: RtpTransceiver, peer: String, screen: Boolean): RtpTransceiver {
        val video = tx.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
        prefs(tx.mediaType, screen)?.let { runCatching { tx.setCodecPreferences(it) } }
        val s = Seal(sealer, video, true, ""); val r = Seal(sealer, video, false, peer)
        tx.sender.setFrameTransformer(s); tx.receiver.setFrameTransformer(r); L.seals += s; L.seals += r
        return tx
    }
    private suspend fun create(pc: PeerConnection, offer: Boolean, restart: Boolean = false): SessionDescription? = suspendCoroutine { k ->
        val o = object : SdpObserver { override fun onCreateSuccess(d: SessionDescription) = k.resume(d); override fun onCreateFailure(e: String?) = k.resume(null); override fun onSetSuccess() {}; override fun onSetFailure(e: String?) {} }
        val c = MediaConstraints().apply { if (restart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }
        if (offer) pc.createOffer(o, c) else pc.createAnswer(o, c)
    }
    private suspend fun set(pc: PeerConnection, local: Boolean, d: SessionDescription): Boolean = suspendCoroutine { k ->
        val o = object : SdpObserver { override fun onCreateSuccess(d: SessionDescription?) {}; override fun onCreateFailure(e: String?) {}; override fun onSetSuccess() = k.resume(true); override fun onSetFailure(e: String?) = k.resume(false) }
        if (local) pc.setLocalDescription(o, d) else pc.setRemoteDescription(o, d)
    }
    private suspend fun offer(p: Person, restart: Boolean = false) {
        val L = p.link ?: return; if (L.dead) return
        val o = create(L.pc, true, restart) ?: return
        if (L.dead || !set(L.pc, true, SessionDescription(SessionDescription.Type.OFFER, tuneOpus(o.description, voiceKbps()))) || L.dead) return
        note(p.id, packSdp(L.pc.localDescription.description).put("kind", "offer").put("s", L.s))
    }
    private suspend fun onNote(from: String, d: JSONObject) {
        when (d.optString("kind")) {
            "key" -> return gotKey(from, d)
            "need-key" -> return giveKey(from, true)
            "moved" -> return checkIn()
            "fx" -> { for (f in fxFns) runCatching { f(from, d) }; return }
        }
        val p = people[from]
        if (p == null) { val l = early.getOrPut(from) { ArrayList() }; if (l.size < 40) l += d to now(); return }
        when (d.optString("kind")) {
            "cmd" -> gotCmd(from, d)
            "offer" -> {
                var L = p.link
                if (L == null || L.s != d.optString("s") || L.dead) L = makeLink(p, false, d.optString("s"))
                if (L.offerer) return
                val sdp = unpackSdp(d) ?: return
                if (!set(L.pc, false, SessionDescription(SessionDescription.Type.OFFER, sdp)) || L.dead) return
                val all = L.pc.transceivers; val had = L.tx?.size ?: 0
                if (all.size > had) {
                    val add = all.drop(had).mapIndexed { k, tx -> val i = had + k; tx.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV; prepTx(L, tx, p.id, i == 2) }
                    L.tx = ((L.tx ?: mutableListOf()) + add).toMutableList()
                    L.slots = L.tx!!.size >= 3 + A + V
                    if (had == 0) fillLanes(p) else forward()
                }
                for (c in L.cands.toList()) L.pc.addIceCandidate(c); L.cands.clear()
                val a = create(L.pc, false) ?: return
                if (L.dead || !set(L.pc, true, SessionDescription(SessionDescription.Type.ANSWER, tuneOpus(a.description, voiceKbps()))) || L.dead) return
                note(p.id, packSdp(L.pc.localDescription.description).put("kind", "answer").put("s", L.s))
            }
            "answer" -> {
                val L = p.link ?: return
                if (L.s != d.optString("s") || !L.offerer || L.pc.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return
                val sdp = unpackSdp(d) ?: return
                if (set(L.pc, false, SessionDescription(SessionDescription.Type.ANSWER, sdp))) { for (c in L.cands.toList()) L.pc.addIceCandidate(c); L.cands.clear() }
            }
            "cands" -> {
                val L = p.link ?: return; if (L.s != d.optString("s")) return
                val c = d.optJSONArray("c") ?: return
                for (k in 0 until c.length()) {
                    val x = c.optJSONObject(k) ?: continue
                    val cand = IceCandidate(x.optString("sdpMid"), x.optInt("sdpMLineIndex"), x.optString("candidate"))
                    if (L.pc.remoteDescription != null) L.pc.addIceCandidate(cand) else L.cands += cand
                }
            }
            "restart" -> { val L = p.link; if (L != null && L.offerer && L.s == d.optString("s")) restart(p) }
            "rebuild" -> { val L = p.link; if (L != null && L.offerer && L.s == d.optString("s")) makeLink(p, true) }
        }
    }
    private fun restart(p: Person) {
        val L = p.link ?: return; if (L.dead) return
        if (!L.offerer) { note(p.id, JSONObject().put("kind", "restart").put("s", L.s)); return }
        if (L.pc.signalingState() != PeerConnection.SignalingState.STABLE) return
        L.restarts++; go { offer(p, true) }
    }
    private fun restartAll() { for (p in people.values) p.link?.let { if (it.badSince == 0L) it.badSince = now(); restart(p) } }
    private fun dropLink(p: Person) {
        val L = p.link ?: return
        L.dead = true; bytesClosed += L.bytes
        runCatching { L.dc?.unregisterObserver(); L.dc?.close(); L.dc?.dispose() }
        runCatching { L.pc.dispose() }
        for (s in L.seals) s.dispose()
        p.link = null; p.mic = null; p.cam = null; p.screen = null
        if (!closed) mapFwd()
    }
    private fun watchLinks() {
        val t = now()
        hostAway?.let { if (t - it.second > HOST_HOLD_MS) { hostAway = null; emit("host-gone") } }
        for (p in people.values.toList()) {
            val L = p.link
            if (p.remote) { if (t - p.seen > 120_000 && !p.st.mic) dropRemote(p.id); continue }
            if (p.away != 0L && (t - p.away > 30_000 || (L != null && L.badSince != 0L && t - L.badSince > 4000) || (L == null && p.need))) { depart(p.id); continue }
            if (L == null) continue
            if (!p.need) { if (L.unneeded != 0L && t - L.unneeded > 4000) { dropLink(p); pickWatch(true) }; continue }
            val ok = L.up()
            if (p.host) {
                if (ok && hostAway != null && hostAwaySoft) { hostAway = null; hostAwaySoft = false; emit("host-back", p.n ?: "The host") }
                else if (!ok && L.everUp && L.badSince != 0L && t - L.badSince in 8001 until HOST_HOLD_MS && hostAway == null) { hostAway = (p.n ?: "The host") to L.badSince; hostAwaySoft = true }
            }
            if (ok) { L.badSince = 0; continue }
            if (t - L.made < 12_000 && !L.everUp) continue
            if (L.badSince == 0L) L.badSince = t
            val bad = t - L.badSince
            if (bad > 1500 && (bad - 1500) % 4000 < 1000) restart(p)
            if (L.offerer && bad > 20_000) makeLink(p, true)
        }
        for (p in people.values) { val L = p.link; if (L != null && !L.dead && L.pc.connectionState() == PeerConnection.PeerConnectionState.CONNECTED) { L.everUp = true; p.everUp = true } }
        if (R.on) forward()
        checkStuck(t)
        changed()
    }
    private fun checkStuck(t: Long) {
        if (quiet) return
        if (R.stuck && wsUp && !moving && !closed && t - (if (startedAt == 0L) t else startedAt) > 3000) return moveCall()
        if (moving || closed || !wsUp) { stuckOk = t; return }
        val okSince = if (stuckOk != 0L) stuckOk else if (startedAt != 0L) startedAt else t
        if (t - okSince < 10_000) return
        val bad = people.values.firstOrNull { p ->
            if (p.away != 0L || !p.need) return@firstOrNull false
            val L = p.link; if (L != null && L.up()) return@firstOrNull false
            if (!p.everUp) t - maxOf(p.since, okSince) > 25_000
            else L != null && L.badSince != 0L && t - maxOf(L.badSince, okSince) > 45_000
        }
        if (bad != null) moveCall()
    }
    private fun moveCall() {
        if (moving || closed) return
        moving = true; emit("moving")
        go {
            val j = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/p2p", JSONObject().put("code", code).put("as", me).put("seat", info.opt("seat")).put("move", true)) }.getOrNull() }
            if (j?.optBoolean("ended") == true) return@go leaveNow("ended")
            if (j != null && truthy(j.opt("moved"))) return@go movedOut(true)
            later(15_000) { moving = false; stuckOk = now() }
        }
    }
    private fun movedOut(tell: Boolean) {
        if (closed) return
        if (tell) for (id in people.keys) note(id, JSONObject().put("kind", "moved"))
        later(if (tell) 150 else 0) { leaveNow("moved") }
    }

    // ---------- lanes: voice, camera, screen ----------
    private fun fillLanes(p: Person) {
        val L = p.link ?: return; val tx = L.tx ?: return; if (tx.size < 3 || L.dead) return
        tx[0].sender.setTrack(if (soundOn) lentMic ?: mic?.track else null, false)
        tx[1].sender.setTrack(if (state.cam && p.wantsMyCam && !saver) lentCam ?: cam?.track else null, false)
        tx[2].sender.setTrack(if (state.screen && p.wantsMyScreen) lentScreen ?: screenTrack else null, false)
        tuneVideo(p)
    }
    internal fun fillAll() { for (p in people.values) fillLanes(p) }
    private fun tuneVideo(p: Person) {
        val L = p.link ?: return; val tx = L.tx ?: return; if (L.dead) return
        val watchers = people.values.count { it.wantsMyCam }.coerceAtLeast(1)
        val bps = if (watchers <= 2) 350_000 else if (watchers <= 5) 220_000 else 140_000
        runCatching {
            val q = tx[1].sender.parameters; val e = q.encodings.firstOrNull() ?: return
            e.maxBitrateBps = bps; e.maxFramerate = if (watchers <= 5) 24 else 15; e.scaleResolutionDownBy = if (watchers <= 2) 1.0 else 1.5
            tx[1].sender.parameters = q
        }
        // how much a shared screen may use on each link, by how many links it goes out on (engine.js screenRate)
        val n = people.values.count { it.link != null && it.link?.dead != true && it.wantsMyScreen }
        val (sb, sf) = if (n <= 2) 2_500_000 to 30 else if (n <= 4) 1_500_000 to 20 else if (n <= 8) 1_000_000 to 15 else 600_000 to 10
        runCatching {
            val q = tx[2].sender.parameters; val e = q.encodings.firstOrNull() ?: return
            e.maxBitrateBps = sb; e.maxFramerate = sf; e.scaleResolutionDownBy = if (L.small) 1.5 else 1.0
            q.degradationPreference = org.webrtc.RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
            tx[2].sender.parameters = q
        }
    }
    // a very weak line to someone (under 450 kbps, seen twice): my shared screen goes to them a step smaller (still
    // readable), so page changes aren't seconds late. Full size again once the line has clearly had room (engine.js fitScreen).
    private fun fitScreen(p: Person, room: Double) {
        val L = p.link ?: return; if (room <= 0) return
        val flip = if (L.small) room > 800_000 else room < 450_000
        L.fits = if (flip) L.fits + 1 else 0
        if (L.fits >= (if (L.small) 3 else 2)) { L.small = !L.small; L.fits = 0; tuneVideo(p) }
    }
    /** shares a picture track (the phone's screen or slides) with everyone, or stops sharing; [stop] lets go of it afterwards */
    fun setScreen(track: VideoTrack?, stop: (() -> Unit)? = null) = go {
        val was = screenStop
        screenTrack = track; screenStop = stop
        state = state.copy(screen = track != null)
        fillAll(); sendStateAll(); changed()
        if (was != null && was !== stop) runCatching { was() }
    }
    val sharing get() = state.screen
    fun voiceKbps() = if (people.size + 1 <= 10) 28 else if (people.size + 1 <= 25) 20 else 16
    private fun gotTrack(p: Person, t: RtpTransceiver) {
        val L = p.link ?: return; if (L.dead) return
        val idx = L.pc.transceivers.indexOfFirst { it.mid == t.mid }
        if (idx >= 3) { mapFwd(); return }
        when (idx) { 0 -> p.mic = t.receiver.track() as? AudioTrack; 1 -> p.cam = t.receiver.track() as? VideoTrack; 2 -> p.screen = t.receiver.track() as? VideoTrack }
        changed()
    }

    // ---------- my microphone, camera ----------
    fun setMic(on: Boolean) = go { setMicNow(on) }
    private fun setMicNow(on: Boolean) {
        if (on && !state.speak) return
        if (on && mic == null) mic = runCatching { Rtc.Mic(noise) }.getOrElse { emit("error", "mic"); return }
        state = state.copy(mic = on)
        Music.voice = on
        if (!on && !music) { mic?.stop(); mic = null }
        fillAll(); sendStateAll(); changed()
    }
    /** background music (Music.kt): mixed into my voice lane on this phone, so it adds no extra data; others see my sound on */
    @Volatile var music = false; private set
    fun setMusic(on: Boolean) = go {
        if (on && mic == null) mic = runCatching { Rtc.Mic(noise) }.getOrElse { emit("error", "mic"); return@go }
        music = on; Music.voice = state.mic
        if (!on && !state.mic) { mic?.stop(); mic = null }
        fillAll(); sendStateAll(); changed()
    }
    private val soundOn get() = state.mic || music
    fun setCam(on: Boolean) = go { setCamNow(on) }
    /** background blur (Blur.kt): kept for whenever the camera is on */
    @Volatile var blur = false; private set
    fun setBlur(on: Boolean) = go { blur = on; cam?.blur?.on = on; changed() }
    private fun setCamNow(on: Boolean) {
        if (on && cam == null) cam = runCatching { Rtc.Cam().also { it.blur.on = blur } }.getOrElse { emit("error", "cam"); return }
        state = state.copy(cam = on)
        if (!on) { cam?.stop(); cam = null }
        fillAll(); sendStateAll(); changed()
    }
    fun flipCam() = go { cam?.flip() }
    fun setNoise(on: Boolean) = go { noise = on; if (mic != null) { val was = mic; mic = Rtc.Mic(on); fillAll(); was?.stop() }; changed() }
    fun setSaver(on: Boolean) = go { val was = cls; saver = on; if (was != cls) { sendMeta(); reroute() }; pickWatch(true); fillAll(); changed() }
    fun setHand(up: Boolean) = go { state = state.copy(hand = if (up) now() else 0); sendStateAll(); changed() }
    fun pin(id: String) = go { pinned = if (pinned == id) null else id; pickWatch(true); changed() }
    /** the phone stopped the microphone while the app was away (another app took it): start it again */
    fun background(on: Boolean) = go {
        if (on) return@go
        val w = ws; val asked = now(); runCatching { w?.send("ping") }
        later(6000) { if (ws === w && pongAt <= asked) runCatching { w?.close(4000, "Asleep") } }
    }

    /** who's talking, data used, links through the relay: one look at each link's numbers, twice a second */
    private var statsN = 0
    private fun levels() {
        statsN++
        for (p in people.values.toList()) {
            val L = p.link ?: continue; if (L.dead) continue
            val mids = L.tx?.map { it.mid } ?: continue
            L.pc.getStats { rep ->
                var lvl = 0.0; val slot = DoubleArray(A); var n = 0L; var inn = 0L; var relayed = false; var room = 0.0
                for (s in rep.statsMap.values) {
                    val m = s.members
                    if (s.type == "inbound-rtp" && m["kind"] == "audio") {
                        val a = (m["audioLevel"] as? Number)?.toDouble() ?: 0.0; val k = mids.indexOf(m["mid"] as? String)
                        if (k == 0) lvl = a else if (k in 3 until 3 + A) slot[k - 3] = a
                    }
                    if (s.type == "transport") {
                        n += ((m["bytesSent"] as? Number)?.toLong() ?: 0) + ((m["bytesReceived"] as? Number)?.toLong() ?: 0); inn += (m["bytesReceived"] as? Number)?.toLong() ?: 0
                        val pair = (m["selectedCandidatePairId"] as? String)?.let { rep.statsMap[it] }
                        val lc = (pair?.members?.get("localCandidateId") as? String)?.let { rep.statsMap[it] }; val rc = (pair?.members?.get("remoteCandidateId") as? String)?.let { rep.statsMap[it] }
                        if (lc?.members?.get("candidateType") == "relay" || rc?.members?.get("candidateType") == "relay") relayed = true
                        (pair?.members?.get("availableOutgoingBitrate") as? Number)?.toDouble()?.let { room = it }
                    }
                }
                go {
                    if (L.dead) return@go
                    val t = now(); var moved = false
                    fun heard(who: Person?, v: Double) { if (who == null) return; who.level = v; if (v > 0.03 && who.st.mic) { if (!speaking.containsKey(who.id)) moved = true; speaking[who.id] = t } }
                    heard(p, lvl)
                    L.rmap?.first?.forEachIndexed { k, id -> if (id != null && !linkUp(people[id])) heard(people[id], slot[k]) }
                    val d = maxOf(0L, inn - L.inn); L.inn = inn
                    if (relayed) { relay.unsent += d; relay.total += d }
                    L.relayed = relayed; L.bytes = n
                    if (state.screen && p.wantsMyScreen) fitScreen(p, room)
                    if (moved) { pickWatch(); if (R.on) forward() }
                }
            }
        }
        if (soundOn && Rtc.myLevel > 0.06) speaking[me] = now()
        if (statsN % 8 == 0) { val total = bytesClosed + people.values.sumOf { it.link?.bytes ?: 0 }; bytesNow = maxOf(bytesNow, total); emit("bytes", bytesNow) }
        emit("levels")
    }
    fun isSpeaking(id: String) = speaking[id]?.let { now() - it < 900 } == true

    /** whose camera this phone watches: the pinned person, then whoever spoke last, the host, then the rest; at most 4 */
    internal fun pickWatch(force: Boolean = false) {
        if (force) lastPick = 0
        if (now() - lastPick < 1500) return
        lastPick = now()
        val cams = people.values.filter { it.st.cam && camOkFor(it) }
        fun rank(p: Person): Double = (if (p.id == pinned) 1e15 else 0.0) + (speaking[p.id] ?: 0L).toDouble() + (if (p.host) 1e12 else 0.0) + (if (p.st.hand != 0L) 1e9 else 0.0)
        val max = if (saver) 0 else MAX_WATCH_PHONE
        val keep = cams.sortedByDescending { rank(it) }.take(max).map { it.id }.toSet()
        val need = needed()                              // what those I carry (or the other cells) asked me to pass on
        for (p in people.values) {
            val want = p.id in keep; val screen = !saver || p.st.screen
            p.iWatch = want
            if (p.link == null) continue
            val send = want || p.id in need; val sendScreen = screen || (p.id + ":s") in need
            if (send != p.sentWant || sendScreen != p.iWatchScreen) { p.sentWant = send; p.iWatchScreen = sendScreen; ctl(p, JSONObject().put("t", "want").put("cam", send).put("screen", sendScreen)) }
        }
        if (R.on || event) askForward(keep)
    }

    // ---------- the control channel ----------
    internal fun ctl(p: Person, o: JSONObject) {
        val L = p.link; val t = o.optString("t")
        if (L == null || (!p.need && !linkUp(p))) {
            if (!p.need && t != "want" && t != "slots" && t != "want-fwd") {
                if (p.remote && boss && t in AUTH) { if (t != "state") signed(o, p.id) }   // another cell: Olexweb signs it
                else if (p.remote && amBridge && onOut != null) { if (t !in RELAYED || t == "d") onOut?.invoke(me, o, p.id) }
                else if (boss && t in AUTH) sealCmd(p, o)
                else if (t !in RELAYED || t == "d") { val fw = hop(p.id); if (fw?.link != null) ctl(fw, JSONObject().put("t", "via").put("f", me).put("to", p.id).put("m", o)) }
            }
            if (L?.dc == null) return
        }
        val dc = L.dc ?: return
        if (L.dcOpen()) runCatching { dc.send(DataChannel.Buffer(ByteBuffer.wrap(o.toString().toByteArray()), false)) } else if (L.dcq.size < 50) L.dcq += o
    }
    internal fun ctlAll(o: JSONObject) {
        for (p in people.values.toList()) {
            if (p.link != null && (p.need || linkUp(p))) ctl(p, o)
            else if (!p.need && !p.remote && boss && o.optString("t") in AUTH) sealCmd(p, o)
        }
        if (event && cells > 1) {
            if (boss && o.optString("t") in AUTH && o.optString("t") != "state") signed(o, null)   // the other cells: one signed copy for all
            if (amBridge && o.optString("t") in RELAYED) onOut?.invoke(me, o, null)
        }
    }
    // ---------- big events: other cells (Bridge.kt) ----------
    private val cells get() = maxOf(info.optJSONObject("event")?.optInt("cells", 1) ?: 1, cellsSeen, 1)
    private fun towardsBridge(): String? { val b = bridgeId?.let { people[it] } ?: return null; return if (linkUp(b)) b.id else hop(b.id)?.id }
    /** someone in another cell: a card of their own (no key: they never link with anyone here), dropped when quiet a while */
    internal fun remoteSeen(id: String?, name: String? = null): Person? {
        if (id == null || id == me || !Regex("^[A-Za-z0-9_-]{1,80}$").matches(id)) return null
        var p = people[id]
        if (p != null && !p.remote) return p
        if (p == null) {
            if (people.values.count { it.remote } >= 2000) return null
            p = Person(id, JSONObject().put("i", id).put("n", name ?: "Guest").put("j", 9007199254740991.0)).also { it.remote = true; it.need = false }
            people[id] = p
        }
        if (!name.isNullOrEmpty()) p.card.put("n", name.take(60))
        p.seen = now(); return p
    }
    internal fun dropRemote(id: String) { val p = people[id]; if (p != null && p.remote) { people.remove(id); speaking.remove(id); fwd.remove(id); ext.remove(id); changed() } }
    /** something from another cell, handed in by this cell's bridge: shown here and passed on to the rest of the cell */
    internal fun inject(O: String, m: JSONObject) {
        val p = remoteSeen(O, if (m.optString("t") == "state") m.opt("n") as? String else null) ?: return
        if (m.opt("to") is String) return
        passOn("x", O, m)
        if (m.optString("t") == "bye") { dropRemote(O); return }
        onCtl(p, m, via = true)
    }
    internal fun inTo(O: String, to: String, m: JSONObject) {
        val p = remoteSeen(O) ?: return; val T = people[to] ?: return; if (T.remote) return
        if (to == me) return onCtl(p, m, via = true)
        if (linkUp(T)) ctl(T, JSONObject().put("t", "via").put("f", O).put("to", to).put("m", m))
        else { val fw = hop(to); if (fw != null && linkUp(fw)) ctl(fw, JSONObject().put("t", "via").put("f", O).put("to", to).put("m", m).put("h", 1)) }
    }
    /** a host's command for people in other cells: Olexweb signs it, it travels to everyone, only its target obeys */
    private fun signed(o: JSONObject, to: String?) = go {
        val body = JSONObject().put("code", code).put("as", me).put("seat", info.opt("seat")).put("sign", JSONObject().put("t", if (o.optString("t") == "state") "hs" else o.optString("t")).put("m", o).put("to", to ?: JSONObject.NULL))
        val j = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/p2p", body) }.getOrNull() } ?: return@go
        val sig = j.optString("sig"); val ss = j.optString("s")
        if (sig.isNotEmpty() && ss.isNotEmpty()) ctlAll(JSONObject().put("t", "scmd").put("s", ss).put("sig", sig))
    }
    private var hsJob: Job? = null
    private fun hostStateOut() {
        if (!truthy(info.opt("host")) || !event || cells < 2) return
        hsJob?.cancel(); hsJob = later(800) { signed(JSONObject().put("t", "state").put("co", JSONArray(co.toList())).put("cams", JSONArray(camSet.toList())).put("video", videoOn).put("rec", state.rec).put("notes", state.notes).put("cc", state.cc), null) }
    }
    private suspend fun gotSigned(m: JSONObject) {
        val ev = info.optJSONObject("event") ?: return; val cmdKey = ev.optString("cmdKey").ifEmpty { return }
        val ss = m.opt("s") as? String ?: return; val sig = m.opt("sig") as? String ?: return; if (ss.length > 4000) return
        if (sig in seenSig) return
        val ok = withContext(Dispatchers.Default) { Keys.verifyCmd(cmdKey, ss, sig) }
        if (!ok) return
        val b = runCatching { JSONObject(ss) }.getOrNull() ?: return
        val bt = b.optDouble("t", Double.NaN)
        if (b.optString("c") != code || !(Math.abs(now() - bt) < 120_000) || b.optJSONObject("x") == null || b.opt("f") !is String) return
        seenSig += sig; if (seenSig.size > 500) seenSig = LinkedHashSet(seenSig.toList().takeLast(250))
        val f = b.getString("f"); val from = people[f]
        if (from != null && !from.remote) return                        // my own cell: sealed notes carry it already
        val x0 = b.getJSONObject("x"); val to = x0.opt("to") as? String
        if (to != null && to != me) return
        val p = remoteSeen(f) ?: return
        if (truthy(b.opt("host"))) p.card.put("h", 1)
        val x = x0.optJSONObject("m") ?: JSONObject()
        if (x0.optString("t") == "hs") {
            if (truthy(b.opt("host"))) {
                fromHostState(x)
                p.st = p.st.copy(rec = if (x.has("rec")) (if (x.opt("rec") == "paused") "paused" else if (truthy(x.opt("rec"))) "on" else "") else p.st.rec,
                    notes = if (x.has("notes")) truthy(x.opt("notes")) else p.st.notes, cc = if (x.has("cc")) truthy(x.opt("cc")) else p.st.cc)
                changed()
            }
            return
        }
        onCtl(p, x, sealed = true)
    }
    private fun sendState(p: Person) { ctl(p, stateMsg()) }
    private fun stateMsg() = JSONObject().put("t", "state").put("mic", soundOn).put("cam", state.cam).put("screen", state.screen).put("hand", state.hand).put("speak", state.speak)
        .put("pic", info.optString("pic").ifEmpty { null } ?: JSONObject.NULL).put("ask", state.ask).apply {
            if (boss) put("rec", state.rec).put("notes", state.notes).put("cc", state.cc)
            if (truthy(info.opt("host"))) put("co", JSONArray(co.toList())).put("cams", JSONArray(camSet.toList())).put("video", videoOn)
        }
    internal fun sendStateAll() { for (p in people.values.toList()) if (p.need || linkUp(p) || (boss && !p.remote)) sendState(p); hostStateOut() }

    internal fun onCtl(p: Person, m: JSONObject, via: Boolean = false, sealed: Boolean = false) {
        val t = m.opt("t") as? String ?: return
        val direct = !via && !sealed
        if (t == "via") { if (direct) onVia(p, m); return }
        if (t == "slots" || t == "want-fwd") { if (direct) onHubCtl(p, m); return }
        if (t == "scmd") { if (direct) passOn(p.id, p.id, m); go { gotSigned(m) }; return }
        if (via && t !in RELAYED) return
        val fromHost = !via && p.host; val fromBoss = !via && isBoss(p); val overMe = fromHost || !boss
        if (direct && !truthy(m.opt("one"))) passOn(p.id, p.id, m)       // a carrier passes it on to those not linked with them
        if (direct && t in RELAYED && !p.remote) onIn?.invoke(p.id, m, if (truthy(m.opt("one"))) me else null, p.id)   // a bridge room: another cell's bridge said it
        when (t) {
            "bye" -> depart(p.id, "gone")
            "state" -> {
                val was = p.st
                p.st = St(truthy(m.opt("mic")), truthy(m.opt("cam")), truthy(m.opt("screen")), m.optDouble("hand", 0.0).let { if (it.isNaN()) 0L else it.toLong() }, truthy(m.opt("speak")),
                    m.opt("pic") as? String, truthy(m.opt("ask")),
                    rec = if (fromBoss) (if (m.opt("rec") == "paused") "paused" else if (truthy(m.opt("rec"))) "on" else "") else if (via) was.rec else "",
                    notes = if (fromBoss) truthy(m.opt("notes")) else if (via) was.notes else false, cc = if (fromBoss) truthy(m.opt("cc")) else if (via) was.cc else false)
                if (direct) p.lastState = m
                else if (via) p.lastState = JSONObject(m.toString()).apply { for (k in listOf("rec", "notes", "cc", "co", "cams", "video")) remove(k) }
                if (fromBoss && was.rec != p.st.rec) emit("rec", JSONObject().put("who", if (p.host) "The host" else "${p.n ?: "A co-host"} (co-host)").put("rec", p.st.rec).put("was", was.rec))
                if (fromHost) fromHostState(m)
                if (p.st.ask && !was.ask && boss) emit("cam-ask", p.n ?: "Someone")
                if (p.st.hand != 0L && was.hand == 0L) emit("hand", p.id)
                if (was.cam != p.st.cam || was.screen != p.st.screen) pickWatch(true)
                changed()
            }
            "want" -> { p.wantsMyCam = truthy(m.opt("cam")); p.wantsMyScreen = m.opt("screen") != false; fillLanes(p); for (x in people.values) tuneVideo(x) }
            "chat" -> (m.opt("text") as? String)?.let { emit("chat", JSONObject().put("who", p.id).put("name", p.n ?: "Guest").put("text", it.take(1000))) }
            "cc" -> (m.opt("x") as? String)?.let { x -> val d = JSONObject().put("id", p.id).put("name", p.n ?: "Guest").put("text", x.takeLast(300)).put("final", truthy(m.opt("f"))); for (f in ccFns) runCatching { f(d) } }
            "react" -> (m.opt("e") as? String)?.let { emit("react", JSONObject().put("e", it.take(8)).put("who", p.n ?: "Guest")) }
            "d" -> (m.opt("k") as? String)?.let { k -> val from = JSONObject().put("identity", p.id).put("name", p.n ?: "Guest").put("isBoss", fromBoss); for (f in dataFns) runCatching { f(k, m.opt("o"), from) } }
            "br" -> if (fromBoss) emit("breakout", m.opt("b"))
            "cam" -> if (fromBoss) (m.opt("id") as? String)?.let { camMark(it, truthy(m.opt("on")), truthy(m.opt("deny"))) }
            "drop" -> if (fromBoss) (m.opt("id") as? String)?.let { id -> if (overMe || id != me) { if (id == me) leaveNow("removed") else if (id !in co || fromHost) { banned += id; depart(id); changed() } } }
            "mute" -> if (fromBoss && overMe) { setMicNow(false); emit("muted-by-host") }
            "speak" -> if (fromBoss && overMe) { val on = truthy(m.opt("on")); state = state.copy(speak = on, hand = 0); if (!on) { setMicNow(false); setCamNow(false) }; sendStateAll(); emit(if (on) "may-speak" else "stop-speak"); changed() }
        }
    }
    private fun onVia(X: Person, v: JSONObject) {
        val f = v.opt("f") as? String ?: return; val m = v.optJSONObject("m") ?: return
        if (f.length > 80 || f == me) return
        var O = people[f]
        if (O == null && onIn != null) { onIn?.invoke(f, m, v.opt("to") as? String, X.id); return }   // a bridge room: from another cell, for mine
        if (O == null && event && X.id == towardsBridge()) O = remoteSeen(f)   // someone in another cell of a big event
        if (O == null) return
        val way = hop(f)
        if (f != X.id && (way?.id ?: Hub.nextHop(R, me, f)) != X.id) return
        val to = v.opt("to") as? String
        if (to != null && to != me) {                  // for someone else: onwards (a few steps at most)
            val T = people[to]; val h = v.optInt("h", 0)
            if (T != null && linkUp(T) && T !== X) ctl(T, JSONObject().put("t", "via").put("f", f).put("to", to).put("m", m))
            else if (amBridge && onOut != null && (T == null || T.remote)) onOut?.invoke(f, m, to)
            else if (h < 10) { val fw = hop(to); if (fw != null && fw !== X && linkUp(fw)) ctl(fw, JSONObject().put("t", "via").put("f", f).put("to", to).put("m", m).put("h", h + 1)) }
            return
        }
        if (to == null) passOn(X.id, f, m)
        onCtl(O, m, via = true)
    }
    private fun onHubCtl(p: Person, m: JSONObject) {
        val L = p.link ?: return
        if (m.optString("t") == "slots") {
            fun ids(x: JSONArray?, n: Int) = List(n) { k -> (x?.opt(k) as? String)?.take(80) }
            L.rmap = ids(m.optJSONArray("a"), A) to ids(m.optJSONArray("v"), V); mapFwd()
        } else {
            val w = m.optJSONArray("w"); p.fwdWant = if (w == null) emptyList() else (0 until w.length()).mapNotNull { w.opt(it) as? String }.filter { people.containsKey(it.split(':')[0]) }.take(12).let { w2 -> if (w2 != p.fwdWant) { p.fwdWant = w2; pickWatch(true); forward() }; p.fwdWant }
        }
    }

    fun chat(text: String): Boolean { val t = text.trim().take(1000); if (t.isEmpty()) return false; go { ctlAll(JSONObject().put("t", "chat").put("text", t)) }; return true }
    fun react(e: String) = go { ctlAll(JSONObject().put("t", "react").put("e", e)) }
    fun caption(text: String, final: Boolean) = go { val x = text.takeLast(300); if (x.isNotEmpty()) ctlAll(JSONObject().put("t", "cc").put("x", x).put("f", if (final) 1 else 0)) }
    fun setMarks(rec: String? = null, notes: Boolean? = null, cc: Boolean? = null) = go { if (!boss) return@go; state = state.copy(rec = rec ?: state.rec, notes = notes ?: state.notes, cc = cc ?: state.cc); sendStateAll(); changed() }
    fun data(k: String, o: Any?, to: List<String>? = null) = go {
        if (!to.isNullOrEmpty()) { val msg = JSONObject().put("t", "d").put("k", k).put("o", o).put("one", 1); for (id in to) people[id]?.let { ctl(it, msg) } }
        else ctlAll(JSONObject().put("t", "d").put("k", k).put("o", o))
    }

    // ---------- the host, co-hosts, cameras in an audio-first call ----------
    fun isBoss(p: Person?) = p != null && (p.host || p.id in co)
    val boss get() = truthy(info.opt("host")) || me in co
    fun camOkFor(p: Person) = videoOn || isBoss(p) || p.id in camSet
    val myCamOk get() = videoOn || boss || me in camSet
    private fun fromHostState(m: JSONObject) {
        val wasBoss = boss; val wasCam = myCamOk
        m.optJSONArray("co")?.let { a -> co = (0 until minOf(5, a.length())).mapNotNull { a.opt(it) as? String }.toMutableSet() }
        m.optJSONArray("cams")?.let { a -> camSet = (0 until minOf(50, a.length())).mapNotNull { a.opt(it) as? String }.toMutableSet() }
        if (truthy(m.opt("video")) && !videoOn) { videoOn = true; emit("video-on") }
        if (wasBoss != boss) { emit("cohost", boss); sendStateAll() }
        if (wasCam != myCamOk) camChanged(wasCam)
        pickWatch(true)
    }
    private fun camMark(id: String, on: Boolean, deny: Boolean) {
        val wasCam = myCamOk
        if (on) camSet += id else camSet -= id
        if (id == me) { if (state.ask) { state = state.copy(ask = false); sendStateAll() }; if (deny) emit("cam-denied") else if (wasCam != myCamOk) camChanged(wasCam) }
        pickWatch(true); changed()
    }
    private fun camChanged(was: Boolean) { if (!was && myCamOk) emit("cam-allowed") else if (was && !myCamOk) { if (state.cam) setCamNow(false); emit("cam-stopped") } }
    private fun camsUsed(but: String) = people.values.count { it.id != but && (isBoss(it) || it.id in camSet) } + (if (boss) 1 else 0)
    fun askCam(on: Boolean) = go { state = state.copy(ask = on); sendStateAll(); changed() }
    fun bossCam(id: String, on: Boolean, deny: Boolean = false): Boolean {
        if (!boss) return false; if (on && !videoOn && camsUsed(id) >= FREE_CAMERAS) return false
        go { camMark(id, on, deny); ctlAll(JSONObject().put("t", "cam").put("id", id).put("on", on).put("deny", deny)); if (truthy(info.opt("host"))) sendStateAll() }; return true
    }
    fun setCohost(id: String, on: Boolean) = go { if (!truthy(info.opt("host"))) return@go; if (on) co += id else co -= id; camSet -= id; sendStateAll(); pickWatch(true); changed() }
    fun setVideoOn() = go { if (!truthy(info.opt("host"))) return@go; videoOn = true; sendStateAll(); pickWatch(true); changed() }
    fun hostMute(id: String) = go { people[id]?.let { ctl(it, JSONObject().put("t", "mute")) } }
    fun hostMuteAll() = go { for (p in people.values.toList()) if (!isBoss(p)) ctl(p, JSONObject().put("t", "mute")) }
    fun hostSpeak(id: String, on: Boolean) = go { people[id]?.let { ctl(it, JSONObject().put("t", "speak").put("on", on)) } }
    fun bossRemove(id: String) = go {
        if (!boss) return@go
        if (truthy(info.opt("host"))) runCatching { ws?.send(JSONObject().put("t", "kick").put("i", id).toString()) }
        ctlAll(JSONObject().put("t", "drop").put("id", id)); banned += id; depart(id, "gone"); changed()
    }
    fun sendBreakout(b: Any?) = go { if (boss) ctlAll(JSONObject().put("t", "br").put("b", b ?: JSONObject.NULL)) }

    // ---------- the safety check ----------
    fun checkKeysSoon() { keyCheckJob?.cancel(); keyCheckJob = later(if (people.size > Hub.MESH_MAX) 15_000L + (Math.random() * 15_000).toLong() else 1500) { checkKeys() } }
    private suspend fun checkKeys() {
        if (closed) return
        val body = JSONObject().put("code", code).put("as", me).put("seat", info.opt("seat")).put("keys", true)
        if (people.size > Hub.MESH_MAX) body.put("ids", JSONArray((listOf(me) + people.values.filter { it.key != null }.map { it.id }).take(600)))
        val log = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/p2p", body) }.getOrNull() }?.optJSONArray("keys") ?: return
        val has = HashSet<String>(); for (k in 0 until log.length()) log.optJSONObject(k)?.let { has += it.optString("i") + " " + it.optString("f") }
        myKeyOk = has.contains(me + " " + fpOf(dev.pub))
        for (p in people.values.toList()) {
            val k = p.key; if (k == null) { p.keyOk = null; continue }
            val ok = has.contains(p.id + " " + fpOf(k))
            if (!ok && p.keyOk != false) emit("key-warning", p.n ?: "Someone")
            p.keyOk = ok
        }
        changed()
    }
    fun safety(): Pair<String, Int> = safetyCode(room, listOf(me to dev.pub) + people.values.filter { !it.remote }.map { it.id to it.key })
    /** the safety code, worked out on the call's own thread */
    fun safetyNow(back: (Pair<String, Int>) -> Unit) = go { back(safety()) }

    // ---------- the meeting key ----------
    private fun view(): List<JSONObject> = listOf(JSONObject().put("i", me).put("j", myJ).put("h", if (truthy(info.opt("host"))) 1 else 0).put("k", dev.pub).put("m", JSONObject().put("c", cls))) + people.values.filter { !it.remote }.map { it.card }
    private fun keysChanged() {
        val kp = Keys.keeper(view()) ?: return
        val was = seenKeeper; seenKeeper = kp.optString("i")
        val ids = people.values.filter { !it.remote }.map { it.id }.toSet()
        val left = lastIds?.any { it !in ids } ?: false
        val joined = lastIds?.let { l -> ids.filter { it !in l } } ?: ids.toList()
        lastIds = ids
        if (kp.optString("i") != me) { askKeySoon(); return }
        if (keyCur == null || was != me) { go { rotate(if (keyCur != null) KEY_SWITCH_MS else 0) }; return }
        if (left && !(people.size > Hub.MESH_MAX && rotateJob?.isActive == true)) { rotateJob?.cancel(); rotateJob = later(if (people.size > Hub.MESH_MAX) 5000 else 800) { rotate(KEY_SWITCH_MS) } }
        for (id in joined) go { giveKey(id) }
    }
    private suspend fun rotate(switchAfter: Long) {
        val epoch = maxOf(maxEpoch, keyCur?.let { Keys.epochOf(it) } ?: 0) + 1
        val kid = Keys.kidFor(epoch, me); val key = Keys.newMeetingKey()
        useKey(kid, key)
        for (id in people.keys.toList()) giveKey(id)
        sendJob?.cancel(); sendJob = later(if (people.isEmpty()) 0 else switchAfter) { sendWith(bestKid()) }
    }
    private suspend fun giveKey(id: String, asked: Boolean = false) {
        val p = people[id] ?: return; val k = p.key ?: return; val l = latest ?: return
        if (!asked && Keys.keeper(view())?.optString("i") != me) return
        val sealed = withContext(Dispatchers.Default) { runCatching { Keys.sealFor(dev, k, room, me, id, JSONObject().put("kid", l.first).put("key", l.second)) }.getOrNull() } ?: return
        note(id, JSONObject().put("kind", "key").put("kid", l.first).put("sealed", sealed))
    }
    private suspend fun gotKey(from: String, d: JSONObject) {
        val p = people[from] ?: return; val k = p.key ?: return
        val got = withContext(Dispatchers.Default) { Keys.openFrom(dev, k, room, from, me, d.optString("sealed")) } ?: return
        val kid = got.optLong("kid", 0); val key = got.opt("key") as? String ?: return
        if (kid <= 0 || kid != d.optLong("kid", -1)) return
        val first = keyCur == null
        useKey(kid, key)
        if (keyCur != null && keyCur!! >= bestKid()) return
        sendJob?.cancel(); sendJob = later(if (first) 0 else KEY_SWITCH_MS - 500) { sendWith(bestKid()) }
    }
    private fun bestKid() = keyHave.keys.maxOrNull() ?: 0L
    private fun useKey(kid: Long, key: String) {
        if (keyHave.containsKey(kid)) return
        keyHave[kid] = key; maxEpoch = maxOf(maxEpoch, Keys.epochOf(kid))
        val best = bestKid(); latest = best to keyHave[best]!!
        sealer.key(kid, Keys.unb64u(key))
        for (old in keyHave.keys.toList()) if (Keys.epochOf(old) < Keys.epochOf(kid) - 1) { keyHave.remove(old); later(10_000) { sealer.forget(old) } }
        changed()
    }
    private fun sendWith(kid: Long) { keyCur = kid; sealer.sendKid = kid; changed() }
    private fun askKeySoon() {
        askJob?.cancel()
        askJob = later(3000) {
            if (keyCur != null) return@later
            val kp = Keys.keeper(view()); val others = people.values.filter { it.key != null }
            asked++
            val ask = if (asked == 1 && kp != null && kp.optString("i") != me) kp.optString("i") else others.randomOrNull()?.id
            if (ask != null) note(ask, JSONObject().put("kind", "need-key"))
            askKeySoon()
        }
    }
    val secured get() = keyCur != null

    // ---------- minutes, relay ----------
    private fun checkIn(leaving: Boolean = false) {
        if (quiet) return
        if (!leaving && truthy(info.opt("host")) && cells > 1) hostStateOut()   // newcomers in other cells learn the host's word
        val sent = relay.unsent.toLong()
        val renew = !leaving && relay.ok && relay.until - now() < 45 * 60_000
        val body = JSONObject().put("code", code).put("as", me).put("seat", info.opt("seat")).put("name", name)
        if (leaving) body.put("leaving", true); if (sent > 0) body.put("relay", sent); if (renew) body.put("renew", true)
        scope.launch {
            val j = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/p2p", body) }.getOrNull() } ?: return@launch
            relay.unsent = maxOf(0.0, relay.unsent - sent)
            if (truthy(j.opt("ended")) && !leaving) return@launch leaveNow("ended")
            if (truthy(j.opt("moved")) && !leaving) return@launch movedOut(false)
            if (j.has("breakout") && !leaving) emit("breakout", j.opt("breakout"))
            if (j.optInt("cells", 0) > 0) cellsSeen = j.optInt("cells")
            val r = j.opt("relay")
            if (r == false && relay.ok) useRelay(null) else if (r is JSONObject && r.optJSONArray("ice") != null) useRelay(r)
        }
    }
    private fun useRelay(pass: JSONObject?) {
        relay.ok = pass != null; relay.until = pass?.optLong("until") ?: 0
        ice = iceList(pass)
        for (p in people.values.toList()) {
            val L = p.link ?: continue; if (L.dead) continue
            runCatching { L.pc.setConfiguration(PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY }) }
            if (pass != null || !L.relayed) continue
            if (L.offerer) makeLink(p, true)
            else { note(p.id, JSONObject().put("kind", "rebuild").put("s", L.s)); later(8000) { if (p.link === L && !L.dead && L.relayed && !relay.ok) dropLink(p) } }
        }
        emit("relay", relay.ok)
    }

    // ---------- for the screen ----------
    class Tile(val id: String, val me: Boolean, val name: String, val host: Boolean, val co: Boolean, val camOk: Boolean, val st: St,
               val cam: VideoTrack?, val camOn: Boolean, val screen: VideoTrack?, val link: String, val pic: String?, val keyOk: Boolean?, val keyChanged: Boolean, val level: Double)
    /** must be read on the call's own thread: [snapshot] hands it to the screen */
    private fun list(): List<Tile> {
        val mine = Tile(me, true, name, truthy(info.opt("host")), me in co, myCamOk, state, if (state.cam) cam?.track else null, state.cam, if (state.screen) screenTrack else null, "ok", info.optString("pic").ifEmpty { null }, myKeyOk, false, Rtc.myLevel)
        val others = people.values.map { p ->
            val fw = if (!p.need) hop(p.id) else null; val L = p.link ?: fw?.link
            val st = if (L == null || L.dead) null else L.pc.connectionState()
            Tile(p.id, false, p.n ?: "Guest", p.host, p.id in co, camOkFor(p), p.st,
                if (p.st.cam && camOkFor(p) && p.iWatch) p.cam else null, p.st.cam, if (p.st.screen) p.screen else null,
                if (st == PeerConnection.PeerConnectionState.CONNECTED) "ok" else if (L?.everUp == true) "weak" else "joining", p.st.pic, p.keyOk, p.keyChanged, p.level)
        }
        return listOf(mine) + others
    }
    class Snapshot(val tiles: List<Tile>, val wsUp: Boolean, val secured: Boolean, val hostAway: String?, val speaking: Set<String>, val pinned: String?, val bytes: Long, val boss: Boolean, val videoOn: Boolean, val saver: Boolean, val noise: Boolean, val sharing: Boolean = false)
    fun snapshot(back: (Snapshot) -> Unit) = go {
        val t = now()
        val s = Snapshot(list(), wsUp, secured, hostAway?.first, speaking.filter { t - it.value < 900 }.keys.toSet(), pinned, bytesNow, boss, videoOn, saver, noise, state.screen)
        back(s)
    }
}
