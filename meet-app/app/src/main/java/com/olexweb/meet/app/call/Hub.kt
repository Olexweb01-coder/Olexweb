package com.olexweb.meet.app.call

/**
 * p2p/hub.js: who links with whom in calls of 9 people or more. Phones link to ONE computer (their hub) instead of to
 * everyone. Every device works the roles out for itself from the meeting point's list, so all agree without talking.
 * This phone never carries anyone, but it must reach the same answer as every other device.
 */
object Hub {
    const val HUB_FROM = 9; const val MESH_MAX = 50; const val PER_HUB = 8; const val CORE_MAX = 10; const val KIDS_C = 6; const val FAN = 12
    const val FWD_AUDIO = 5; const val FWD_VIDEO = 2

    /**
     * a person on the meeting point's list: id, join time, host, and what their device said about itself (m): c "h" = a
     * computer not on Data saver; v rules version; u how many others it can carry (0-12); r 1 = a phone on mobile data that
     * may pass on voices to 2 others; x short names (hid) of devices it can't reach. m = false: no meta at all.
     */
    data class Card(val i: String, val j: Double, val h: Boolean, val c: String?, val v: Double = 0.0, val u: Int? = null, val r: Int = 0, val x: List<Int> = emptyList(), val m: Boolean = true)
    /** a card from the meeting point's list (or this phone's own) */
    fun cardOf(o: org.json.JSONObject): Card {
        val m = o.optJSONObject("m")
        return Card(o.optString("i"), o.optDouble("j", 0.0), o.opt("h").let { it == true || (it is Number && it.toInt() == 1) }, m?.optString("c")?.ifEmpty { null },
            m?.optDouble("v", 0.0) ?: 0.0, m?.opt("u")?.let { (it as? Number)?.toDouble()?.takeIf { d -> d % 1.0 == 0.0 && !d.isInfinite() }?.toInt() }, m?.optInt("r") ?: 0,
            m?.optJSONArray("x")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(), m != null)
    }
    class Roles(val on: Boolean = false, val tree: Boolean = false, val stuck: Boolean = false,
                val core: MutableSet<String> = HashSet(), val parent: MutableMap<String, String> = HashMap(), val hubs: MutableSet<String> = HashSet(),
                val v: Int = 1, val short: Boolean = false, val level: MutableMap<String, Int> = HashMap(), val room: MutableMap<String, Int> = LinkedHashMap())

    private val byJ = Comparator<Card> { a, b -> val d = a.j - b.j; if (d != 0.0) (if (d < 0) -1 else 1) else a.i.compareTo(b.i) }
    private val hostFirst = Comparator<Card> { a, b -> val d = (if (b.h) 1 else 0) - (if (a.h) 1 else 0); if (d != 0) d else byJ.compare(a, b) }
    /** FNV-1a over UTF-16 code units, as the browser computes it */
    fun score(a: String, b: String): Long { var h = 2166136261L.toInt(); for (c in "$a|$b") { h = h xor c.code; h *= 16777619 }; return h.toLong() and 0xffffffffL }
    fun canCarry(c: Card) = c.m && c.c == "h"
    private fun best(who: String, list: List<String>, ok: (String) -> Boolean): String? =
        list.map { it to score(who, it) }.sortedByDescending { it.second }.firstOrNull { ok(it.first) }?.first   // stable sort, like Array.sort

