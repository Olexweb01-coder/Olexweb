package com.olexweb.meet.app.screens

import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.h
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What the screens need from the app: data and actions. */
class Ctx(
    val h: JSONObject?, val list: List<JSONObject>, val theme: String = "dark",
    val nav: (String) -> Unit = {}, val startNow: (String) -> Unit = {}, val openRoom: () -> Unit = {}, val open: (String) -> Unit = {},
    val toast: (String) -> Unit = {}, val copy: (String) -> Unit = {}, val picture: (String?) -> String? = { it },
    val morePast: Int = 0, val meet: MeetingActions = MeetingActions(), val mem: MemoryState = MemoryState(), val memGo: () -> Unit = {},
    val toastText: String = "", val newMenu: Boolean = false, val setNewMenu: (Boolean) -> Unit = {}, val askPro: (String) -> Unit = {},
    val overlay: (com.olexweb.meet.app.look.E.() -> Unit)? = null,   // a window over the app
    val sched: Sched? = null, val schedA: SchedActions? = null,
    /** the meeting whose ⋯ menu is open (phone app only) */
    val moreFor: JSONObject? = null,
    val mark: MarkState? = null, val markA: MarkActions? = null, val toggleTheme: () -> Unit = {},
    /** The website address the app talks to (the website's location.origin). */
    val origin: String = "http://localhost:3100",
    val prof: ProfileState? = null, val profA: ProfileActions? = null,
    /** /api/meet/me's user (email, role) */
    val user: JSONObject? = null, val del: DeleteState? = null, val setA: SettingsActions? = null,
    val bill: BillState? = null, val billA: BillActions? = null,
    val leaders: LeadersState? = null,
    val cmty: CommunityState? = null, val comA: CommunityActions? = null,
    val help: HelpState? = null, val helpA: HelpActions? = null,
    val earn: EarnState? = null, val earnA: EarnActions? = null,
    val notes: NotesState? = null, val notesA: NotesActions? = null, val att: AttendanceState? = null, val attA: AttendanceActions? = null,
    val bell: Boolean = false, val onBell: () -> Unit = {}, val joinText: String = "", val setJoin: (String) -> Unit = {}, val copyLink: (String) -> Unit = {}, val openLink: (String) -> Unit = {},
    val pops: PopState? = null, val popA: PopActions = PopActions(),
    val tour: TourState? = null, val tourA: TourActions = TourActions(),
    val paused: PausedState = PausedState(), val appeal: () -> Unit = {},
    val push: PushState? = null, val pushA: PushActions = PushActions(),
    val localNotes: Set<String> = emptySet(),
    /** the app downloaded from meet.olexweb.com: a newer version is ready (its line, e.g. "Version 1.0.60 · 28 MB. You stay signed in.") */
    val update: String? = null, val doUpdate: () -> Unit = {},
)

internal fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k)
internal fun n(v: Number): String = NumberFormat.getIntegerInstance(Locale.US).format(v)
internal fun iso(s: String?): Date? = s?.let { runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(it.take(19)) }.getOrNull() }
internal fun isoMs(s: String?): Double? = iso(s)?.let { d -> d.time + (Regex("\\.(\\d{1,3})").find(s!!)?.groupValues?.get(1)?.padEnd(3, '0')?.toInt() ?: 0) }?.toDouble()

