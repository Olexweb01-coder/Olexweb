package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import com.olexweb.meet.app.look.h
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** MeetRoom.jsx before the call: the meeting's page (the lobby) and its other states (waiting, ended, left, twice, away). */
class RoomState(val code: String) {
    var info by mutableStateOf<JSONObject?>(null)          // GET /api/meet?code= (title, speakers, state, startsAt, minutes, form, price, mode, video, kind, host, hostName)
    var phase by mutableStateOf("lobby")
    var name by mutableStateOf("")
    var mic by mutableStateOf(false)
    var cam by mutableStateOf(false)
    var saver by mutableStateOf(false)
    var noise by mutableStateOf(true)
    var blur by mutableStateOf(false)
    var error by mutableStateOf("")
    var copied by mutableStateOf(false)
    var pic by mutableStateOf<String?>(null)                // their profile photo (myPicture)
    var now by mutableStateOf(System.currentTimeMillis())   // When's clock (every 30 seconds)
    var preview by mutableStateOf<Any?>(null)               // the camera's picture while "Camera on" (the call library's track)
    // after the call: the host's recording held for 10 minutes (recHold.js), and AI notes ready to make
    var held by mutableStateOf(0L)
    var notesReady by mutableStateOf(false)
    var boss by mutableStateOf(false)
    var notes by mutableStateOf<NotesState?>(null)
    // the thank-you page (WrapHead, AfterMeeting): when this device joined, the join answer (identity, rateKey, certs)
    var startedAt by mutableStateOf(0L)
    var joined by mutableStateOf<JSONObject?>(null)
    var stars by mutableStateOf(0)
    var review by mutableStateOf("")
    var share by mutableStateOf(false)
    var sent by mutableStateOf<Any?>(null)                 // true, or "gift"
    var pub by mutableStateOf<String?>(null)               // "shown" or "check"
    var count by mutableStateOf<Pair<Int, Int>?>(null)
    var rating by mutableStateOf(false)
    var rateErr by mutableStateOf("")
    var connect by mutableStateOf<JSONObject?>(null)       // "connect with the creator" (name, link), once per device
    // the host's details form, entry codes, registering, tickets and members-only meetings (MeetRoom.jsx lobby)
    var det by mutableStateOf(mapOf("phone" to "", "email" to "", "org" to "", "answer" to ""))
    var consent by mutableStateOf(false)
    var entryIn by mutableStateOf("")
    var myEntry by mutableStateOf("")
    var needReg by mutableStateOf(false)
    var needTicket by mutableStateOf(false)
    var buyer by mutableStateOf("")
    var buying by mutableStateOf(false)
    var membersOf by mutableStateOf<JSONObject?>(null)
    val reg = RegState()
}

/** RegisterBox: sign up for a scheduled meeting (reminders by email), or register for your own entry code */
class RegState {
    var name by mutableStateOf("")
    var email by mutableStateOf("")
    var done by mutableStateOf<JSONObject?>(null)
    var err by mutableStateOf("")
    var busy by mutableStateOf(false)
    var named = false                                      // the lobby's name was copied in once (name = prop default)
}

class RoomActions(
    val back: () -> Unit = {}, val copy: () -> Unit = {}, val home: () -> Unit = {},
    val mic: () -> Unit = {}, val cam: () -> Unit = {}, val saver: () -> Unit = {}, val noise: () -> Unit = {}, val blur: () -> Unit = {},
    val name: (String) -> Unit = {}, val join: () -> Unit = {}, val takeOver: () -> Unit = {}, val toLobby: () -> Unit = {},
    val calendar: (String) -> Unit = {},
    val saveHeld: () -> Unit = {}, val makeNotes: () -> Unit = {}, val notesA: NotesActions = NotesActions(),
    val star: (Int) -> Unit = {}, val review: (String) -> Unit = {}, val share: () -> Unit = {}, val rate: () -> Unit = {},
    val cert: () -> Unit = {}, val connect: () -> Unit = {}, val connectLater: () -> Unit = {}, val start: () -> Unit = {},
    val det: (String, String) -> Unit = { _, _ -> }, val consent: () -> Unit = {}, val entry: (String) -> Unit = {}, val buyer: (String) -> Unit = {},
    val buy: () -> Unit = {}, val membership: () -> Unit = {}, val signIn: () -> Unit = {},
    val regName: (String) -> Unit = {}, val regEmail: (String) -> Unit = {}, val register: (Boolean) -> Unit = {},
)

