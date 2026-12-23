package com.olexweb.meet.app.call

/**
 * p2p/hub.js: who links with whom in calls of 9 people or more. Phones link to ONE computer (their hub) instead of to
 * everyone. Every device works the roles out for itself from the meeting point's list, so all agree without talking.
 * This phone never carries anyone, but it must reach the same answer as every other device.
 */
object Hub {
    const val HUB_FROM = 9; const val MESH_MAX = 50; const val PER_HUB = 8; const val CORE_MAX = 10; const val KIDS_C = 6; const val FAN = 12
    const val FWD_AUDIO = 5; const val FWD_VIDEO = 2

    /** a person on the meeting point's list: id, join time, host, can carry others (a computer, not on Data saver) */
    data class Card(val i: String, val j: Double, val h: Boolean, val c: String?)
    class Roles(val on: Boolean = false, val tree: Boolean = false, val stuck: Boolean = false,
                val core: MutableSet<String> = HashSet(), val parent: MutableMap<String, String> = HashMap(), val hubs: MutableSet<String> = HashSet())

    private val byJ = Comparator<Card> { a, b -> val d = a.j - b.j; if (d != 0.0) (if (d < 0) -1 else 1) else a.i.compareTo(b.i) }
    private val hostFirst = Comparator<Card> { a, b -> val d = (if (b.h) 1 else 0) - (if (a.h) 1 else 0); if (d != 0) d else byJ.compare(a, b) }
    /** FNV-1a over UTF-16 code units, as the browser computes it */
    fun score(a: String, b: String): Long { var h = 2166136261L.toInt(); for (c in "$a|$b") { h = h xor c.code; h *= 16777619 }; return h.toLong() and 0xffffffffL }
    fun canCarry(c: Card) = c.c == "h"
    private fun best(who: String, list: List<String>, ok: (String) -> Boolean): String? =
        list.map { it to score(who, it) }.sortedByDescending { it.second }.firstOrNull { ok(it.first) }?.first   // stable sort, like Array.sort

    fun roles(cards: List<Card>): Roles {
        val all = cards
        if (all.size < HUB_FROM) return Roles()
        val comps = all.filter(::canCarry).sortedWith(if (all.size > MESH_MAX) hostFirst else byJ); val phones = all.filter { !canCarry(it) }.sortedWith(byJ)
        val core = HashSet<String>(); val parent = HashMap<String, String>()
        var tree = false; var stuck = false
        if (all.size <= MESH_MAX) {
            if (comps.isEmpty() || phones.isEmpty()) return Roles()
            val load = HashMap<String, Int>()
            for (c in comps) core += c.i
            for (s in phones) {
                val pick = best(s.i, comps.map { it.i }) { (load[it] ?: 0) < PER_HUB }
                if (pick != null) { parent[s.i] = pick; load[pick] = (load[pick] ?: 0) + 1 } else core += s.i
            }
        } else {
            if (comps.isEmpty()) return Roles(stuck = true)
            tree = true
            val kidsC = HashMap<String, Int>(); val kids = HashMap<String, Int>(); val level = HashMap<String, Int>()
            var parents = comps.take(CORE_MAX).map { it.i }
            for (id in parents) { core += id; level[id] = 0 }
            var rest = comps.drop(CORE_MAX); var lv = 0
            while (rest.isNotEmpty()) {
                val next = ArrayList<String>(); lv++
                val room = parents.size * KIDS_C
                for (c in rest.take(room)) {
                    val pick = best(c.i, parents) { (kidsC[it] ?: 0) < KIDS_C }!!
                    parent[c.i] = pick; kidsC[pick] = (kidsC[pick] ?: 0) + 1; kids[pick] = (kids[pick] ?: 0) + 1
                    level[c.i] = lv; next += c.i
                }
                rest = rest.drop(room); parents = next
            }
            val ids = comps.map { it.i }.sortedBy { level[it] }
            if (phones.size > ids.size * FAN * 2) stuck = true
            for (s in phones) {
                var pick: String? = null
                var l = 0; while (l <= lv && pick == null) { pick = best(s.i, ids.filter { level[it] == l }) { (kids[it] ?: 0) < FAN }; l++ }
                val p = pick ?: ids.reduce { a, b -> if ((kids[b] ?: 0) < (kids[a] ?: 0)) b else a }
                parent[s.i] = p; kids[p] = (kids[p] ?: 0) + 1
            }
        }
        return Roles(true, tree, stuck, core, parent, parent.values.toHashSet())
    }
    fun isCore(R: Roles?, a: String) = R == null || !R.on || a in R.core
    fun linked(R: Roles?, a: String, b: String): Boolean {
        if (R == null || !R.on) return true
        if (a in R.core && b in R.core) return true
        return R.parent[a] == b || R.parent[b] == a
    }
    fun slotted(R: Roles?, a: String, b: String) = R != null && R.on && (a in R.hubs || b in R.hubs) && linked(R, a, b)
    private fun up(R: Roles, x0: String): List<String> { var x = x0; val out = arrayListOf(x); var k = 0; while (k < 12 && R.parent.containsKey(x)) { x = R.parent[x]!!; out += x; k++ }; return out }
    fun nextHop(R: Roles?, me: String, to: String): String? {
        if (R == null || !R.on) return to
        if (linked(R, me, to)) return to
        val path = up(R, to); val k = path.indexOf(me)
        if (k > 0) return path[k - 1]
        if (me !in R.core) return R.parent[me]
        return path.last()
    }
    fun place(current: List<String?>, wanted: List<String>, n: Int): List<String?> {
        val out = arrayOfNulls<String>(n); val left = LinkedHashSet(wanted.take(n))
        for (k in 0 until n) { val c = current.getOrNull(k); if (c != null && c in left) { out[k] = c; left.remove(c) } }
        for (k in 0 until n) { if (left.isEmpty()) break; if (out[k] == null) { val x = left.first(); out[k] = x; left.remove(x) } }
        return out.toList()
    }
    fun electBridge(cards: List<Card>): String? { val all = cards.sortedWith(byJ); val comps = all.filter(::canCarry); return (comps.firstOrNull { !it.h } ?: comps.firstOrNull() ?: all.firstOrNull())?.i }
}
