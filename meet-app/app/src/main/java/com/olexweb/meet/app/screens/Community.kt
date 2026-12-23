package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONObject
import java.util.Date

/** CommunityPage.jsx: the search and filters, what came back, and whether it is still loading. */
class CommunityState {
    var q by mutableStateOf(""); var whenK by mutableStateOf(""); var price by mutableStateOf(""); var topic by mutableStateOf("")
    var d by mutableStateOf<JSONObject?>(null)
    var err by mutableStateOf("")
    var busy by mutableStateOf(true)
    val path get() = "/api/meet/community?find=1&" + listOf("q" to q, "when" to whenK, "price" to price, "topic" to topic).filter { it.second.isNotEmpty() }.joinToString("&") { it.first + "=" + android.net.Uri.encode(it.second) }
}

/** What the Community page can ask the app to do. */
class CommunityActions(
    val join: (JSONObject) -> Unit = {},                         // Enter now / Register / Join
    val open: (String) -> Unit = {},                             // calendars, host pages
    val invite: (String) -> Unit = {},                           // WhatsApp, with the website's words
    val pick: (String, List<String>, Int, (Int) -> Unit) -> Unit = { _, _, _, _ -> },
)

private val WHENS = listOf("" to "Any time", "live" to "Live now", "today" to "Today", "week" to "This week")
private val PRICES = listOf("" to "Free or paid", "free" to "Free", "paid" to "Paid")

/** waInvite.js waText(): the message changes with the meeting. */
internal fun waCommunity(title: String, link: String, whenTxt: String, live: Boolean, reg: Boolean, future: Boolean): String {
    val t = title.ifEmpty { "Meeting" }.take(120)
    return if (live) "\ud83d\udd34 *We\u2019ve started:* $t\n\n\ud83d\udc49 *ENTER NOW:* $link"
    else if (future && reg) "\ud83d\udcc5 *$t*\n$whenTxt\n\n\ud83d\udc49 *REGISTER NOW:* $link"
    else if (future) "\ud83d\udcc5 *$t*\n$whenTxt\n\n\ud83d\udc49 *JOIN HERE* when it starts: $link"
    else "\ud83d\udcde *$t*\n\n\ud83d\udc49 *JOIN NOW:* $link"
}

private fun z(d: Date) = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(d)
private fun google(m: JSONObject, at: Date): String {
    val end = Date(at.time + m.optLong("minutes") * 60_000)
    return "https://calendar.google.com/calendar/render?" + listOf("action" to "TEMPLATE", "text" to m.optString("title"), "dates" to "${z(at)}/${z(end)}", "details" to "Join: " + m.optString("link"), "location" to m.optString("link"))
        .joinToString("&") { it.first + "=" + java.net.URLEncoder.encode(it.second, "UTF-8") }
}

