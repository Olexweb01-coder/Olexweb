package com.olexweb.meet.app.screens

import com.olexweb.meet.app.look.Tick
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import com.olexweb.meet.app.look.h

/** One person on the call screen (P2PCall.list()), as plain values; [video] and [screen] are the call library's pictures. */
// compared by what it holds: the same people again (twice a second) redraw nothing
data class CallPerson(
    val id: String, val me: Boolean = false, val name: String = "Guest", val host: Boolean = false, val co: Boolean = false, val camOk: Boolean = true,
    val mic: Boolean = false, val camOn: Boolean = false, val hand: Long = 0, val speak: Boolean = false, val ask: Boolean = false,
    val link: String = "ok", val pic: String? = null, val keyOk: Boolean? = null, val keyChanged: Boolean = false,
    val video: Any? = null, val screen: Any? = null, val rec: String = "", val notes: Boolean = false, val cc: Boolean = false,
)
class Msg(val id: Long, val who: String, val name: String, val text: String)
class Floater(val id: Long, val e: String, val who: String, val x: Double)

/** P2PRoom.jsx: the call screen's state. The call itself fills [people] and the marks; the rest is this screen's own. */
class CallState(val code: String, val title: String, val link: String) {
    var people by mutableStateOf<List<CallPerson>>(emptyList())
    var speaking by mutableStateOf<Set<String>>(emptySet())
    var wsUp by mutableStateOf(true)
    var secured by mutableStateOf(false)
    var keyBad by mutableStateOf(false)
    var myKeyOk by mutableStateOf<Boolean?>(null)
    var hostAway by mutableStateOf<String?>(null)
    var host by mutableStateOf(false)
    var boss by mutableStateOf(false)
    var videoOn by mutableStateOf(true)
    var canSpeakNow by mutableStateOf(false)
    var bytes by mutableStateOf<Long?>(null)
    var monthBytes by mutableStateOf(0L)
    var dataShow by mutableStateOf("call")
    var startedAt by mutableStateOf(System.currentTimeMillis())
    var now by mutableStateOf(System.currentTimeMillis())
    var panel by mutableStateOf<String?>(null)
    var pop by mutableStateOf<String?>(null)
    var messages by mutableStateOf<List<Msg>>(emptyList())
    var unread by mutableStateOf(0)
    var toasts by mutableStateOf<List<Pair<Long, String>>>(emptyList())
    var floats by mutableStateOf<List<Floater>>(emptyList())
    var leaving by mutableStateOf(false)
    var security by mutableStateOf(false)
    var safety by mutableStateOf<Pair<String, Int>?>(null)
    var saver by mutableStateOf(false)
    var noise by mutableStateOf(true)
    var blur by mutableStateOf(false)
    var toolsNew by mutableStateOf(false)
    var text by mutableStateOf("")
    var picker by mutableStateOf(false)
    var speakers by mutableStateOf("everyone")
    var pro by mutableStateOf(false)
    var videoSwitch by mutableStateOf(false)
    var sharingMe by mutableStateOf(false)
    var reporting by mutableStateOf(false)
    var repReason by mutableStateOf("")
    var repNote by mutableStateOf("")
    var repBusy by mutableStateOf(false)
    var files by mutableStateOf<List<com.olexweb.meet.app.call.Files.Item>>(emptyList())
    /** ProSheet.jsx: the locked Pro feature being asked about ("" = closed); step "" | "go" | "wait" */
    var proAsk by mutableStateOf("")
    var proStep by mutableStateOf("")
    var proPrice by mutableStateOf("")
    var monthPrice by mutableStateOf("")
    var live: com.olexweb.meet.app.call.Live? = null
    // PollMaker
    var pollMake by mutableStateOf(false)
    var pmQ by mutableStateOf(""); var pmOpts by mutableStateOf(listOf("", "")); var pmQuiz by mutableStateOf(false); var pmAnswer by mutableStateOf(0)
    var qaText by mutableStateOf("")
    /** P2PCaptions.jsx: the last two speakers' lines; ccHide = this person hid them */
    var ccLines by mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    var ccHide by mutableStateOf(false)
    /** Slides.jsx: presenting (slide n of count), 0 = not presenting */
    var deckN by mutableStateOf(0); var deckCount by mutableStateOf(0)
    // recording and AI notes (P2PRoom rec, askRec, recAudio, recHigh, noting, notesReady, showNotes)
    class Rec(val at: Long, val audioOnly: Boolean, val pausedAt: Long = 0, val pausedTotal: Long = 0)
    var rec by mutableStateOf<Rec?>(null)
    var askRec by mutableStateOf(false); var recAudio by mutableStateOf(false); var recHigh by mutableStateOf(false)
    var noting by mutableStateOf(false); var notesReady by mutableStateOf(false)
    var notes by mutableStateOf<NotesState?>(null)
    var audioStart by mutableStateOf(false)
    /** WhyCard.jsx: why something can't work, and the way out */
    class Why(val title: String, val text: String, val steps: List<String> = emptyList(), val actions: List<Triple<String, Boolean, () -> Unit>> = emptyList())
    var why by mutableStateOf<Why?>(null)
    // Music.jsx MusicBox: 0 off, 1 the box is open, 2 playing with the box hidden
    // breakout rooms (P2PRoom br, brMake, inRoom)
    var br by mutableStateOf<org.json.JSONObject?>(null); var inRoom by mutableStateOf(0); var brMake by mutableStateOf(false)
    var brN by mutableStateOf(2); var brMins by mutableStateOf(10); var brBusy by mutableStateOf(false)
    var music by mutableStateOf(0)
    var muList by mutableStateOf<List<Pair<Any, String>>>(emptyList()); var muI by mutableStateOf(0); var muPlaying by mutableStateOf(false)
    var muVol by mutableStateOf(35); var muDuck by mutableStateOf(true); var muListen by mutableStateOf(false)
    val zoom = Zoom()
}

class CallActions(
    val mic: () -> Unit = {}, val cam: () -> Unit = {}, val hand: () -> Unit = {}, val react: (String) -> Unit = {}, val send: () -> Unit = {},
    val panel: (String?) -> Unit = {}, val pop: (String?) -> Unit = {}, val saver: () -> Unit = {}, val leave: () -> Unit = {}, val end: () -> Unit = {},
    val stay: () -> Unit = {}, val security: (Boolean) -> Unit = {}, val noise: () -> Unit = {}, val blur: () -> Unit = {}, val copyLink: () -> Unit = {}, val home: () -> Unit = {},
    val invite: () -> Unit = {}, val hostDo: (String, CallPerson) -> Unit = { _, _ -> }, val muteAll: () -> Unit = {}, val askCam: () -> Unit = {},
    val text: (String) -> Unit = {}, val picker: () -> Unit = {}, val emoji: (String) -> Unit = {}, val data: () -> Unit = {}, val video: () -> Unit = {},
    val report: () -> Unit = {}, val share: () -> Unit = {}, val full: () -> Unit = {}, val mini: () -> Unit = {}, val sendReport: (String, String, (Boolean) -> Unit) -> Unit = { _, _, _ -> },
    val pickFile: () -> Unit = {}, val getFile: (com.olexweb.meet.app.call.Files.Item) -> Unit = {}, val stopFile: (String) -> Unit = {}, val unshare: (String) -> Unit = {},
    val openFile: (com.olexweb.meet.app.call.Files.Item) -> Unit = {}, val saveFile: (com.olexweb.meet.app.call.Files.Item) -> Unit = {},
    val slides: () -> Unit = {}, val slideGo: (Int) -> Unit = {}, val slidesStop: () -> Unit = {}, val captions: () -> Unit = {},
    val proPay: () -> Unit = {}, val proCheck: () -> Unit = {}, val proMonthly: () -> Unit = {},
    /** a tool this test version doesn't have yet (recording, slides, files, polls…): says so */
    val rec: () -> Unit = {}, val recPause: () -> Unit = {}, val recGo: (Boolean) -> Unit = {}, val aiNotes: () -> Unit = {}, val makeNotes: () -> Unit = {},
    val notesA: NotesActions = NotesActions(),
    val muPick: () -> Unit = {}, val muToggle: () -> Unit = {}, val muNext: () -> Unit = {}, val muVol: (Int) -> Unit = {}, val muDuck: (Boolean) -> Unit = {}, val muListen: (Boolean) -> Unit = {}, val muStop: () -> Unit = {},
    val moveTo: (Int) -> Unit = {}, val brStart: () -> Unit = {}, val brEnd: () -> Unit = {}, val brMins: () -> Unit = {},
    val soon: (String) -> Unit = {},
)