    fun roles(cards: List<Card>): Roles {
        if (newRules(cards)) return rolesBySpeed(cards)
        val all = cards.filter { it.i.isNotEmpty() }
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
    fun electBridge(cards: List<Card>): String? { if (newRules(cards)) carriers(cards).firstOrNull()?.let { return it.i }; val all = cards.sortedWith(byJ); val comps = all.filter(::canCarry); return (comps.firstOrNull { !it.h } ?: comps.firstOrNull() ?: all.firstOrNull())?.i }

    // ---------- who carries whom, by measured speed (rules 2; hub.js rolesBySpeed, whole numbers only) ----------
    const val SLOTS_MAX = 12; const val CORE_BY_SPEED = 6; const val STRETCH = 2; private const val HAND = 2
    fun newRules(cards: List<Card>): Boolean { var some = false; for (c in cards) if (c.i.isNotEmpty() && c.m) { if (!(c.v >= 2)) return false; some = true }; return some }
    fun hid(x: String): Int { var h = 2166136261L.toInt(); for (ch in x) { h = h xor ch.code; h *= 16777619 }; return h }
    private fun mix(a: Int, b: Int, k: Int): Long {
        var h = a xor (b * 0x9e3779b1L.toInt()) xor (k * 0x85ebca6bL.toInt())
        h = h xor (h ushr 16); h *= 0x85ebca6bL.toInt(); h = h xor (h ushr 13); h *= 0xc2b2ae35L.toInt(); h = h xor (h ushr 16)
        return h.toLong() and 0xffffffffL
    }
    private fun pull(a: Int, b: Int, room: Int): Long { var m = 0L; for (k in 0 until room) { val x = mix(a, b, k); if (x > m) m = x }; return m }
    fun slots(c: Card): Int { val u = if (c.m) c.u ?: 0 else 0; return if (u < 2) 0 else minOf(SLOTS_MAX, u) }
    private fun tier(c: Card) = if (!c.m || c.c != "h") 3 else { val u = c.u; if (u != null && u >= 8) 0 else if (u != null && u >= 4) 1 else 2 }
    private val byTier = Comparator<Card> { a, b -> val d = (if (a.h) 1 else 0) - (if (b.h) 1 else 0); if (d != 0) d else { val t = tier(a) - tier(b); if (t != 0) t else byJ.compare(a, b) } }
    private val byTierAll = Comparator<Card> { a, b -> val d = (if (slots(b) > 0) 1 else 0) - (if (slots(a) > 0) 1 else 0); if (d != 0) d else if (slots(a) > 0) byTier.compare(a, b) else byJ.compare(a, b) }
    /**
     * who helps first when a call is short of room (r in meta: 1 phone on mobile data, 2 Data saver or a phone that has
     * passed on its share, 3 Data saver past its small share, 0 can't now): phones on mobile data, computers with a slow
     * line, then Data saver phones, then those that used their Data saver share too
     */
    private fun handTurn(c: Card): Int = if (!c.m) 9 else when (c.r) { 1 -> 0; 2 -> 2; 3 -> 3; else -> if (c.c == "h") 1 else 9 }
    /** everyone able to carry, best first: strong computers, slower ones, phones on Wi-Fi; the host last */
    fun carriers(cards: List<Card>) = cards.filter { it.i.isNotEmpty() && slots(it) > 0 }.sortedWith(byTier)

    private fun rolesBySpeed(cards: List<Card>): Roles {
        val R = Roles(v = 2)
        val all = cards.filter { it.i.isNotEmpty() }.sortedWith(byJ); val n = all.size
        val ids = all.associate { it.i to hid(it.i) }; val of = all.associateBy { it.i }; val kids = HashMap<String, Int>()
        val broken = all.any { it.m && it.x.isNotEmpty() }
        fun cant(a: Card, b: Card) = (a.m && ids[b.i] in a.x) || (b.m && ids[a.i] in b.x)
        fun meets(x: String, h: String) = !broken || !cant(of[x]!!, of[h]!!)
        fun give(x: String, p: String) { R.parent[x] = p; R.hubs += p; kids[p] = (kids[p] ?: 0) + 1 }
        fun free(h: String): Int { val r = R.room[h] ?: return 0; return r - (kids[h] ?: 0) }
        fun pick(x: String, list: List<String>, ok: (String) -> Boolean): String? {
            var b: String? = null; var m = -1L
            for (h in list) { if (h == x || !ok(h) || !meets(x, h)) continue; val s = pull(ids[x]!!, ids[h]!!, R.room[h] ?: 0); if (s > m) { m = s; b = h } }
            return b
        }
        fun least(x: String, list: List<String>): String {
            var a: String? = null
            for (h in list) if (h != x && meets(x, h) && (a == null || (kids[h] ?: 0).toLong() * (R.room[a] ?: 0) < (kids[a] ?: 0).toLong() * (R.room[h] ?: 0))) a = h
            return a ?: list[0]
        }
        fun mesh(list: List<Card>): Pair<List<Card>, List<Card>> {
            if (!broken) return list to emptyList()
            val inn = list.toMutableList(); val out = ArrayList<Card>()
            while (true) {
                var w = -1; var most = 0
                for (k in inn.indices) { var bad = 0; for (o in inn) if (o !== inn[k] && cant(inn[k], o)) bad++; if (bad > 0 && bad >= most) { most = bad; w = k } }
                if (w < 0) return inn to out
                out += inn.removeAt(w)
            }
        }
        val pool = carriers(all)

        if (n < HUB_FROM) {
            if (n < 3 || !broken) return R
            val (inn, out) = mesh(all.sortedWith(byTierAll))
            if (out.isEmpty()) return R
            val S = Roles(true, false, false, R.core, R.parent, R.hubs, 2, false, R.level, R.room)
            for (c in inn) { S.core += c.i; S.level[c.i] = 0; S.room[c.i] = slots(c).takeIf { it > 0 } ?: HAND }
            val hs = inn.map { it.i }
            for (c in out) give(c.i, pick(c.i, hs) { free(it) > 0 } ?: least(c.i, hs))
            return S
        }

        if (n <= MESH_MAX) {
            var phones = all.filter { !canCarry(it) }
            val go = !(phones.isEmpty() && !broken)
            if (!go) return R
            val (comps0, out) = mesh(all.filter(::canCarry)); val comps = comps0.toMutableList()
            phones = (phones + out).sortedWith(byJ)
            val list = comps.filter { slots(it) > 0 }.sortedWith(byTier).toMutableList(); var room = list.sumOf { minOf(PER_HUB, slots(it)) }
            if (!broken) for (c in pool) if (!canCarry(c) && phones.size > room && comps.size < 12) { comps += c; list += c; phones = phones.filter { it !== c }; room += slots(c) }
            // never just one: if it dropped, everyone it carries would wait for a new list. A phone stands by as the second.
            if (list.size == 1 && phones.size > 1) for (turn in 0 until 4) {
                if (list.size >= 2) break
                val c = phones.firstOrNull { !it.h && handTurn(it) == turn && meets(it.i, list[0].i) } ?: (if (turn == 1) comps.firstOrNull { !it.h && slots(it) == 0 } else null) ?: continue
                if (c !in comps) comps += c; list += c; phones = phones.filter { it !== c }
            }
            if (list.isNotEmpty() && phones.size <= room * STRETCH) {
                val S = Roles(true, false, false, R.core, R.parent, R.hubs, 2, false, R.level, R.room)
                for (c in comps) { S.core += c.i; S.level[c.i] = 0 }
                for (c in list) S.room[c.i] = minOf(PER_HUB, slots(c).takeIf { it > 0 } ?: 1) * (if (phones.size > room) STRETCH else 1)
                val hs = list.map { it.i }
                for (p in phones) give(p.i, pick(p.i, hs) { free(it) > 0 } ?: least(p.i, hs))
                return S
            }
        }

        val need = (n + 15) / 16 * 16; val total = pool.sumOf { slots(it) }
        var use: List<Card> = pool; var times = 1; var short = false
        if (total < need) {
            times = STRETCH
            var room = total * STRETCH
            if (room < need) {
                short = true
                val u = pool.toMutableList()
                for (turn in 0 until 4) for (c in all) if (room < need + 2 && slots(c) == 0 && !c.h && handTurn(c) == turn) { u += c; room += HAND }
                use = u
            }
        } else { var k = 0; var room = 0; val want = need + (need shr 3); while (k < pool.size && room < want) room += slots(pool[k++]); use = pool.subList(0, maxOf(k, minOf(pool.size, CORE_BY_SPEED))) }
        if (use.isEmpty()) use = all.filter { !it.h }.take(1 + (n shr 1))
        val S = Roles(true, true, false, R.core, R.parent, R.hubs, 2, short, R.level, R.room)
        val strong = use.count { slots(it) > 2 }
        val (top, lower) = mesh(use.subList(0, minOf(CORE_BY_SPEED, CORE_MAX, use.size, maxOf(strong, 3))))
        val order = top + lower + use.filter { c -> top.none { it === c } && lower.none { it === c } }
        order.forEachIndexed { k, c ->
            var room = if (slots(c) > 0) slots(c) * times else HAND
            if (c === use[0] && n > 300) room = 2 else if (k < top.size) room = maxOf(2, room - 3)
            S.room[c.i] = room
        }
        for (c in top) { S.core += c.i; S.level[c.i] = 0 }
        fun forC(h: String) = if (short) S.room[h]!! else (S.room[h]!! + 1) shr 1
        var above = top.map { it.i }; var k = top.size; var lv = 0
        while (k < order.size) {
            lv++
            val next = ArrayList<String>(); val spots = above.sumOf { forC(it) }
            val end = minOf(order.size, k + spots)
            while (k < end) { val x = order[k].i; val p = pick(x, above) { (kids[it] ?: 0) < forC(it) } ?: least(x, above); give(x, p); S.level[x] = lv; next += x; k++ }
            above = next
        }
        val hs = order.map { it.i }; val tops = top.map { it.i }
        val rest = all.filter { it.i !in S.level }.sortedWith(hostFirst)
        for (c in rest) give(c.i, (if (c.h) pick(c.i, tops) { free(it) > 0 } else null) ?: pick(c.i, hs) { free(it) > 0 } ?: least(c.i, hs))
        return S
    }
    /** who else could carry this device, best first: only carriers nearer the top, so a detour never goes in a circle */
    fun backups(R: Roles?, x: String): List<String> {
        if (R == null || R.v != 2 || !R.on || !R.parent.containsKey(x)) return emptyList()
        val mine = R.level[x] ?: Int.MAX_VALUE; val a = hid(x); val p = R.parent[x]
        return R.room.keys.filter { h -> h != x && h != p && (R.level[h]?.let { it < mine } ?: false) && x !in up(R, h) }
            .map { it to pull(a, hid(it), R.room[it]!!) }.sortedWith { c, d -> if (c.second != d.second) d.second.compareTo(c.second) else c.first.compareTo(d.first) }.map { it.first }
    }
    fun canTake(R: Roles?, x: String, h: String) = h in backups(R, x)
}