fun E.community(ctx: Ctx, s: CommunityState, a: CommunityActions) = h("div", "wrap") {
    val d = s.d; val filtered = s.q.isNotEmpty() || s.whenK.isNotEmpty() || s.price.isNotEmpty() || s.topic.isNotEmpty()
    val meetings = d?.optJSONArray("meetings").objs(); val people = d?.optJSONArray("people").objs(); val top = d?.optJSONArray("top").objs()
    h("div", "pghead") {
        h("div") { h("h1") { t("Community") }; h("p", "dim") { t("Public meetings hosts chose to share. Find one by title, host or topic, then join or register.") } }
        h("button", "btn go", click = { ctx.nav("meetings") }) { i("plus"); t("List yours") }
    }
    h("section", "card stack") {
        h("label", "search", style = mapOf("max-width" to "none")) {
            i("search")
            h("input", attrs = mapOf("placeholder" to "Search meetings or hosts", "aria-label" to "Search meetings or hosts"),
                style = mapOf("flex" to "1", "min-width" to "0", "border" to "0", "background" to "none", "outline" to "none", "color" to "var(--fg)", "font" to "inherit")).field =
                Field(s.q, "text", { s.q = it.take(60) }, null, "comsearch")
        }
        h("div", "seg", attrs = mapOf("role" to "group", "aria-label" to "When")) { for ((k, l) in WHENS) h("button", attrs = mapOf("type" to "button", "aria-pressed" to "${s.whenK == k}"), click = { s.whenK = k }) { t(l) } }
        h("div", style = mapOf("display" to "flex", "gap" to "8px", "flex-wrap" to "wrap")) {
            h("div", "seg", attrs = mapOf("role" to "group", "aria-label" to "Price")) { for ((k, l) in PRICES) h("button", attrs = mapOf("type" to "button", "aria-pressed" to "${s.price == k}"), click = { s.price = k }) { t(l) } }
            val topics = listOf("All topics") + (d?.optJSONArray("topics")?.let { ar -> (0 until ar.length()).map { ar.optString(it) } } ?: emptyList())
            h("select", "in", attrs = mapOf("value" to s.topic.ifEmpty { "All topics" }, "aria-label" to "Topic"),
                style = mapOf("width" to "auto", "min-width" to "170px", "flex" to "1 1 170px", "max-width" to "260px"),
                click = { a.pick("Topic", topics, topics.indexOf(s.topic.ifEmpty { "All topics" })) { s.topic = if (it == 0) "" else topics[it] } })
        }
    }
    if (s.err.isNotEmpty()) h("p", "dim", attrs = mapOf("role" to "alert")) { t(s.err) }
    h("section", "card") {
        h("div", "ch") { h("h3") { t(if (filtered) "Meetings" + (if (d != null) " (${meetings.size})" else "") else "Live and coming up") }; if (s.busy) h("small", "dim") { t("Loading\u2026") } }
        if (meetings.isNotEmpty()) for (m in meetings) {
            val at = iso(m.optString("startsAt").takeIf { it.isNotEmpty() && it != "null" }); val live = m.optBoolean("live"); val reg = m.optBoolean("reg")
            h("div", "mrow wrap-sm") {
                h("div", if (live) "when live" else "when") {
                    if (live) { h("b") { t("\u25cf") }; h("small") { t("Live") } }
                    else if (at != null) { h("b") { t(Intl.date(at, "d")) }; h("small") { t(Intl.date(at, "MMM")) } }
                    else { h("b") { t("\u2013") }; h("small") { t("Open") } }
                }
                val host = m.optJSONObject("host")?.optString("name") ?: ""; val topic = m.optString("topic").takeIf { it.isNotEmpty() && it != "null" }
                val price = m.optDouble("price", 0.0).takeIf { !it.isNaN() && it > 0 }
                h("div", "t") { h("b") { t(m.optString("title")) }; h("span") { t((if (live) "Happening now" else if (at != null) fmt(at) else "Open now") + " \u00b7 " + host + (if (topic != null) " \u00b7 $topic" else "") + " \u00b7 " + (if (price != null) naira(price) else "Free")) } }
                h("div", "acts") {
                    h("a", "btn sm go", click = { a.join(m) }) { t(if (live) "Enter now" else if (reg) "Register" else "Join") }
                    if (!live && at != null) {
                        h("a", "btn sm", click = { a.open(google(m, at)) }) { t("Google Calendar") }
                        h("a", "btn sm", click = { a.open("/api/meet?calendar=1&code=" + m.optString("code")) }) { t("Apple or Outlook") }
                    }
                    h("button", "btn sm", click = { a.invite(waCommunity(m.optString("title"), m.optString("link"), if (at != null) fmt(at) else "", live, reg, !live && at != null)) }) { t("Invite") }
                }
            }
        } else if (d != null) empty("search", if (filtered) "Nothing matches yet" else "No public meetings right now", if (filtered) "Try another search or filter." else "When you schedule a meeting, tick List publicly on Community and it shows here.")
    }
    if (top.isNotEmpty()) h("section", "card") {
        h("div", "ch") { h("h3") { t("Top hosts this month") }; h("a", click = { ctx.nav("leaders") }) { t("Leaderboard") } }
        top.forEachIndexed { i, x ->
            h("a", "mrow", click = { a.open("/meet/h/" + x.optString("handle")) }) {
                h("span", "when", style = mapOf("width" to "40px")) { h("b", style = mapOf("font-size" to "17px")) { t("${i + 1}") } }
                avatar(x.str("name"), x.str("picture"), 36, ctx = ctx)
                h("span", "t") { h("b") { t(x.optString("name")) }; h("span") { t("${jsNum(x.opt("value"))} h hosted") } }
            }
        }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t(if (s.q.isNotEmpty()) "People" + (if (d != null) " (${people.size})" else "") else "People") } }
        if (people.isNotEmpty()) for (p in people) h("a", "mrow", click = { a.open("/meet/h/" + p.optString("handle")) }) {
            avatar(p.str("name"), p.str("picture"), 40, ctx = ctx)
            val up = p.optInt("upcoming")
            h("span", "t") { h("b") { t(p.optString("name")) }; h("span") { t((p.str("bio")?.takeIf { it.isNotEmpty() } ?: "@" + p.optString("handle")) + (if (up > 0) " \u00b7 $up public meeting${if (up == 1) "" else "s"}" else "")) } }
        } else if (d != null) empty("user", if (s.q.isNotEmpty()) "Nobody matches that" else "No public profiles yet", "Turn on your public profile in My profile to appear here.")
    }
    h("p", "dim sm") { t("Only meetings and profiles their owners chose to make public appear here. There\u2019s no messaging: join, register or share.") }
}