private fun dashed(e: String) = if (e.length == 8) e.take(4) + "-" + e.drop(4) else e
private fun keepWords(k: Int) = if (k != 0) (if (k == 365) "1 year" else "$k days") else "until the host deletes them"

/** RegisterBox (MeetRoom.jsx) */
private fun E.registerBox(r: RegState, required: Boolean, a: RoomActions) {
    val d = r.done
    if (d != null) { h("div", "mt-p mt-thanks") {
        val entry = d.optString("entry")
        when {
            entry.isNotEmpty() -> { t("You\u2019re registered. Your entry code is "); h("b", "mt-code") { t(entry) }; t(". It\u2019s just for you and works for the whole meeting." + if (d.optBoolean("emailed")) " We emailed it to you too." else " Keep it safe.") }
            d.optBoolean("again") -> t(if (d.optBoolean("emailed")) "You\u2019re already registered. We\u2019ve emailed your entry code again." else "You\u2019re already registered. Use the entry code you were given.")
            else -> t("You\u2019re signed up. We\u2019ll email you before it starts.")
        } }; return }
    h(if (required) "div" else "form", "mt-reg", attrs = if (required) mapOf("role" to "group", "aria-label" to "Register") else emptyMap()) {
        h("p", "mt-lab") { t(if (required) "Register to join" else "Get a reminder by email") }
        h("input", "mt-in", attrs = mapOf("maxlength" to "60", "placeholder" to "Your name")).field = Field(r.name, "text", a.regName, null, "reg-name")
        h("input", "mt-in", attrs = mapOf("type" to "email", "maxlength" to "200", "placeholder" to "you@example.com")).field = Field(r.email, "email", a.regEmail, null, "reg-email")
        if (r.err.isNotEmpty()) h("p", "mt-err", attrs = mapOf("role" to "alert")) { t(r.err) }
        h("button", "mt-btn", attrs = (if (required) mapOf("type" to "button") else emptyMap()) + if (r.busy) mapOf("disabled" to "") else emptyMap(), click = if (r.busy) null else ({ a.register(required) })) {
            t(if (required) (if (r.busy) "Registering\u2026" else "Register and get my code") else (if (r.busy) "Signing up\u2026" else "Remind me")) }
    }
}

/** WrapHead: the top of the thank-you page: a mark, the meeting, how long it ran and how many came */
private fun E.wrapHead(title: String, from: Long, peak: Int, eyebrow: String, now: Long) {
    val mins = if (from != 0L) maxOf(1, Math.round((now - from) / 60000.0).toInt()) else 0
    val long = if (mins >= 60) ("${mins / 60} h " + if (mins % 60 != 0) "${mins % 60} min" else "").trim() else "$mins min"
    h("div", "mt-wrap") {
        h("span", "mt-wrap-mark", attrs = mapOf("aria-hidden" to "true")) { repeat(6) { h("i") {} }; i("<path d=\"M5 12.5l4.5 4.5L19 7.5\" />", "") }
        h("p", "mt-wrap-eye") { t(eyebrow) }
        if (title.isNotEmpty()) h("p", "mt-wrap-title") { t(title) }
        if (mins != 0 || peak > 1) h("div", "mt-wrap-stats") {
            if (mins != 0) h("span") { i("mt.clock", ""); t("$long together") }
            if (peak > 1) h("span") { i("mt.people", ""); t("$peak people") }
        }
    }
}

