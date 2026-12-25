package com.olexweb.meet.app.call

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Live tools inside a meeting (Live.jsx, part for part): polls and quizzes, and Q&A for webinars. Everything travels as
 * small messages between the people in the call. Only the device that started a poll counts its votes, and it sends
 * the current state to anyone who joins late. One vote per person; a quiz shows who got it right, fastest first.
 */
class Live(private val call: Engine, private val myName: String, private val toast: (String) -> Unit) {
    data class Poll(val id: String, val q: String, val opts: List<String>, val quiz: Boolean, val counts: List<Int>, val closed: Boolean = false,
                    val mine: Int? = null, val answer: Int? = null, val own: Boolean = false, val winners: List<String> = emptyList())
    data class Q(val id: String, val text: String, val by: String, val who: String, val up: List<String> = emptyList(), val done: Boolean = false)
    var poll by mutableStateOf<Poll?>(null)
    var qa by mutableStateOf<List<Q>>(emptyList())
    private class Vote(val i: Int, val at: Long, val name: String?)
    private var votes = LinkedHashMap<String, Vote>()
    private val main = Handler(Looper.getMainLooper()); private var tallyJob: Runnable? = null
    var boss = false

    companion object {
        fun clean(s: String?, n: Int) = (s ?: "").replace(Regex("\\s+"), " ").trim().take(n)
        fun rid() = (1..8).map { "abcdefghijklmnopqrstuvwxyz0123456789"[(Math.random() * 36).toInt()] }.joinToString("")
        private fun ints(a: JSONArray?) = a?.let { x -> (0 until x.length()).map { x.optInt(it) } } ?: emptyList()
        private fun strs(a: JSONArray?) = a?.let { x -> (0 until x.length()).mapNotNull { x.opt(it) as? String } } ?: emptyList()
    }
    private fun send(topic: String, o: JSONObject, to: List<String>? = null) = call.data(topic, o, to)
    private fun tally(): List<Int> { val p = poll ?: return emptyList(); val c = MutableList(p.opts.size) { 0 }; for (v in votes.values) if (v.i in c.indices) c[v.i]++; return c }
    /** at most once a second, so a big call isn't flooded */
    private fun pushTally() {
        tallyJob?.let { main.removeCallbacks(it) }
        tallyJob = Runnable { val p = poll; if (p == null || p.closed) return@Runnable; val counts = tally(); poll = p.copy(counts = counts); send("poll", JSONObject().put("t", "tally").put("id", p.id).put("counts", JSONArray(counts))) }.also { main.postDelayed(it, 800) }
    }
    private val fn: (String, Any?, JSONObject) -> Unit = { k, o, from -> if ((k == "poll" || k == "qa") && o is JSONObject) main.post { runCatching { onData(k, o, from) } } }
    fun start() { call.dataFns += fn }
    fun close() { call.dataFns -= fn; tallyJob?.let { main.removeCallbacks(it) } }