/** How the screen shows a picture from the call (set by the call screen's activity; the tests have none). */
object Video {
    var draw: (@Composable (Any, Boolean, Modifier) -> Unit)? = null
    /** a shared screen: the whole picture (object-fit: contain), zoomed by [Zoom] when someone else shares */
    var share: (@Composable (Any, Zoom?, Modifier) -> Unit)? = null
}

/**
 * ShareZoom.jsx: zoom into a shared screen to read small text or diagrams. Pinch or double-tap, drag to move around,
 * and the - / Fit / + buttons; full screen too. Zooming makes the picture itself bigger (up to 5 times).
 */
class Zoom {
    companion object { const val MAX = 5f; const val STEP = 1.5f }
    var s by mutableStateOf(1f); var x by mutableStateOf(0f); var y by mutableStateOf(0f)
    var full by mutableStateOf(false)
    var hint by mutableStateOf(false)
    // the box and the picture's own size inside it (no black bars), set by the picture as it's laid out
    var W = 0f; var H = 0f; var cw = 0f; var ch = 0f
    private var placed = false
    fun shown() = (Math.round(s * 10) / 10f)
    fun apply() {
        s = s.coerceIn(1f, MAX)
        val w = cw * s; val h = ch * s
        if (s == 1f || !placed) { x = (W - w) / 2; y = (H - h) / 2; placed = s != 1f }
        x = if (w <= W) (W - w) / 2 else x.coerceIn(W - w, 0f); y = if (h <= H) (H - h) / 2 else y.coerceIn(H - h, 0f)
    }
    /** zoom to [ns], keeping the point (px, py) inside the box where it is */
    fun zoomAt(ns: Float, px0: Float? = null, py0: Float? = null) {
        if (W <= 0f) return
        val n = ns.coerceIn(1f, MAX)
        if (s == 1f || !placed) { x = (W - cw) / 2; y = (H - ch) / 2; placed = true }
        val px = px0 ?: (W / 2); val py = py0 ?: (H / 2)
        x = px - ((px - x) * n) / s; y = py - ((py - y) * n) / s; s = n
        apply()
    }
    fun pan(dx: Float, dy: Float) { if (s > 1f) { x += dx; y += dy; apply() } }
}

val REACTIONS = listOf("\uD83D\uDC4D", "\uD83D\uDC4F", "\uD83D\uDE02", "\u2764\uFE0F", "\uD83C\uDF89", "\uD83D\uDE2E")
val EMOJI = listOf("😀", "😂", "🤣", "😊", "😍", "🥰", "😎", "🤩", "😉", "🙂", "🤔", "😮", "😅", "😢", "😭", "😡", "🥳", "😴", "🙏", "👍", "👎", "👏", "🙌", "👋",
    "💪", "🔥", "✨", "🎉", "❤️", "💯", "✅", "❌", "👀", "🤝", "💡", "📌")
private val ONLY_EMOJI = Regex("^(?:\\p{So}|\\p{Sk}|[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]|\\u200d|\\ufe0f|\\s)+$")
private const val PHONE_TILES = 8

/** 2.5 → "2.5", 2.0 → "2" (the website writes the number as JavaScript does) */
fun fmtZ(v: Float): String = if (v == Math.floor(v.toDouble()).toFloat()) v.toInt().toString() else v.toString()
fun clock(ms: Long): String { val s = maxOf(0L, ms / 1000); val h = s / 3600; val m = (s % 3600) / 60; val x = s % 60; return (if (h > 0) "$h:" + m.toString().padStart(2, '0') else "$m") + ":" + x.toString().padStart(2, '0') }
fun fmtBytes(b: Long): String = when {
    b < 1024L * 1024 -> "${maxOf(0, Math.round(b / 1024.0))} KB"
    b < 1024L * 1024 * 1024 -> { val mb = b / (1024.0 * 1024); if (b < 10L * 1024 * 1024) "%.1f MB".format(java.util.Locale.US, mb) else "%.0f MB".format(java.util.Locale.US, mb) }
    else -> "%.2f GB".format(java.util.Locale.US, b / (1024.0 * 1024 * 1024))
}

private fun E.vid(track: Any?, mirror: Boolean) {
    draw("video", if (mirror) "mt-mirror" else "") { m -> val d = Video.draw; if (d != null && track != null) d(track, mirror, m) }
}

private fun E.tile(p: CallPerson, speaking: Boolean, saver: Boolean, ctx: Ctx) {
    h("div", "mt-tile" + (if (speaking) " mt-speaking" else "") + (if (p.video != null) " mt-has-video" else ""),
        attrs = mapOf("data-id" to p.id, "data-name" to p.name + (if (p.me) " (you)" else ""), "data-tone" to tone(p.id), "data-initials" to initials(p.name)) + (if (p.host) mapOf("data-host" to "1") else emptyMap())) {
        val pic = p.pic?.let { ctx.picture(it) }
        if (p.video != null) vid(p.video, p.me)
        else if (pic != null) draw("img", "mt-av mt-pic", same = "photo:" + pic) { m -> Photo(pic, m) }
        else h("span", "mt-av", style = mapOf("background" to tone(p.id))) { t(initials(p.name)) }
        if (p.video == null && p.camOn && saver && !p.me) h("span", "mt-saved") { t("Video paused (Data saver)") }
        h("span", "mt-name") {
            if (!p.mic) h("i", "mt-mute", attrs = mapOf("aria-label" to "Muted")) { i("mt.micOff", "") }
            h("span", "mt-nm") { t(p.name + if (p.me) " (you)" else "") }
            if (p.host) h("em") { t("Host") } else if (p.co) h("em") { t("Co-host") }
        }
        if (p.hand != 0L) h("span", "mt-hand", attrs = mapOf("aria-label" to "Hand raised")) { i("mt.hand", "") }
        if (p.link == "joining") h("span", "mt-away") { t("Connecting\u2026") } else if (p.link == "weak") h("span", "mt-weak", attrs = mapOf("aria-label" to "Weak connection")) { i("mt.weak", "") }
    }
}

private fun E.chat(s: CallState, a: CallActions, myId: String) {
    h("div", "mt-chat") {
        h("div", "mt-msgs") {
            if (s.messages.isEmpty()) h("p", "mt-empty") { t("Messages here go to everyone in the meeting. They disappear when it ends.") }
            else s.messages.forEachIndexed { k, m ->
                val same = k > 0 && s.messages[k - 1].who == m.who
                val big = m.text.length <= 12 && ONLY_EMOJI.matches(m.text)
                h("div", "mt-msg" + (if (m.who == myId) " mt-mine" else "") + (if (same) " mt-same" else "") + (if (big) " mt-big" else "")) {
                    if (!same) h("b") { t(if (m.who == myId) "You" else m.name) }
                    h("p") { t(m.text) }
                }
            }
        }
        if (s.picker) h("div", "mt-emoji", attrs = mapOf("role" to "group", "aria-label" to "Emoji")) { for (e in EMOJI) h("button", attrs = mapOf("type" to "button", "aria-label" to e), click = { a.emoji(e) }) { t(e) } }
        h("form", "mt-send") {
            h("button", "mt-btn mt-icon mt-ghost" + if (s.picker) " mt-picked" else "", attrs = mapOf("type" to "button", "aria-label" to "Emoji", "aria-expanded" to s.picker.toString()), click = a.picker) { i("mt.smile", "") }
            h("textarea", "mt-in", attrs = mapOf("rows" to "1", "maxlength" to "1000", "placeholder" to "Message everyone", "aria-label" to "Message everyone")).field = Field(s.text, "text", a.text, a.send, "mt-chat-in")
            val empty = s.text.isBlank()
            h("button", "mt-btn mt-go mt-icon", attrs = mapOf("aria-label" to "Send") + if (empty) mapOf("disabled" to "") else emptyMap(), click = if (empty) null else a.send) { i("mt.send", "") }
        }
    }
}

