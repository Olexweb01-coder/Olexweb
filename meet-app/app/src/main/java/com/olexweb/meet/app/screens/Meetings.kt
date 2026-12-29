package com.olexweb.meet.app.screens

import com.olexweb.meet.app.look.E
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** ProLock.jsx lockedFor(): a Free host while prices are on. */
internal fun lockedFor(h: JSONObject?): Boolean {
    val d = h?.optJSONObject("dash") ?: return false
    return d.optJSONObject("pricing")?.optBoolean("on") == true && d.optJSONObject("plan")?.optBoolean("pro") != true && d.optJSONObject("plan")?.optBoolean("owner") != true
}

/** ui.jsx Empty. */
internal fun E.empty(icon: String, title: String, text: String? = null) = h("div", "empty") {
    h("span", "ni bg-b") { i(icon) }; h("b") { t(title) }; if (text != null) h("p") { t(text) }
}

/** What the Meetings page can ask the app to do. */
class MeetingActions(
    val start: (JSONObject) -> Unit = {},          // Start / Join
    val copy: (JSONObject) -> Unit = {},           // Copy invite / Copy link
    val whatsapp: (JSONObject) -> Unit = {},
    val watermark: (JSONObject) -> Unit = {},
    val flyer: (JSONObject) -> Unit = {},
    val schedule: (JSONObject?) -> Unit = {},      // the Schedule window, new or for a meeting
    val end: (JSONObject) -> Unit = {},
    val delete: (JSONObject) -> Unit = {},
    val notes: (JSONObject, Boolean) -> Unit = { _, _ -> },
    val attendance: (JSONObject) -> Unit = {},
    val share: (JSONObject) -> Unit = {},          // the phone's share sheet (phone app only)
    val more: (JSONObject?) -> Unit = {},          // opens or closes the ⋯ menu for a meeting (phone app only)
)

/** MeetingsPage.jsx (Meetings, and Recordings and notes), element by element. */
fun E.meetings(ctx: Ctx, a: MeetingActions, notes: Boolean = false, busy: Boolean = false, local: Set<String> = emptySet(), memory: (E.() -> Unit)? = null) = h("div", "wrap") {
    val h0 = ctx.h; val locked = lockedFor(h0)
    val upcoming = ctx.list.filter { it.isNull("endedAt") }; val past = ctx.list.filter { !it.isNull("endedAt") }
    h("div", "pghead") {
        h("div") {
            h("h1") { t(if (notes) "Recordings and notes" else "Meetings") }
            h("p", "dim") { t(if (notes) "AI notes from your meetings, and recordings saved on this device." else "Start, schedule and share. Guests never need an account.") }
        }
        if (!notes) h("button", "btn go", click = { a.schedule(null) }) { i("cal"); t("Schedule") }
    }
    if (notes) memory?.invoke(this)
    if (!notes) h("section", "card") {
        h("div", "ch") { h("h3") { t("Coming up") } }
        if (upcoming.isNotEmpty()) for (m in upcoming) h("div", "mrow wrap-sm") {
            val live = !m.isNull("startedAt"); val at = iso(m.str("startsAt"))
            h("div", "when" + if (live) " live" else "") {
                if (live) { h("b") { t("\u25cf") }; h("small") { t("Live") } }
                else if (at != null) { h("b") { t(Intl.date(at, "d")) }; h("small") { t(Intl.date(at, "MMM")) } }
                else { h("b") { t("\u2013") }; h("small") { t("Any") } }
            }
            h("div", "t") {
                h("b") { t(m.optString("title")) }
                h("span") {
                    t((if (live) "Happening now" else if (at != null) fmt(at) else "Ready when you are") +
                        (if (m.optDouble("price", 0.0) > 0) " \u00b7 ${naira(m.optDouble("price"))} ticket" else "") +
                        (if (m.optBoolean("membersOnly")) " \u00b7 members only" else "") + (if (m.optBoolean("listed")) " \u00b7 on Community" else "") +
                        (if (m.has("form") && !m.isNull("form") && m.opt("form") != false) " \u00b7 asks for details" else ""))
                }
            }
            // phone app: Start, share, and ⋯ (every other action is in the ⋯ menu, nothing left out)
            h("div", "acts one") {
                h("a", "btn go sm", click = { a.start(m) }) { t(if (live) "Join" else "Start") }
                h("button", "btn sm ibtn", attrs = mapOf("aria-label" to "Share"), click = { a.share(m) }) { i("app.share") }
                h("button", "btn sm ibtn", attrs = mapOf("aria-label" to "More"), click = { a.more(m) }) { i("app.more") }
            }
        } else empty("cal", "No meetings yet", "Start one now, or schedule one and share the invite.")
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t(if (notes) "Your meetings" else "Ended") } }
        if (past.isNotEmpty()) for (m in past.take(if (notes) 40 else 12)) h("div", "mrow wrap-sm") {
            val ended = iso(m.str("endedAt"))
            h("div", "when") { if (ended != null) { h("b") { t(Intl.date(ended, "d")) }; h("small") { t(Intl.date(ended, "MMM")) } } }
            h("div", "t") {
                h("b") { t(m.optString("title")) }
                val joins = m.optInt("joins")
                h("span") { t((if (ended != null) "Ended " + fmt(ended) else "") + if (joins > 0) ", $joins join${if (joins == 1) "" else "s"}" else "") }
            }
            h("div", "acts") {
                if (m.optString("code") in local) h("button", "btn sm go", click = { a.notes(m, true) }) { t("Make AI notes") }
                if (!m.isNull("notesAt") && m.has("notesAt")) h("button", "btn sm", click = { a.notes(m, false) }) { t("Notes") }
                if (m.has("form") && !m.isNull("form") && m.opt("form") != false) h("button", "btn sm", click = { a.attendance(m) }) { t("Attendance") }
                h("button", "btn sm quiet", attrs = if (busy) mapOf("disabled" to "") else emptyMap(), click = { if (!busy) a.delete(m) }) { t("Delete") }
            }
        } else empty("spark", "Nothing here yet", "Ended meetings, their AI notes and attendance lists show here.")
        val more = ctx.morePast
        if (more > 0) h("p", "dim") { t("$more older meeting${if (more == 1) "" else "s"} and ${if (more == 1) "its transcript" else "their transcripts"} are kept for you. Pro shows them all.") }
    }
    ctx.moreFor?.let { m -> moreSheet(m, a, locked, busy) }
    val mk = ctx.mark; val ma = ctx.markA
    if (mk != null && ma != null) markSheet(mk, locked, ma)
    val sc = ctx.sched; val sa = ctx.schedA
    if (sc != null && sa != null) scheduleSheet(sc, ctx, sa)
    val ns = ctx.notes; val na = ctx.notesA
    if (ns != null && na != null) notesPanel(ns, na)
    val at = ctx.att; val aa = ctx.attA
    if (at != null && aa != null) attendance(at, aa)
}

