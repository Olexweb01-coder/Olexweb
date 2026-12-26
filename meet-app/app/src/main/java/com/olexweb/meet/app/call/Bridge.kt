package com.olexweb.meet.app.call

import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Big events (over 400 people): cells and bridges, p2p/bridge.js part for part.
 *
 * Olexweb puts each person in a "cell" of up to 400: its own meeting point room and its own call, with its own meeting
 * key. One device in each cell, its bridge (Hub.electBridge: a computer first, a phone when the cell has none), also
 * joins the bridge room, where the bridges of all the cells link to each other. The bridge passes on, both ways: the
 * voices of whoever is talking, the cameras and screens people in other cells watch, messages, and the host's signed
 * commands. It opens what it receives and seals it again for the other side, so nothing travels unsealed.
 * The next in line for the job waits in the bridge room too, linked but passing nothing (its details there say w: 1). When
 * the bridge leaves or stops answering, it takes over at once and the cell hardly notices.
 */
internal class Bridge(private val cell: Engine) {
    private var x: Engine? = null
    private val origin = HashMap<String, String>(); private val active = HashSet<String>(); private val peers = HashMap<String, Engine.Link?>(); private val lost = HashMap<String, Long>()
    private var on: Boolean? = null; private var waiting = false; private var n = 0; private var missed = 0L; private var looked = 0L; private val wantSent = HashMap<String, String>()
    private var timer: Job? = null

    init {
        cell.onOut = { O, m, to -> out(O, m, to) }
        timer = cell.loop(300) { n++; if (n % 2 == 0 || (cell.bridgeOver != null && cell.amBridge != on)) tick() else if (waiting) watch() }
    }
    fun stop() { timer?.cancel(); timer = null; close() }
    internal fun close() {
        val b = x ?: return
        x = null
        b.lentMic = null; b.lentCam = null; b.lentScreen = null   // the cell's own tracks: not the bridge room's to stop
        b.leave("left")
        cell.ext.clear(); cell.extNeed = null; peers.clear(); active.clear(); wantSent.clear(); on = null
        cell.mapFwd()
    }
    private fun tick() {
        if (cell.closed) return stop()
        val ev = cell.info.optJSONObject("event")
        val c = cell
        val line = Hub.carriers(c.cards()).map { it.i }; val next = line.firstOrNull { it != c.bridgeId && c.people.size > 2 }
        val wait = !c.amBridge && next == c.me && c.people.containsKey(c.bridgeId ?: "")
        val want = ev?.optJSONObject("bridge") != null && (c.amBridge || wait) && c.cellCount > 1 && c.wsUp
        waiting = wait; if (wait) watch()
        if (want && x == null) open() else if (!want && x != null && !c.amBridge) close()
        if (x != null && on != c.amBridge) turn(c.amBridge)
        if (x != null && on == true) sync()
    }
    /** start (or stop) being the bridge */
    private fun turn(be: Boolean) {
        val b = x ?: return; on = be; peers.clear(); active.clear()
        if (!be) { cell.ext.clear(); cell.extNeed = null; cell.mapFwd() }
        b.post {
            if (!be) { b.lentMic = null; b.lentCam = null; b.lentScreen = null; b.state = b.state.copy(mic = false, cam = false, screen = false); b.fillAll(); b.sendStateAll() }
            b.wait = !be; b.newMeta()
            if (be) { for (p in b.people.values.toList()) if (!p.remote) b.ctl(p, JSONObject().put("t", "awake")); b.reroute() }   // straight to the others: they start sending now
        }
    }
    /** the bridge isn't answering (asked 3 times a second, no answer for 0.9 s), and my own line is fine: take over, and tell the cell */
    private fun watch() {
        val c = cell; if (c.closed || c.amBridge) return
        val bid = c.bridgeId ?: return
        val B = c.people[bid]; val L = B?.link; val t = System.currentTimeMillis()
        if (B == null || L == null || !c.linkUp(B)) { if (B == null || t - (if (missed == 0L) t else missed) < 2500) { if (missed == 0L) missed = t; return } } else {
            missed = 0
            if (L.asked == 0L || t - L.asked > 280) { L.asked = t; if (L.askFrom == 0L || L.beat >= L.askFrom || t - looked > 1000) L.askFrom = t; c.say(L, JSONObject().put("t", "hq")) }
            looked = t
            if (L.beat >= L.askFrom || t - L.askFrom < 900 || t - c.stalled < 2000) return
        }
        if (c.people.values.none { it.id != bid && c.linkUp(it) && t - (it.link?.beat ?: 0L) < 1500 } && !(c.pongAt > t - 6000)) { for (p in c.people.values.toList()) if (c.linkUp(p)) c.say(p.link!!, JSONObject().put("t", "hq")); return }
        missed = 0; c.tell(bid); c.newBridge(bid, c.me); tick()
    }
    private fun open() {
        val ev = cell.info.getJSONObject("event"); val br = ev.getJSONObject("bridge")
        val info = JSONObject().put("signal", cell.info.optString("signal")).put("room", br.optString("room")).put("ticket", br.optString("ticket"))
            .put("identity", cell.me).put("seat", cell.info.opt("seat")).put("host", false).put("speaker", true).put("video", true).put("cohosts", org.json.JSONArray())
        cell.info.optJSONObject("relay")?.let { info.put("relay", it) }
        val b = cell.twin(info) { _, _ -> }
        b.onIn = { O, m, to, via -> into(O, m, to, via) }
        b.leftFn = { id -> cell.post { bridgeLeft(id) } }
        x = b
        on = null; turn(cell.amBridge)
        b.start(false, false)
    }