fun callPage(s: CallState, a: CallActions, ctx: Ctx): E = h("div", "mt mt-in-room" + if (s.panel != null) " mt-panel-on" else "") {
    val all = s.people; val me = all.firstOrNull() ?: CallPerson("me", me = true)
    val host = s.host; val boss = s.boss; val canSpeak = me.speak || boss
    val audioFirst = !s.videoOn; val camOk = canSpeak && me.camOk; val canAsk = canSpeak && !camOk && audioFirst
    val share = all.firstOrNull { it.screen != null }
    val speakers = all.filter { it.host || it.co || it.speak || (it.me && canSpeak) }
    val listeners = all.filter { it !in speakers }
    val order = speakers.sortedWith(compareByDescending<CallPerson> { if (it.me) 1 else 0 }.thenByDescending { if (it.host) 1 else 0 })
    val tiles = order.take(PHONE_TILES); val hidden = order.size - tiles.size
    val hands = all.filter { !it.me && it.hand != 0L }.sortedBy { it.hand }
    val weak = all.any { it.link == "weak" }
    val bosses = all.filter { it.host || it.co }
    val pop = s.pop; val panel = s.panel

    h("header", "mt-top") {
        h("div", "mt-title") {
            h("span", "mt-brand3", attrs = mapOf("aria-label" to "Olexweb Meet")) { draw("img", "", same = "logo") { m -> Logo(m) }; h("span") { t("Olexweb "); h("b") { t("Meet") } } }
            h("b") { t(s.title) }
            h("span", "mt-time") { tt { clock(Tick.now - s.startedAt) } }
            s.bytes?.let { b ->
                h("button", "mt-recbadge mt-datameter", attrs = mapOf("type" to "button"), click = a.data,
                    style = mapOf("cursor" to "pointer", "border" to "0", "font" to "inherit", "font-size" to "12.5px", "font-weight" to "700", "color" to "inherit", "background" to "rgba(242,239,233,.08)", "margin-left" to "6px", "min-height" to "24px")) {
                    h("span", attrs = mapOf("aria-hidden" to "true")) { t("\u21C5") }; t(if (s.dataShow == "call") fmtBytes(b) else "${fmtBytes(s.monthBytes)} this month")
                }
            }
            val recording = s.rec != null || all.any { (it.host || it.co) && it.rec.isNotEmpty() }
            val recPaused = s.rec?.let { it.pausedAt != 0L } ?: (all.any { (it.host || it.co) && it.rec == "paused" } && all.none { (it.host || it.co) && it.rec == "on" })
            if (recording) h("span", "mt-recbadge" + if (recPaused) " mt-paused" else "", attrs = mapOf("role" to "status")) {
                h("i", attrs = mapOf("aria-hidden" to "true")) {}
                if (recPaused) { h("span", "mt-tl") { t("Recording paused") }; h("span", "mt-ts") { t("Paused") } } else { h("span", "mt-tl") { t("Recording") }; h("span", "mt-ts") { t("REC") } }
            }
            if (s.noting || all.any { (it.host || it.co) && it.notes }) h("span", "mt-recbadge mt-notesbadge", attrs = mapOf("role" to "status", "title" to "AI notes are on", "aria-label" to "AI notes are on")) {
                h("i", attrs = mapOf("aria-hidden" to "true")) {}; h("span", "mt-tl") { t("AI notes") }; h("span", "mt-ts") { t("AI") } }
            val keyBad = s.keyBad
            h("button", "mt-recbadge mt-notesbadge mt-secbtn" + if (keyBad) " mt-keybad" else "", attrs = mapOf("type" to "button"), click = { a.security(true) }) {
                if (keyBad) { t("\u26A0"); h("span", "mt-tl") { t(" Check security") } }
                else if (s.secured) { t("\uD83D\uDD12"); h("span", "mt-tl") { t(" Encrypted") } }
                else { h("span", "mt-tl") { t("Securing\u2026") }; h("span", "mt-ts") { t("\u2026") } }
            }
        }
        h("div", "mt-top-end") {
            h("button", "mt-btn mt-sm mt-apphome", attrs = mapOf("aria-label" to "Meet home (the call carries on)"), click = a.home) {
                i("<svg class=\"i\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M4 11.5 12 5l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5h-5v5H5a1 1 0 0 1-1-1z\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\" stroke-linejoin=\"round\"/></svg>")
            }
            h("span", "mt-count") { i("mt.people", ""); t(all.size.toString()) }
            h("button", "mt-btn mt-sm", click = a.copyLink) { i("mt.link", ""); h("span") { t("Copy link") } }
        }
    }

    if (!s.wsUp && s.now - s.startedAt > 3000) h("p", "mt-banner", attrs = mapOf("role" to "status")) { t("Reconnecting\u2026 Your call keeps going: voices travel straight between devices.") }
    else if (s.hostAway != null) h("p", "mt-banner", attrs = mapOf("role" to "status")) { t("${s.hostAway} (the host) lost their connection. Their place is held while they reconnect, and the meeting carries on.") }
    else if (weak) h("p", "mt-banner mt-warn", attrs = mapOf("role" to "status")) {
        i("mt.weak", ""); t("Someone\u2019s connection is weak.")
        if (!s.saver) { t(" "); h("button", "mt-link", click = a.saver) { t("Turn on Data saver") }; t(" to keep voices clear.") } else t(" Voices come first.")
    }
    val br = s.br
    if (br != null || s.inRoom != 0) h("div", "mt-banner mt-brbar", attrs = mapOf("role" to "status")) {
        h("span") {
            h("b") { t(if (s.inRoom != 0) "Room ${s.inRoom}" else "Breakout rooms are open") }
            if (br != null) tt { val left = br.optLong("until") - Tick.now; " \u00b7 ${maxOf(0, Math.floorDiv(left, 60000L))}:${maxOf(0, Math.floorDiv(left, 1000L) % 60).toString().padStart(2, '0')} left" }
        }
        if (boss && br != null) h("span", "mt-brrooms") {
            if (s.inRoom != 0) h("button", "mt-link", click = { a.moveTo(0) }) { t("Main room") }
            for (k in 1..br.optInt("n")) if (k != s.inRoom) h("button", "mt-link", click = { a.moveTo(k) }) { t("Room $k") }
            if (host) h("button", "mt-link", click = a.brEnd) { t("Bring everyone back") }
        }
    }
    if (boss && s.notesReady) h("p", "mt-banner", attrs = mapOf("role" to "status")) {
        t("Your recording is ready for AI notes. "); h("button", "mt-link", click = a.makeNotes) { t("Make AI notes") }
        h("button", "mt-x mt-x-sm", attrs = mapOf("aria-label" to "Hide"), click = { s.notesReady = false }) { i("mt.close", "") }
    }

    h("div", "mt-body") {
        h("main", "mt-stage" + if (share != null) " mt-sharing" else "", attrs = mapOf("aria-label" to "People in the meeting")) {
            h("div", "mt-floats", attrs = mapOf("aria-hidden" to "true")) { for (f in s.floats) h("span", "mt-float", style = mapOf("left" to "${f.x}%")) { h("b") { t(f.e) }; h("small") { t(f.who) } } }
            if (share != null) {
                val z = s.zoom; val zs = z.shown(); val zf = z.full; val zh = z.hint
                h("div", "mt-share" + if (share.me) "" else " mt-zoomable", style = if (zf && !share.me) mapOf("position" to "fixed", "inset" to "0", "z-index" to "100", "border-radius" to "0", "border" to "0", "width" to "100vw", "height" to "100vh") else emptyMap()) {
                    val tr = share.screen
                    draw("video", "") { m -> val d = Video.share; if (d != null && tr != null) d(tr, if (share.me) null else z, m) }
                    h("span", "mt-name") { t(if (share.me) "You are sharing your screen" else "${share.name.ifEmpty { "Someone" }} is sharing") }
                    if (!share.me) {
                        if (zh && zs == 1f) h("span", "mt-zhint") { t("Pinch, double-tap or scroll to zoom") }
                        h("div", "mt-zbar", attrs = mapOf("role" to "group", "aria-label" to "Zoom the shared screen")) {
                            fun off(b: Boolean) = if (b) mapOf("disabled" to "") else emptyMap()
                            h("button", attrs = mapOf("type" to "button", "aria-label" to "Zoom out") + off(zs <= 1f), click = if (zs <= 1f) null else ({ z.zoomAt(z.s / Zoom.STEP) })) { t("\u2212") }
                            h("button", "mt-zfit", attrs = mapOf("type" to "button", "aria-label" to "Fit the whole screen") + off(zs <= 1f), click = if (zs <= 1f) null else ({ z.zoomAt(1f) })) { t(if (zs > 1f) "${fmtZ(zs)}\u00d7" else "Fit") }
                            h("button", attrs = mapOf("type" to "button", "aria-label" to "Zoom in") + off(zs >= Zoom.MAX), click = if (zs >= Zoom.MAX) null else ({ z.zoomAt(z.s * Zoom.STEP) })) { t("+") }
                            h("button", attrs = mapOf("type" to "button", "aria-label" to if (zf) "Exit full screen" else "Full screen"), click = a.full) { t(if (zf) "\u2921" else "\u2922") }
                        }
                    }
                }
            }
            val more = hidden > 0 || listeners.isNotEmpty()
            h("div", "mt-grid", attrs = mapOf("data-n" to minOf(tiles.size + (if (more) 1 else 0), PHONE_TILES).toString())) {
                for (p in tiles) tile(p, p.id in s.speaking, s.saver, ctx)
                if (more) h("button", "mt-tile mt-more", attrs = mapOf("data-id" to "more"), click = { a.panel("people") }) {
                    if (hidden > 0) h("b") { t("$hidden more on stage") }
                    if (listeners.isNotEmpty()) h("span") { t("${listeners.size} listening") }
                }
            }
            if (panel != "chat") pollCard(s, boss, false)
            // P2PCaptions.jsx: phones see everyone's captions; their own speech isn't captioned here, as on the website
            val ccOn = all.any { (it.host || it.co) && it.cc }
            if (ccOn && !s.ccHide) h("div", "mt-cc", attrs = mapOf("role" to "log", "aria-live" to "polite", "aria-label" to "Live captions")) {
                if (s.ccLines.isNotEmpty()) for ((_, name, text) in s.ccLines.reversed()) h("p") { h("b") { t(name) }; t(" " + text) }
                else h("p", "mt-cc-hint") { t("Live captions are on. Speech is turned into text on each speaker\u2019s own device, so the call stays private.") }
                if (canSpeak && me.mic) h("p", "mt-cc-hint") { t("Your speech can\u2019t be captioned on this device. Use Chrome on a computer for that. You still see everyone else\u2019s.") }
            }
        }
        if (panel != null) h("aside", "mt-panel", attrs = mapOf("aria-label" to if (panel == "chat") "Chat" else if (panel == "qa") "Questions" else "People")) {
            h("div", "mt-panel-h") { h("h2") { t(if (panel == "chat") "Chat" else if (panel == "qa") "Questions" else "People (${all.size})") }; h("button", "mt-x", attrs = mapOf("aria-label" to "Close"), click = { a.panel(null) }) { i("mt.close", "") } }
            if (panel == "qa") qaPanel(s, boss, me.id)
            else if (panel == "chat") {
                pollCard(s, boss, true)
                if (s.files.isNotEmpty() || boss) filesBox(s, a, boss)
                chat(s, a, me.id)
            }
            else {
                if (boss) h("div", "mt-muteall") {
                    val on = all.count { !it.me && it.mic }
                    h("span") { t(if (on > 0) "$on mics on" else "Everyone else is muted") }
                    h("button", "mt-btn mt-sm mt-mutebtn", attrs = if (on == 0) mapOf("disabled" to "") else emptyMap(), click = if (on == 0) null else a.muteAll) { i("mt.micOff", ""); t("Mute everyone") }
                }
                h("ul", "mt-people") {
                    for (p in hands + all.filter { it !in hands }) {
                        val speaks = p.host || p.co || p.speak; val canSteer = boss && !p.me && !p.host && (host || !p.co)
                        h("li") {
                            h("span", "mt-av mt-av-sm", style = mapOf("background" to tone(p.id))) { t(initials(p.name)) }
                            h("span", "mt-who") {
                                h("b") { t(p.name + if (p.me) " (you)" else "") }
                                h("small") { t((if (p.host) "Host" else if (p.co) "Co-host" else if (speaks) "Can speak" else "Listening") + (if (p.hand != 0L) ", hand raised" else "") +
                                    (if (audioFirst && !p.host && !p.co) (if (p.ask && !p.camOk) ", asks to use their camera" else if (p.camOk && speaks) ", camera allowed" else "") else "") +
                                    (if (p.link == "joining") ", connecting" else if (p.link == "weak") ", weak connection" else "")) }
                            }
                            if (p.hand != 0L) h("span", "mt-hand-sm", attrs = mapOf("aria-hidden" to "true")) { i("mt.hand", "") }
                            if (speaks) h("span", "mt-mic-sm" + if (p.mic) "" else " mt-off", attrs = mapOf("aria-label" to if (p.mic) "Mic on" else "Muted")) { i(if (p.mic) "mt.mic" else "mt.micOff", "") }
                            if (canSteer || (host && !p.me)) h("span", "mt-acts") {
                                if (canSteer && audioFirst && !p.co && speaks && p.ask && !p.camOk) { h("button", "mt-btn mt-xs mt-go", click = { a.hostDo("allow-cam", p) }) { t("Allow camera") }; h("button", "mt-btn mt-xs mt-ghost", click = { a.hostDo("deny-cam", p) }) { t("Say no") } }
                                else if (canSteer && audioFirst && !p.co && speaks && p.camOk) h("button", "mt-btn mt-xs", click = { a.hostDo("stop-cam", p) }) { t("Stop camera") }
                                if (canSteer) {
                                    if (p.mic) h("button", "mt-btn mt-xs mt-mutebtn", attrs = mapOf("aria-label" to "Mute ${p.name}"), click = { a.hostDo("mute", p) }) { i("mt.micOff", ""); t("Mute") }
                                    if (speaks) h("button", "mt-btn mt-xs", click = { a.hostDo("stop-speak", p) }) { t("Stop speaking") } else h("button", "mt-btn mt-xs mt-go", click = { a.hostDo("allow-speak", p) }) { t("Let speak") }
                                    h("button", "mt-btn mt-xs mt-ghost", click = { a.hostDo("remove", p) }) { t("Remove") }
                                }
                                if (host && !p.me) h("button", "mt-btn mt-xs", click = { a.hostDo(if (p.co) "unmake-cohost" else "make-cohost", p) }) { t(if (p.co) "Remove co-host" else "Make co-host") }
                            }
                        }
                    }
                }
            }
        }
    }

    h("nav", "mt-bar", attrs = mapOf("aria-label" to "Meeting controls")) {
        if (canSpeak) {
            h("button", "mt-c" + if (me.mic) "" else " mt-off", attrs = mapOf("aria-pressed" to me.mic.toString()), click = a.mic) { i(if (me.mic) "mt.mic" else "mt.micOff", ""); h("span") { t(if (me.mic) "Mute" else "Unmute") } }
            if (camOk) h("button", "mt-c" + if (me.camOn) "" else " mt-off", attrs = mapOf("aria-pressed" to me.camOn.toString()), click = a.cam) { i(if (me.camOn) "mt.cam" else "mt.camOff", ""); h("span") { t(if (me.camOn) "Stop video" else "Start video") } }
            else if (canAsk) h("button", "mt-c mt-wide mt-off" + if (me.ask) " mt-on" else "", attrs = mapOf("aria-pressed" to me.ask.toString()), click = a.askCam) { i("mt.camOff", ""); h("span") { t(if (me.ask) "Camera asked" else "Ask for camera") } }
            h("button", "mt-c mt-wide" + (if (s.sharingMe) " mt-on" else ""), attrs = mapOf("aria-pressed" to s.sharingMe.toString()), click = a.share) { i("mt.share", ""); h("span") { t(if (s.sharingMe) "Stop sharing" else "Share screen") } }
        }
        if (boss) {
            val rec = s.rec
            h("button", "mt-c" + if (rec != null) " mt-recording" else "", attrs = mapOf("aria-pressed" to (rec != null).toString()), click = a.rec) {
                i(if (rec != null) "mt.stop" else "mt.rec", ""); h("span") { if (rec != null) tt { clock((if (rec.pausedAt != 0L) rec.pausedAt else Tick.now) - rec.at - rec.pausedTotal) + (if (rec.pausedAt != 0L) " paused" else "") } else t("Record") } }
            if (rec != null) h("button", "mt-c" + if (rec.pausedAt != 0L) " mt-on" else "", attrs = mapOf("aria-pressed" to (rec.pausedAt != 0L).toString()), click = a.recPause) {
                i(if (rec.pausedAt != 0L) "mt.rec" else "mt.pause", ""); h("span") { t(if (rec.pausedAt != 0L) "Resume" else "Pause") } }
            h("button", "mt-c mt-wide" + if (s.noting) " mt-on" else "", attrs = mapOf("aria-pressed" to s.noting.toString()), click = a.aiNotes) { i("mt.notes", ""); h("span") { t(if (s.noting) "Stop notes" else "AI notes") } }
        }
        h("button", "mt-c" + if (me.hand != 0L) " mt-on" else "", attrs = mapOf("aria-pressed" to (me.hand != 0L).toString()), click = a.hand) { i("mt.hand", ""); h("span") { t(if (me.hand != 0L) "Lower hand" else "Raise hand") } }
        h("span", "mt-popwrap") {
            h("button", "mt-c" + if (pop == "react") " mt-on" else "", attrs = mapOf("aria-expanded" to (pop == "react").toString()), click = { a.pop(if (pop == "react") null else "react") }) { i("mt.smile", ""); h("span") { t("React") } }
            if (pop == "react") h("span", "mt-pop mt-reacts", attrs = mapOf("role" to "group", "aria-label" to "Send a reaction")) { for (e in REACTIONS) h("button", attrs = mapOf("aria-label" to "Send $e"), click = { a.react(e) }) { t(e) } }
        }
        h("button", "mt-c" + if (panel == "chat") " mt-on" else "", attrs = mapOf("aria-pressed" to (panel == "chat").toString()), click = { a.panel(if (panel == "chat") null else "chat") }) {
            i("mt.chat", ""); h("span") { t("Chat") }
            if (s.unread > 0) h("i", "mt-badge", attrs = mapOf("aria-label" to "${s.unread} new")) { t(if (s.unread > 9) "9+" else s.unread.toString()) }
        }
        h("button", "mt-c" + if (panel == "people") " mt-on" else "", attrs = mapOf("aria-pressed" to (panel == "people").toString()), click = { a.panel(if (panel == "people") null else "people") }) {
            i("mt.people", ""); h("span") { t("People") }
            if (host && hands.isNotEmpty()) h("i", "mt-badge") { t(hands.size.toString()) }
        }
        h("button", "mt-c mt-wide" + if (s.saver) " mt-on" else "", attrs = mapOf("aria-pressed" to s.saver.toString()), click = a.saver) { i("mt.leaf", ""); h("span") { t("Data saver") } }
        h("span", "mt-popwrap") {
            h("button", "mt-c mt-tools" + if (pop == "more") " mt-on" else "", attrs = mapOf("aria-expanded" to (pop == "more").toString(), "aria-label" to "Meeting tools"), click = { a.pop(if (pop == "more") null else "more") }) {
                i("mt.tools", ""); h("span") { t("Tools") }; if (s.toolsNew) h("i", "mt-spark", attrs = mapOf("aria-hidden" to "true"))
            }
            if (pop == "more") h("span", "mt-pop mt-menu", attrs = mapOf("role" to "menu")) {
                h("span", "mt-mhead", attrs = mapOf("aria-hidden" to "true")) { t("Meeting tools") }
                fun E.pro() { if (!s.pro) h("b", "mt-pro") { t("PRO") } }
                fun E.item(icon: String, text: String, cls: String = "", role: String = "menuitem", checked: Boolean? = null, go: () -> Unit, pro: Boolean = false) =
                    h("button", cls, attrs = mapOf("role" to role) + (checked?.let { mapOf("aria-checked" to it.toString()) } ?: emptyMap()), click = { a.pop(null); go() }) { i(icon, ""); t(text); if (pro) pro() }
                if (canSpeak && (boss || s.pro || s.deckCount > 0)) item("mt.share", if (s.deckCount > 0) "Stop presenting" else "Present slides (PDF)", go = { if (s.deckCount > 0) a.slidesStop() else if (!s.pro) s.proAsk = "Presenting slides" else a.slides() }, pro = s.deckCount == 0)
                if (canSpeak) item("mt.share", if (s.sharingMe) "Stop sharing" else "Share screen", "mt-narrow", go = a.share)
                item("mt.leaf", "Data saver" + if (s.saver) ": on" else "", "mt-narrow", "menuitemcheckbox", s.saver, a.saver)
                item("mt.link", "Invite on WhatsApp", go = a.invite)
                item("mt.mini", "Mini window", go = a.mini)
                if (canSpeak) item("mt.wave", "Noise cancellation" + if (s.noise) ": on" else "", role = "menuitemcheckbox", checked = s.noise, go = a.noise)
                if (camOk) item("mt.blur", "Blur background" + if (s.blur) ": on" else "", role = "menuitemcheckbox", checked = s.blur, go = a.blur)
                if (boss) {
                    if (s.br == null && s.inRoom == 0) item("mt.people", "Breakout rooms", go = { if (!s.pro) s.proAsk = "Breakout rooms" else { s.brN = minOf(20, maxOf(2, Math.round((all.size - 1) / 4.0).toInt().takeIf { it > 0 } ?: 2)); s.brMins = 10; s.brMake = true } }, pro = true)
                    item("mt.wave", "Background music", go = { if (!s.pro && s.music == 0) s.proAsk = "Background music" else s.music = 1 }, pro = s.music == 0)
                    item("mt.chat", "Share a file", go = { a.panel("chat"); if (s.pro) a.pickFile() else s.proAsk = "Sharing files" }, pro = true)
                    item("mt.people", "Poll or quiz", go = { if (!s.pro) s.proAsk = "Polls and quizzes" else s.pollMake = true }, pro = true)
                }
                if (s.speakers == "invited") item("mt.chat", "Questions", go = { a.panel("qa") })
                if (host && audioFirst) item("mt.cam", "Switch to video", go = a.video, pro = !s.videoSwitch)
                val ccMine = all.firstOrNull { it.me }?.cc == true
                if (boss) h("button", attrs = mapOf("role" to "menuitemcheckbox", "aria-checked" to ccMine.toString()), click = { a.pop(null); a.captions() }) { i("mt.chat", ""); t("Live captions"); if (ccMine) t(": on") else pro() }
                if (all.any { (it.host || it.co) && it.cc }) item("mt.chat", if (s.ccHide) "Show captions" else "Hide captions", role = "menuitemcheckbox", checked = !s.ccHide, go = { s.ccHide = !s.ccHide })
                if (!host) item("mt.close", "Report this meeting", go = a.report)
            }
        }
        h("button", "mt-c mt-leave", click = { if (host) s.leaving = true else a.leave() }) { i("mt.leave", ""); h("span") { t("Leave") } }
    }

    if (s.leaving && host) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to "Leave the meeting")) {
        h("div", "mt-card mt-dialog") {
            h("h2", "mt-h2") { t("Leave or end the meeting?") }
            h("p", "mt-p") { t("Ending it removes everyone and closes the link.") }
            h("div", "mt-col") {
                h("button", "mt-btn mt-danger", click = a.end) { t("End for everyone") }
                h("button", "mt-btn", click = a.leave) { t("Leave, keep it running") }
                h("button", "mt-btn mt-ghost", click = a.stay) { t("Stay in the call") }
            }
        }
    }
    if (s.leaving && !host) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to "Leave the call")) {
        h("div", "mt-card mt-dialog") {
            h("h2", "mt-h2") { t("Leave the call?") }
            h("p", "mt-p") { t("You pressed Back. If you stay, the call carries on.") }
            h("div", "mt-col") {
                h("button", "mt-btn mt-go", click = a.stay) { t("Stay in the call") }
                h("button", "mt-btn mt-danger", click = a.leave) { t("Leave") }
            }
        }
    }
    h("input", attrs = mapOf("type" to "file", "hidden" to "", "accept" to "application/pdf,.pdf,image/*", "multiple" to ""))
    if (s.security) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true")) {
        h("div", "mt-card mt-dialog mt-security") {
            h("h2", "mt-h2") { t("Safety check") }
            h("p", "mt-p") { t("This call is locked with keys made on each device. Olexweb never has them.") }
            h("p", "mt-lab") { t("Safety code" + (s.safety?.let { " for the ${it.second} people here now" } ?: "")) }
            h("p", "mt-safety") { h("b") { t(s.safety?.first ?: "\u2026") } }
            h("p", "mt-hint") { t("Everyone in the call sees the same code when nobody is listening in between. Read it out loud and compare. If someone\u2019s code is different, don\u2019t share anything private, and start a new meeting. The code changes when people join or leave.") }
            h("ul", "mt-people mt-keys") {
                for (p in all) h("li") { h("span", "mt-who") {
                    h("b") { t(p.name + if (p.me) " (you)" else "") }
                    val ok = if (p.me) s.myKeyOk else p.keyOk
                    h("small") { t((if (ok == false) "\u26A0 Key not in Olexweb\u2019s key log" else if (ok == true) "\u2713 Key matches Olexweb\u2019s key log" else "Checking\u2026") + if (p.keyChanged) " \u00b7 key changed during the call" else "") }
                } }
            }
            h("div", "mt-col") { h("button", "mt-btn", click = { a.security(false) }) { t("Close") } }
        }
    }
    // Slides.jsx SlideBar
    if (s.deckCount > 0) h("div", "sl-bar", attrs = mapOf("role" to "toolbar", "aria-label" to "Your slides")) {
        val n = s.deckN
        h("button", "mt-btn", attrs = mapOf("type" to "button", "aria-label" to "Previous slide") + (if (n <= 1) mapOf("disabled" to "") else emptyMap()), click = if (n <= 1) null else ({ a.slideGo(n - 1) })) { t("\u2039") }
        h("span", attrs = mapOf("aria-live" to "polite")) { t("Slide $n of ${s.deckCount}") }
        h("button", "mt-btn mt-go", attrs = mapOf("type" to "button", "aria-label" to "Next slide") + (if (n >= s.deckCount) mapOf("disabled" to "") else emptyMap()), click = if (n >= s.deckCount) null else ({ a.slideGo(n + 1) })) { t("\u203a") }
        h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = a.slidesStop) { t("Stop") }
    }
    // Live.jsx PollMaker
    if (s.pollMake) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "lv-h"), click = { s.pollMake = false }) {
        h("form", "mt-card mt-dialog lv-make", click = {}) {
            h("h2", "mt-h2", attrs = mapOf("id" to "lv-h")) { t(if (s.pmQuiz) "Start a quiz" else "Start a poll") }
            h("div", "mt-seg", attrs = mapOf("role" to "group", "aria-label" to "Poll or quiz")) {
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (!s.pmQuiz).toString()), click = { s.pmQuiz = false }) { t("Poll") }
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to s.pmQuiz.toString()), click = { s.pmQuiz = true }) { t("Quiz") }
            }
            h("input", "mt-in", attrs = mapOf("maxlength" to "200", "placeholder" to "Your question")).field = Field(s.pmQ, "text", { s.pmQ = it.take(200) }, null, "pm-q", true)
            s.pmOpts.forEachIndexed { i, o ->
                h("div", "lv-row") {
                    if (s.pmQuiz) h("input", attrs = mapOf("type" to "radio", "name" to "lv-ans", "aria-label" to "Correct answer ${i + 1}") + (if (s.pmAnswer == i) mapOf("checked" to "") else emptyMap()), click = { s.pmAnswer = i })
                    h("input", "mt-in", attrs = mapOf("maxlength" to "80", "placeholder" to "Answer ${i + 1}")).field = Field(o, "text", { v -> s.pmOpts = s.pmOpts.mapIndexed { j, x -> if (j == i) v.take(80) else x } }, null, "pm-o$i", false)
                    if (s.pmOpts.size > 2) h("button", "mt-x", attrs = mapOf("type" to "button", "aria-label" to "Remove"), click = { s.pmOpts = s.pmOpts.filterIndexed { j, _ -> j != i }; if (s.pmAnswer >= s.pmOpts.size) s.pmAnswer = 0 }) { t("\u00d7") }
                }
            }
            if (s.pmOpts.size < 6) h("button", "mt-link", attrs = mapOf("type" to "button"), click = { s.pmOpts = s.pmOpts + "" }) { t("+ Add an answer") }
            if (s.pmQuiz) h("p", "mt-hint") { t("Tick the right answer. When you close it, everyone sees it and who got it right first.") }
            h("div", "mt-col") {
                h("button", "mt-btn mt-go", click = { if (s.live?.openPoll(s.pmQ, s.pmOpts, s.pmQuiz, s.pmAnswer) == true) { s.pollMake = false; s.pmQ = ""; s.pmOpts = listOf("", ""); s.pmQuiz = false; s.pmAnswer = 0 } }) { t("Start") }
                h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = { s.pollMake = false }) { t("Cancel") }
            }
        }
    }
    // MeetRoom.jsx BreakoutMaker
    if (s.brMake) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "br-h"), click = { s.brMake = false }) {
        h("form", "mt-card mt-dialog lv-make", click = {}) {
            val count = all.size - 1
            h("h2", "mt-h2", attrs = mapOf("id" to "br-h")) { t("Breakout rooms") }
            h("p", "mt-p") { t("Everyone except you and your co-hosts is shared out at random. They come back by themselves when time is up, or when you bring everyone back. You can visit any room.") }
            h("label", "mt-lab", attrs = mapOf("for" to "br-n")) { t("Rooms") }
            h("input", "mt-in", attrs = mapOf("id" to "br-n", "type" to "number", "min" to "2", "max" to "20", "value" to s.brN.toString())).field = Field(s.brN.toString(), "number", { v -> s.brN = v.filter { it.isDigit() }.take(3).toIntOrNull() ?: 0 }, null, "br-n")
            h("small", "mt-hint") { t(if (count > 0) "About ${maxOf(1, Math.round(count.toDouble() / maxOf(2, s.brN)).toInt())} people in each room." else "Nobody else is here yet.") }
            h("label", "mt-lab", attrs = mapOf("for" to "br-m")) { t("For how long") }
            h("select", "mt-in", attrs = mapOf("id" to "br-m", "value" to "${s.brMins} minutes", "options" to listOf(5, 10, 15, 20, 30, 45, 60).joinToString("\n") { "$it minutes" }), click = a.brMins)
            h("div", "mt-col") {
                val off = s.brBusy || count < 1
                h("button", "mt-btn mt-go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.brStart) { t(if (s.brBusy) "Opening\u2026" else "Open the rooms") }
                h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = { s.brMake = false }) { t("Cancel") }
            }
        }
    }
    // P2PRoom: Record this meeting?
    if (s.askRec) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "mt-rec-h"), click = { s.askRec = false }) {
        h("div", "mt-card mt-dialog", click = {}) {
            h("h2", "mt-h2", attrs = mapOf("id" to "mt-rec-h")) { t("Record this meeting?") }
            h("p", "mt-p") { t("Everyone sees that it\u2019s being recorded. When you stop, the file saves to this device and goes nowhere else. Keep the call open while recording (the mini window is fine).") }
            val audio = s.audioStart || s.recAudio
            if (s.audioStart) h("p", "mt-hint") { t("This meeting started as an audio call, so it records sound only, as an MP3.") }
            else h("div", "mt-seg", attrs = mapOf("role" to "group", "aria-label" to "What to record")) {
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to (!s.recAudio).toString()), click = { s.recAudio = false }) { t("Video and audio"); if (!s.pro) h("b", "mt-pro") { t("PRO") } }
                h("button", attrs = mapOf("type" to "button", "aria-pressed" to s.recAudio.toString()), click = { s.recAudio = true }) { t("Audio only") }
            }
            if (audio) h("div", "mt-recq") {
                h("span") { t("MP3 quality") }
                h("div", "mt-seg mt-seg-sm", attrs = mapOf("role" to "group", "aria-label" to "MP3 quality")) {
                    h("button", attrs = mapOf("type" to "button", "aria-pressed" to (!s.recHigh).toString()), click = { s.recHigh = false }) { t("Standard") }
                    h("button", attrs = mapOf("type" to "button", "aria-pressed" to s.recHigh.toString()), click = { s.recHigh = true }) { t("High") }
                }
                h("small") { t(if (s.recHigh) "96 kbps: about 43 MB an hour" else "64 kbps: clear speech, about 29 MB an hour") }
            }
            h("p", "mt-hint") { t(if (audio) "An MP3 that plays everywhere (WhatsApp, phones, computers). Best for notes later." else "What you see on screen, up to about 400 MB an hour.") }
            h("div", "mt-col") {
                if (!audio && !s.pro) {
                    h("p", "mt-hint") { t("Video recording is part of Pro. MP3 (Audio only) is free.") }
                    h("button", "mt-btn mt-go", click = { s.proAsk = "Video recording" }) { t("Unlock video recording") }
                } else h("button", "mt-btn mt-rec-go", click = { a.recGo(audio) }) { i("mt.rec", ""); t("Record") }
                h("button", "mt-btn mt-ghost", click = { s.askRec = false }) { t("Not now") }
            }
        }
    }
    // ProSheet.jsx
    if (s.proAsk.isNotEmpty()) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "pro-h"), click = { s.proAsk = ""; s.proStep = "" }) {
        h("div", "mt-card mt-dialog", click = {}) {
            h("h2", "mt-h2", attrs = mapOf("id" to "pro-h")) { h("span", "mt-probadge") { t("PRO") }; t(" " + s.proAsk) }
            h("p", "mt-hint") { t("This is a Pro feature. " + if (host) "Unlock it now and it works straight away in this call." else "Only the host can unlock it for this meeting.") }
            if (host) h("div", "mt-col") {
                h("button", "mt-btn mt-go", attrs = if (s.proStep == "go") mapOf("disabled" to "") else emptyMap(), click = if (s.proStep == "go") null else (if (s.proStep == "wait") a.proCheck else a.proPay)) {
                    t(if (s.proStep == "wait") "I\u2019ve paid: check" else "Pro for this meeting \u00b7 \u20a6" + s.proPrice.ifEmpty { "1,000" }) }
                h("button", "mt-btn", click = a.proMonthly) { t("Go Pro monthly" + if (s.monthPrice.isNotEmpty()) " \u00b7 \u20a6" + s.monthPrice else "") }
                h("button", "mt-btn mt-ghost", click = { s.proAsk = ""; s.proStep = "" }) { t("Not now") }
            } else h("div", "mt-col") { h("button", "mt-btn mt-ghost", click = { s.proAsk = "" }) { t("OK") } }
        }
    }
    // MeetRoom.jsx ReportBox
    if (s.reporting) h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "mt-rep-h"), click = { s.reporting = false }) {
        h("form", "mt-card mt-dialog", click = {}) {
            h("h2", "mt-h2", attrs = mapOf("id" to "mt-rep-h")) { t("Report this meeting") }
            h("p", "mt-p") { t("Olexweb looks at every report. The host isn\u2019t told who reported.") }
            h("div", "mt-reasons", attrs = mapOf("role" to "radiogroup", "aria-label" to "Reason")) {
                for ((v, l) in listOf("spam" to "Spam or scam", "abuse" to "Abuse or harassment", "illegal" to "Illegal or harmful content", "other" to "Something else"))
                    h("label", click = { s.repReason = v }) { h("input", attrs = mapOf("type" to "radio", "name" to "reason", "value" to v) + if (s.repReason == v) mapOf("checked" to "") else emptyMap()); t(l) }
            }
            h("textarea", "mt-in", attrs = mapOf("rows" to "3", "maxlength" to "500", "placeholder" to "Anything that would help (optional)", "aria-label" to "More details (optional)")).field =
                Field(s.repNote, "textarea", { s.repNote = it.take(500) }, null, "repnote", false)
            h("div", "mt-col", style = mapOf("margin-top" to "14px")) {
                val off = s.repReason.isEmpty() || s.repBusy
                h("button", "mt-btn mt-danger", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else ({
                    s.repBusy = true; a.sendReport(s.repReason, s.repNote) { ok -> s.repBusy = false; if (ok) { s.reporting = false; s.repReason = ""; s.repNote = "" } }
                })) { t(if (s.repBusy) "Sending\u2026" else "Send report") }
                h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = { s.reporting = false }) { t("Cancel") }
            }
        }
    }
    if (s.music != 0 && boss) musicBox(s, a)
    s.notes?.let { notesPanel(it, a.notesA) }
    s.why?.let { w -> whyCard(w) { s.why = null } }
    h("div", "mt-toasts", attrs = mapOf("aria-live" to "polite")) { for ((_, text) in s.toasts) h("p", "mt-toast") { t(text) } }
}

