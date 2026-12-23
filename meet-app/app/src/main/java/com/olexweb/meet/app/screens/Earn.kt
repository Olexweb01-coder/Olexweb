package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONArray
import org.json.JSONObject

/** EarnPage.jsx: what /api/meet/earn said, the tab, what is busy, the open window and each tab's form as typed.
 *  Forms are kept as text ("1" = ticked); a tab's form starts again from the saved values each time the tab opens,
 *  like the website's tab components do when they mount. */
class EarnState {
    var e by mutableStateOf<JSONObject?>(null)
    var tab by mutableStateOf("overview")
    var busy by mutableStateOf("")
    /** the open window: "kind" is bank, bundle or link; the rest are its fields */
    var sheet by mutableStateOf<SnapshotStateMap<String, String>?>(null)
    var banks by mutableStateOf<List<JSONObject>?>(null)
    /** the forms in Members, Mentoring and Certificates */
    val f: SnapshotStateMap<String, String> = mutableStateMapOf()
    /** the signature drawn and not yet saved: null = nothing new, "" = remove the saved one, else a PNG data URL */
    var sig by mutableStateOf<String?>(null)
    val pad = SigPad()
    /** Issued certificates window: the meeting and its certificates */
    var list by mutableStateOf<Pair<JSONObject, List<JSONObject>>?>(null)

    fun openTab(k: String) { tab = k; f.clear(); sig = null; pad.clear(); e?.let { fill(it) } }
    /** each form's starting values, from the saved ones (the same defaults as the website) */
    fun fill(e: JSONObject) {
        val m = e.optJSONObject("members") ?: JSONObject(); val pk = m.optJSONObject("perks") ?: JSONObject()
        f["mem.on"] = b(m.optBoolean("on")); f["mem.price"] = m.optLong("price").takeIf { it > 0 }?.toString() ?: "3000"
        f["mem.perMonth"] = m.optInt("perMonth").takeIf { it > 0 }?.toString() ?: "2"; f["mem.free"] = b(pk.optBoolean("free"))
        f["mem.discount"] = pk.optInt("discount").toString(); f["mem.line"] = m.str("line") ?: ""
        val bk = e.optJSONObject("booking") ?: JSONObject()
        f["bk.on"] = b(bk.optBoolean("on")); f["bk.title"] = bk.str("title") ?: ""; f["bk.days"] = bk.optJSONArray("days").ints().joinToString(",")
        f["bk.from"] = bk.str("from") ?: ""; f["bk.to"] = bk.str("to") ?: ""; f["bk.minutes"] = bk.optInt("minutes", 30).toString(); f["bk.price"] = jsNum(bk.opt("price"))
        val l = e.optJSONObject("listing") ?: JSONObject()
        f["ls.on"] = b(l.optBoolean("on")); f["ls.niche"] = l.str("niche") ?: ""; f["ls.headline"] = l.str("headline") ?: ""
        f["ls.help"] = l.optJSONArray("help").strs().joinToString("\n"); f["ls.city"] = l.str("city") ?: ""
        f["ls.years"] = l.optInt("years").takeIf { it != 0 }?.toString() ?: ""; f["ls.tags"] = l.optJSONArray("tags").strs().joinToString(", ")
        val br = e.optJSONObject("brand") ?: JSONObject()
        f["cert.org"] = br.str("org") ?: ""; f["cert.variant"] = br.str("variant") ?: "c1"
        for (x in e.optJSONArray("meetings").objs()) { val c = x.optString("code"); f["row.$c.p"] = x.optLong("certPrice").takeIf { it > 0 }?.toString() ?: ""; f["row.$c.a"] = x.str("certAward") ?: "Attendance" }
    }
}

private fun b(v: Boolean) = if (v) "1" else ""
internal fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { optInt(it) }
internal fun JSONArray?.strs(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }

/** What the Earn page can ask the app to do. run(key, body, ok): sends body to /api/meet/earn, says ok, reads Earn
 *  again and then calls done(true) (or done(false) when it failed). */
class EarnActions(
    val run: (String, JSONObject, String?, (Boolean) -> Unit) -> Unit = { _, _, _, _ -> },
    val openBank: () -> Unit = {},
    val certList: (JSONObject) -> Unit = {},
    val copy: (String, String) -> Unit = { _, _ -> },        // text, then what to say
    val pick: (String, List<String>, Int, (Int) -> Unit) -> Unit = { _, _, _, _ -> },
    val pickDate: (String, (String) -> Unit) -> Unit = { _, _ -> },
    val pickTime: (String, (String) -> Unit) -> Unit = { _, _ -> },
    val open: (String) -> Unit = {},
    val toast: (String) -> Unit = {},
    val reload: () -> Unit = {},
)

private val TABS = listOf("overview" to "Overview", "sell" to "Sell", "members" to "Members", "mentor" to "Mentoring", "certs" to "Certificates", "invite" to "Invite and rewards")
private val KIND = mapOf("ticket" to "Ticket", "booking" to "Session", "bundle" to "Bundle", "membership" to "Membership", "cert" to "Certificate")
private val DAYS = listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
private val VARIANTS = listOf("c1" to "Classic Gold", "c2" to "Emerald", "c3" to "Modern", "c4" to "Royal Laurel", "c5" to "Champion")
private val AWARDS = listOf("Attendance", "Participation", "Completion", "Achievement", "Excellence")
private val NICHES = listOf("Design", "Tech and coding", "Business", "Marketing", "Careers", "Finance", "Writing", "Languages", "Music and arts", "Health and fitness", "Faith", "School and exams", "Other")
private val PCT = mapOf("ticket" to 5, "booking" to 5, "bundle" to 5, "cert" to 5, "directory" to 10, "membership" to 7)