    // ---------- my cell → the other cells ----------
    private fun out(O: String, m0: JSONObject, to: String?) {
        val b = x ?: return; if (on != true) return; var m = m0
        b.post {
            val links = b.people.values.filter { !it.remote && b.linkUp(it) }
            if (to != null) { for (X in links) b.ctl(X, JSONObject().put("t", "via").put("f", O).put("to", to).put("m", m)); return@post }
            if (m.optString("t") == "state") {                       // only people doing something (and when they stop)
                val was = O in active; val now = active(m)
                if (!now && !was) return@post
                if (now) active += O else active -= O
                if (O == cell.me) return@post                         // my own state goes straight (sendStateAll)
                m = JSONObject(m.toString()).put("n", cell.people[O]?.n ?: "Guest")
            }
            if (O == cell.me) { b.ctlAll(m); return@post }
            for (X in links) b.ctl(X, JSONObject().put("t", "via").put("f", O).put("m", m))
        }
    }
    // ---------- the other cells → my cell ----------
    private fun into(O: String, m: JSONObject, to: String?, via: String) {
        cell.post {
            if (O == cell.me) return@post
            origin[O] = via
            if (on != true) return@post                                  // only waiting: the bridge hands it in
            if (to != null) cell.inTo(O, to, m) else cell.inject(O, m)
        }
    }
    /** another cell's bridge left: its people come back with the next one; gone after 15 s without one */
    private fun bridgeLeft(id: String) {
        val t = System.currentTimeMillis()
        for ((O, via) in origin.toList()) if (via == id) { origin.remove(O); lost[O] = t }
        lost[id] = t; peers.remove(id)
    }

    private fun active(m: JSONObject) = Engine.truthy(m.opt("mic")) || Engine.truthy(m.opt("cam")) || Engine.truthy(m.opt("screen")) || Engine.truthy(m.opt("hand"))
    private fun active(st: Engine.St) = st.mic || st.cam || st.screen || st.hand != 0L

