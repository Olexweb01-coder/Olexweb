package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import com.olexweb.meet.app.look.h
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/**
 * The Meet home for visitors (components/meet/app/Landing.jsx inside site/Site.jsx), element by element: what Meet is,
 * join with a code (never needs an account), the main features, who it is for, prices, earning, and sign in. Sign in
 * and Start free open the same sign-in window over it, like the website.
 */
class Visitor {
    var sheet by mutableStateOf(false)
    var code by mutableStateOf("")
    var find by mutableStateOf("")
    var toast by mutableStateOf("")
    var toastAt by mutableStateOf(0L)
    var tab by mutableStateOf("school")
    var drawer by mutableStateOf(false)
    var sticky by mutableStateOf(false)
    var price by mutableStateOf("5000")
    var sell by mutableStateOf("ticket")
    /** pricingShown(): {on, prices: {meeting, month, year}}, read from the website's own home page */
    var pricing by mutableStateOf<JSONObject?>(null)
    /** spotlight().winners: hosts of the month (name, label, handle) */
    var winners by mutableStateOf<List<JSONObject>>(emptyList())
}

class VisitorActions(
    val signIn: () -> Unit,
    val join: (String) -> Unit,
    /** a website page (features, pricing, help…): opened in the phone's browser */
    val page: (String) -> Unit,
    val pickSell: () -> Unit,
)

private val PANELS = listOf(
    listOf("school", "Schools and teachers", "cert", "Classes that feel like a classroom", "Teach live, take attendance automatically and hand out certificates.", listOf("Attendance and sign-up details, collected for you", "Polls, quizzes and Q&A", "Breakout rooms for group work", "Certificates with a code anyone can check")),
    listOf("church", "Churches", "users", "Fellowship from anywhere", "Bible study, prayer meetings and services that work on any phone.", listOf("Audio meetings that are light on data", "Only the people you allow can speak", "Free MP3 recordings to share after", "Members-only meetings for your community")),
    listOf("coach", "Coaches and mentors", "star", "Coaching that pays", "Book one-on-one sessions, sell course bundles and grow a paying community.", listOf("Your own booking page with your hours", "Course bundles with early-bird prices", "Monthly memberships", "Get found in Find a mentor")),
    listOf("team", "Teams", "rocket", "Teams that move faster", "Stand-ups, reviews and interviews without the friction.", listOf("Your own room link that never changes", "AI notes with decisions and next steps", "Screen sharing and encryption", "No time limit, ever")),
)
private val WHO = listOf("Classes", "Bible study", "Coaching", "Team stand-ups", "Webinars", "Mentorship", "Communities", "Interviews")
private val NAV = listOf("/features" to "Features", "/for" to "For you", "/earn" to "Earn", "/pricing" to "Pricing", "/mentors" to "Find a mentor", "/community" to "Community")
val SELL = listOf("ticket" to "A ticket, session, bundle or certificate", "membership" to "A monthly membership", "directory" to "A session booked from Find a mentor")
private val CODE = Regex("[a-hj-km-np-z]{3}-[a-hj-km-np-z]{4}-[a-hj-km-np-z]{3}")

/** SiteMotion.jsx siteKeep(): the same maths as lib/meet/money.js, in kobo */
internal fun siteKeep(naira: Long, kind: String): Triple<Long, Long, Long> {
    val pct = when (kind) { "membership" -> 7; "directory" -> 10; else -> 5 }
    val p = naira * 100; val o = Math.floorDiv(p * pct, 100L); val s = minOf(Math.floorDiv(p * 150 + 9999, 10000L) + (if (p >= 250000) 10000 else 0), 200000L)
    return Triple(p, o + s, p - o - s)
}
/** SiteMotion.jsx N(): kobo as naira, with kobo only when there are some */
internal fun siteNaira(k: Long): String { val whole = String.format(java.util.Locale.US, "%,d", k / 100); return "\u20a6" + whole + (if (k % 100 != 0L) "." + String.format("%02d", k % 100).trimEnd('0').padEnd(2, '0') else "") }