    private fun pollOf(o: JSONObject) = Poll(o.optString("id").take(12), clean(o.optString("q"), 200), strs(o.optJSONArray("opts")).take(6).map { clean(it, 80) }, o.optBoolean("quiz"),
        ints(o.optJSONArray("counts")).ifEmpty { List(strs(o.optJSONArray("opts")).take(6).size) { 0 } }, o.optBoolean("closed"), null,
        if (o.has("answer") && !o.isNull("answer")) o.optInt("answer") else null, false, strs(o.optJSONArray("winners")))
    private fun onData(topic: String, m: JSONObject, from: JSONObject) {
        val fromBoss = from.optBoolean("isBoss"); val who = from.optString("identity"); val t = m.optString("t")
        if (topic == "poll") {
            if (t == "open" && fromBoss && m.optJSONArray("opts") != null) { votes = LinkedHashMap(); val o = strs(m.optJSONArray("opts")).take(6).map { clean(it, 80) }; poll = Poll(m.optString("id").take(12), clean(m.optString("q"), 200), o, m.optBoolean("quiz"), List(o.size) { 0 }) }
            if (t == "tally" && fromBoss) poll?.let { if (it.id == m.optString("id")) poll = it.copy(counts = ints(m.optJSONArray("counts"))) }
            if (t == "close" && fromBoss) poll?.let { if (it.id == m.optString("id")) poll = it.copy(counts = ints(m.optJSONArray("counts")), closed = true, answer = if (m.has("answer") && !m.isNull("answer")) m.optInt("answer") else null, winners = strs(m.optJSONArray("winners"))) }
            if (t == "state" && fromBoss) m.optJSONObject("poll")?.let { poll = pollOf(it) }
            if (t == "vote" && boss) { val p = poll; val i = m.opt("i"); if (p != null && p.own && p.id == m.optString("id") && !p.closed && i is Int && i >= 0 && i < p.opts.size && !votes.containsKey(who)) { votes[who] = Vote(i, System.currentTimeMillis(), from.optString("name")); pushTally() } }
        }
        if (topic == "qa") {
            if (t == "ask") { val text = clean(m.optString("text"), 300); val id = m.optString("id").take(12); if (text.isNotEmpty() && qa.none { it.id == id } && qa.size <= 300) qa = qa + Q(id, text, clean(from.optString("name"), 40).ifEmpty { "Someone" }, who) }
            if (t == "up") qa = qa.map { if (it.id == m.optString("id") && who !in it.up) it.copy(up = it.up + who) else it }
            if (t == "done" && fromBoss) qa = qa.map { if (it.id == m.optString("id")) it.copy(done = true) else it }
            if (t == "sync" && fromBoss && qa.isEmpty()) m.optJSONArray("list")?.let { a -> qa = (0 until minOf(300, a.length())).mapNotNull { a.optJSONObject(it) }.map { x -> Q(x.optString("id").take(12), clean(x.optString("text"), 300), clean(x.optString("by"), 40).ifEmpty { "Someone" }, x.optString("who"), strs(x.optJSONArray("up")), x.optBoolean("done")) } }
        }
    }
    /** someone joined late: the host's device sends them the poll and questions so far */
    fun onJoin(id: String) {
        if (!boss) return
        poll?.let { p -> if (p.own) send("poll", JSONObject().put("t", "state").put("poll", JSONObject().put("id", p.id).put("q", p.q).put("opts", JSONArray(p.opts)).put("quiz", p.quiz)
            .put("counts", JSONArray(if (p.closed) p.counts else tally())).put("closed", p.closed).put("own", true).put("winners", JSONArray(p.winners)).apply { if (p.answer != null && p.closed) put("answer", p.answer) }), listOf(id)) }
        if (qa.isNotEmpty()) send("qa", JSONObject().put("t", "sync").put("list", JSONArray(qa.takeLast(100).map { x -> JSONObject().put("id", x.id).put("text", x.text).put("by", x.by).put("who", x.who).put("up", JSONArray(x.up)).put("done", x.done) })), listOf(id))
    }
    fun openPoll(q: String, opts: List<String>, quiz: Boolean, answer: Int): Boolean {
        val id = rid(); val o = opts.map { clean(it, 80) }.filter { it.isNotEmpty() }.take(6); val qq = clean(q, 200)
        if (qq.isEmpty() || o.size < 2) { toast("Write a question and at least two answers."); return false }
        votes = LinkedHashMap(); poll = Poll(id, qq, o, quiz, List(o.size) { 0 }, answer = if (quiz) answer else null, own = true)
        send("poll", JSONObject().put("t", "open").put("id", id).put("q", qq).put("opts", JSONArray(o)).put("quiz", quiz)); return true
    }
    fun vote(i: Int) {
        val p = poll ?: return; if (p.closed || p.mine != null) return
        poll = p.copy(mine = i)
        if (p.own) { votes[call.me] = Vote(i, System.currentTimeMillis(), myName); pushTally() } else send("poll", JSONObject().put("t", "vote").put("id", p.id).put("i", i))
    }
    fun closePoll() {
        val p = poll ?: return
        val counts = tally(); val winners = if (p.quiz && p.answer != null) votes.values.filter { it.i == p.answer }.sortedBy { it.at }.take(5).map { it.name?.ifEmpty { null } ?: "Someone" } else emptyList()
        poll = p.copy(counts = counts, closed = true, winners = winners)
        send("poll", JSONObject().put("t", "close").put("id", p.id).put("counts", JSONArray(counts)).put("winners", JSONArray(winners)).apply { if (p.quiz && p.answer != null) put("answer", p.answer) })
    }
    fun ask(text: String) { val t = clean(text, 300); if (t.isEmpty()) return; val id = rid(); qa = qa + Q(id, t, myName.ifEmpty { "You" }, call.me); send("qa", JSONObject().put("t", "ask").put("id", id).put("text", t)) }
    fun up(id: String) { qa = qa.map { if (it.id == id && call.me !in it.up) it.copy(up = it.up + call.me) else it }; send("qa", JSONObject().put("t", "up").put("id", id)) }
    fun done(id: String) { qa = qa.map { if (it.id == id) it.copy(done = true) else it }; send("qa", JSONObject().put("t", "done").put("id", id)) }
}
