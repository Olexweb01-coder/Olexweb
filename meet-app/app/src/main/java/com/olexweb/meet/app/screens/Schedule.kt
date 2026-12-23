package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONObject
import java.util.Calendar
import java.util.Date

/** The join-details form's settings (Guests.jsx formFrom / DEFAULT_FORM). */
data class JoinForm(val on: Boolean = false, val phone: String = "optional", val email: String = "off", val org: Boolean = false, val question: String = "", val keep: Int = 30) {
    fun json(): JSONObject = if (!on) JSONObject().put("on", false) else JSONObject().put("on", true).put("phone", phone).put("email", email).put("org", org).put("question", question).put("keep", keep)
    companion object {
        fun from(f: JSONObject?): JoinForm = if (f == null) JoinForm() else JoinForm(true, f.optString("phone", "optional"), f.optString("email", "off"), f.optBoolean("org"), f.optString("question"), if (f.has("keep") && !f.isNull("keep")) f.optInt("keep") else 30)
    }
}

/** MeetingsPage's Schedule window: what is typed and chosen, as on the website. */
class Sched(val edit: JSONObject?) {
    var title by mutableStateOf(edit?.optString("title") ?: "")
    var date by mutableStateOf(""); var time by mutableStateOf("")
    var minutes by mutableStateOf(edit?.optInt("minutes", 60)?.takeIf { it > 0 } ?: 60)
    var speakers by mutableStateOf(edit?.optString("speakers", "everyone") ?: "everyone")
    var form by mutableStateOf(JoinForm.from(edit?.optJSONObject("form")))
    var price by mutableStateOf(edit?.optDouble("price", 0.0)?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
    var membersOnly by mutableStateOf(edit?.optBoolean("membersOnly") == true)
    var kind by mutableStateOf(edit?.optString("kind")?.takeIf { it.isNotEmpty() && it != "instant" } ?: "meeting")
    var regRequired by mutableStateOf(edit?.optBoolean("regRequired") == true)
    var slug by mutableStateOf(edit?.optString("slug")?.takeIf { it != "null" } ?: "")
    var listed by mutableStateOf(edit?.optBoolean("listed") == true)
    var topic by mutableStateOf(edit?.optString("topic")?.takeIf { it != "null" } ?: "")
    var mode by mutableStateOf("audio"); var private by mutableStateOf(false); var certs by mutableStateOf(false)
    var done by mutableStateOf<JSONObject?>(null)
    var busy by mutableStateOf(false)
    init {
        val c = Calendar.getInstance()
        val at = iso(edit?.str("startsAt"))
        if (at != null) c.time = at else { c.timeInMillis = System.currentTimeMillis() + 90 * 60_000L; val mi = c.get(Calendar.MINUTE); if (mi < 30) c.set(Calendar.MINUTE, 30) else { c.set(Calendar.MINUTE, 0); c.add(Calendar.HOUR_OF_DAY, 1) }; c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0) }
        date = "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        time = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }
    fun startsAt(): Date? = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US).parse("${date}T$time") }.getOrNull()
}

val TOPICS = listOf("Design", "Tech and coding", "Business", "Marketing", "Careers", "Finance", "Writing", "Languages", "Music and arts", "Health and fitness", "Faith", "School and exams", "Other")
val LENGTHS = listOf(15, 30, 45, 60, 90, 120, 180)
fun lengthName(m: Int) = if (m < 60) "$m minutes" else if (m == 60) "1 hour" else "${m / 60} hours"
private val KEEP = listOf(30 to "30 days", 90 to "90 days", 365 to "1 year", 0 to "Until I delete them")

/** ui.jsx split(): what one ticket splits into, in kobo. */
class Split(val price: Long, val pct: Int, val olexweb: Long, val paystack: Long, val host: Long)
fun split(priceNaira: String, pct: Int = 5): Split? {
    val price = Math.round((priceNaira.toDoubleOrNull() ?: return null) * 100); if (price <= 0) return null
    val olex = Math.floorDiv(price * pct, 100L); val pay = minOf(Math.ceil(price * 150 / 10000.0).toLong() + (if (price >= 250000) 10000 else 0), 200000L)
    return Split(price, pct, olex, pay, price - olex - pay)
}
fun kobo(k: Long): String {
    val f = android.icu.text.NumberFormat.getInstance(java.util.Locale.forLanguageTag("en-NG"))
    f.minimumFractionDigits = if (k % 100 != 0L) 2 else 0; f.maximumFractionDigits = 2
    return "\u20a6" + f.format(k / 100.0)
}