private fun E.a(cls: String, go: () -> Unit, body: E.() -> Unit) = h("a", cls, click = go, body = body)
private fun E.ico(n: String, cls: String = "ico") = i(n, cls)
private fun E.section(alt: Boolean = false, tight: Boolean = false, body: E.() -> Unit) =
    h("section", "sec", style = (if (alt) mapOf("background" to "var(--bg2)", "border-block" to "1px solid var(--line)") else emptyMap()) + (if (tight) mapOf("padding-top" to "0") else emptyMap())) { h("div", "wrap", body = body) }
private fun E.head(eyebrow: String?, title: String, text: String? = null, center: Boolean = false) = h("div", "sh rv" + (if (center) " center" else "") + " in") {
    if (eyebrow != null) h("span", "eyebrow") { t(eyebrow) }; h("h2") { t(title) }; if (text != null) h("p") { t(text) } }
private fun E.check(x: String) = h("li") { ico("check", "ico sm"); h("span") { t(x) } }

/** Bits.jsx Stage: a live-looking meeting */
private fun E.stage() = h("div", style = mapOf("position" to "relative")) {
    h("div", "stage", attrs = mapOf("aria-hidden" to "true")) {
        h("div", "sbar") { h("span", "rec") { h("i"); t("REC") }; h("b", style = mapOf("color" to "var(--fg)")) { t("Design class \u00b7 week 3") }; h("span", "sp"); h("span") { t("32 here") } }
        h("div", "tiles") {
            h("div", "tl big talk") { h("div", "av", style = mapOf("background" to "#8fe36a")) { t("A") }; h("span", "nm") { t("Ada \u00b7 host") }; h("span", "bars") { for (i in 0..2) draw("i", "", mapOf("height" to "14px"), same = "eq$i") { m -> EqBar(i * 150L, m) } } }
            h("div", "tl") { h("div", "av", style = mapOf("background" to "#e9c46a")) { t("T") }; h("span", "nm") { t("Tobi") } }
            h("div", "tl") { h("div", "av", style = mapOf("background" to "#c9f2a8")) { t("K") }; h("span", "nm") { t("Kemi") }; h("span", "hand") { ico("star") } }
        }
        h("div", "ctrl") { h("span") { ico("mic") }; h("span") { ico("video") }; h("span") { ico("chat") }; h("span", "end") }
        h("span", "react") { ico("star") }; h("span", "react r2") { ico("spark") }; h("span", "react r3") { ico("check") }
    }
    h("div", "chip c1", attrs = mapOf("aria-hidden" to "true")) { h("span", "ni bg-b") { ico("spark") }; h("span") { h("b") { t("AI notes ready") }; h("small") { t("Summary and 4 next steps") } } }
    h("div", "chip c2", attrs = mapOf("aria-hidden" to "true")) { h("span", "ni bg-y") { ico("trophy") }; h("span") { h("b") { t("Level up! Level 5") }; h("small") { t("Host") } } }
    h("div", "chip c3", attrs = mapOf("aria-hidden" to "true")) { h("span", "ni bg-g") { ico("coin") }; h("span") { h("b") { t("Ticket sold") }; h("small") { t("Paid to your bank weekly") } } }
}