/** ProLock.jsx ProLocked: what a Free host is missing, with the way to unlock it. */
internal fun E.proLocked(h: JSONObject?, nav: (String) -> Unit, title: String, text: String, items: List<String>, oneMeeting: Boolean = true) {
    if (!lockedFor(h)) return
    val p = h!!.getJSONObject("dash").getJSONObject("pricing").getJSONObject("prices")
    h("section", "card prolock") {
        h("div", "ch") { h("h3") { h("span", "probadge") { t("PRO") }; t(title) } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t(text) }
        h("ul", "plist") { for (x in items) h("li") { i("lock"); h("s") { t(x) } } }
        h("div", "row-btns") {
            h("button", "btn go", click = { nav("billing") }) { t("Go Pro \u00b7 ${naira(p.optDouble("month"))}/month") }
            if (oneMeeting) h("button", "btn", click = { nav("billing") }) { t("Pro for one meeting \u00b7 ${naira(p.optDouble("meeting"))}") }
        }
    }
}

/** ui.jsx Fees: a price and where every kobo of it goes. */
private fun E.fees(s: Split, why: String = "Olexweb") = h("div", "fees") {
    h("div") { h("span") { t("Price") }; h("b") { t(kobo(s.price)) } }
    h("div") { h("span") { t("Paystack\u2019s fee (paid by you, set by Paystack)") }; h("b") { t("\u2212 " + kobo(s.paystack)) } }
    h("div") { h("span") { t("$why (${s.pct}%)") }; h("b") { t("\u2212 " + kobo(s.olexweb)) } }
    h("div", "t") { h("span") { t("To your bank, weekly") }; h("b") { t(kobo(s.host)) } }
}
private fun splitOf(price: String?, kind: String) = split(price ?: "", PCT[kind] ?: 5)
private fun JSONObject.split() = Split(optLong("price"), optInt("pct"), optLong("olexweb"), optLong("paystack"), optLong("host"))

/** a text box bound to one field of a form */
private fun E.box(m: SnapshotStateMap<String, String>, k: String, kind: String = "text", attrs: Map<String, String> = emptyMap(), style: Map<String, String> = emptyMap(), cls: String = "in", first: Boolean = false, set: (String) -> String = { it }) {
    val typeAttr = if (kind == "text" || kind == "textarea") emptyMap() else mapOf("type" to kind)
    h(if (kind == "textarea") "textarea" else "input", cls, attrs = typeAttr + attrs, style = style).field =
        Field(m[k] ?: "", if (kind == "number") "number" else kind, { v -> m[k] = set(v).let { s -> attrs["maxlength"]?.toIntOrNull()?.let { s.take(it) } ?: s } }, null, k, first)
}
/** <input type=time>: what Chrome shows (06:00 PM) */
private fun timeShown(v: String): String = v.split(":").takeIf { it.size == 2 }?.let { (hh, mm) ->
    val c = java.util.Calendar.getInstance().apply { set(2026, 0, 1, hh.toIntOrNull() ?: 0, mm.toIntOrNull() ?: 0, 0) }
    Intl.date(c.time, "jmm").replace(Regex("^(\\d)(?=:)"), "0$1") } ?: "--:-- --"
/** <input type=date>: what Chrome shows (12/31/2026), or its empty mask */
private fun dateShown(v: String): String = v.split("-").takeIf { it.size == 3 }?.let { (y, m, d) ->
    val c = java.util.Calendar.getInstance().apply { set(y.toInt(), m.toInt() - 1, d.toInt(), 12, 0, 0) }; Intl.date(c.time, "yyyyMMdd") } ?: "mm/dd/yyyy"
private fun dis(on: Boolean) = if (on) mapOf("disabled" to "") else emptyMap()

fun E.earn(ctx: Ctx, s: EarnState, a: EarnActions) {
    val e = s.e
    if (e == null) { h("div", "wrap") { h("div", "earnhero skel", style = mapOf("height" to "180px")) }; return }
    val h0 = ctx.h; val locked = lockedFor(h0)
    val pricingOn = h0?.optJSONObject("dash")?.optJSONObject("pricing")?.optBoolean("on") == true
    val pro = h0?.optJSONObject("dash")?.optJSONObject("plan")?.optBoolean("pro") == true
    val tt = e.optJSONObject("totals") ?: JSONObject(); val payout = e.optJSONObject("payout")
    h("div", "wrap") {
        h("section", "earnhero") {
            h("div") {
                h("span", "pill dark") { h("i"); t("Earn on Meet") }
                h("div", "amt", style = mapOf("margin-top" to "12px")) { t(kobo(tt.optLong("host"))) }
                val n = tt.optInt("count")
                h("p", style = mapOf("margin" to "6px 0 0", "opacity" to ".85")) { t("yours so far, after every fee \u00b7 ${kobo(tt.optLong("month"))} this month \u00b7 $n sale${if (n == 1) "" else "s"}") }
                h("p", style = mapOf("margin" to "10px 0 0", "opacity" to ".75", "font-size" to "13.5px")) { t("Paystack pays your sales into your bank every week. Fees are shown before you sell, never after.") }
            }
            h("div", "bankbox") {
                if (payout != null) {
                    h("small") { t("Paid to") }; h("b") { t(payout.optString("accountName")) }; h("small") { t("${payout.optString("bankName")} \u2022\u2022${payout.optString("last4")}") }
                    h("button", "btn sm w", click = a.openBank) { t("Change bank") }
                } else {
                    h("b") { t("Add your bank") }; h("small") { t("So money reaches you") }
                    h("button", "btn sm go", attrs = dis(!pricingOn), click = { if (pricingOn) a.openBank() }) { t("Add my bank") }
                }
            }
        }
        if (!pricingOn) h("p", "note") { t("Selling opens soon. You can set things up; nothing is charged until payments are switched on.") }
        h("nav", "tabs", attrs = mapOf("aria-label" to "Earn")) { for ((k, l) in TABS) h("button", if (s.tab == k) "on" else "", attrs = mapOf("aria-pressed" to "${s.tab == k}"), click = { s.openTab(k) }) { t(l) } }

        when (s.tab) {
            "overview" -> overview(e)
            "sell" -> sell(ctx, e, s, a, locked)
            "members" -> members(e, s, a, pro, pricingOn)
            "mentor" -> mentor(ctx, e, s, a, locked)
            "certs" -> certs(e, s, a, pro)
            "invite" -> invite(ctx, e, a)
        }
        s.sheet?.let { sh -> when (sh["kind"]) { "bank" -> bankSheet(e, s, a, sh); "bundle" -> bundleSheet(e, s, a, sh); "link" -> linkSheet(e, s, a, sh) } }
        s.list?.let { (m, certs) -> certSheet(s, a, m, certs) }
    }
}