/** FileShare.jsx FilesBox: the files box at the top of the chat panel */
private fun E.filesBox(s: CallState, a: CallActions, boss: Boolean) = h("div", "fs-box", attrs = mapOf("role" to "region", "aria-label" to "Shared files")) {
    val F = com.olexweb.meet.app.call.Files
    h("div", "fs-h") {
        h("b") { t("Files") }
        if (boss) h("button", "mt-btn mt-sm", attrs = mapOf("type" to "button"), click = { if (s.pro) a.pickFile() else s.proAsk = "Sharing files" }) { t("Share a file"); if (!s.pro) h("b", "mt-pro") { t("PRO") } }
        h("input", attrs = mapOf("type" to "file", "hidden" to ""))
    }
    if (s.files.isNotEmpty()) h("ul", "fs-list") {
        for (f in s.files) h("li") {
            h("div", "fs-name") {
                h("span") { t(f.name) }
                h("small") { t(F.kindOf(f) + " \u00b7 " + F.fsize(f.size) + if (f.mine) " \u00b7 shared by you" else if (f.fromName.isNotEmpty()) " \u00b7 from " + f.fromName else "") }
                if (f.state == "getting") h("i", "fs-bar", attrs = mapOf("role" to "progressbar", "aria-valuenow" to "${f.pct}", "aria-valuemin" to "0", "aria-valuemax" to "100", "aria-label" to "Downloading " + f.name)) {
                    h("i", style = mapOf("width" to "${maxOf(3, f.pct)}%")) {} }
                if (f.state == "error") h("small", "fs-err") { t(f.why) }
            }
            h("div", "fs-acts") {
                val ready = f.file != null || f.uri != null
                if (ready) {
                    if (f.mine || F.safeType(f.type) != "application/octet-stream") h("a", "mt-btn mt-sm", click = { a.openFile(f) }) { t("Open") }
                    h("a", "mt-btn mt-sm mt-go", click = { a.saveFile(f) }) { t("Save") }
                }
                if (!ready && f.state == "getting") h("button", "mt-btn mt-sm", attrs = mapOf("type" to "button"), click = { a.stopFile(f.id) }) { t("Stop ${f.pct}%") }
                if (!ready && f.state != "getting") h("button", "mt-btn mt-sm mt-go", attrs = mapOf("type" to "button"), click = { a.getFile(f) }) { t(if (f.state == "error") "Try again" else "Download") }
                if (f.mine) h("button", "mt-link", attrs = mapOf("type" to "button"), click = { a.unshare(f.id) }) { t("Stop sharing") }
            }
        }
    } else h("p", "mt-hint fs-hint") { t("Share documents, PDFs, pictures or videos. They go straight from your device to each person who downloads them, and are gone when the meeting ends.") }
}