/** Bits.jsx Calc: "what you keep" */
private fun E.calc(v: Visitor, a: VisitorActions) = h("div", "calc", attrs = mapOf("data-calc" to "")) {
    val n = v.price.trim().toDoubleOrNull()?.let { Math.round(it).coerceAtLeast(0) } ?: 0L
    val r = if (n >= 100) siteKeep(n, v.sell) else null
    h("label") { t("Your price (\u20a6)"); h("input", attrs = mapOf("type" to "number")).field = Field(v.price, "number", { v.price = it }, null, "calc-price") }
    h("label") { t("What you sell"); h("select", attrs = mapOf("value" to (SELL.firstOrNull { it.first == v.sell }?.second ?: ""), "type" to "select", "options" to SELL.joinToString("\n") { it.second }, "data-focus" to "calc-sell"), click = a.pickSell) }
    h("div", "barsplit", attrs = mapOf("aria-hidden" to "true")) {
        h("i", "bh", style = mapOf("background" to "var(--g)") + (if (r != null) mapOf("width" to "${r.third * 100.0 / r.first}%") else emptyMap()))
        h("i", "bf", style = mapOf("background" to "var(--gold)") + (if (r != null) mapOf("width" to "${r.second * 100.0 / r.first}%") else emptyMap()))
    }
    h("div", "split") {
        h("div") { h("span") { t("Price") }; h("b", "vt") { if (r != null) t(siteNaira(r.first)) } }
        h("div") { h("span") { t("All fees (payment and platform)") }; h("b", "vf") { if (r != null) t("\u2212 " + siteNaira(r.second)) } }
        h("div", "t") { h("span") { t("You keep") }; h("b", "vh") { t(if (r != null) siteNaira(r.third) else "From \u20a6100") } }
    }
    h("small", style = mapOf("color" to "var(--faint)")) { t("Exact, to the kobo. "); h("a", style = mapOf("text-decoration" to "underline"), click = { a.page("/meet/legal/earnings") }) { t("How fees work") } }
}

/** Plans.jsx PlanCards */
private fun E.plans(p: JSONObject, go: () -> Unit) = h("div", "plans three") {
    val month = p.optDouble("month", 0.0); val year = p.optDouble("year", 0.0); val meeting = p.optDouble("meeting", 0.0)
    val save = if (month > 0 && year > 0) month * 12 - year else 0.0
    h("div", "plan rv in") { h("b", style = mapOf("font-size" to "20px")) { t("Free") }; h("div", "price") { t("\u20a60"); h("small") { t(" forever") } }
        h("ul") { listOf("No time limit", "Up to 100 people", "Audio meetings, up to 5 cameras, screen sharing", "MP3 recordings and AI notes", "Q&A, raise hand, reactions", "Sell tickets, invite and earn").forEach { x -> h("li") { t(x) } } }
        a("btn", go) { t("Start free") } }
    h("div", "plan one rv d1 in") { h("b", style = mapOf("font-size" to "20px")) { t("Pro for one meeting") }; h("div", "price") { t(if (meeting > 0) naira(meeting) else "\u2013"); h("small") { t(" one time") } }
        h("small", style = mapOf("color" to "var(--dim)", "margin-top" to "-8px")) { t("Pay once for a single meeting. No subscription.") }
        h("ul") { listOf("Everything in Free", "A video meeting, everyone on camera", "Polls, quizzes, breakout rooms", "Video recording of that meeting", "Certificates for your guests").forEach { x -> h("li") { t(x) } } }
        a("btn go", go) { t("Choose one meeting") } }
    h("div", "plan pro rv d2 in") { h("b", style = mapOf("font-size" to "20px")) { t("Pro") }; h("div", "price") { t(if (month > 0) naira(month) else "\u2013"); h("small") { t(" / month") } }
        if (year > 0) h("small", style = mapOf("color" to "var(--dim)", "margin-top" to "-8px")) { t("or ${naira(year)} a year" + if (save > 0) ", saving ${naira(save)}" else "") }
        h("ul") { listOf("Everything in Free", "Video meetings, everyone on camera", "Polls, quizzes, breakout rooms", "Video recording", "All past meetings and transcripts", "Course bundles and paid sessions", "Listed in Find a mentor", "Memberships and paid certificates").forEach { x -> h("li") { t(x) } } }
        a("btn go", go) { t("Go Pro") } }
}

/** GetApp.jsx (the home page's "flip" version) */
private fun E.getApp(a: VisitorActions) = h("div", "frow flip") {
    h("div", "rv in") {
        h("span", "tag") { t("The app") }
        h("h3", style = mapOf("margin-top" to "14px")) { t("Olexweb Meet, now an app you can install") }
        h("p") { t("Free, and made for phones: the Android app keeps your meeting going when life happens on your phone.") }
        h("ul", "checks") { listOf("Calls keep going with the screen off or in other apps", "Voices on the loudspeaker or your Bluetooth headset", "Back no longer ends your call", "Recordings and files saved to your Downloads", "Meeting links open in the app").forEach { check(it) } }
        h("div", "cta") {
            a("btn go", { a.page("/download") }) { h("svg", "ico", style = mapOf("stroke-width" to "2")).icon = "<path d=\"M12 4v11M7 10l5 5 5-5M5 20h14\"/>"; t("Download for Android") }
            a("btn", { a.page("/download") }) { t("iPhone and computers") }
        }
    }
    h("div", "vis rv d1 in") { draw("img", "", mapOf("width" to "100%", "height" to "auto", "aspect-ratio" to "1200/760", "border-radius" to "24px", "display" to "block"), same = "get-app") { m -> Picture("/meet/get-app.webp", 24f, m) } }
}