private fun E.overview(e: JSONObject) {
    val fees = e.optJSONObject("fees") ?: JSONObject()
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Exactly what you get") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("A \u20a65,000 ticket, to the kobo:") }
        e.optJSONObject("example")?.let { fees(it.split()) }
        h("p", "dim sm") { t("Paystack\u2019s fee is set by Paystack (now 1.5% + \u20a6100, the \u20a6100 waived under \u20a62,500, at most \u20a62,000), and you pay it. Olexweb keeps ${jsNum(fees.opt("ticket"))}% on tickets, sessions, bundles and certificates, ${jsNum(fees.opt("membership"))}% on memberships (platform management) and ${jsNum(fees.opt("directory"))}% on sessions booked from Find a mentor (we brought the client).") }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Sales") }; h("small", "dim") { t("Price \u00b7 Paystack \u00b7 Olexweb \u00b7 You") } }
        val sales = e.optJSONArray("sales").objs()
        if (sales.isNotEmpty()) for (x in sales) h("div", "mrow") {
            h("span", "ni bg-b") { i("coin") }
            h("div", "t") {
                val seats = x.optInt("seats")
                h("b") { t((KIND[x.optString("kind")] ?: x.optString("kind")) + (if (x.optString("via") == "directory") " (from Find a mentor)" else "") + (if (seats > 1) " \u00b7 $seats people" else "")) }
                h("span") { t(x.optString("buyer") + " \u00b7 " + (iso(x.str("at"))?.let { fmt(it) } ?: "")) }
                h("span", "sm") { t("${kobo(x.optLong("price"))} \u2212 ${kobo(x.optLong("paystack"))} \u2212 ${kobo(x.optLong("olexweb"))}") }
            }
            h("b", "amtsm") { t(kobo(x.optLong("host"))) }
        } else empty("coin", "No sales yet", "Sell tickets, bundles, sessions, memberships or certificates. Each sale shows here with its exact split.")
    }
}