/** What the Schedule window asks the app to do (pickers, saving, Pro, calendar links). */
class SchedActions(
    val save: () -> Unit, val close: () -> Unit,
    val pickDate: () -> Unit, val pickTime: () -> Unit,
    val pick: (title: String, options: List<String>, chosen: Int, done: (Int) -> Unit) -> Unit,
    val askPro: (String) -> Unit, val billing: () -> Unit,
    val copyInvite: (JSONObject) -> Unit, val open: (String) -> Unit,
    val link: (JSONObject) -> String, val host: String,
)

internal fun E.check(on: Boolean, toggle: () -> Unit, cls: String = "check", body: E.() -> Unit) =
    h("label", cls, click = toggle) { h("input", attrs = mapOf("type" to "checkbox") + if (on) mapOf("checked" to "") else emptyMap()); body() }
internal fun E.inBox(value: String, name: String, placeholder: String = "", kind: String = "text", max: Int = 80, first: Boolean = false, set: (String) -> Unit) {
    h("input", "in", attrs = mapOf("type" to kind) + if (placeholder.isNotEmpty()) mapOf("placeholder" to placeholder) else emptyMap()).field = Field(value, kind, { set(it.take(max)) }, null, name, first)
}
/** <input type=date|time> and <select>: the value as the box shows it; a tap opens Android's own chooser. */
internal fun E.chooser(tag: String, shown: String, type: String = if (tag == "select") "select" else "button", open: () -> Unit) { h(tag, "in", attrs = mapOf("value" to shown, "type" to type), click = open) }
internal fun E.fld(label: String, hint: String? = null, body: E.() -> Unit) = h("label", "fld") { h("span") { t(label) }; body(); if (hint != null) h("small") { t(hint) } }
internal fun E.lockLine(what: String, go: () -> Unit) = h("p", "lockline", attrs = mapOf("role" to "link"), style = mapOf("cursor" to "pointer"), click = go) {
    i("lock"); h("span") { h("s") { t(what) }; t(" "); h("b", "probadge") { t("PRO") }; t(" "); h("u") { t("Unlock") } }
}

/** Guests.jsx FormSettings. */
private fun E.formSettings(s: Sched, a: SchedActions) = h("div", "gf") {
    val f = s.form
    h("label", "gf-on", click = { s.form = f.copy(on = !f.on) }) {
        h("input", attrs = mapOf("type" to "checkbox") + if (f.on) mapOf("checked" to "") else emptyMap())
        h("span") { h("b") { t("Ask people for details when they join") }; h("small") { t("You get an attendance list after the meeting. Most meetings don\u2019t need this.") } }
    }
    if (f.on) h("div", "gf-body") {
        h("div", "gf-row") { h("span") { t("Name") }; h("em") { t("Always asked") } }
        fun level(label: String, v: String, set: (String) -> Unit) = h("div", "gf-row") {
            h("span") { t(label) }
            h("div", "gf-seg", attrs = mapOf("role" to "group")) { for ((k, l) in listOf("required" to "Required", "optional" to "Optional", "off" to "Don\u2019t ask")) h("button", attrs = mapOf("type" to "button", "aria-pressed" to (v == k).toString()), click = { set(k) }) { t(l) } }
        }
        level("Phone number", f.phone) { s.form = s.form.copy(phone = it) }
        level("Email", f.email) { s.form = s.form.copy(email = it) }
        h("label", "gf-check", click = { s.form = s.form.copy(org = !s.form.org) }) { h("input", attrs = mapOf("type" to "checkbox") + if (f.org) mapOf("checked" to "") else emptyMap()); t("Organisation or role (optional for them)") }
        h("label", "gf-field") { h("span") { t("Your own question (optional for them)") }
            h("input", attrs = mapOf("placeholder" to "e.g. What would you like to learn?")).field = Field(f.question, "text", { s.form = s.form.copy(question = it.take(160)) }, null, "gfq") }
        h("label", "gf-field") { h("span") { t("Keep their details for") }; h("select", attrs = mapOf("value" to (KEEP.firstOrNull { it.first == f.keep }?.second ?: "30 days")), click = { a.pick("Keep their details for", KEEP.map { it.second }, KEEP.indexOfFirst { it.first == s.form.keep }) { s.form = s.form.copy(keep = KEEP[it].first) } }) }
        h("p", "gf-note") { t("Only you see these details. Guests see exactly what\u2019s asked and how long it\u2019s kept, and they\u2019re deleted automatically after that.") }
    }
}