/** MeetingsPage.jsx Memory: search what was said and decided across the meetings' AI notes (Pro). */
class MemoryState {
    var text by androidx.compose.runtime.mutableStateOf("")
    var res by androidx.compose.runtime.mutableStateOf<List<JSONObject>?>(null)
    var busy by androidx.compose.runtime.mutableStateOf(false)
    var err by androidx.compose.runtime.mutableStateOf("")
}
fun E.memory(h0: JSONObject?, s: MemoryState, go: () -> Unit, open: (JSONObject) -> Unit) = h("section", "card") {
    val locked = lockedFor(h0)
    h("div", "ch") { h("h3") { t("Meeting memory "); if (locked) h("b", "probadge") { t("PRO") } } }
    h("p", "dim", style = mapOf("margin-top" to "0")) { t("Search everything said and decided in your meetings that have AI notes: a name, a price, a promise, a date.") }
    h("form", "memsearch", attrs = mapOf("role" to "search")) {
        h("input", "in", attrs = mapOf("type" to "search", "placeholder" to "Search your meetings, like \u201cdeadline\u201d or \u201cTola\u201d")).field =
            com.olexweb.meet.app.look.Field(s.text, "text", { v -> s.text = v.take(100); if (v.isEmpty()) s.res = null }, go, "memory")
        val off = s.busy || s.text.trim().length < 2
        h("button", "btn go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = { if (!off) go() }) { t(if (s.busy) "Searching\u2026" else "Search") }
    }
    if (s.err.isNotEmpty()) h("p", "dim", attrs = mapOf("role" to "alert")) { t(s.err) }
    s.res?.let { res ->
        if (res.isNotEmpty()) h("ul", "memres") {
            for (r in res) h("li") {
                h("button", attrs = mapOf("type" to "button"), click = { open(r) }) {
                    h("b") { t(r.optString("title")) }
                    val hit = r.optJSONObject("hit") ?: JSONObject()
                    h("small", "dim") { t((iso(r.str("at"))?.let { Intl.date(it, "dMMMy") } ?: "") + " \u00b7 " + hit.optString("label")) }
                    h("span") {
                        val txt = hit.optString("text"); val q = s.text.trim(); val i0 = txt.lowercase().indexOf(q.lowercase())
                        if (i0 < 0 || q.isEmpty()) t(txt) else { t(txt.substring(0, i0)); h("mark") { t(txt.substring(i0, i0 + q.length)) }; t(txt.substring(i0 + q.length)) }
                    }
                }
            }
        } else h("p", "dim") { t("Nothing found for \u201c${s.text.trim()}\u201d. Only meetings with AI notes can be searched.") }
    }
}

/** The ⋯ menu of a meeting (phone app only): every action the website shows as buttons, as rows of a bottom sheet. */
internal fun E.moreSheet(m: JSONObject, a: MeetingActions, locked: Boolean, busy: Boolean) {
    val live = !m.isNull("startedAt"); val at = iso(m.str("startsAt"))
    fun pick(go: () -> Unit) = { a.more(null); go() }
    h("div", "msheet-bg", click = { a.more(null) }) {}
    h("div", "msheet", attrs = mapOf("role" to "dialog", "aria-label" to m.optString("title"))) {
        h("div", "grab") {}
        h("h4") { t(m.optString("title")) }
        h("small") { t(if (live) "Happening now" else if (at != null) fmt(at) else "Ready when you are") }
        h("button", click = pick { a.copy(m) }) { i("link"); t(if (at != null) "Copy invite" else "Copy link") }
        h("button", click = pick { a.whatsapp(m) }) { i("app.wa"); t("Share on WhatsApp") }
        h("button", click = pick { a.watermark(m) }) { i("app.image"); t("Watermark" + if (locked) " \u00b7 Pro" else "") }
        if (at != null) h("button", click = pick { a.flyer(m) }) { i("app.image"); t("Flyer") }
        if (!live) h("button", click = pick { a.schedule(m) }) { i("cal"); t(if (at != null) "Change time or details" else "Schedule") }
        h("hr") {}
        val off = if (busy) mapOf("disabled" to "") else emptyMap()
        h("button", "red", attrs = off, click = if (busy) null else pick { a.end(m) }) { i("app.stop"); t("End meeting") }
        if (!live) h("button", "red", attrs = off, click = if (busy) null else pick { a.delete(m) }) { i("app.trash"); t("Delete meeting") }
    }
}