private fun E.sell(ctx: Ctx, e: JSONObject, s: EarnState, a: EarnActions, locked: Boolean) {
    proLocked(ctx.h, ctx.nav, "Sell more with Pro", "Tickets for paid meetings and tracked links are free for everyone. Pro adds:", listOf("Sell course bundles", "Paid one-on-one sessions", "Memberships for your community", "Paid certificates"))
    val newLink = { s.sheet = mutableStateMapOf("kind" to "link", "label" to "", "what" to "meeting", "target" to "") }
    h("div", "ways") {
        h("div", "way") { h("span", "st live") { t("Live") }; h("b") { t("Paid meetings") }; h("p") { t("Set a ticket price when you schedule a meeting. Nobody gets in without one.") }; h("a", "btn sm", click = { ctx.nav("meetings") }) { t("Schedule one") } }
        h("div", "way") { h("span", "st live") { t("Live") }; h("b") { t("Closed sessions") }; h("p") { t("One-on-one or a private group. Make a tracked link and see who opens, starts paying and pays.") }; h("button", "btn sm", click = newLink) { t("Make a link") } }
        h("div", "way") {
            h("span", "st new") { t(if (locked) "Pro" else "New") }; h("b") { t("Course bundles") }; h("p") { t("Several sessions as one ticket, with early-bird and group prices.") }
            if (locked) lockLine("Sell course bundles") { ctx.nav("billing") }
            h("button", "btn sm go", attrs = dis(locked), click = { if (!locked) s.sheet = mutableStateMapOf("kind" to "bundle", "title" to "", "blurb" to "", "codes" to "", "price" to "", "earlyPrice" to "", "earlyUntil" to "", "groupSize" to "", "groupPrice" to "") }) { t("New bundle") }
        }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Bundles") } }
        val bundles = e.optJSONArray("bundles").objs()
        if (bundles.isNotEmpty()) for (bd in bundles) h("div", "mrow wrap-sm") {
            h("span", "ni bg-o") { i("gift") }
            val now = bd.optDouble("now"); val price = bd.optDouble("price"); val n = bd.optJSONArray("codes")?.length() ?: 0; val gs = bd.optInt("groupSize")
            h("div", "t") { h("b") { t(bd.optString("title")) }; h("span") { t(naira(now) + (if (now < price) " early-bird (then ${naira(price)})" else "") + (if (gs > 0) " \u00b7 $gs for ${naira(bd.optDouble("groupPrice"))}" else "") + " \u00b7 $n session${if (n == 1) "" else "s"} \u00b7 ${bd.optInt("seats")} sold" + (if (bd.optBoolean("onSale")) "" else " \u00b7 not on sale")) } }
            h("div", "acts") {
                h("button", "btn sm", click = { a.copy("${ctx.origin}/meet/b/${bd.optString("id")}", "Bundle link copied.") }) { t("Copy link") }
                h("button", "btn sm", click = { s.sheet = mutableStateMapOf("kind" to "bundle", "id" to bd.optString("id"), "title" to bd.optString("title"), "blurb" to (bd.str("blurb") ?: ""),
                    "codes" to bd.optJSONArray("codes").strs().joinToString(","), "price" to jsNum(bd.opt("price")), "earlyPrice" to (bd.opt("earlyPrice")?.takeIf { it != JSONObject.NULL && jsNum(it) != "0" }?.let { jsNum(it) } ?: ""),
                    "earlyUntil" to (bd.str("earlyUntil")?.take(10) ?: ""), "groupSize" to (if (gs > 0) gs.toString() else ""), "groupPrice" to (bd.opt("groupPrice")?.takeIf { it != JSONObject.NULL && jsNum(it) != "0" }?.let { jsNum(it) } ?: ""),
                    "onSale" to b(bd.optBoolean("onSale", true))) }) { t("Change") }
            }
        } else empty("gift", "No bundles yet", "Group your sessions into one ticket.")
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Tracked links") }; h("button", "lnk", click = newLink) { t("New link") } }
        val links = e.optJSONArray("links").objs()
        if (links.isNotEmpty()) for (l in links) h("div", "mrow wrap-sm") {
            h("span", "ni bg-b") { i("link") }
            val opens = l.optInt("opens"); val started = l.optInt("started"); val paid = l.optInt("paid")
            h("div", "t") {
                h("b") { t(l.optString("label")) }
                h("span") { t("$opens opened \u2192 $started started paying \u2192 $paid paid \u00b7 "); h("b") { t(kobo(l.optLong("netKobo"))) }; t(" to you") }
                h("div", "funnel") {
                    h("i", style = mapOf("width" to "100%"))
                    h("i", style = mapOf("width" to "${if (opens > 0) Math.round(started * 100.0 / opens) else 0}%"))
                    h("i", style = mapOf("width" to "${if (opens > 0) Math.round(paid * 100.0 / opens) else 0}%"))
                }
            }
            h("div", "acts") {
                h("button", "btn sm", click = { a.copy("${ctx.origin}/l/${l.optString("slug")}", "Link copied.") }) { t("Copy") }
                h("button", "btn sm quiet", click = { a.run("drop", JSONObject().put("action", "link-drop").put("id", l.opt("id")), "Link deleted.") {} }) { t("Delete") }
            }
        } else empty("link", "No links yet", "Share a tracked link on WhatsApp, Instagram or by email, and see what each one brings in.")
    }
}

private fun E.bankSheet(e: JSONObject, s: EarnState, a: EarnActions, sh: SnapshotStateMap<String, String>) =
    sheet(if (e.optJSONObject("payout") != null) "Change your bank" else "Add your bank", { s.sheet = null }) {
        h("form", "stack") {
            val banks = s.banks
            fld("Bank") {
                val name = banks?.firstOrNull { it.optString("code") == sh["bankCode"] }?.optString("name") ?: if (banks != null) "Choose your bank" else "Loading banks\u2026"
                h("select", "in", attrs = mapOf("value" to name, "type" to "select", "data-focus" to "earn-bank"), click = { com.olexweb.meet.app.look.Focus.name = "earn-bank"; if (banks != null) a.pick("Bank", banks.map { it.optString("name") }, banks.indexOfFirst { it.optString("code") == sh["bankCode"] }) { sh["bankCode"] = banks[it].optString("code") } })
            }
            fld("Account number", "Paystack checks the name on the account before anything is saved.") { box(sh, "accountNumber", "number", mapOf("inputmode" to "numeric", "maxlength" to "10")) { v -> v.filter { it.isDigit() } } }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "bank"), click = { if (s.busy != "bank") a.run("bank", JSONObject().put("action", "payout").put("bankCode", sh["bankCode"]).put("accountNumber", sh["accountNumber"]), "Bank saved.") { ok -> if (ok) s.sheet = null } }) { t(if (s.busy == "bank") "Checking\u2026" else "Save") } }
        }
    }