/** Array.prototype.sort as the browser runs it (V8's TimSort), so a list comes out in the same order as on the website. */
internal fun <T> jsSort(list: List<T>, cmp: (T, T) -> Double): List<T> {
    val a = list.toMutableList(); val n = a.size
    if (n < 2) return a
    fun c(x: T, y: T): Double = cmp(x, y).let { if (it.isNaN()) 0.0 else it }
    fun countRun(lo: Int, hi: Int): Int {
        var low = lo + 1; if (low == hi) return 1
        var run = 2; val desc = c(a[low], a[low - 1]) < 0; var prev = a[low]
        var i = low + 1
        while (i < hi) { val cur = a[i]; val o = c(cur, prev); if (desc) { if (o >= 0) break } else { if (o < 0) break }; prev = cur; run++; i++ }
        if (desc) { var l = lo; var r = lo + run - 1; while (l < r) { val t = a[l]; a[l] = a[r]; a[r] = t; l++; r-- } }
        return run
    }
    fun binIns(low: Int, startArg: Int, high: Int) {
        var start = if (low == startArg) startArg + 1 else startArg
        while (start < high) {
            var left = low; var right = start; val pivot = a[start]
            while (left < right) { val mid = left + ((right - left) shr 1); if (c(pivot, a[mid]) < 0) right = mid else left = mid + 1 }
            var p = start; while (p > left) { a[p] = a[p - 1]; p-- }
            a[left] = pivot; start++
        }
    }
    fun minRun(nn: Int): Int { var x = nn; var r = 0; while (x >= 64) { r = r or (x and 1); x = x shr 1 }; return x + r }
    if (n >= 64) return list.sortedWith { x, y -> c(x, y).let { if (it < 0) -1 else if (it > 0) 1 else 0 } }   // long lists: the order only differs for equal items
    var low = 0; var remaining = n; val mr = minRun(n)
    while (remaining != 0) {
        var run = countRun(low, low + remaining)
        if (run < mr) { val forced = minOf(mr, remaining); binIns(low, low + run, low + forced); run = forced }
        low += run; remaining -= run
    }
    return a
}

internal fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** <Avatar>: the photo, or the first letter on green. */
internal fun E.avatar(name: String?, picture: String?, size: Int, cls: String = "av", ctx: Ctx) {
    val pic = ctx.picture(picture)
    if (pic != null) draw("img", cls, mapOf("width" to "${size}px", "height" to "${size}px")) { m -> Photo(pic, m) }
    else h("span", cls, style = mapOf("width" to "${size}px", "height" to "${size}px", "background" to "#8fe36a")) { t((name ?: "?").take(1).uppercase()) }
}

/** <Ring>: the level ring around the photo or letter. */
internal fun E.ring(pct: Int, level: Int?, name: String?, picture: String?, ctx: Ctx) {
    h("div", "ring", style = mapOf("--p" to "$pct")) { ringInside(level, name, picture, ctx) }
}
internal fun E.ringInside(level: Int?, name: String?, picture: String?, ctx: Ctx) {
    val pic = ctx.picture(picture)
    if (pic != null) draw("img", "", mapOf(), same = "photo:" + pic) { m -> Photo(pic, m) } else h("div", style = mapOf("background" to "#8fe36a")) { t((name ?: "?").take(1).uppercase()) }
    if (level != null) h("span", "lv") { t("$level") }
}

/** MeetApp's pages in the menu ("-" = a heading). */
val PAGES = listOf(listOf("home", "Home", "home"), listOf("meetings", "Meetings", "cal"), listOf("room", "My room", "door"), listOf("notes", "Recordings and notes", "spark"),
    listOf("-Grow"), listOf("profile", "My profile", "user"), listOf("leaders", "Leaderboard", "trophy"), listOf("community", "Community", "users"), listOf("earn", "Earn", "wallet"),
    listOf("-More"), listOf("billing", "Billing", "coin"), listOf("help", "Help", "help"), listOf("whatsnew", "What’s new", "rocket"), listOf("settings", "Settings", "gear"))

/** MeetApp's menu (slides in from the left on phones). */
fun E.menu(ctx: Ctx, page: String, onMenu: (Boolean) -> Unit) {
    val h0 = ctx.h; val lvl = h0?.optJSONObject("level"); val me = h0?.optJSONObject("me")
    h("aside", "sb", attrs = mapOf("aria-label" to "Menu")) {
        h("a", "brand", click = { ctx.nav("home") }) { draw("img", "", mapOf(), same = "logo") { m -> Logo(m) }; h("span") { t("Olexweb "); h("b") { t("Meet") } } }
        h("button", "btn newbtn", click = { onMenu(false); ctx.setNewMenu(true) }) { i("plus"); t("New meeting") }
        for (p in PAGES) {
            if (p[0].startsWith("-")) { h("div", "sl") { t(p[0].drop(1)) }; continue }
            h("a", if (page == p[0]) "nl on" else "nl", attrs = if (page == p[0]) mapOf("href" to "#" + p[0], "aria-current" to "page") else mapOf("href" to "#" + p[0]), click = { if (p[0] != "room" && p[0] != "whatsnew") onMenu(false); ctx.nav(p[0]) }) {
                h("span", "ni") { i(p[2]) }; t(p[1])
                if (p[0] == "leaders") h0?.optJSONObject("rank")?.let { r -> h("span", "new") { t("#" + r.optInt("rank")) } }
                if (p[0] == "earn" && h0?.optJSONObject("dash")?.optJSONObject("pricing")?.optBoolean("on") == true) h("span", "new") { t("New") }
            }
        }
        h("a", "me", attrs = mapOf("href" to "#profile"), click = { onMenu(false); ctx.nav("profile") }) {
            ring(lvl?.optInt("pct") ?: 0, lvl?.optInt("level"), me?.str("name"), me?.str("picture"), ctx)
            h("span") { h("b") { t(me?.str("name") ?: "") }; h("small") { t(if (lvl != null) "${lvl.optString("title")} · ${n(lvl.optInt("xp"))} XP" else " ") } }
        }
    }
}

