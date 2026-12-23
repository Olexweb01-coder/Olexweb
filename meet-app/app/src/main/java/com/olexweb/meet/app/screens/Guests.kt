package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import org.json.JSONObject
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Guests.jsx NotesPanel (reading a meeting's AI notes) and Attendance (the list of who joined). */
class NotesState(val meeting: JSONObject) {
    var n by mutableStateOf<JSONObject?>(null); var step by mutableStateOf(""); var err by mutableStateOf("")
}
class NotesActions(val close: () -> Unit = {}, val copy: () -> Unit = {}, val download: (String) -> Unit = {})

class AttendanceState(val code: String) {
    var a by mutableStateOf<JSONObject?>(null); var err by mutableStateOf(""); var busy by mutableStateOf(false)
}
class AttendanceActions(val close: () -> Unit = {}, val csv: () -> Unit = {}, val remove: () -> Unit = {})

private fun JSONObject.list(k: String) = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.opt(it) } } ?: emptyList()

/** notes.js notesText(): what Copy and Download give (Lagos time, like the website). */
fun notesText(title: String, n: JSONObject, at: String): String {
    val f = SimpleDateFormat("d MMMM yyyy 'at' HH:mm", Locale.UK).apply { timeZone = TimeZone.getTimeZone("Africa/Lagos") }
    val l = mutableListOf("# $title", "Notes from " + (iso(at)?.let { f.format(it) } ?: ""), "", n.optString("summary"))
    fun sec(h: String, items: List<String>) { if (items.isNotEmpty()) { l += ""; l += "## $h"; l += items } }
    sec("Main points", n.list("points").map { "- $it" })
    sec("Decisions", n.list("decisions").map { "- $it" })
    sec("Action items", n.list("actions").mapNotNull { it as? JSONObject }.map { a -> "- [ ] " + a.optString("what") + whoWhen(a) })
    sec("Open questions", n.list("questions").map { "- $it" })
    return l.joinToString("\n") + "\n"
}
private fun whoWhen(a: JSONObject): String {
    val p = listOf(a.str("who"), a.str("when")).filter { !it.isNullOrEmpty() }
    return if (p.isEmpty()) "" else " (" + p.joinToString(", ") + ")"
}

private fun E.modal(label: String, cls: String, close: () -> Unit, body: E.() -> Unit) =
    h("div", "ga-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to label), click = close) {
        // a tap inside the card stays in the card (the website closes only on the dark part around it)
        h("div", cls, click = {}) { body() }
    }

fun E.notesPanel(s: NotesState, a: NotesActions) {
    val title = s.meeting.optString("title")
    modal("AI notes", "ga-card ga-notes", a.close) {
        h("div", "ga-head") { h("h2") { t("AI notes" + if (title.isNotEmpty()) ": $title" else "") }; h("button", "ga-x", attrs = mapOf("aria-label" to "Close"), click = a.close) { t("\u00d7") } }
        val n = s.n; val x = n?.optJSONObject("notes")
        if (s.err.isNotEmpty()) h("p", "ga-err") { t(s.err) }
        else if (x == null) h("p", "ga-dim", attrs = mapOf("role" to "status")) { t(s.step.ifEmpty { "Getting ready\u2026" }) }
        else {
            h("p", "ga-sum") { t(x.optString("summary")) }
            for ((hd, k) in listOf("Main points" to "points", "Decisions" to "decisions", "Open questions" to "questions")) {
                val items = x.list(k); if (items.isNotEmpty()) h("section") { h("h3") { t(hd) }; h("ul") { items.forEach { h("li") { t(it.toString()) } } } }
            }
            val acts = x.list("actions").mapNotNull { it as? JSONObject }
            if (acts.isNotEmpty()) h("section") { h("h3") { t("Action items") }; h("ul") { acts.forEach { ac -> h("li") { h("b") { t(ac.optString("what")) }; whoWhen(ac).let { if (it.isNotEmpty()) t(it) } } } } }
            h("p", "ga-dim") { t("Written by ${n.str("by") ?: "Olex AI"} from the recording. Check names and numbers before sharing." + if (s.step.isNotEmpty()) " " + s.step else "") }
            h("div", "ga-acts") {
                h("button", "ga-btn ga-go", click = a.copy) { t("Copy notes") }
                h("button", "ga-btn", click = { a.download("md") }) { t("Download") }
                if (!n.str("transcript").isNullOrEmpty()) h("button", "ga-btn", click = { a.download("txt") }) { t("Transcript") }
            }
        }
    }
}

fun E.attendance(s: AttendanceState, a: AttendanceActions) {
    val d = s.a
    modal("Attendance", "ga-card", a.close) {
        h("div", "ga-head") { h("h2") { t("Attendance" + if (d != null) ": " + d.optString("title") else "") }; h("button", "ga-x", attrs = mapOf("aria-label" to "Close"), click = a.close) { t("\u00d7") } }
        if (s.err.isNotEmpty()) h("p", "ga-err") { t(s.err) }
        else if (d == null) h("p", "ga-dim") { t("Loading\u2026") }
        else {
            val people = d.list("people").mapNotNull { it as? JSONObject }; val form = d.optJSONObject("form") ?: JSONObject()
            val keep = d.str("keepUntil")?.let { iso(it) }?.let { "until " + DateFormat.getDateInstance(DateFormat.LONG).format(it) } ?: "until you delete them"
            h("p", "ga-dim") { t("${people.size} ${if (people.size == 1) "join" else "joins"}. Details are kept $keep.") }
            val phone = form.optString("phone") != "off"; val email = form.optString("email") != "off"; val org = form.optBoolean("org"); val q = form.str("question")?.takeIf { it.isNotEmpty() }
            fun time(v: String?) = v?.let { iso(it) }?.let { SimpleDateFormat("h:mm a", Locale.getDefault()).format(it).replace('\u202f', ' ') } ?: ""
            if (people.isNotEmpty()) h("div", "ga-wrap") { h("table", "ga-table") {
                h("thead") { h("tr") { h("th") { t("Name") }; if (phone) h("th") { t("Phone") }; if (email) h("th") { t("Email") }; if (org) h("th") { t("Organisation or role") }; if (q != null) h("th") { t(q) }; h("th") { t("Joined") }; h("th") { t("Left") }; h("th") { t("Minutes") } } }
                h("tbody") { people.forEach { p -> h("tr") {
                    h("td") { t(p.optString("name")) }; if (phone) h("td") { t(p.str("phone") ?: "") }; if (email) h("td") { t(p.str("email") ?: "") }
                    if (org) h("td") { t(p.str("org") ?: "") }; if (q != null) h("td") { t(p.str("answer") ?: "") }
                    h("td") { t(time(p.str("joinedAt"))) }; h("td") { t(time(p.str("leftAt"))) }; h("td") { t(p.opt("minutes")?.toString() ?: "") }
                } } }
            } } else h("p", "ga-dim") { t("Nobody joined with details.") }
            h("div", "ga-acts") {
                h("a", "ga-btn ga-go", attrs = mapOf("href" to "/api/meet/attendance?code=${s.code}&format=csv", "download" to ""), click = a.csv) { t("Download CSV (Excel, Sheets)") }
                h("button", "ga-btn ga-quiet", attrs = if (s.busy) mapOf("disabled" to "") else emptyMap(), click = if (s.busy) null else a.remove) { t("Delete the list now") }
            }
        }
    }
}