private fun E.bundleSheet(e: JSONObject, s: EarnState, a: EarnActions, sh: SnapshotStateMap<String, String>) =
    sheet(if (!sh["id"].isNullOrEmpty()) "Change the bundle" else "New course bundle", { s.sheet = null }, wide = true) {
        h("form", "stack") {
            fld("Name") { box(sh, "title", attrs = mapOf("maxlength" to "90", "placeholder" to "Product Design Masterclass"), first = true) }
            fld("What it\u2019s about (optional)") { box(sh, "blurb", "textarea", mapOf("rows" to "2", "maxlength" to "400")) }
            val codes = sh["codes"].orEmpty().split(",").filter { it.isNotEmpty() }
            h("div", "fld") {
                h("span") { t("Sessions in it (your scheduled meetings)") }
                h("div", "pickl") {
                    val ms = e.optJSONArray("meetings").objs()
                    if (ms.isNotEmpty()) for (m in ms) { val c = m.optString("code"); val on = c in codes
                        check(on, { sh["codes"] = (if (on) codes - c else codes + c).joinToString(",") }) { h("span") { t(m.optString("title") + (iso(m.str("at"))?.let { " \u00b7 " + fmt(it) } ?: "")) } } }
                    else h("p", "dim") { t("Schedule the sessions first, then add them here.") }
                }
            }
            val num = mapOf("min" to "100", "inputmode" to "numeric")
            h("div", "grid3") {
                fld("Price (\u20a6)") { box(sh, "price", "number", num) }
                fld("Early-bird price (optional)") { box(sh, "earlyPrice", "number", num) }
                fld("Early-bird ends") { chooser("input", dateShown(sh["earlyUntil"].orEmpty()), "date") { a.pickDate(sh["earlyUntil"].orEmpty()) { sh["earlyUntil"] = it } } }
            }
            h("div", "grid3") {
                fld("Group size (optional)") { box(sh, "groupSize", "number", mapOf("min" to "2", "max" to "50", "inputmode" to "numeric")) }
                fld("Group price, total (\u20a6)") { box(sh, "groupPrice", "number", num) }
            }
            splitOf(sh["earlyPrice"].takeIf { !it.isNullOrEmpty() } ?: sh["price"], "bundle")?.let { fees(it) }
            if (!sh["id"].isNullOrEmpty()) { val on = sh["onSale"] != ""; check(on, { sh["onSale"] = b(!on) }) { h("span") { t("On sale") } } }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "bundle"), click = { if (s.busy != "bundle") {
                val until = sh["earlyUntil"].orEmpty().takeIf { it.isNotEmpty() }?.let { d -> java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.ROOT).parse(d + "T23:59")?.let { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(it) } } ?: ""
                val body = JSONObject().put("action", "bundle-save").put("id", sh["id"]?.takeIf { it.isNotEmpty() }?.let { it.toLongOrNull() ?: it } ?: JSONObject.NULL).put("title", sh["title"]).put("blurb", sh["blurb"]).put("codes", JSONArray(codes))
                    .put("price", sh["price"]).put("earlyPrice", sh["earlyPrice"]).put("earlyUntil", until).put("groupSize", sh["groupSize"]).put("groupPrice", sh["groupPrice"]).put("onSale", sh["onSale"] != "")
                a.run("bundle", body, "Bundle saved.") { ok -> if (ok) s.sheet = null } } }) { t(if (s.busy == "bundle") "Saving\u2026" else "Save bundle") } }
        }
    }

private fun E.linkSheet(e: JSONObject, s: EarnState, a: EarnActions, sh: SnapshotStateMap<String, String>) = sheet("New tracked link", { s.sheet = null }) {
    val what = sh["what"] ?: "meeting"
    val targets = when (what) { "meeting" -> e.optJSONArray("meetings").objs().map { it.optString("code") to it.optString("title") }; "bundle" -> e.optJSONArray("bundles").objs().map { it.optString("id") to it.optString("title") }; else -> emptyList() }
    h("form", "stack") {
        fld("Name it (only you see this)") { box(sh, "label", attrs = mapOf("maxlength" to "60", "placeholder" to "Instagram, early-bird"), first = true) }
        val opts = listOf("meeting" to "A paid or closed meeting", "bundle" to "A bundle", "booking" to "My booking page", "membership" to "My membership")
        fld("It opens") { chooser("select", opts.first { it.first == what }.second) { a.pick("It opens", opts.map { it.second }, opts.indexOfFirst { it.first == what }) { sh["what"] = opts[it].first; sh["target"] = "" } } }
        if (what == "meeting" || what == "bundle") fld("Which one") {
            val opt = listOf("" to "Choose") + targets
            chooser("select", opt.firstOrNull { it.first == sh["target"] }?.second ?: "Choose") { a.pick("Which one", opt.map { it.second }, opt.indexOfFirst { it.first == sh["target"] }) { sh["target"] = opt[it].first } }
        }
        h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "link"), click = { if (s.busy != "link") a.run("link", JSONObject().put("action", "link-make").put("label", sh["label"]).put("kind", what).put("target", sh["target"]), "Link made. Copy it from the list.") { ok -> if (ok) s.sheet = null } }) { t("Make the link") } }
    }
}