/** MeetApp's top bar. */
fun E.topBar(ctx: Ctx, onMenu: () -> Unit, onTheme: () -> Unit, onBell: () -> Unit) {
    val h0 = ctx.h; val lvl = h0?.optJSONObject("level"); val me = h0?.optJSONObject("me")
    val unread = h0?.optJSONObject("dash")?.optInt("unread") ?: 0
    h("div", "top") {
        h("button", "ib menu-btn", attrs = mapOf("aria-label" to "Open the menu"), click = onMenu) { i("menu") }
        h("a", "brand tb-brand", click = { ctx.nav("home") }) { draw("img", "", mapOf(), same = "logo") { m -> Logo(m) }; t("Meet") }
        joinBox(ctx)
        h("span", "grow", style = mapOf("flex" to "1"))
        h("button", "ib theme-btn", attrs = mapOf("aria-label" to if (ctx.theme == "dark") "Switch to light" else "Switch to dark"), click = onTheme) { i("sun") }
        h("button", "ib", attrs = mapOf("aria-label" to if (unread > 0) "$unread new notifications" else "Notifications", "aria-expanded" to ctx.bell.toString()), click = ctx.onBell) { i("bell"); if (unread > 0) h("span", "dot") { t(if (unread > 9) "9+" else "$unread") } }
        h("a", "topav", attrs = mapOf("href" to "#profile"), click = { ctx.nav("profile") }) { ring(lvl?.optInt("pct") ?: 0, null, me?.str("name"), me?.str("picture"), ctx); h("span") { t((me?.str("name") ?: "").split(" ")[0]) } }
    }
}

/** ui.jsx JoinBox: join with a code or a pasted link; Join shows once there is a code in it. */
private val CODE = Regex("[a-hj-km-np-z]{3}-[a-hj-km-np-z]{4}-[a-hj-km-np-z]{3}")
internal fun E.joinBox(ctx: Ctx, cls: String = "search") = h("form", cls, attrs = mapOf("role" to "search")) {
    val code = CODE.find(ctx.joinText)?.value
    i("link")
    h("input", "", attrs = mapOf("placeholder" to "Join with a code or link")).field = com.olexweb.meet.app.look.Field(ctx.joinText, "text", ctx.setJoin, { if (code != null) ctx.open(code) }, "join-$cls")
    if (code != null) h("button", "btn go sm", click = { ctx.open(code) }) { t("Join") }
}