private fun E.brand(go: () -> Unit, full: String?) = a("brand", go) { draw("img", "", mapOf("width" to "34px", "height" to "34px"), same = "logo") { m -> Logo(m) }; if (full != null) h("span", full) { t("Olexweb\u00a0") }; h("b") { t("Meet") } }

/** Site.jsx: top menu (a drawer on phones), the page, footer, and the sign-up button that follows you on phones */
fun visitorScreen(v: Visitor, s: SignIn, sa: SignActions, a: VisitorActions): E = h("div", "ms") {
    val start = a.signIn
    // SiteNav
    h("nav", "top", attrs = mapOf("aria-label" to "Main")) { h("div", "wrap") {
        brand({}, "full")
        h("div", "links") { NAV.forEach { (p, l) -> a("", { a.page(p) }) { t(l) } } }
        h("span", "sp")
        h("div", "navr") { a("btn si", start) { t("Sign in") }; a("btn go", start) { t("Start free") }
            h("button", "mbtn", attrs = mapOf("type" to "button", "aria-label" to "Open the menu", "data-open-drawer" to ""), click = { v.drawer = true }) { ico("menu") } }
    } }
    h("div", "drawer" + if (v.drawer) " on" else "", attrs = mapOf("data-drawer" to "", "role" to "dialog", "aria-modal" to "true", "aria-label" to "Menu"), click = { v.drawer = false }) { h("div", click = {}) {
        h("div", "dhead") { brand({ v.drawer = false }, null); h("button", "mbtn", attrs = mapOf("type" to "button", "aria-label" to "Close the menu", "data-close-drawer" to ""), click = { v.drawer = false }) { t("\u2715") } }
        a("", { v.drawer = false }) { t("Home") }
        NAV.forEach { (p, l) -> a("", { v.drawer = false; a.page(p) }) { t(l) } }
        listOf("/download" to "Get the app", "/reviews" to "Reviews", "/help" to "Help", "/about" to "About").forEach { (p, l) -> a("", { v.drawer = false; a.page(p) }) { t(l) } }
        a("", { v.drawer = false; start() }) { t("Sign in") }
        h("a", "btn go", style = mapOf("margin-top" to "10px"), click = { v.drawer = false; start() }) { t("Start free") }
    } }
    h("main", attrs = mapOf("id" to "main")) {
        h("header", "hero") {
            h("div", "glow", style = mapOf("width" to "520px", "height" to "520px", "background" to "#2f7d3a", "right" to "-140px", "top" to "-120px"))
            h("div", "glow", style = mapOf("width" to "380px", "height" to "380px", "background" to "#8fe36a", "left" to "-180px", "top" to "320px", "opacity" to "0.16"))
            h("div", "wrap hgrid") {
                h("div") {
                    h("span", "pill") { h("i"); t("Free \u00b7 no time limit \u00b7 built for mobile data") }
                    h("h1") {
                        listOf("Meet,", "teach", "and").forEachIndexed { i, w -> h("span") { h("span", "w1", style = mapOf("animation-delay" to listOf("0.05s", "0.15s", "0.25s")[i])) { t(w) }; t(" ") } }
                        h("span", "w1 grad", style = mapOf("animation-delay" to ".38s")) { t("grow.") }
                    }
                    h("p", "lede") { t("Voice-first meetings for classes, churches, coaches and teams, with up to 5 cameras free and full video meetings on Pro. Guests join with one tap, no app and no account. Free recordings, AI notes, and ways to get paid for what you teach.") }
                    h("div", "cta") {
                        a("btn go", start) { t("Start a free meeting"); ico("arrow") }
                        val join = { val found = CODE.find(v.code)?.value; if (found != null) a.join(found) else { v.toast = "That isn\u2019t a meeting code. It looks like abc-defg-hij."; v.toastAt = System.currentTimeMillis() } }
                        h("form", "join") { ico("link"); h("input", attrs = mapOf("placeholder" to "Have a code? Join here", "aria-label" to "Meeting code or link")).field = Field(v.code, "text", { v.code = it }, join, "land-code")
                            h("button", "btn", style = mapOf("min-height" to "38px", "padding" to "6px 14px"), click = join) { t("Join") } }
                        val find = { a.page("/community?q=" + java.net.URLEncoder.encode(v.find, "UTF-8")) }
                        h("form", "join", attrs = mapOf("role" to "search")) { ico("search"); h("input", attrs = mapOf("name" to "q", "placeholder" to "Find a public meeting", "aria-label" to "Find a public meeting or host")).field = Field(v.find, "text", { v.find = it.take(60) }, find, "land-find")
                            h("button", "btn", style = mapOf("min-height" to "38px", "padding" to "6px 14px"), click = find) { t("Search") } }
                    }
                    // AppButton.jsx shows nothing inside the app
                    h("div", "trust") { listOf("No account to join", "Encrypted", "Up to 100 people free").forEach { x -> h("span") { ico("check"); t(x) } } }
                }
                stage()
            }
        }
        h("div", "mq", attrs = mapOf("aria-hidden" to "true")) { h("div") { (WHO + WHO).forEach { w -> h("span") { t(w) } } } }

        section { h("div", "facts") {
            h("div", "fact rv in") { h("span", "num", attrs = mapOf("data-count" to "100")) { t("100") }; h("span") { t("people in a free meeting") } }
            h("div", "fact rv d1 in") { h("span", "num") { t("No limit") }; h("span") { t("on how long you meet") } }
            h("div", "fact rv d2 in") { h("span", "num") { t("1 tap") }; h("span") { t("for guests: no app, no account") } }
            h("div", "fact rv d3 in") { h("span", "num") { t("Weekly") }; h("span") { t("payouts to your bank when you sell") } }
        } }

        section(tight = true) {
            head("Features", "Everything a real meeting needs. Nothing it doesn\u2019t.", "Built for phones and everyday networks, so it keeps going when the signal doesn\u2019t.")
            h("div", "bento") {
                h("div", "bx s4 rv in") { h("div") { h("h3") { t("AI notes, written for you") }; h("p") { t("Olex AI turns your meeting into a summary, decisions and next steps.") } }
                    h("div", "notes") {
                        h("div") { ico("spark", "ico sm"); h("span") { h("b") { t("Summary:") }; t(" The launch moves to March.") } }
                        h("div") { ico("check", "ico sm"); h("span") { h("b") { t("Decision:") }; t(" Kemi leads the design review.") } }
                        h("div") { ico("arrow", "ico sm"); h("span") { h("b") { t("Next:") }; t(" Tobi sends the budget by Friday.") } } } }
                h("div", "bx s2 lime rv d1 in") { h("div") { h("h3") { t("Data saver") }; h("p") { t("Hear everyone and see shared screens without the cost of cameras. Voice always comes first.") } }
                    h("div", "signal") { listOf(20, 35, 55, 80, 100).forEach { n -> h("i", style = mapOf("--h" to "$n%")) } } }
                h("div", "bx s2 rv in") { h("div") { h("h3") { t("Polls and Q&A") }; h("p") { t("Ask the room. See answers live.") } }
                    h("div", "poll") { listOf(Triple("68%", "Morning", "68%"), Triple("22%", "Evening", "22%"), Triple("10%", "Weekend", "10%")).forEach { (w, l, n) -> h("div", style = mapOf("--w" to w)) { h("i"); h("span") { t(l) }; h("span", "num") { t(n) } } } } }
                h("div", "bx s2 rv d1 in") { h("div") { h("h3") { t("Breakout rooms") }; h("p") { t("Split into groups, bring everyone back with one tap.") } }
                    h("div", "rooms") { listOf("A", "B", "C").forEach { x -> h("span") { t(x) } } } }
                h("div", "bx s2 gold rv d2 in") { h("div") { h("h3") { t("End-to-end encrypted") }; h("p") { t("Turn it on and only the people in the meeting can see and hear it.") } }
                    h("div", "lock") { ico("lock") } }
            }
            h("div", "cta rv in", style = mapOf("justify-content" to "center")) { a("btn", { a.page("/features") }) { t("See every feature"); ico("arrow") } }
        }

        section(alt = true) {
            head("Made for you", "Whoever you gather, Meet fits.")
            h("div", "rv in") {
                h("div", "tabs", attrs = mapOf("data-tabs" to "", "role" to "tablist", "aria-label" to "Who it is for")) {
                    PANELS.forEach { p -> val k = p[0] as String
                        h("button", if (v.tab == k) "on" else "", attrs = mapOf("type" to "button", "role" to "tab", "data-tab" to k, "aria-selected" to (v.tab == k).toString()), click = { v.tab = k }) { t(p[1] as String) } }
                }
                PANELS.forEach { p -> val k = p[0] as String
                    @Suppress("UNCHECKED_CAST") val list = p[5] as List<String>
                    h("div", "panel", attrs = mapOf("data-panel" to k, "role" to "tabpanel") + (if (v.tab != k) mapOf("hidden" to "") else emptyMap())) {
                        h("div") { h("h3") { t(p[3] as String) }; h("p", style = mapOf("color" to "var(--dim)", "font-size" to "17px", "margin" to "10px 0 0")) { t(p[4] as String) }
                            h("ul") { list.forEach { x -> h("li") { t(x) } } }
                            h("div", "cta") { a("btn go", start) { t("Start free") }; a("btn", { a.page("/for#$k") }) { t("Learn more") } } }
                        h("div", "art") { ico(p[2] as String) }
                    }
                }
            }
        }

        v.pricing?.takeIf { it.optBoolean("on") }?.let { pr -> section(alt = true) {
            head("Pricing", "Free for real. Pro when you need it.", "Pick what fits: free forever, Pro for just one meeting, or Pro every month.", center = true)
            plans(pr.optJSONObject("prices") ?: JSONObject(), start)
            h("p", "rv in", style = mapOf("text-align" to "center", "margin-top" to "18px")) { h("a", style = mapOf("text-decoration" to "underline", "color" to "var(--dim)"), click = { a.page("/pricing") }) { t("Compare everything in each plan") } }
        } }

        section { h("div", "earnband rv in") {
            h("div") { h("span", "eyebrow", style = mapOf("color" to "var(--gold)")) { t("Earn") }
                h("h2", style = mapOf("font-size" to "clamp(32px,4.4vw,54px)", "margin" to "12px 0 14px")) { t("Get paid for what you know") }
                h("p", style = mapOf("color" to "var(--dim)", "font-size" to "18px", "margin" to "0")) { t("Sell tickets, course bundles, memberships, one-on-one sessions and certificates. Every fee is shown before you sell, and money goes to your bank every week.") }
                h("div", "cta") { a("btn go", { a.page("/earn") }) { t("See how earning works") } } }
            calc(v, a)
        } }

        if (v.winners.isNotEmpty()) section(tight = true) { head("Spotlight", "Hosts of the month")
            h("div", "ways") { v.winners.take(3).forEachIndexed { i, w -> a("way rv in" + if (i > 0) " d$i" else "", { a.page("/meet/h/" + w.optString("handle")) }) { h("span", "ni bg-y") { ico("trophy") }; h("h3") { t(w.optString("name")) }; h("p") { t(w.optString("label")) } } } } }

        h("section", "sec", attrs = mapOf("id" to "app")) { h("div", "wrap") { getApp(a) } }

        // Final
        h("div", "wrap", style = mapOf("margin-top" to "40px")) { h("div", "final rv in") {
            h("span", "pill") { h("i"); t("Takes 10 seconds") }; h("h2") { t("Your next meeting starts here.") }
            h("p", style = mapOf("color" to "var(--dim)", "font-size" to "18px", "margin" to "0", "max-width" to "30em")) { t("Free, no time limit, and nothing for your guests to install.") }
            h("div", "cta", style = mapOf("justify-content" to "center", "margin" to "0")) { a("btn go", start) { t("Start a free meeting") }; a("btn", { a.page("/mentors") }) { t("Find a mentor") } }
        } }
        h("div", style = mapOf("height" to "60px"))

        if (v.sheet) h("div", "ma", attrs = mapOf("data-theme" to "dark"), style = mapOf("display" to "contents")) { signInSheet(s, sa) }
        if (v.toast.isNotEmpty()) h("div", "ma", attrs = mapOf("data-theme" to "dark"), style = mapOf("display" to "contents")) { h("p", "toast", attrs = mapOf("role" to "status")) { t(v.toast) } }
    }
    // SiteFooter
    h("footer") {
        h("div", "wrap fgrid") {
            h("div") { brand({}, ""); h("p", style = mapOf("color" to "var(--faint)", "max-width" to "24em", "font-size" to "14px")) { t("Free voice-first meetings that work on real networks. Part of "); h("a", style = mapOf("text-decoration" to "underline"), click = { a.page("https://olexweb.com") }) { t("Olexweb") }; t(".") } }
            fun col(title: String, links: List<Pair<String, String>>) = h("div") { h("h4") { t(title) }; links.forEach { (p, l) -> a("", { a.page(p) }) { t(l) } } }
            col("Product", listOf("/features" to "Features", "/for" to "For you", "/pricing" to "Pricing", "/earn" to "Earn", "/download" to "Get the app"))
            col("Community", listOf("/community" to "Find a meeting", "/mentors" to "Find a mentor", "/leaders" to "Leaderboard", "/reviews" to "Reviews", "/help" to "Help", "/about" to "About"))
            col("Policies", listOf("/meet/legal/earnings" to "Earnings and payouts", "/meet/legal/refunds" to "Refunds", "/meet/legal/community" to "Community rules", "/meet/legal/privacy" to "Privacy"))
            col("Olexweb", listOf("https://olexweb.com" to "olexweb.com", "https://olexweb.com/terms" to "Terms", "https://olexweb.com/privacy" to "Privacy"))
        }
        h("div", "wrap", style = mapOf("margin-top" to "22px")) { verified(a) }
        h("div", "wrap", style = mapOf("color" to "var(--faint)", "font-size" to "13px", "margin-top" to "14px")) { t("\u00a9 ${java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)} Olexweb") }
    }
    h("a", "btn go sticky" + if (v.sticky) " on" else "", attrs = mapOf("data-sticky" to ""), click = start) { t("Start a free meeting") }
}