private fun E.members(e: JSONObject, s: EarnState, a: EarnActions, pro: Boolean, pricingOn: Boolean) {
    val m = e.optJSONObject("members") ?: JSONObject(); val f = s.f
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Your membership") }; if (m.optBoolean("on") && e.str("handle") != null) h("a", click = { a.open("/meet/h/${e.optString("handle")}/join") }) { t("See your page") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("People pay you every month for what you promise. Olexweb counts the members-only meetings you hold and shows it on your page. If you hold none in a member\u2019s month, they aren\u2019t charged for the next one: their membership pauses until you hold one.") }
        if (!pro) h("p", "note") { t("Memberships are for Pro hosts. Go Pro in Billing to turn them on.") }
        if (m.optBoolean("on")) h("div", "stats") {
            h("div", "stat") { h("span") { t("Members") }; h("b") { t(m.optInt("active").toString()) }; h("small") { t("paying now") } }
            h("div", "stat") { h("span") { t("Paused") }; h("b") { t(m.optInt("paused").toString()) }; h("small") { t("waiting for a meeting") } }
            h("div", "stat") { h("span") { t("This month") }; h("b") { t("${m.optInt("heldThisMonth")} of ${m.optInt("perMonth")}") }; h("small") { t("members-only meetings held") } }
        }
        h("form", "stack", style = mapOf("margin-top" to "14px")) {
            h("div", "grid3") {
                fld("Price per month (\u20a6)") { box(f, "mem.price", "number", mapOf("min" to "500", "inputmode" to "numeric")) }
                fld("Members-only meetings a month (your promise)") { box(f, "mem.perMonth", "number", mapOf("min" to "1", "max" to "31", "inputmode" to "numeric")) }
                fld("Members\u2019 discount on sessions and bundles (%)") { box(f, "mem.discount", "number", mapOf("min" to "0", "max" to "50", "inputmode" to "numeric")) }
            }
            check(f["mem.free"] == "1", { f["mem.free"] = b(f["mem.free"] != "1") }) { h("span") { t("Members get into my paid meetings free") } }
            fld("In your own words (one line)") { box(f, "mem.line", attrs = mapOf("maxlength" to "160", "placeholder" to "Weekly design feedback and a monthly portfolio review")) }
            splitOf(f["mem.price"], "membership")?.let { fees(it, "Olexweb (platform management)") }
            val canOpen = pro && pricingOn
            h("label", "check", click = { if (canOpen) f["mem.on"] = b(f["mem.on"] != "1") }) { h("input", attrs = mapOf("type" to "checkbox") + (if (f["mem.on"] == "1") mapOf("checked" to "") else emptyMap()) + dis(!canOpen)); h("span") { t("Open my membership") } }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "mem"), click = { if (s.busy != "mem") a.run("mem", JSONObject().put("action", "membership").put("on", f["mem.on"] == "1").put("price", f["mem.price"]).put("perMonth", f["mem.perMonth"])
                .put("perks", JSONObject().put("free", f["mem.free"] == "1").put("discount", f["mem.discount"])).put("line", f["mem.line"]), "Membership saved.") { ok -> if (ok) a.reload() } }) { t(if (s.busy == "mem") "Saving\u2026" else "Save") } }
            h("p", "dim sm") { t("Changing the price applies to new members; existing members keep the price they joined at. Turning memberships off stops all future charges.") }
        }
    }
    val of = e.optJSONArray("memberOf").objs()
    if (of.isNotEmpty()) h("section", "card") {
        h("div", "ch") { h("h3") { t("Communities you\u2019re in") } }
        for (x in of) h("div", "mrow") {
            h("span", "ni bg-g") { i("users") }
            val st = x.optString("status")
            h("div", "t") { h("b") { t(x.optString("host")) }; h("span") { t("${naira(x.optDouble("price"))}/month \u00b7 " + (if (st == "paused") "paused, not charged" else if (x.optBoolean("cancelling")) "ends ${day(x.str("until"))}" else if (x.str("until") != null) "renews ${day(x.str("until"))}" else st)) } }
            h("a", "btn sm", click = { a.open("/meet/h/${x.optString("handle")}/join") }) { t("Open") }
        }
    }
}

private fun E.mentor(ctx: Ctx, e: JSONObject, s: EarnState, a: EarnActions, locked: Boolean) {
    val f = s.f; val bk0 = e.optJSONObject("booking") ?: JSONObject()
    h("section", "card") {
        h("div", "ch") { h("h3") { t("One-on-one sessions") }; if (bk0.optBoolean("on") && e.str("handle") != null) h("a", click = { a.open("/meet/h/${e.optString("handle")}/book") }) { t("Your booking page") } }
        h("form", "stack") {
            fld("What people book") { box(f, "bk.title", attrs = mapOf("maxlength" to "80")) }
            val days = f["bk.days"].orEmpty().split(",").mapNotNull { it.toIntOrNull() }
            h("div", "fld") { h("span") { t("Days") }; h("div", "row-btns") { for ((d, l) in DAYS) { val on = d in days
                h("button", if (on) "btn sm go" else "btn sm", attrs = mapOf("type" to "button", "aria-pressed" to "$on"), click = { f["bk.days"] = (if (on) days - d else days + d).joinToString(",") }) { t(l) } } } }
            h("div", "grid3") {
                fld("From (Lagos time)") { chooser("input", timeShown(f["bk.from"].orEmpty()), "time") { a.pickTime(f["bk.from"].orEmpty()) { f["bk.from"] = it } } }
                fld("To") { chooser("input", timeShown(f["bk.to"].orEmpty()), "time") { a.pickTime(f["bk.to"].orEmpty()) { f["bk.to"] = it } } }
                val mins = listOf(15, 30, 45, 60, 90)
                fld("Session") { chooser("select", "${f["bk.minutes"]} min") { a.pick("Session", mins.map { "$it min" }, mins.indexOf(f["bk.minutes"]?.toIntOrNull())) { f["bk.minutes"] = mins[it].toString() } } }
            }
            if (locked) lockLine("Charge for sessions") { ctx.nav("billing") }
            fld(if (locked) "Price (free on the Free plan)" else "Price (\u20a6, 0 = free)") {
                if (locked) h("input", "in", attrs = mapOf("type" to "number", "min" to "0", "inputmode" to "numeric", "disabled" to "", "value" to "0"))
                else box(f, "bk.price", "number", mapOf("min" to "0", "inputmode" to "numeric"))
            }
            val pv = splitOf(f["bk.price"], "booking"); val pd = splitOf(f["bk.price"], "directory")
            if (pv != null && pd != null) h("div", "two-fees") {
                h("div") { h("small", "dim") { t("From your own links") }; fees(pv) }
                h("div") { h("small", "dim") { t("From Find a mentor") }; fees(pd, "Olexweb (we brought the client)") }
            }
            check(f["bk.on"] == "1", { f["bk.on"] = b(f["bk.on"] != "1") }) { h("span") { t("Open my booking page") } }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "bk"), click = { if (s.busy != "bk") a.run("bk", JSONObject(bk0.toString()).put("action", "booking").put("on", f["bk.on"] == "1").put("title", f["bk.title"]).put("days", JSONArray(days))
                .put("from", f["bk.from"]).put("to", f["bk.to"]).put("minutes", f["bk.minutes"]?.toIntOrNull() ?: 30).put("price", f["bk.price"]), "Saved.") {} }) { t("Save") } }
        }
    }
    if (locked) proLocked(ctx.h, ctx.nav, "Get found by new clients", "Find a mentor lists Pro hosts. Free sessions on your own booking page work on Free.", listOf("Be listed in Find a mentor", "Paid one-on-one sessions"))
    else h("section", "card") {
        h("div", "ch") { h("h3") { t("Find a mentor listing") }; h("a", click = { a.open("/meet/mentors") }) { t("See the directory") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("Be listed in the public directory. Bookings that come from it: Olexweb keeps 10% (we brought you the client). Your ratings, people taught and sessions held are counted by Meet.") }
        h("form", "stack") {
            h("div", "grid3") {
                val opt = listOf("" to "Choose") + NICHES.map { it to it }
                fld("Main area") { chooser("select", opt.firstOrNull { it.first == f["ls.niche"] }?.second ?: "Choose") { a.pick("Main area", opt.map { it.second }, opt.indexOfFirst { it.first == f["ls.niche"] }) { f["ls.niche"] = opt[it].first } } }
                fld("City (optional)") { box(f, "ls.city", attrs = mapOf("maxlength" to "40")) }
                fld("Years of experience") { box(f, "ls.years", "number", mapOf("min" to "0", "max" to "60")) }
            }
            fld("One line about you") { box(f, "ls.headline", attrs = mapOf("maxlength" to "90", "placeholder" to "Product designer, 8 years")) }
            fld("How you can help (one per line, up to 4)") { box(f, "ls.help", "textarea", mapOf("rows" to "3", "placeholder" to "Review your portfolio\nPlan a career switch")) }
            fld("Skills (comma separated)") { box(f, "ls.tags", attrs = mapOf("placeholder" to "Figma, UX research")) }
            check(f["ls.on"] == "1", { f["ls.on"] = b(f["ls.on"] != "1") }) { h("span") { t("List me in Find a mentor") } }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "ls"), click = { if (s.busy != "ls") a.run("ls", JSONObject().put("action", "listing").put("on", f["ls.on"] == "1").put("niche", f["ls.niche"]).put("headline", f["ls.headline"])
                .put("help", JSONArray(f["ls.help"].orEmpty().split("\n"))).put("city", f["ls.city"]).put("years", f["ls.years"]).put("tags", JSONArray(f["ls.tags"].orEmpty().split(","))), "Listing saved.") {} }) { t("Save") } }
        }
    }
    val up = e.optJSONArray("upcoming").objs()
    if (up.isNotEmpty()) h("section", "card") {
        h("div", "ch") { h("h3") { t("Coming sessions") } }
        for (u in up) h("div", "mrow") { h("span", "ni bg-o") { i("clock") }; h("div", "t") { h("b") { t(u.optString("name")) }; h("span") { t(iso(u.str("at"))?.let { fmt(it) } ?: "") } } }
    }
}