private val STAR_WORDS = listOf("Tap a star", "Poor", "Could be better", "Good", "Great", "Excellent!")
/** AfterMeeting: a rating (everyone, the host too), the certificate, and for guests: connect, and host your own */
private fun E.afterMeeting(s: RoomState, a: RoomActions) {
    val info = s.joined
    h("div", "mt-after") {
        if (info != null && info.optString("rateKey").isNotEmpty()) {
            if (s.sent != null) h("p", "mt-p mt-thanks") {
                val c = s.count
                t("Thank you for rating this meeting." + (when (s.pub) { "shown" -> " Your review is on the Olexweb Meet reviews page."; "check" -> " Your review will appear on the reviews page once it\u2019s checked."; else -> "" }) +
                    (if (s.sent == "gift" && c != null) " That\u2019s ${c.first} reviews: you\u2019ve earned the Learner and critic badge and a week in the spotlight." else if (c != null && c.first < c.second) " You\u2019ve reviewed ${c.first} of ${c.second} meetings towards the Learner and critic badge." else ""))
            } else h("form", "mt-rate") {
                h("p", "mt-lab") { t("How was this meeting?") }
                h("p", "mt-stars-word", attrs = mapOf("aria-live" to "polite")) { t(STAR_WORDS[s.stars]) }
                h("div", "mt-stars", attrs = mapOf("role" to "radiogroup", "aria-label" to "Your rating")) {
                    for (n in 1..5) h("button", if (n <= s.stars) "on" else "", attrs = mapOf("type" to "button", "role" to "radio", "aria-checked" to (s.stars == n).toString(), "aria-label" to "$n " + if (n == 1) "star" else "stars"), click = { a.star(n) }) { t("\u2605") }
                }
                if (s.stars != 0) {
                    h("small", "mt-hint") { t("Signed in to Olexweb Meet? Review 20 meetings in writing to earn the Learner and critic badge and a week in the spotlight.") }
                    h("textarea", "mt-in", attrs = mapOf("rows" to "2", "maxlength" to "600", "placeholder" to "Anything to add? (optional)")).field = Field(s.review, "textarea", a.review, null, "mt-review", false)
                    if (!info.optString("identity").startsWith("h_")) h("label", "mt-hint", style = mapOf("display" to "flex", "gap" to "8px", "align-items" to "flex-start", "cursor" to "pointer"), click = a.share) {
                        h("input", "", attrs = mapOf("type" to "checkbox") + if (s.share) mapOf("checked" to "") else emptyMap(), style = mapOf("margin-top" to "3px", "flex" to "0 0 auto"))
                        h("span") { t("Show my review and first name on the Olexweb Meet reviews page" + if (s.share && s.review.trim().length < 20) " (write a sentence or two first)" else "") }
                    }
                    h("button", "mt-btn mt-go", attrs = if (s.rating) mapOf("disabled" to "") else emptyMap(), click = if (s.rating) null else a.rate) { t(if (s.rating) "Sending\u2026" else "Send rating") }
                }
                if (s.rateErr.isNotEmpty()) h("p", "mt-err", attrs = mapOf("role" to "alert")) { t(s.rateErr) }
            }
        }
        if (info != null && info.optBoolean("certs") && info.optString("rateKey").isNotEmpty()) h("a", "mt-btn mt-go", click = a.cert) { t("Get your certificate") }
        if (!s.boss) {
            s.connect?.let { c -> h("div", "mt-next mt-connect") {
                h("b") { t("${c.optString("name")} is a creator and built Olexweb Meet.") }; h("span") { t("Want to connect? Say hi on WhatsApp.") }
                h("div", "mt-row") { h("a", "mt-btn mt-go", click = a.connect) { t("Connect on WhatsApp") }; h("button", "mt-btn", click = a.connectLater) { t("Not now") } }
            } }
            h("div", "mt-next") {
                h("b") { t("Host your own meeting") }; h("span") { t("Free on Olexweb Meet: audio meetings with up to 5 cameras, chat, screen sharing and recording.") }
                h("a", "mt-btn mt-go", click = a.start) { t("Start a meeting") }
            }
        }
        // (the website's "get the app" tip: never inside the app)
    }
}

