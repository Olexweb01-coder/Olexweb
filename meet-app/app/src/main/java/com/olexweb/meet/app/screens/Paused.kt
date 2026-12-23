package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONObject

/** MeetApp.jsx's Paused card: meetings held alone paused the account; one appeal at a time. */
class PausedState { var text by mutableStateOf(""); var busy by mutableStateOf(false) }

fun E.paused(p: JSONObject, s: PausedState, send: () -> Unit) = h("section", "card paused", attrs = mapOf("role" to "alert")) {
    h("div", "ch") { h("h3") { t("Your account is paused") } }
    h("p", "dim", style = mapOf("margin-top" to "0")) { t("Nobody else joined ${p.opt("limit")} of your meetings, so you can\u2019t make or start meetings for now. Everything else still works.") }
    if (p.optBoolean("appealed")) h("p") { h("b") { t("Your request was sent.") }; t(" Olexweb will check it and tell you here.") }
    else h("form", "appeal") {
        h("label", "dim", attrs = mapOf("for" to "appeal-t")) { t("Tell us why, and ask to be let back in") }
        h("textarea", "in", attrs = mapOf("id" to "appeal-t", "rows" to "3", "maxlength" to "1000", "placeholder" to "For example: I was testing my camera before my first class.")).field =
            Field(s.text, "text", { s.text = it.take(1000) }, null, "appeal")
        val off = s.busy || s.text.trim().length < 10
        h("div", "row-btns") { h("button", "btn go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else send) { t(if (s.busy) "Sending\u2026" else "Ask to be let back in") } }
    }
}