private fun E.certs(e: JSONObject, s: EarnState, a: EarnActions, pro: Boolean) {
    val f = s.f; val brand = e.optJSONObject("brand") ?: JSONObject(); val saved = brand.optBoolean("signature")
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Your certificate") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("Every certificate has its own code and a page anyone can check. It shows your establishment, your signature, the OLEXWEB \u2713 VERIFIED seal and \u201cPowered by Olexweb Meet\u201d.") }
        h("form", "stack") {
            fld("Establishment name (shown at the top)") { box(f, "cert.org", attrs = mapOf("maxlength" to "70", "placeholder" to "Adeola Bankole Design Academy")) }
            h("div", "fld") { h("span") { t("Design") }; h("div", "variants") { for ((v, l) in VARIANTS) { val on = f["cert.variant"] == v
                h("button", "variant $v" + if (on) " on" else "", attrs = mapOf("type" to "button", "aria-pressed" to "$on"), click = { f["cert.variant"] = v }) { h("i"); t(l) } } } }
            h("div", "fld") {
                h("span") { t("Signature " + if (saved && s.sig == null) "(saved)" else if (!s.sig.isNullOrEmpty()) "(new, not saved yet)" else "") }
                sigPad(s.pad) { d -> s.sig = d; a.toast("Signature ready. Press Save.") }
                if (saved) h("button", "lnk", attrs = mapOf("type" to "button"), click = { s.sig = "" }) { t("Remove my signature") }
            }
            h("div", "row-btns") { h("button", "btn go", attrs = dis(s.busy == "brand"), click = { if (s.busy != "brand") {
                val body = JSONObject().put("action", "cert-brand").put("org", f["cert.org"]).put("variant", f["cert.variant"])
                s.sig?.let { body.put("signature", if (it.isEmpty()) JSONObject.NULL else it) }
                a.run("brand", body, "Saved.") { s.sig = null } } }) { t("Save") } }
        }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Per meeting") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("Turn certificates on when you schedule. Here you choose the award and, as a Pro host, a price (people pay before theirs opens; Olexweb keeps 5%, you pay Paystack\u2019s fee).") }
        val ms = e.optJSONArray("meetings").objs().filter { it.optBoolean("certs") }
        if (ms.isNotEmpty()) for (m in ms) certRow(m, s, a, pro)
        else empty("cert", "No certificate meetings coming", "Tick \u201cCertificates\u201d when you schedule a meeting.")
    }
}

