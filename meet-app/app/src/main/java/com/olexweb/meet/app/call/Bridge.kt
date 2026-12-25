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
 */
internal class Bridge(private val cell: Engine) {
    private var x: Engine? = null
    private val origin = HashMap<String, String>(); private val active = HashSet<String>(); private val peers = HashSet<String>(); private val wantSent = HashMap<String, String>()
    private var timer: Job? = null

    init {
        cell.onOut = { O, m, to -> out(O, m, to) }
        timer = cell.loop(700) { tick() }
    }
    fun stop() { timer?.cancel(); timer = null; close() }
    private fun close() {
        val b = x ?: return
        x = null
        b.lentMic = null; b.lentCam = null; b.lentScreen = null   // the cell's own tracks: not the bridge room's to stop
        b.leave("left")
        cell.ext.clear(); cell.extNeed = null; peers.clear(); active.clear(); wantSent.clear()
        cell.mapFwd()
    }
    private fun tick() {
        if (cell.closed) return stop()
        val ev = cell.info.optJSONObject("event")
        val want = ev?.optJSONObject("bridge") != null && cell.amBridge && cell.cellCount > 1 && cell.wsUp
        if (want && x == null) open() else if (!want && x != null && !cell.amBridge) close()
        if (x != null) sync()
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
        b.start(false, false)
    }

    // ---------- my cell → the other cells ----------
    private fun out(O: String, m0: JSONObject, to: String?) {
        val b = x ?: return; var m = m0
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
            if (to != null) cell.inTo(O, to, m) else cell.inject(O, m)
        }
    }
    /** another cell's bridge left: its people come back with the next one */
    private fun bridgeLeft(id: String) {
        for ((O, via) in origin.toList()) if (via == id) { origin.remove(O); cell.dropRemote(O) }
        cell.dropRemote(id); peers.remove(id)
    }

    private fun active(m: JSONObject) = Engine.truthy(m.opt("mic")) || Engine.truthy(m.opt("cam")) || Engine.truthy(m.opt("screen")) || Engine.truthy(m.opt("hand"))
    private fun active(st: Engine.St) = st.mic || st.cam || st.screen || st.hand != 0L

    // ---------- voices, pictures and wishes, every 0.7 s ----------
    private fun sync() {
        val b = x ?: return; val c = cell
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
                if (X.remote || !b.linkUp(X) || X.id in peers) continue
                peers += X.id
                for ((id, st) in states) b.ctl(X, JSONObject().put("t", "via").put("f", id).put("m", st))
            }
            // the other cells' voices and pictures, handed to my cell (the bridges themselves, and what they pass on)
            val ext = HashMap<String, Engine.Ext>(); val seen = ArrayList<Triple<String, String?, Engine.St>>()
            for (B in b.people.values) {
                if (B.remote || !b.linkUp(B)) continue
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