// MeetRoom.jsx initials() and tone(): the letters on a coloured circle when there's no photo
private val TONES = listOf("#8fe36a", "#6cc4ff", "#ff9b7a", "#b9a3ff", "#ffc85c", "#ff9fd0", "#5fe0c4")
internal fun initials(n: String?): String { val w = (n ?: "?").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }; return ((w.getOrNull(0)?.take(1) ?: "?") + (if (w.size > 1) w.last().take(1) else "")).uppercase() }
internal fun tone(id: String): String = TONES[id.codePoints().toArray().sum() % TONES.size]
private val PIC_OK = Regex("^(/api/meet/pic/\\d{1,12}(\\?v=[a-z0-9]{1,16})?|https://([a-z0-9-]+\\.)*(googleusercontent\\.com|licdn\\.com|githubusercontent\\.com|fbcdn\\.net|fbsbx\\.com)/[^\\s\"'<>]{1,400})$", RegexOption.IGNORE_CASE)

/** When: the planned time in Lagos (and theirs, if different), how long until it starts, and the calendar buttons. */
private fun E.whenBox(at: String, minutes: Int, host: Boolean, now: Long, a: RoomActions) {
    val t = iso(at)?.time ?: return
    val left = t - now
    fun f(tz: String) = SimpleDateFormat("EEEE d MMMM, h:mm a", Locale.UK).apply { timeZone = TimeZone.getTimeZone(tz) }.format(Date(t)).replace("AM", "am").replace("PM", "pm")
    val mine = TimeZone.getDefault().id; val lagos = f("Africa/Lagos"); val local = if (mine != "Africa/Lagos" && f(mine) != lagos) f(mine) else null
    val m = Math.round(left / 60e3).toInt(); val d = Math.floorDiv(m, 1440); val hh = Math.floorDiv(m % 1440, 60); val mm = m % 60
    val until = if (left <= 0) (if (left > -minutes * 60_000L) "Starting now" else "This was the planned time")
        else "Starts in " + listOfNotNull(d.takeIf { it != 0 }?.let { "$it day${if (it == 1) "" else "s"}" }, hh.takeIf { it != 0 }?.let { "$it hour${if (it == 1) "" else "s"}" }, if (d == 0 && mm != 0) "$mm minute${if (mm == 1) "" else "s"}" else null).joinToString(" ").ifEmpty { "under a minute" }
    h("div", "mt-when") {
        h("p", "mt-when-at") { h("b") { t(lagos) }; t(" "); h("span") { t("Lagos time") }; if (local != null) { h("br"); h("span") { t("$local your time") } } }
        h("p", "mt-when-left") { t(until) }
        if (left > 0 && !host) h("div", "mt-row mt-cal") {
            h("a", "mt-btn mt-sm", click = { a.calendar("google") }) { t("Add to Google Calendar") }
            h("a", "mt-btn mt-sm", click = { a.calendar("ics") }) { t("Apple or Outlook calendar") }
        }
    }
}