/** MeetApp.jsx Notifications: reminders, then notices. */
private val NICON = mapOf("soon" to ("clock" to "bg-o"), "streak" to ("flame" to "bg-y"), "best" to ("rocket" to "bg-g"), "rank" to ("trophy" to "bg-y"), "spot" to ("star" to "bg-v"), "public" to ("user" to "bg-b"))
fun E.notifications(ctx: Ctx) {
    val h0 = ctx.h ?: return
    h("div", "np on", attrs = mapOf("role" to "dialog")) {
        h("h3") { t("Notifications "); h("button", "lnk", click = ctx.onBell) { t("Close") } }
        val nudges = h0.optJSONArray("nudges").objs(); val notices = h0.optJSONObject("dash")?.optJSONArray("notices").objs()
        for (n in nudges) h("div", "nt new") {
            val ic = NICON[n.optString("kind")] ?: ("spark" to "bg-b")
            h("span", "ni " + ic.second) { i(ic.first) }
            h("div") {
                h("b") { t(n.optString("title")) }; h("span") { t(n.optString("body")) }
                n.str("code")?.takeIf { it.isNotEmpty() }?.let { c -> h("div", "acts") { h("a", "btn go sm", click = { ctx.open(c) }) { t("Open room") }; h("button", "btn sm", click = { ctx.copyLink(c) }) { t("Copy link") } } }
                if (n.optString("kind") == "public" || n.optString("kind") == "public-auto") h("div", "acts") { h("button", "btn sm", click = { ctx.onBell(); ctx.nav("profile") }) { t("Edit profile") } }
                h("small") { t("Reminder") }
            }
        }
        for (n in notices) h("div", "nt" + if (n.optBoolean("read")) "" else " new") {
            h("span", "ni bg-b") { i("bell") }
            h("div") {
                h("b") { t(n.optString("title")) }; n.str("body")?.takeIf { it.isNotEmpty() }?.let { b -> h("span") { t(b) } }
                n.str("link")?.takeIf { it.isNotEmpty() }?.let { l -> h("div", "acts") { h("a", "btn sm", click = { ctx.openLink(l) }) { t("Open") } } }
                h("small") { t(iso(n.str("at"))?.let { Intl.date(it, "dMMMjmm") } ?: "") }
            }
        }
        if (nudges.isEmpty() && notices.isEmpty()) h("p", "dim", style = mapOf("padding" to "12px")) { t("Nothing yet.") }
    }
}