/** lib/site/badge.js VERIFIED_HTML: "Trusted by" and the ScamAdviser badge */
private fun E.verified(a: VisitorActions) = h("div", "foot-verified", style = mapOf("display" to "flex", "align-items" to "center", "gap" to "14px", "flex-wrap" to "wrap", "padding" to "18px 0 4px", "font" to "500 13px/1 system-ui,sans-serif", "opacity" to ".95")) {
    h("span", style = mapOf("letter-spacing" to ".14em", "text-transform" to "uppercase", "opacity" to ".7")) { t("Trusted by") }
    h("a", style = mapOf("display" to "inline-flex", "align-items" to "center", "gap" to "9px", "padding" to "7px 13px 7px 10px", "border-radius" to "9px", "background" to "#ffffff", "color" to "#14213d", "text-decoration" to "none", "box-shadow" to "0 1px 3px rgba(0,0,0,.18)", "line-height" to "1"),
        click = { a.page("https://www.scamadviser.com/check-website/olexweb.com") }) {
        h("svg", style = mapOf("flex" to "none", "display" to "block", "width" to "22px", "height" to "22px")).colours = "<path fill=\"#1f9d55\" d=\"M12 1.5 3.5 5v6.2c0 5.2 3.6 9.9 8.5 11.3 4.9-1.4 8.5-6.1 8.5-11.3V5L12 1.5z\"/><path fill=\"none\" stroke=\"#ffffff\" stroke-width=\"2.3\" stroke-linecap=\"round\" stroke-linejoin=\"round\" d=\"m7.8 12.2 2.9 2.9 5.6-5.8\"/>"
        h("span", style = mapOf("display" to "flex", "flex-direction" to "column", "gap" to "3px", "text-align" to "left")) {
            h("b", style = mapOf("font" to "700 14px/1 system-ui,sans-serif", "letter-spacing" to "0", "text-transform" to "none", "color" to "#14213d")) { t("ScamAdviser") }
            h("span", style = mapOf("font" to "500 10.5px/1 system-ui,sans-serif", "letter-spacing" to ".02em", "text-transform" to "none", "color" to "#4a5568")) { t("See our safety check") }
        }
    }
}

