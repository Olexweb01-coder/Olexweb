package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import org.json.JSONObject

/** HelpPage.jsx BillingPage: what is being paid for, the "How would you like to pay?" row, and the one-meeting window. */
class BillState {
    var busy by mutableStateOf("")
    var choose by mutableStateOf<JSONObject?>(null)   // the payment waiting for a way to pay
    var one by mutableStateOf("")                     // "pay": Pro for one meeting; "free": the free Pro meeting
}

class BillActions(
    val pay: (JSONObject, String?) -> Unit = { _, _ -> },   // what to pay for, how (null: ask when there is more than one way)
    val useFree: (String) -> Unit = {},
    val claim: (String) -> Unit = {},
    val schedule: () -> Unit = {},                          // the one-meeting window's "Schedule a meeting"
)

val PRO_LIST = listOf("Video recording", "All your past meetings and transcripts", "Sell course bundles", "Paid one-on-one sessions", "Be listed in Find a mentor", "Memberships for your community", "Paid certificates")
private val PAID_FOR = mapOf("month" to "Pro for a month", "year" to "Pro for a year", "meeting" to "Pro for one meeting", "invoice" to "Extra people invoice")

fun E.billing(ctx: Ctx, b: BillState, a: BillActions) = h("div", "wrap") {
    val h0 = ctx.h ?: return@h
    val d = h0.optJSONObject("dash") ?: JSONObject(); val p = d.optJSONObject("pricing") ?: JSONObject(); val prices = p.optJSONObject("prices") ?: JSONObject()
    val plan = d.optJSONObject("plan") ?: JSONObject(); val pro = plan.optBoolean("pro"); val owner = plan.optBoolean("owner")
    val on = p.optBoolean("on"); val free = d.optInt("freeMeetings")
    val due = d.optJSONArray("invoices").objs().filter { !it.optBoolean("paid") }; val transfers = d.optJSONArray("transfers").objs()
    val options = d.optJSONArray("payOptions").objs()
    val busy = b.busy.isNotEmpty(); val dis = if (busy) mapOf("disabled" to "") else emptyMap()
    fun pay(body: JSONObject) { if (options.size > 1) b.choose = body else a.pay(body, null) }
    h("div", "pghead") { h("div") { h("h1") { t("Billing") }; h("p", "dim") { t("Your plan and payments") } } }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Your plan") } }
        h("div", "plan") {
            h("b", "big") { t(if (pro) "Pro" else "Free") }
            h("p", "dim") { t(if (owner) "Everything, always." else if (pro) "Pro until ${day(plan.str("proUntil"))}." else "Unlimited hours, audio meetings up to 100 people with up to 5 cameras, MP3 recording, AI notes, screen sharing.") }
        }
        if (on && !pro && d.optBoolean("payReady")) h("div", "row-btns") {
            h("button", "btn go", attrs = dis, click = if (busy) null else ({ pay(JSONObject().put("kind", "month")) })) { t(if (b.busy == "month") "Opening\u2026" else "Pro ${naira(prices.optDouble("month"))}/month") }
            h("button", "btn", attrs = dis, click = if (busy) null else ({ pay(JSONObject().put("kind", "year")) })) { t(if (b.busy == "year") "Opening\u2026" else "${naira(prices.optDouble("year"))}/year") }
            h("button", "btn", attrs = dis, click = if (busy) null else ({ b.one = "pay" })) { t(if (b.busy == "meeting") "Opening\u2026" else "Pro for one meeting ${naira(prices.optDouble("meeting"))}") }
        }
        if (on && !pro && free > 0) h("div", "freepro") {
            h("span", "fp-ic") { i("gift") }
            h("span", "fp-t") { h("b") { t(if (free > 1) "You have $free free Pro meetings" else "You have a free Pro meeting") }; h("small", "dim") { t("Turn on Pro for one of your meetings, at no cost.") } }
            h("button", "btn go sm", attrs = dis, click = if (busy) null else ({ b.one = "free" })) { t(if (b.busy == "free") "Turning on\u2026" else "Use my free Pro meeting") }
        }
        if (pro && !owner) h("p", "dim sm") { t("Pro doesn\u2019t renew by itself and your card is never charged again without you. It simply ends on ${day(plan.str("proUntil"))}, so there\u2019s nothing to cancel. Pay again any time to add more time.") }
        if (on && !pro) {
            h("p", "plist-h") { t("What Pro adds") }
            h("ul", "plist") { for (x in PRO_LIST) h("li") { i("lock"); h("s") { t(x) } } }
            h("p", "dim sm") { t("Your Free plan keeps everything you use now. Only need Pro once? Pro for one meeting is ${naira(prices.optDouble("meeting"))}, paid once, for a meeting you choose.") }
        }
        val ch = b.choose
        if (ch != null) h("div", "row-btns") {
            h("span", "dim") { t("How would you like to pay?") }
            for (o in options) h("button", "btn sm go", click = { a.pay(ch, o.optString("id")) }) { t(o.optString("name")) }
            h("button", "btn sm quiet", click = { b.choose = null }) { t("Cancel") }
        }
    }
    if (transfers.isNotEmpty() || due.isNotEmpty()) h("section", "card") {
        h("div", "ch") { h("h3") { t("Payments due") } }
        for (tr in transfers) h("div", "due") {
            val bank = tr.optJSONObject("bank"); val ref = tr.optString("ref")
            h("span") {
                h("b") { t("Bank transfer: ${naira(tr.optDouble("amount"))}") }
                if (bank != null) { t(" to "); h("b") { t(bank.optString("accountNumber")) }; t(" \u00b7 ${bank.optString("accountName")}" + (bank.str("bankName")?.takeIf { it.isNotEmpty() }?.let { " \u00b7 $it" } ?: "")) }
                t(". Use "); h("b") { t(ref) }; t(" as the narration.")
                bank?.str("note")?.takeIf { it.isNotEmpty() }?.let { t(" $it") }
                if (tr.optBoolean("claimed")) t(" Olexweb is checking it.")
            }
            if (!tr.optBoolean("claimed")) h("button", "btn go sm", attrs = dis, click = if (busy) null else ({ a.claim(ref) })) { t(if (b.busy == "claim$ref") "Sending\u2026" else "I\u2019ve sent it") }
        }
        for (inv in due) h("div", "due") {
            val ppl = inv.optInt("people")
            h("span") { h("b") { t("Invoice: ${naira(inv.optDouble("amount"))}") }; t(" for \u201c${inv.optString("title")}\u201d: $ppl extra ${if (ppl == 1) "person" else "people"} past the free 100. New meetings wait until it\u2019s paid.") }
            if (d.optBoolean("payReady")) h("button", "btn go sm", attrs = dis, click = if (busy) null else ({ pay(JSONObject().put("kind", "invoice").put("invoiceId", inv.opt("id"))) })) { t(if (b.busy == "invoice${inv.opt("id")}") "Opening\u2026" else "Pay now") }
        }
    }
    val paid = d.optJSONArray("payments").objs()
    if (paid.isNotEmpty()) h("section", "card") {
        h("div", "ch") { h("h3") { t("Past payments") } }
        for (x in paid) h("div", "due") { h("span") {
            h("b") { t(naira(x.optDouble("amount"))) }; t(" \u00b7 ${PAID_FOR[x.optString("kind")] ?: "Payment"}" + (x.str("title")?.takeIf { it.isNotEmpty() }?.let { ": \u201c$it\u201d" } ?: ""))
            h("br"); h("small", "dim") { t("${day(x.str("at"))} \u00b7 Reference ${x.optString("ref")}") }
        } }
    }
    if (b.one.isNotEmpty()) sheet(if (b.one == "free") "Your free Pro meeting" else "Pro for one meeting", { b.one = "" }) {
        val isFree = b.one == "free"
        val open = ctx.list.filter { it.str("endedAt").isNullOrEmpty() && !it.optBoolean("pro") }
        h("div", "one-pick") {
            h("p", "dim", style = mapOf("margin-top" to "0")) { t((if (isFree) "Free, you earned it." else naira(prices.optDouble("meeting")) + ", paid once.") + " That meeting gets video recording and certificates. No subscription.") }
            if (open.isNotEmpty()) h("div", "one-list") {
                for (m in open) h("button", "opt", click = { val code = m.optString("code"); if (isFree) { b.one = ""; a.useFree(code) } else { b.one = ""; pay(JSONObject().put("kind", "meeting").put("code", code)) } }) {
                    h("span") { h("b") { t(m.optString("title")) }; h("br"); h("small", "dim") { t(if (!m.str("startedAt").isNullOrEmpty()) "Happening now" else m.str("startsAt")?.takeIf { it.isNotEmpty() }?.let { iso(it)?.let { dt -> fmt(dt) } } ?: "Not started yet") } }
                    h("span", "btn sm go") { t("Choose") }
                }
            } else {
                h("p") { t("You have no upcoming meetings yet. Schedule one, then come back here to give it Pro.") }
                h("button", "btn go", click = { b.one = ""; a.schedule() }) { t("Schedule a meeting") }
            }
        }
    }
}
