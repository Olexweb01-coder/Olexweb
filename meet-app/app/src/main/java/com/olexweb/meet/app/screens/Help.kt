package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field

/** HelpPage.jsx: the question, Olex AI's answer, the WhatsApp number and whether it went to the team. */
class HelpState {
    var q by mutableStateOf(""); var a by mutableStateOf<String?>(null); var solved by mutableStateOf(false)
    var phone by mutableStateOf(""); var sent by mutableStateOf(false)
    var busy by mutableStateOf("")
}

/** What the Help page can ask the app to do. */
class HelpActions(
    val ask: () -> Unit = {}, val toTeam: () -> Unit = {},
    val tour: () -> Unit = {}, val whatsNew: () -> Unit = {},
    val open: (String) -> Unit = {},
)

fun E.help(ctx: Ctx, s: HelpState, a: HelpActions) = h("div", "wrap") {
    val tickets = ctx.h?.optJSONObject("dash")?.optJSONArray("tickets").objs()
    h("div", "pghead") { h("div") { h("h1") { t("Help") }; h("p", "dim") { t("Olex AI answers straight away. If it can\u2019t solve it, the Olexweb team replies here.") } } }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("New here?") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("A quick tour shows you each part of Meet, one at a time.") }
        h("div", "row-btns") {
            h("button", "btn go tour-start", click = a.tour) { i("spark"); t("Take the tour") }
            h("button", "btn", click = a.whatsNew) { i("rocket"); t("What\u2019s new") }
        }
    }
    h("section", "card") {
        if (s.sent) h("p", "okmsg") { t("Sent to the Olexweb team. You\u2019ll get the reply here${if (s.phone.isNotEmpty()) " or on WhatsApp" else ""}.") }
        else h("form", "stack") {
            fld("What do you need help with?") {
                h("textarea", "in", attrs = mapOf("rows" to "3", "maxlength" to "1000", "placeholder" to "For example: how do I record only the sound?")).field =
                    Field(s.q, "textarea", { s.q = it.take(1000); s.a = null }, null, "helpq")
            }
            s.a?.let { ans -> h("div", "answer") { h("b") { t("Olex AI") }; h("p") { t(ans) } } }
            if (s.a != null && !s.solved) fld("Your WhatsApp number (optional, for a faster reply)") {
                h("input", "in", attrs = mapOf("type" to "tel", "inputmode" to "tel", "maxlength" to "30", "placeholder" to "+234 801 234 5678")).field =
                    Field(s.phone, "tel", { s.phone = it.take(30) }, null, "helpphone")
            }
            h("div", "row-btns") {
                if (s.a == null) h("button", "btn go", attrs = if (s.busy == "help") mapOf("disabled" to "") else emptyMap(), click = { if (s.busy != "help") a.ask() }) { t(if (s.busy == "help") "Thinking\u2026" else "Ask") }
                else h("button", if (s.solved) "btn" else "btn go", attrs = mapOf("type" to "button") + (if (s.busy == "ticket") mapOf("disabled" to "") else emptyMap()), click = { if (s.busy != "ticket") a.toTeam() }) {
                    t(if (s.busy == "ticket") "Sending\u2026" else if (s.solved) "Still stuck? Send to the team" else "Send to the Olexweb team") }
            }
        }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Your requests") } }
        if (tickets.isNotEmpty()) for (tk in tickets) h("div", "ticket") {
            val st = tk.optString("status")
            h("small", "dim") { t(day(tk.optString("at")) + " \u00b7 " + (if (st == "open") "Waiting for a reply" else if (st == "replied") "Replied" else "Closed")) }
            h("p") { t(tk.optString("question")) }
            tk.str("reply")?.takeIf { it.isNotEmpty() }?.let { r -> h("p", "reply") { h("b") { t("Olexweb:") }; t(" $r") } }
        } else empty("help", "No requests", "Questions you send to the team show here with their replies.")
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Rules and policies") } }
        h("div", "row-btns") {
            for ((l, u) in listOf("Earnings and payouts" to "/meet/legal/earnings", "Refunds" to "/meet/legal/refunds", "Community rules" to "/meet/legal/community", "Terms" to "https://olexweb.com/terms", "Privacy" to "https://olexweb.com/privacy"))
                h("a", "btn sm", click = { a.open(u) }) { t(l) }
        }
    }
}