/** A picture from the website, its corners rounded (the "Get the app" phones) */
@androidx.compose.runtime.Composable
private fun Picture(url: String, radius: Float, m: androidx.compose.ui.Modifier) {
    var bmp by androidx.compose.runtime.remember(url) { mutableStateOf(Photos.cache.get(url)) }
    if (bmp == null) androidx.compose.runtime.LaunchedEffect(url) { bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Photos.load(url) } }
    bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, m.fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(radius.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
}

/** The website's own home page holds the prices and the hosts of the month (no address gives them to visitors otherwise). */
object FrontPage {
    private fun text(html: String) = html.replace(Regex("<!--.*?-->"), "").replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&#x27;", "'").replace("&quot;", "\"").trim()
    private fun num(s: String) = s.filter { it.isDigit() }.toDoubleOrNull() ?: 0.0
    fun pricing(html: String): JSONObject? {
        val at = html.indexOf("class=\"plans three\""); if (at < 0) return null
        val part = html.substring(at, minOf(html.length, at + 20000))
        val prices = Regex("class=\"price\">(.*?)<small").findAll(part).map { text(it.groupValues[1]) }.toList()
        if (prices.size < 3) return null
        val out = JSONObject().put("meeting", num(prices[1])).put("month", num(prices[2]))
        Regex("or (\u20a6[\\d,]+) a year").find(text(part))?.let { out.put("year", num(it.groupValues[1])) }
        return JSONObject().put("on", true).put("prices", out)
    }
    fun winners(html: String): List<JSONObject> = Regex("<a class=\"way rv[^\"]*\" href=\"/meet/h/([^\"]+)\">.*?<h3>(.*?)</h3><p>(.*?)</p></a>").findAll(html).map {
        JSONObject().put("handle", it.groupValues[1]).put("name", text(it.groupValues[2])).put("label", text(it.groupValues[3])) }.toList()
}