/** HomePage.jsx */
fun E.home(ctx: Ctx, now: Date = Date()) {
    val h0 = ctx.h
    if (h0 == null) { h("div", "wrap") { h("div", "hello skel", style = mapOf("height" to "220px")); h("div", "tiles4") { repeat(4) { h("div", "tile skel") } } }; return }
    val lvl = h0.getJSONObject("level"); val comm = h0.getJSONObject("community"); val s = h0.getJSONObject("dash").getJSONObject("stats"); val me = h0.optJSONObject("me") ?: JSONObject()
    val upcoming = jsSort(ctx.list.filter { it.isNull("endedAt") }) { a, b -> (if (!a.isNull("startedAt")) -1 else if (!b.isNull("startedAt")) 1 else 0).toDouble().takeIf { it != 0.0 } ?: ((isoMs(a.str("startsAt")) ?: 8.64e15) - (isoMs(b.str("startsAt")) ?: 8.64e15)) }
    val next = upcoming.firstOrNull { !it.isNull("startedAt") || !it.isNull("startsAt") }
    val first = (me.str("name") ?: "").split(" ")[0].ifEmpty { "there" }
    val streak = comm.optInt("streak")
    val line = if (streak >= 2) "$streak weeks in a row. " else ""
    val hr = Calendar.getInstance().apply { time = now }.get(Calendar.HOUR_OF_DAY)
    val hello = if (hr < 12) "Good morning" else if (hr < 17) "Good afternoon" else "Good evening"
    val badgesEarned = comm.optJSONArray("badges").objs().count { it.optBoolean("earned") && it.optString("id") != "public" }
    data class Q(val done: Boolean, val t: String, val d: String, val xp: Int, val pct: Int?, val go: () -> Unit)
    val quests = listOf(
        Q(s.optInt("meetings") > 0, "Host your first meeting", "Any length. Start one now.", 50, null) { ctx.startNow("audio") },
        Q(comm.optBoolean("public") && !comm.isNull("handle") && comm.optString("handle").isNotEmpty(), "Show your profile", "Join the leaderboard and let people follow you.", 100, null) { ctx.nav("profile") },
        Q(badgesEarned >= 10, "Earn 10 badges", "${minOf(10, badgesEarned)} of 10. 10 badges earn you a free Pro meeting.", 0, minOf(100, badgesEarned * 10)) { ctx.nav("profile") },
        Q(false, "Invite a friend", "Earn 15% of their Pro payments for 6 months.", 0, null) { ctx.copy(comm.optString("invite")); ctx.toast("Invite link copied.") },
    )
    val winners = comm.optJSONObject("spotlight")?.optJSONObject("winners")?.let { w -> w.keys().asSequence().mapNotNull { w.optJSONObject(it) }.toList() } ?: emptyList()
    h("div", "wrap") {
        joinBox(ctx, "search joinm")
        // the app's own update, as the app before this one showed it (never during a call)
        ctx.update?.let { line -> h("section", "card") {
            h("h3") { t("A new version of Meet is ready") }
            h("p", "dim") { t(line) }
            h("button", "btn", style = mapOf("margin-top" to "12px"), click = ctx.doUpdate) { t("Update") }
        } }
        h("section", "hello") {
            h("div", style = mapOf("position" to "relative", "z-index" to "1", "min-width" to "0")) {
                h("h1") { t("$hello, $first") }
                h("p") { t(line + (if (lvl.optInt("toNext") > 0) "${n(lvl.optInt("toNext"))} XP to level ${lvl.optInt("level") + 1}." else "You’re at the top level.") + " " +
                    (if (s.optInt("meetings") > 0) "${s.optInt("meetings")} meeting${if (s.optInt("meetings") == 1) "" else "s"} hosted so far." else "Your first meeting is one tap away.")) }
                if (next != null) h("div", "next") {
                    h("span", "ni bg-o", style = mapOf("width" to "44px", "height" to "44px", "border-radius" to "14px", "display" to "grid", "place-items" to "center")) { i("video") }
                    h("div", "t") { h("b") { t(next.optString("title")) }; h("small") { if (!next.isNull("startedAt")) t("Happening now") else { t("Starts in "); h("span", "cd") { t(countdown(next.str("startsAt"), now)) } } } }
                    h("a", "btn w sm", style = mapOf("margin-left" to "auto"), click = { ctx.open(next.optString("code")) }) { t(if (!next.isNull("startedAt")) "Join" else "Open room") }
                }
                h("div", "lvmini") { h("b") { t("Lv ${lvl.optInt("level")}") }; h("div", "xbar") { h("i", style = mapOf("width" to "${lvl.optInt("pct")}%")) }; h("small") { t("${lvl.optInt("pct")}%") } }
            }
            h("div", "bigring", style = mapOf("--p" to "${lvl.optInt("pct")}")) { h("div") { h("small") { t("LEVEL") }; h("b") { t("${lvl.optInt("level")}") }; h("small") { t("${lvl.optString("title")} · ${lvl.optInt("pct")}%") } } }
        }
        h("div", "tiles4") {
            h("button", "tile t1", click = { ctx.startNow("audio") }) { h("span", "ti") { i("video") }; h("span") { h("b") { t("New meeting") }; h("small") { t("Start now, get a link") } } }
            h("button", "tile t2", click = { ctx.nav("schedule") }) { h("span", "ti") { i("cal") }; h("span") { h("b") { t("Schedule") }; h("small") { t("Pick a time, share the invite") } } }
            h("button", "tile t3", click = ctx.openRoom) { h("span", "ti") { i("door") }; h("span") { h("b") { t("My room") }; h("small") { t("Your link that never changes") } } }
            h("button", "tile t4", click = { ctx.nav("earn") }) { h("span", "ti") { i("wallet") }; h("span") { h("b") { t("Earn") }; h("small") { t("Paid meetings, members, mentoring") } } }
        }
        h("div", "two") {
            h("section", "card") {
                h("div", "ch") { h("h3") { t("Coming up") }; h("a", click = { ctx.nav("meetings") }) { t("All meetings") } }
                if (upcoming.isNotEmpty()) for (m in upcoming.take(5)) {
                    val d = iso(m.str("startsAt")); val live = !m.isNull("startedAt")
                    h("div", "mrow wrap-sm") {
                        h("div", "when" + if (live) " live" else "") { if (live) { h("b") { t("●") }; h("small") { t("Live") } } else if (d != null) { h("b") { t(SimpleDateFormat("d", Locale.getDefault()).format(d)) }; h("small") { t(SimpleDateFormat("MMM", Locale.getDefault()).format(d)) } } else { h("b") { t("–") }; h("small") { t("Any") } } }
                        h("div", "t") { h("b") { t(m.optString("title")) }; h("span") { t(if (live) "Happening now" else if (d != null) SimpleDateFormat("h:mm a", Locale.getDefault()).format(d) else "Ready when you are") } }
                        h("div", "acts") {
                            h("a", "btn sm go", click = { ctx.open(m.optString("code")) }) { t(if (live) "Join" else "Start") }
                            h("button", "btn sm hide-sm") { t("Copy link") }
                            if (!live) h("button", "btn sm quiet") { t("Delete") }
                        }
                    }
                } else h("p", "dim") { t("Nothing scheduled. Start a meeting or schedule one, and it shows here.") }
            }
            h("section", "card streak") {
                h("div", "flame") { i("flame") }; h("b", "n") { t("$streak") }; h("span", "dim") { t("week${if (streak == 1) "" else "s"} in a row") }
                h("div", "days") { val heat = h0.optJSONArray("heat"); val all = (0 until (heat?.length() ?: 0)).map { heat!!.optInt(it) }; all.takeLast(8).forEachIndexed { i, v -> h("span", (if (v > 0) "on" else "") + if (i == 7) " today" else "") { if (v > 0) t("$v") } } }
                h("small", "dim") { t("The last 8 weeks") }
                h("small", "dim") { t(if (streak > 0) "Host at least once a week to keep it. 4 weeks in a row earns a day of Pro." else "Host this week to start a streak.") }
            }
        }
        h("div", "two") {
            h("section", "card") {
                h("div", "ch") { h("h3") { t("Next steps") }; h("small", "dim") { t("${n(lvl.optInt("xp"))} XP") } }
                for (q in quests) h("button", "quest" + if (q.done) " done" else "", click = if (q.done) null else q.go) {
                    h("span", "qi " + if (q.done) "bg-g" else "bg-b") { i(if (q.done) "check" else "spark") }
                    h("span", style = mapOf("flex" to "1", "min-width" to "0", "text-align" to "left")) { h("b") { t(q.t) }; h("small") { t(q.d) }; if (q.pct != null && !q.done) h("div", "qbar") { h("i", style = mapOf("width" to "${q.pct}%")) } }
                    if (q.xp > 0) h("span", "xpchip") { t("+${q.xp} XP") }
                }
            }
            h("section", "card") {
                h("div", "ch") { h("h3") { t("Spotlight") }; h("a", click = { ctx.nav("leaders") }) { t("Leaderboard") } }
                val spots = h0.optJSONArray("spots").objs()
                if (winners.isNotEmpty() || spots.isNotEmpty()) {
                    for (x in spots) h("a", "spot", style = mapOf("margin-bottom" to "8px")) { avatar(x.str("name"), x.str("picture"), 54, ctx = ctx); h("span") { h("b") { t(x.optString("name")) }; h("br"); h("small", "dim") { t(x.optString("reason")) } } }
                    for (w in winners) h("a", "spot", style = mapOf("margin-bottom" to "8px")) { avatar(w.str("name"), w.str("picture"), 54, ctx = ctx); h("span") { h("b") { t(w.optString("name")) }; h("br"); h("small", "dim") { t(w.optString("label")) } } }
                } else h("p", "dim") { t("This month’s top hosts appear here on the 1st. Could it be you?") }
            }
        }
        val news = h0.getJSONObject("dash").optJSONArray("news").objs()
        if (news.isNotEmpty()) h("section", "card") { h("div", "ch") { h("h3") { t("What’s new") } }; for (x in news.take(3)) h("div", "newsitem") { h("b") { t(x.optString("title")) }; x.str("body")?.takeIf { it.isNotEmpty() }?.let { b -> h("p") { t(b) } }; h("small", "dim") { t(day(x.str("at"))) } } }
    }
}

internal fun countdown(at: String?, now: Date): String {
    val t = maxOf(0L, (iso(at)?.time ?: now.time) - now.time); val s = t / 1000
    fun p(v: Long) = v.toString().padStart(2, '0')
    return if (s > 86400) "${s / 86400}d ${p((s % 86400) / 3600)}h" else "${p(s / 3600)}:${p((s % 3600) / 60)}:${p(s % 60)}"
}
internal fun day(at: String?): String = iso(at)?.let { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(it) } ?: ""