private fun E.certRow(m: JSONObject, s: EarnState, a: EarnActions, pro: Boolean) = h("div", "mrow wrap-sm") {
    val c = m.optString("code"); val f = s.f
    h("span", "ni bg-y") { i("cert") }
    h("div", "t") { h("b") { t(m.optString("title")) }; h("span") { t(iso(m.str("at"))?.let { fmt(it) } ?: "Not scheduled") } }
    h("div", "acts") {
        val aw = f["row.$c.a"] ?: "Attendance"
        h("select", "in sm", attrs = mapOf("value" to aw, "options" to AWARDS.joinToString("\n")), click = { a.pick("Award", AWARDS, AWARDS.indexOf(aw)) { f["row.$c.a"] = AWARDS[it] } })
        if (pro) box(f, "row.$c.p", "number", mapOf("min" to "0", "placeholder" to "Free", "aria-label" to "Price"), mapOf("width" to "110px"), "in sm")
        else h("input", "in sm", attrs = mapOf("type" to "number", "min" to "0", "placeholder" to "Free (Pro to charge)", "disabled" to "", "aria-label" to "Price"), style = mapOf("width" to "110px"))
        h("button", "btn sm go", attrs = dis(s.busy == "c$c"), click = { if (s.busy != "c$c") a.run("c$c", JSONObject().put("action", "cert-meeting").put("code", c).put("price", f["row.$c.p"]?.toDoubleOrNull() ?: 0.0).put("award", aw), "Saved.") {} }) { t("Save") }
        h("button", "btn sm", click = { a.certList(m) }) { t("Issued") }
    }
}

private fun E.certSheet(s: EarnState, a: EarnActions, m: JSONObject, certs: List<JSONObject>) = sheet("Certificates: ${m.optString("title")}", { s.list = null }, wide = true) {
    if (certs.isNotEmpty()) for ((ci, c) in certs.withIndex()) h("div", "mrow wrap-sm") {
        h("div", "t") { h("b") { t(c.optString("name")) }; h("span") { t("${c.optString("serial")} \u00b7 ${c.optString("award")}" + if (c.optBoolean("paid")) " \u00b7 paid" else "") } }
        val aw = c.optString("award")
        h("select", "in sm", attrs = mapOf("value" to aw, "options" to AWARDS.joinToString("\n"), "data-focus" to "earn-aw-$ci"), click = { com.olexweb.meet.app.look.Focus.name = "earn-aw-$ci"; a.pick("Award", AWARDS, AWARDS.indexOf(aw)) { i ->
            val v = AWARDS[i]; a.run("aw", JSONObject().put("action", "cert-award").put("serial", c.optString("serial")).put("award", v), "Changed.") { s.list = m to certs.map { y -> if (y.optString("serial") == c.optString("serial")) JSONObject(y.toString()).put("award", v) else y } } } })
        h("a", "btn sm", click = { a.open("/meet/v/${c.optString("serial")}") }) { t("View") }
    } else h("p", "dim") { t("None given yet.") }
}

private fun E.invite(ctx: Ctx, e: JSONObject, a: EarnActions) {
    val c = e.optJSONObject("credits") ?: JSONObject(); val link = ctx.h?.optJSONObject("community")?.optString("invite") ?: ""; val payout = e.optJSONObject("payout")
    h("section", "earnhero") {
        h("div") {
            h("span", "pill dark") { h("i"); t("Invite and earn") }
            h("h2", style = mapOf("margin-top" to "12px")) { t("15% of your friends\u2019 Pro payments") }
            h("p", style = mapOf("opacity" to ".8")) { t("Everyone who joins through your link and pays for Pro earns you 15% of every Pro payment they make in their first 6 months. Each payment\u2019s 15% can be paid out 14 days later, on the next Monday, once \u20a61,000 or more is ready.") }
            h("div", "reflink") { h("code") { t(link) }; h("button", "btn sm go", click = { a.copy(link, "Invite link copied.") }) { t("Copy") } }
        }
        h("div", "bankbox") {
            h("small") { t("Waiting") }; h("b") { t(kobo(c.optLong("waitingKobo"))) }; h("small") { t("Paid so far ${kobo(c.optLong("paidKobo"))}") }
            if (payout == null || !payout.optBoolean("transfers")) h("small") { t("Add (or re-add) your bank in Overview to get paid.") }
        }
    }
    h("div", "rules") {
        h("div", "rule") { h("b") { t("10 invites in 15 days") }; h("p") { t("Ten people you invite host their first meeting within 15 days: the Super connector badge, a week in the spotlight and a day of Pro, free.") } }
        h("div", "rule") { h("b") { t("Ambassador of the month") }; h("p") { t("The person whose invites brought the most new hosts last month (at least 3) wins a cash prize of ${kobo(Math.round(c.optDouble("prize", 0.0).let { if (it.isNaN()) 0.0 else it } * 100))}, when their invitees\u2019 payments that month cover it. Otherwise: the Ambassador badge and a week in the spotlight.") } }
        h("div", "rule") { h("b") { t("Your friend gets a free Pro meeting") }; h("p") { t("When they\u2019ve hosted 3 meetings with people in them. Everyone gets this once.") } }
        h("div", "rule") { h("b") { t("Fair play") }; h("p") { t("Inviting yourself, fake accounts or paying people to sign up cancels the rewards involved.") } }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Your rewards") } }
        val items = c.optJSONArray("items").objs()
        if (items.isNotEmpty()) for (x in items) h("div", "mrow") {
            h("span", "ni bg-g") { i("coin") }
            val st = x.optString("status"); val avail = iso(x.str("availableAt"))
            h("div", "t") { h("b") { t(x.optString("note")) }; h("span") { t(day(x.str("at")) + " \u00b7 " + (if (st == "paid") "paid " + day(x.str("paidAt")) else if (st == "sending") "on its way" else if (avail != null && avail.after(java.util.Date())) "ready from " + day(x.str("availableAt")) else "waiting for Monday")) } }
            h("b", "amtsm") { t(kobo(x.optLong("amountKobo"))) }
        } else empty("gift", "Nothing yet", "Share your link. Rewards show here, to the kobo.")
    }
}