/** Live.jsx PollCard: on the stage for everyone (inChat: the same card pinned at the top of the chat) */
private fun E.pollCard(s: CallState, boss: Boolean, inChat: Boolean) {
    val live = s.live ?: return; val p = live.poll ?: return
    val total = p.counts.sum(); val show = p.closed || p.mine != null || boss
    h("div", "lv-poll" + if (inChat) " lv-inchat" else "", attrs = mapOf("role" to if (inChat) "region" else "dialog", "aria-label" to if (p.quiz) "Quiz" else "Poll")) {
        h("div", "lv-ph") { h("b") { t((if (p.quiz) "Quiz" else "Poll") + if (p.closed) " \u00b7 closed" else "") }; if (boss || p.closed) h("button", "mt-x", attrs = mapOf("aria-label" to "Hide"), click = { live.poll = null }) { t("\u00d7") } }
        h("p", "lv-q") { t(p.q) }
        h("div", "lv-opts") {
            p.opts.forEachIndexed { i, o ->
                val pct = if (total > 0) Math.round(p.counts.getOrElse(i) { 0 } * 100.0 / total).toInt() else 0; val right = p.closed && p.quiz && p.answer == i
                val off = p.closed || p.mine != null
                h("button", "lv-opt" + (if (p.mine == i) " mine" else "") + if (right) " right" else "", attrs = mapOf("type" to "button") + (if (off) mapOf("disabled" to "") else emptyMap()), click = if (off) null else ({ live.vote(i) })) {
                    if (show) h("i", style = mapOf("width" to "$pct%")) {}
                    h("span") { t(o) }
                    if (show) h("small") { t("$pct%") }
                }
            }
        }
        h("small", "lv-foot") { t("$total vote" + (if (total == 1) "" else "s") + if (p.closed && p.winners.isNotEmpty()) " \u00b7 First right: " + p.winners.joinToString(", ") else "") }
        if (boss && p.own && !p.closed) h("button", "mt-btn mt-sm", click = { live.closePoll() }) { t(if (p.quiz) "Close and show the answer" else "Close the poll") }
    }
}