/** MeetingsPage.jsx's Schedule window (new, change, and the "scheduled" result), element by element. */
fun E.scheduleSheet(s: Sched, ctx: Ctx, a: SchedActions) {
    val h0 = ctx.h; val locked = lockedFor(h0)
    val pricing = h0?.optJSONObject("dash")?.optJSONObject("pricing"); val pricingOn = pricing?.optBoolean("on") == true
    val membersOn = h0?.optJSONObject("me")?.optBoolean("membersOn") == true
    val title = if (s.done != null) (if (s.edit != null) "Meeting updated" else "Meeting scheduled") else if (s.edit != null) "Change the meeting" else "Schedule a meeting"
    sheet(title, a.close, wide = true) {
        val d = s.done
        if (d != null) h("div", "stack") {
            h("p") { h("b") { t(d.optString("title")) }; h("br"); t(fmtLong(iso(d.optString("startsAt")) ?: Date()) + " (${tzName()} time)") }
            h("div", "linkbox") { h("code") { t(a.link(d)) } }
            h("div", "row-btns") {
                h("button", "btn go", click = { a.copyInvite(d) }) { t("Copy invite") }
                h("a", "btn", click = { a.open("google:" + d.optString("code")) }) { t("Google Calendar") }
                h("a", "btn", click = { a.open("ics:" + d.optString("code")) }) { t("Apple or Outlook") }
            }
            h("p", "dim") { t("Guests can add it to their calendar from the link too, with reminders built in.") }
        } else h("form", "stack") {
            fld("Name") { inBox(s.title, "title", "Team catch-up", first = true) { s.title = it } }
            h("div", "grid3") {
                val at = s.startsAt()
                fld("Date") { chooser("input", at?.let { Intl.date(it, "yyyyMMdd") } ?: "", "date", a.pickDate) }
                fld("Time (${tzName()})") { chooser("input", at?.let { Intl.date(it, "jmm").replace(Regex("^(\\d)(?=:)"), "0$1") } ?: "", "time", a.pickTime) }   // Chrome shows the hour with two digits: 03:30 PM
                fld("Length") { chooser("select", lengthName(s.minutes)) { a.pick("Length", LENGTHS.map(::lengthName), LENGTHS.indexOf(s.minutes)) { s.minutes = LENGTHS[it] } } }
            }
            h("div", "fld") {
                h("span") { t("Type") }
                h("div", "seg", attrs = mapOf("role" to "group")) {
                    for ((k, l) in listOf("meeting" to "Meeting", "one" to "One-on-one", "webinar" to "Webinar")) {
                        val off = k == "webinar" && locked && s.edit?.optString("kind") != "webinar"
                        h("button", attrs = mapOf("type" to "button", "aria-pressed" to (s.kind == k).toString()) + if (off) mapOf("disabled" to "") else emptyMap(),
                            click = { if (!off) { s.kind = k; if (k == "webinar") { s.speakers = "invited"; s.regRequired = true } } }) { t(l + if (k == "webinar" && locked) " \u00b7 Pro" else "") }
                    }
                }
                h("small", "dim") { t(when (s.kind) { "webinar" -> "You and the people you invite speak; everyone else watches, chats and raises a hand. People register first."; "one" -> "Just you and one other person."; else -> "Everyone can take part." }) }
                if (locked) lockLine("Webinars", a.billing)
            }
            check(s.regRequired, { s.regRequired = !s.regRequired }) { h("span") { t("People register first. Each person gets their own entry code on screen when they register, good for the whole meeting (one person at a time), and can add it to their calendar.") } }
            fld("Branded link (optional)", if (locked) null else "Letters, numbers and dashes, like design-class-3.") {
                h("div", "slugbox") {
                    h("span") { t(a.host + "/") }
                    val off = locked && s.edit?.optString("slug").isNullOrEmpty()
                    h("input", "in", attrs = mapOf("placeholder" to "your-link") + if (off) mapOf("disabled" to "") else emptyMap()).field =
                        if (off) null else Field(s.slug, "text", { v -> s.slug = v.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }.take(30) }, null, "slug")
                }
            }
            if (locked) lockLine("Branded links", a.billing)
            if (s.edit == null) h("div", "seg", attrs = mapOf("role" to "group")) {
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (s.mode == "audio").toString()), click = { s.mode = "audio" }) { t("Audio first") }
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (s.mode == "video").toString()), click = { if (locked) a.askPro("Video meetings") else s.mode = "video" }) { t("Video meeting"); if (locked) h("b", "probadge") { t("PRO") } }
            }
            h("div", "seg", attrs = mapOf("role" to "group")) {
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (s.speakers == "everyone").toString()), click = { s.speakers = "everyone" }) { t("Everyone can speak") }
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (s.speakers == "invited").toString()), click = { s.speakers = "invited" }) { t("Only people I let speak") }
            }
            if (s.edit == null) {
                check(s.certs, { if (!s.certs && locked) a.askPro("Certificates") else s.certs = !s.certs }) { h("span") { t("Certificates: everyone who stays at least half the meeting gets one, with its own code anyone can check${if (pricingOn) " (Pro)" else ""}. Set a price and the design in Earn.") } }
                check(s.private, { s.private = !s.private }) { h("span") { t("End-to-end encrypted: only people in the meeting can see and hear it, not even our servers.") } }
            }
            if (membersOn) check(s.membersOnly, { s.membersOnly = !s.membersOnly }) { h("span") { t("Members only: only members of your community can join. It counts towards your monthly promise.") } }
            val sealed = if (s.edit != null) s.edit.optBoolean("locked") else s.private
            if (!sealed && !s.membersOnly) {
                check(s.listed, { s.listed = !s.listed }) { h("span") { t("List publicly on Community: anyone can find this meeting by its title, your name or its topic, and register or join.") } }
                if (s.listed) fld("Topic") { chooser("select", s.topic.ifEmpty { "Choose a topic" }) { a.pick("Topic", TOPICS, TOPICS.indexOf(s.topic)) { s.topic = TOPICS[it] } } }
            }
            formSettings(s, a)
            val tick = if (pricingOn && (s.price.toDoubleOrNull() ?: 0.0) >= 100) split(s.price) else null
            if (pricingOn && !s.membersOnly) fld("Ticket price (\u20a6, empty = free)", if (tick != null) null else "People pay before they join. Add your bank in Earn first.") {
                h("input", "in", attrs = mapOf("type" to "number", "placeholder" to "Free")).field = Field(s.price, "number", { v -> s.price = v.filter { it.isDigit() || it == '.' } }, null, "price")
            }
            if (tick != null) h("div", "fees sm") {
                h("div") { h("span") { t("Ticket") }; h("b") { t(kobo(tick.price)) } }
                h("div") { h("span") { t("Paystack\u2019s fee (you pay it)") }; h("b") { t("\u2212 " + kobo(tick.paystack)) } }
                h("div") { h("span") { t("Olexweb (${tick.pct}%)") }; h("b") { t("\u2212 " + kobo(tick.olexweb)) } }
                h("div", "t") { h("span") { t("You get, per ticket") }; h("b") { t(kobo(tick.host)) } }
            }
            h("div", "row-btns") {
                h("button", "btn go", attrs = if (s.busy) mapOf("disabled" to "") else emptyMap(), click = { if (!s.busy) a.save() }) { t(if (s.busy) "Saving\u2026" else if (s.edit != null) "Save" else "Schedule") }
                h("button", "btn quiet", attrs = mapOf("type" to "button"), click = a.close) { t("Cancel") }
            }
        }
    }
}