fun roomPage(s: RoomState, a: RoomActions, ctx: Ctx): E = h("div", "mt mt-solo") {
    val info = s.info
    h("header", "mt-top2") {
        h("a", "mt-back", attrs = mapOf("aria-label" to "Back"), click = a.back) { i("mt.back", ""); h("span") { t("Back") } }
        h("a", "mt-brand2", click = a.home) { draw("img", "", mapOf("width" to "30px", "height" to "30px"), same = "logo") { m -> Logo(m) }; h("span") { t("Olexweb "); h("b") { t("Meet") } } }
        h("span", "mt-sp")
        h("button", "mt-code2", attrs = mapOf("type" to "button"), click = a.copy) { i("mt.link", ""); h("span") { t(if (s.copied) "Link copied" else s.code) } }
    }
    if (info == null) return@h
    val host = info.optBoolean("host"); val title = info.optString("title"); val speakers = info.optString("speakers")
    val startsAt = info.str("startsAt"); val minutes = info.optInt("minutes", 60)
    val phase = s.phase
    val solo = phase in listOf("ended", "removed", "unavailable", "left", "waiting")
    h("main", if (solo) "mt-card" else "mt-card mt-lob2") {
        when (phase) {
            "ended" -> {
                wrapHead(title, s.startedAt, 0, "That\u2019s a wrap", s.now)
                h("h1", "mt-h mt-wrap-h") { t("This meeting has ended") }
                h("p", "mt-p mt-wrap-p") { t(if (s.boss && s.notesReady) "Your recording is saved. Olex AI can turn it into notes: a summary, decisions and action items." else "Thanks for being here. We hope it was a good one.") }
                if (s.boss && s.notesReady) h("div", "mt-row") { h("button", "mt-btn mt-go", click = a.makeNotes) { t("Make AI notes") } }
            }
            "removed" -> { h("h1", "mt-h") { t("You were removed from the meeting") }; h("p", "mt-p") { t("The host removed you. If that was a mistake, ask them for the link again.") } }
            "twice" -> {
                h("h1", "mt-h") { t("You\u2019re already in this meeting on another device") }
                h("p", "mt-p") { t("Use this device instead, or keep the call where it is. You can\u2019t be in on both at once.") }
                h("button", "mt-btn mt-go", attrs = mapOf("type" to "button"), click = a.takeOver) { t("Switch to this device") }
                h("a", "mt-btn", style = mapOf("margin-top" to "10px", "display" to "block", "text-align" to "center"), click = a.home) { t("Keep the other device") }
            }
            "away" -> {
                h("h1", "mt-h") { t("This call moved to your other device") }
                h("p", "mt-p") { t("You joined from another device, so this one left the call. Anything you were recording here was saved on this device.") }
                h("button", "mt-btn mt-go", attrs = mapOf("type" to "button"), click = a.takeOver) { t("Switch back to this device") }
            }
            "unavailable" -> { h("h1", "mt-h") { t("Meetings aren\u2019t available right now") }; h("p", "mt-p") { t("Try again in a little while.") } }
            "left" -> {
                wrapHead(title, s.startedAt, 0, "See you soon", s.now)
                h("h1", "mt-h mt-wrap-h") { t("You left the meeting") }
                if (s.held > s.now) h("p", "mt-p mt-wrap-p") {
                    t("Your recording is paused, not stopped. Join again before " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(s.held)) + " and it carries on in the same file. After that it stops and saves to this device. ")
                    h("button", "mt-link", attrs = mapOf("type" to "button"), click = a.saveHeld) { t("Stop and save it now") }
                }
                if (s.boss && s.notesReady) h("p", "mt-p mt-wrap-p") { t("Your recording is saved. Olex AI can turn it into notes: a summary, decisions and action items.") }
                h("div", "mt-row") {
                    if (s.boss && s.notesReady) h("button", "mt-btn mt-go", click = a.makeNotes) { t("Make AI notes") }
                    h("button", "mt-btn" + if (s.boss && s.notesReady) "" else " mt-go", click = a.toLobby) { t("Join again") }
                }
            }
            "waiting" -> {
                h("h1", "mt-h") { t(title) }
                if (startsAt != null) whenBox(startsAt, minutes, host, s.now, a)
                if (info.optBoolean("regRequired") && !host) {
                    if (s.myEntry.isNotEmpty()) h("p", "mt-p mt-thanks") { t("You\u2019re registered. Your entry code: "); h("b", "mt-code") { t(dashed(s.myEntry)) } } else registerBox(s.reg, true, a)
                } else if (startsAt != null && (iso(startsAt)?.time ?: 0L) > s.now) registerBox(s.reg, false, a)
                h("p", "mt-p mt-wait") { h("span", "mt-pulse", attrs = mapOf("aria-hidden" to "true")) {}; t("Waiting for the host to start the meeting. You\u2019ll go in by yourself when they do.") }
                h("div", "mt-row") { h("button", "mt-btn", click = a.toLobby) { t("Back") } }
            }
            else -> h("form", "mt-lobby") {
                h("div", "mt-gl") {
                    h("div", if (s.cam) "mt-preview on" else "mt-preview") {
                        val pv = s.preview
                        draw("video", "mt-mirror") { m -> val d = Video.draw; if (d != null && pv != null) d(pv, true, m) }
                        if (!s.cam) {
                            val pic = s.pic?.takeIf { PIC_OK.matches(it) }?.let { ctx.picture(it) }
                            if (pic != null) draw("img", "mt-av mt-av-lg mt-pic", same = "photo:" + pic) { m -> Photo(pic, m) }
                            else h("span", "mt-av mt-av-lg", style = mapOf("background" to tone(s.name.ifEmpty { "x" }))) { t(initials(s.name.ifEmpty { "?" })) }
                        }
                    }
                    val videoOk = info.optBoolean("video", true)
                    if (host || speakers == "everyone") h("div", "mt-toggles", attrs = mapOf("role" to "group", "aria-label" to "Before you join")) {
                        h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.mic.toString()), click = a.mic) { i(if (s.mic) "mt.mic" else "mt.micOff", ""); t(if (s.mic) "Mic on" else "Mic off") }
                        if (videoOk || host) h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.cam.toString()) + if (s.saver) mapOf("disabled" to "") else emptyMap(), click = if (s.saver) null else a.cam) { i(if (s.cam) "mt.cam" else "mt.camOff", ""); t(if (s.cam) "Camera on" else "Camera off") }
                        else h("span", "mt-chip mt-audiochip") { i("mt.mic", ""); t("Audio call") }
                        h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.saver.toString()), click = a.saver) { i("mt.leaf", ""); t("Data saver") }
                        h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.noise.toString()), click = a.noise) { i("mt.wave", ""); t("Noise cancellation") }
                        h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.blur.toString()), click = a.blur) { i("mt.blur", ""); t("Blur background") }
                    } else h("div", "mt-toggles") { h("button", "mt-chip", attrs = mapOf("type" to "button", "aria-pressed" to s.saver.toString()), click = a.saver) { i("mt.leaf", ""); t("Data saver") } }
                    if (s.saver) h("p", "mt-hint") { t("Data saver: you\u2019ll hear everyone and see shared screens, but not cameras. Best on a weak or costly connection.") }
                }
                h("div", "mt-gr") {
                    if (host && s.held > s.now) h("p", "mt-hint", attrs = mapOf("role" to "status")) { t("Your recording of this meeting is paused. Start again within 10 minutes of leaving and it carries on in the same file.") }
                    h("span", "mt-eyebrow") { t(if (host) "You\u2019re the host" else "You\u2019re invited") }
                    h("h1", "mt-h") { t(title) }
                    if (startsAt != null) whenBox(startsAt, minutes, host, s.now, a)
                    val form = info.optJSONObject("form"); val asks = form != null && !host
                    h("p", "mt-p") { t(if (host) "You\u2019re the host. Joining starts the meeting for everyone with the link." else if (speakers == "invited") "You\u2019ll join as a listener. Raise your hand to ask to speak, and use the chat anytime." else if (asks) "The host asks for a few details before you join. Then check your mic and camera." else "Check your name, mic and camera, then join.") }
                    h("label", "mt-lab", attrs = mapOf("for" to "mt-name")) { t("Your name") }
                    h("input", "mt-in", attrs = mapOf("id" to "mt-name", "maxlength" to "40", "placeholder" to "How others will see you")).field = Field(s.name, "text", a.name, a.join, "mt-name")
                    if (asks && form != null) h("div", "mt-asks") {
                        fun opt(k: String) = form.optString(k)
                        if (opt("phone") != "off") { h("label", "mt-lab", attrs = mapOf("for" to "mt-phone")) { t("Phone number" + if (opt("phone") == "optional") " (optional)" else "") }
                            h("input", "mt-in", attrs = mapOf("id" to "mt-phone", "type" to "tel", "maxlength" to "30", "placeholder" to "+234 801 234 5678")).field = Field(s.det["phone"] ?: "", "tel", { a.det("phone", it) }, null, "mt-phone") }
                        if (opt("email") != "off") { h("label", "mt-lab", attrs = mapOf("for" to "mt-email")) { t("Email" + if (opt("email") == "optional") " (optional)" else "") }
                            h("input", "mt-in", attrs = mapOf("id" to "mt-email", "type" to "email", "maxlength" to "200", "placeholder" to "you@example.com")).field = Field(s.det["email"] ?: "", "email", { a.det("email", it) }, null, "mt-email") }
                        if (form.optBoolean("org")) { h("label", "mt-lab", attrs = mapOf("for" to "mt-org")) { t("Organisation or role (optional)") }
                            h("input", "mt-in", attrs = mapOf("id" to "mt-org", "maxlength" to "100")).field = Field(s.det["org"] ?: "", "text", { a.det("org", it) }, null, "mt-org") }
                        if (opt("question").isNotEmpty()) { h("label", "mt-lab", attrs = mapOf("for" to "mt-ans")) { t(opt("question") + " (optional)") }
                            h("input", "mt-in", attrs = mapOf("id" to "mt-ans", "maxlength" to "500")).field = Field(s.det["answer"] ?: "", "text", { a.det("answer", it) }, null, "mt-ans") }
                        val keep = form.optInt("keep", 0)
                        h("label", "mt-consent", click = a.consent) { h("input", attrs = mapOf("type" to "checkbox") + if (s.consent) mapOf("checked" to "") else emptyMap())
                            h("span") { t("Share these details with the host of this meeting. Only the host sees them. They\u2019re kept ${keepWords(keep)}${if (keep != 0) " after the meeting" else ""}, then deleted.") } }
                    }
                    if (s.error.isNotEmpty()) h("p", "mt-err", attrs = mapOf("role" to "alert")) { t(s.error) }
                    s.membersOf?.let { mo -> h("div", "mt-asks") {
                        if (mo.optString("handle").isNotEmpty()) h("a", "mt-btn", click = a.membership) { t("See the membership") }
                        if (!mo.optBoolean("signedIn")) h("a", "mt-btn", click = a.signIn) { t("Sign in") }
                    } }
                    val price = info.optInt("price", 0); val regRequired = info.optBoolean("regRequired")
                    if (!host && (regRequired || price > 0 || s.needReg)) h("div", "mt-asks") {
                        h("label", "mt-lab", attrs = mapOf("for" to "mt-entry")) { t(if (s.myEntry.isNotEmpty()) "Your entry code: ${dashed(s.myEntry)}" else "Have an entry code? (from your email)") }
                        if (s.myEntry.isEmpty()) h("input", "mt-in", attrs = mapOf("id" to "mt-entry", "maxlength" to "12", "autocapitalize" to "characters", "placeholder" to "ABCD-2345")).field = Field(s.entryIn, "caps", a.entry, null, "mt-entry")
                    }
                    if (!host && (regRequired || s.needReg) && s.myEntry.isEmpty()) registerBox(s.reg, true, a)
                    if (s.needTicket || (price > 0 && !host)) h("div", "mt-asks") {
                        val naira = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(price)
                        h("p", "mt-lab") { t("Ticket: \u20a6$naira" + if (s.needTicket) "" else " (if you already have one, just join)") }
                        h("input", "mt-in", attrs = mapOf("type" to "email", "maxlength" to "200", "placeholder" to "Your email (for your ticket)")).field = Field(s.buyer, "email", a.buyer, null, "mt-buyer")
                        val off = s.buying || s.name.isBlank() || s.buyer.isBlank()
                        h("button", "mt-btn", attrs = mapOf("type" to "button") + if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.buy) { t(if (s.buying) "Opening Paystack\u2026" else "Buy a ticket (\u20a6$naira)") }
                    }
                    if (host && info.optString("kind") != "one") h("p", "mt-hint") { t("Up to 100 people join free. If more come, you choose whether to let them in: each extra person is billed for every 30 minutes they stay, on one invoice after the meeting. You\u2019ll be told at 80 and 90 people.") }
                    val joining = phase == "joining"
                    h("button", "mt-btn mt-go", attrs = mapOf("type" to "submit") + if (joining) mapOf("disabled" to "") else emptyMap(), click = if (joining) null else a.join) { t(if (joining) "Joining\u2026" else if (host) "Start the meeting" else "Join the meeting") }
                    h("p", "mt-trust") { t("No account needed to join \u00b7 encrypted in transit \u00b7 works on mobile data") }
                }
            }
        }
        if (phase == "ended" || phase == "left") afterMeeting(s, a)
    }
    s.notes?.let { notesPanel(it, a.notesA) }
}