/** Live.jsx QAPanel: ask, vote questions up, the host marks them answered */
private fun E.qaPanel(s: CallState, boss: Boolean, myId: String) = h("div", "lv-qa") {
    val live = s.live
    val list = (live?.qa ?: emptyList()).sortedWith(compareBy<com.olexweb.meet.app.call.Live.Q> { if (it.done) 1 else 0 }.thenByDescending { it.up.size })
    h("form", "lv-ask") {
        val go = { live?.ask(s.qaText); s.qaText = "" }
        h("input", "mt-in", attrs = mapOf("maxlength" to "300", "placeholder" to "Ask the speaker a question")).field = Field(s.qaText, "text", { s.qaText = it.take(300) }, { go() }, "qa-ask", false)
        val off = s.qaText.isBlank()
        h("button", "mt-btn mt-sm mt-go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else ({ go() })) { t("Ask") }
    }
    if (list.isNotEmpty()) h("ul") {
        for (x in list) h("li", if (x.done) "done" else "") {
            h("div") { h("b") { t(x.by) }; h("p") { t(x.text) } }
            h("div", "lv-qacts") {
                val voted = myId in x.up || x.who == myId
                h("button", "lv-up" + if (myId in x.up) " on" else "", attrs = mapOf("aria-label" to "Vote this question up") + (if (voted) mapOf("disabled" to "") else emptyMap()), click = if (voted) null else ({ live?.up(x.id) })) { t("\u25b2 ${x.up.size}") }
                if (boss && !x.done) h("button", "mt-link", click = { live?.done(x.id) }) { t("Answered") } else if (x.done) h("small") { t("Answered") }
            }
        }
    } else h("p", "mt-hint") { t("No questions yet. Ask one: the most voted rise to the top.") }
}

/** WhyCard.jsx, style for style */
fun E.whyCard(w: CallState.Why, close: () -> Unit) =
    h("div", "mt-why", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to w.title), click = close,
        style = mapOf("position" to "fixed", "inset" to "0", "z-index" to "2147482500", "background" to "rgba(5,6,5,.72)", "display" to "grid", "place-items" to "center", "padding" to "16px", "overflow-y" to "auto")) {
        h("div", click = {}, style = mapOf("width" to "100%", "max-width" to "380px", "background" to "#151815", "border" to "1px solid #2a3028", "border-radius" to "18px", "padding" to "20px 20px 12px", "color" to "#eef3ea", "font-family" to "mona, system-ui, -apple-system, \"Segoe UI\", Roboto, sans-serif", "box-shadow" to "0 12px 40px rgba(0,0,0,.5)")) {
            h("b", style = mapOf("font-size" to "18px", "line-height" to "1.3", "display" to "block")) { t(w.title) }
            h("p", style = mapOf("margin" to "8px 0 0", "color" to "#b9c3b4", "font-size" to "15px", "line-height" to "1.45")) { t(w.text) }
            if (w.steps.isNotEmpty()) h("ol", style = mapOf("margin" to "12px 0 0", "padding-left" to "22px", "color" to "#eef3ea", "font-size" to "14.5px", "line-height" to "1.45")) {
                w.steps.forEachIndexed { i, st -> h("li", style = if (i > 0) mapOf("margin-top" to "6px") else emptyMap()) { t(st) } }
            }
            h("div", style = mapOf("margin-top" to "14px")) {
                for ((label, primary, run) in w.actions) h("button", attrs = mapOf("type" to "button"), click = { close(); runCatching { run() } }, style = if (primary)
                    mapOf("display" to "block", "width" to "100%", "box-sizing" to "border-box", "text-align" to "center", "background" to "#8fe36a", "color" to "#0a0b0a", "font-weight" to "700", "font-size" to "16px", "padding" to "13px 16px", "border-radius" to "14px", "text-decoration" to "none", "border" to "0", "font-family" to "inherit", "cursor" to "pointer", "margin-top" to "8px")
                    else mapOf("display" to "block", "width" to "100%", "box-sizing" to "border-box", "text-align" to "center", "background" to "none", "color" to "#eef3ea", "font-weight" to "600", "font-size" to "15px", "padding" to "12px 16px", "border-radius" to "14px", "border" to "1px solid #2f362c", "font-family" to "inherit", "cursor" to "pointer", "margin-top" to "8px")) { t(label) }
            }
            h("button", attrs = mapOf("type" to "button"), click = close, style = mapOf("display" to "block", "width" to "100%", "margin-top" to "4px", "font-family" to "inherit", "background" to "none", "border" to "0", "color" to "#a9b3a4", "font-size" to "15px", "padding" to "12px", "cursor" to "pointer")) { t(if (w.actions.isNotEmpty()) "Not now" else "OK") }
        }
    }