/** A talking bar (.bars i, ms-eq): 4px to 14px and back each second, from the bottom, in Meet green. */
@androidx.compose.runtime.Composable
private fun EqBar(delay: Long, m: androidx.compose.ui.Modifier) {
    val anim = com.olexweb.meet.app.look.Anim
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    if (!anim.off && anim.frozenAt == null) androidx.compose.runtime.LaunchedEffect(Unit) {
        val start = androidx.compose.runtime.withFrameMillis { it }
        while (true) now = androidx.compose.runtime.withFrameMillis { it } - start
    }
    val ease = androidx.compose.animation.core.CubicBezierEasing(.42f, 0f, .58f, 1f)
    androidx.compose.foundation.Canvas(m) {
        val t = if (anim.off) null else (anim.frozenAt ?: now) - delay
        // before its delay a bar rests at its own height (none); after, it follows the keyframes
        val hPx = if (t == null || t < 0) 0f else { val f = (t % 1000L) / 1000f; val half = if (f < .5f) ease.transform(f * 2) else ease.transform((1f - f) * 2); (4f + 10f * half) * density }
        if (hPx > 0f) drawRoundRect(androidx.compose.ui.graphics.Color(0xff8fe36a), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - hPx), size = androidx.compose.ui.geometry.Size(size.width, hPx), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * density))
    }
}