    // ---------- voices, pictures and wishes, every 0.7 s ----------
    private fun sync() {
        val b = x ?: return; val c = cell
        val t = System.currentTimeMillis()
        for ((id, at) in lost.toList()) if (origin.containsKey(id) || b.people[id]?.remote == false) lost.remove(id) else if (t - at > 15_000) { lost.remove(id); c.dropRemote(id) }
        // who in my cell is doing something: also those who began before this device was the bridge
        for (O in c.people.values.toList()) { val st = O.lastState; if (!O.remote && st != null && active(O.st) && O.id !in active) out(O.id, st, null) }
        active.retainAll { c.people.containsKey(it) }
        // both engines are read on their own threads: the cell's side is gathered here, then handed over
        val mine = Triple(if (c.state.mic || c.music) c.micTrack else null, if (c.state.cam) c.myCam else null, if (c.state.screen) c.screenOut else null)
        val hand = c.state.hand
        val cellActive = c.people.values.filter { !it.remote && active(it.st) }.map { O ->
            Quad(O.id, O.n, O.st, Engine.Ext(c.srcAudio(O), c.srcVideo(O.id), c.srcVideo(O.id + ":s"))) to c.speakingAt(O.id)
        }
        val states = active.mapNotNull { id -> c.people[id]?.let { O -> O.lastState?.let { id to JSONObject(it.toString()).put("n", O.n ?: "Guest") } } }
        val wishes = c.people.values.flatMap { T -> T.fwdWant.filter { c.people[it.substringBefore(':')]?.remote == true } } +
            c.people.values.filter { it.remote && it.st.cam && it.iWatch }.map { it.id } + c.people.values.filter { it.remote && it.st.screen }.map { it.id + ":s" }
        b.post {
            var changed = false
            if (b.lentMic !== mine.first || b.lentCam !== mine.second || b.lentScreen !== mine.third || b.state.hand != hand) {
                b.lentMic = mine.first; b.lentCam = mine.second; b.lentScreen = mine.third
                b.state = b.state.copy(mic = mine.first != null, cam = mine.second != null, screen = mine.third != null, hand = hand); changed = true
            }
            if (changed) { b.fillAll(); b.sendStateAll() }
            // the people of my cell who are talking or showing something: "remote" people in the bridge room, fed from my cell
            val keep = HashSet<String>()
            for ((q, spokeAt) in cellActive) {
                val p = b.remoteSeen(q.id, q.n) ?: continue
                keep += q.id; p.st = q.st
                b.ext[q.id] = q.ext
                if (spokeAt != 0L) b.heardAt(q.id, spokeAt)
            }
            for (p in b.people.values.toList()) if (p.remote && p.id !in keep) b.dropRemote(p.id)
            // a bridge that just arrived hears who in my cell is doing something
            for (X in b.people.values.toList()) {
                if (X.remote || !b.linkUp(X) || (X.id in peers && peers[X.id] === X.link)) continue
                peers[X.id] = X.link
                for ((id, st) in states) b.ctl(X, JSONObject().put("t", "via").put("f", id).put("m", st))
            }
            // the other cells' voices and pictures, handed to my cell (the bridges themselves, and what they pass on)
            val ext = HashMap<String, Engine.Ext>(); val seen = ArrayList<Triple<String, String?, Engine.St>>()
            for (B in b.people.values) {
                if (B.remote || !b.linkUp(B) || B.card.optJSONObject("m")?.has("w") == true) continue    // one that only waits is just a person of its cell
                val tr = B.link?.tx?.getOrNull(0)?.receiver?.track() as? org.webrtc.AudioTrack
                ext[B.id] = Engine.Ext(B.mic ?: tr, B.cam, B.screen, B.level); seen += Triple(B.id, B.n, B.st)
            }
            for ((id, f) in b.fwdList()) { if (id == c.me) continue; ext[id] = f }
            val heard = b.speakingNow()
            // what the other cells want from mine (their bridges ask in the bridge room)
            val need = HashSet<String>(); for (X in b.people.values) if (!X.remote) need += X.fwdWant
            c.post {
                for ((id, n, st) in seen) { val p = c.remoteSeen(id, n); if (p != null) { p.st = st; origin[id] = id } }
                val e2 = HashMap<String, Engine.Ext>()
                for ((id, f) in ext) { val o = c.people[id]; if (o != null && !o.remote) continue; if (c.remoteSeen(id) != null) e2[id] = f }
                c.ext = e2; c.extNeed = need
                for ((id, at) in heard) if (c.people[id]?.remote == true) c.heardAt(id, at)
                // what mine wants from them: through the bridge that brings each person
                val per = HashMap<String, MutableList<String>>(); val direct = HashSet<String>()
                for (it in wishes) { val id = it.substringBefore(':'); val via = origin[id] ?: continue; if (via == id) { direct += it; continue }; val l = per.getOrPut(via) { ArrayList() }; if (it !in l) l += it }
                b.post {
                    b.extNeed = direct
                    for (X in b.people.values) {
                        if (X.remote || !b.linkUp(X)) continue
                        val w = (per[X.id] ?: emptyList<String>()).take(12); val s = w.joinToString(",")
                        if (s != (wantSent[X.id] ?: "")) { wantSent[X.id] = s; b.ctl(X, JSONObject().put("t", "want-fwd").put("w", org.json.JSONArray(w))) }
                    }
                    b.forward()
                }
                c.mapFwd(); c.pickWatch(); c.forward()
            }
        }
    }
    private class Quad(val id: String, val n: String?, val st: Engine.St, val ext: Engine.Ext)
}