/** Music.jsx MusicBox: a playlist from the phone, play and pause, next, volume, and the two switches */
private fun E.musicBox(s: CallState, a: CallActions) {
    val now = s.muList.getOrNull(s.muI)?.second?.replace(Regex("\\.[a-zA-Z0-9]+$"), "") ?: ""
    val hide = { if (now.isEmpty()) a.muStop() else s.music = 2 }   // nothing chosen yet: closing ends it
    if (s.music != 1) {
        if (now.isNotEmpty()) h("button", "mu-pill", attrs = mapOf("type" to "button", "aria-label" to "Background music: $now"), click = { s.music = 1 }) {
            h("span", attrs = mapOf("aria-hidden" to "true")) { t("\u266A") }; h("span", "mu-pill-t") { t(if (s.muPlaying) now else "Paused") } }
        return
    }
    h("div", "mt-modal", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-labelledby" to "mu-h"), click = hide) {
        h("div", "mt-card mt-dialog mu-box", click = {}) {
            h("h2", "mt-h2", attrs = mapOf("id" to "mu-h")) { t("Background music") }
            if (now.isNotEmpty()) h("p", "mu-now") { h("span", attrs = mapOf("aria-hidden" to "true")) { t("\u266A") }; t(" "); h("b") { t(now) }; if (s.muList.size > 1) h("small") { t(" \u00b7 ${s.muI + 1} of ${s.muList.size}") } }
            else h("p", "mt-hint") { t("Play songs from your device under the meeting. Everyone hears them with your voice, and they get quieter while you talk. Spotify, Apple Music and other streaming apps can\u2019t be played into meetings (their rules don\u2019t allow it).") }
            h("div", "mt-col") {
                h("button", "mt-btn mt-go", attrs = mapOf("type" to "button"), click = a.muPick) { t(if (s.muList.isNotEmpty()) "Choose other songs" else "Choose songs (MP3)") }
                h("input", attrs = mapOf("type" to "file", "accept" to "audio/*,.mp3,.m4a,.aac,.wav,.ogg,.opus", "multiple" to "", "hidden" to ""))
            }
            if (now.isNotEmpty()) {
                h("div", "mu-ctl") {
                    h("button", "mt-btn", attrs = mapOf("type" to "button", "aria-label" to if (s.muPlaying) "Pause" else "Play"), click = a.muToggle) { t(if (s.muPlaying) "\u275A\u275A" else "\u25B6") }
                    if (s.muList.size > 1) h("button", "mt-btn", attrs = mapOf("type" to "button", "aria-label" to "Next song"), click = a.muNext) { t("\u23ED") }
                    h("label", "mu-vol") { h("span") { t("Volume") }; h("input", attrs = mapOf("type" to "range", "min" to "0", "max" to "100", "value" to s.muVol.toString(), "aria-label" to "Music volume")).field = Field(s.muVol.toString(), "range", { v -> v.toIntOrNull()?.let { a.muVol(it) } }, null, "muvol") }
                }
                h("label", "mu-sw", click = { a.muDuck(!s.muDuck) }) { h("input", attrs = mapOf("type" to "checkbox") + if (s.muDuck) mapOf("checked" to "") else emptyMap()); h("span") { t("Lower the music while I talk") } }
                h("label", "mu-sw", click = { a.muListen(!s.muListen) }) { h("input", attrs = mapOf("type" to "checkbox") + if (s.muListen) mapOf("checked" to "") else emptyMap()); h("span") { t("Let me hear it too (use headphones)") } }
                h("div", "mt-col") { h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = a.muStop) { t("Stop the music") } }
            }
            h("div", "mt-col") { h("button", "mt-btn mt-ghost", attrs = mapOf("type" to "button"), click = hide) { t(if (now.isNotEmpty()) "Hide" else "Close") } }
        }
    }
}
