package com.olexweb.meet.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.olexweb.meet.app.call.CallService
import com.olexweb.meet.app.call.Engine
import com.olexweb.meet.app.call.Keys
import com.olexweb.meet.app.call.Rtc
import com.olexweb.meet.app.call.VideoView
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.net.Api
import com.olexweb.meet.app.screens.CallActions
import com.olexweb.meet.app.screens.CallPerson
import com.olexweb.meet.app.screens.NotesState
import com.olexweb.meet.app.screens.NotesActions
import com.olexweb.meet.app.screens.CallState
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.Floater
import com.olexweb.meet.app.screens.Msg
import com.olexweb.meet.app.screens.Photos
import com.olexweb.meet.app.screens.RoomActions
import com.olexweb.meet.app.screens.RoomState
import com.olexweb.meet.app.screens.Video
import com.olexweb.meet.app.screens.callPage
import com.olexweb.meet.app.screens.roomPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.VideoTrack

/**
 * A meeting (MeetRoom.jsx + P2PRoom.jsx): its page before the call, then the call itself, run by the phone's own call
 * engine. Meetings that run on Olexweb's servers (big rooms) still open Meet's call page in the browser for now.
 */
class Meeting : ComponentActivity() {
    companion object {
        private const val SAVED_NAME = "olexweb-meet-name"
        fun open(c: Context, code: String) = c.startActivity(Intent(c, Meeting::class.java).putExtra("code", code))
        /** the meeting that is on now (one at a time, like the website's one tab) */
        @Volatile private var live: Meeting? = null
    }
    private lateinit var api: Api
    private lateinit var rs: RoomState
    internal val room get() = rs          // for the tests
    // a state, so the page switches from the room to the call the moment the call starts (and back when it ends)
    private var cs by androidx.compose.runtime.mutableStateOf<CallState?>(null)
    // the call page is drawn once the call's notification is up (Android allows it only a few seconds after asking, and a
    // slow phone busy drawing the page could miss that); until then the room page stays, saying it is joining
    private var callDrawn by androidx.compose.runtime.mutableStateOf(true)
    private var engine: Engine? = null
    private var files: com.olexweb.meet.app.call.Files? = null
    // FileShare.jsx: pick a file to share; save a received one where the person chooses
    private val filePick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) picked(u) }
    private var saving: com.olexweb.meet.app.call.Files.Item? = null
    // Slides.jsx: present a PDF or pictures
    private var deck: com.olexweb.meet.app.call.Slides? = null
    private val musicPick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> cs?.let { c -> musicAdd(c, l) } }
    // ---------- background music (Music.jsx MusicBox) ----------
    private fun musicAdd(c: CallState, l: List<Uri>) {
        val a = l.mapNotNull { u ->
            val name = runCatching { contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: (u.lastPathSegment ?: "Song")
            val type = contentResolver.getType(u) ?: ""
            if (type.startsWith("audio/") || Regex("\\.(mp3|m4a|aac|wav|ogg|opus)$", RegexOption.IGNORE_CASE).containsMatchIn(name)) (u as Any) to name else null
        }.take(200)
        if (a.isEmpty()) { if (l.isNotEmpty()) toast(c, "Choose music files, like MP3s."); return }
        musicOn(c)
        c.muList = a; c.muI = 0; musicPlay(c)
    }
    private fun musicOn(c: CallState) {
        if (com.olexweb.meet.app.call.Music.on) return
        com.olexweb.meet.app.call.Music.vol = c.muVol / 100f; com.olexweb.meet.app.call.Music.duck = c.muDuck; com.olexweb.meet.app.call.Music.listen = c.muListen
        com.olexweb.meet.app.call.Music.start(ended = { runOnUiThread { if (cs === c) { c.muI += 1; musicPlay(c) } } },
            failed = { runOnUiThread { if (cs === c) { c.muPlaying = false; toast(c, "That song couldn\u2019t play. Try an MP3.") } } })
        engine?.setMusic(true)
    }
    /** the song at muI, or the end of the list: stop, back to the first */
    private fun musicPlay(c: CallState) {
        if (c.muList.isEmpty()) return
        if (c.muI >= c.muList.size) { c.muPlaying = false; c.muI = 0; com.olexweb.meet.app.call.Music.pause(); return }
        com.olexweb.meet.app.call.Music.play(this, c.muList[c.muI].first as Uri); c.muPlaying = true
    }
    private fun musicStop(c: CallState) {
        com.olexweb.meet.app.call.Music.stop(); engine?.setMusic(false)
        c.muList = emptyList(); c.muPlaying = false; c.muI = 0; c.music = 0
    }
    private val slidePick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> if (l.isNotEmpty()) present(l) }
    private fun present(l: List<Uri>) {
        val c = cs ?: return; val e = engine ?: return
        toast(c, "Getting your slides ready\u2026")
        lifecycleScope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { com.olexweb.meet.app.call.Slides.open(this@Meeting, l)?.also { it.show(1) } }.getOrNull() }
            if (d == null || cs !== c) { d?.stop(); toast(c, "Those slides couldn\u2019t open. Choose a PDF, or pictures of your slides."); return@launch }
            if (screen != null) stopScreen()
            deck?.stop(); deck = d
            e.setScreen(d.frames.track) { }
            c.deckN = d.page; c.deckCount = d.count
            toast(c, "Presenting ${d.count} slide${if (d.count == 1) "" else "s"}. Everyone sees them now.")
        }
    }
    private fun slideGo(n: Int) { val d = deck ?: return; val c = cs ?: return; lifecycleScope.launch { val p = withContext(Dispatchers.IO) { d.show(n) }; if (deck === d) c.deckN = p } }
    private fun stopSlides() { val d = deck ?: return; deck = null; cs?.let { it.deckN = 0; it.deckCount = 0 }; engine?.setScreen(null); lifecycleScope.launch { delay(300); d.stop() } }
    private val fileSave = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { u ->
        val f = saving; saving = null; val c = cs
        if (u != null && f != null) lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { contentResolver.openOutputStream(u)!!.use { o -> (f.file?.inputStream() ?: contentResolver.openInputStream(f.uri!!)!!).use { it.copyTo(o) } } }.isSuccess }
            if (c != null) toast(c, if (ok) "Saved \u201c${f.name}\u201d." else "That didn\u2019t save. Try again.")
        }
    }
    private fun picked(u: Uri) {
        val fs = files ?: return; val c = cs ?: return
        val (name, size, _) = fs.describe(u); val n = maxOf(1, c.people.size - 1)
        val F = com.olexweb.meet.app.call.Files
        confirm("\u201c$name\u201d is ${F.fsize(size)}.\n\nSharing uses your own internet data: everyone who downloads it gets their own copy straight from your device. If all $n ${if (n == 1) "person downloads" else "people download"} it, that\u2019s about ${F.fsize(size * n)} from your data.\n\nShare it?") { fs.share(u) }
    }
    private fun confirm(text: String, yes: () -> Unit) { android.app.AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK") { _, _ -> yes() }.setNegativeButton("Cancel", null).show() }
    private fun openFile(f: com.olexweb.meet.app.call.Files.Item) {
        val type = if (f.mine) f.type.ifEmpty { "*/*" } else com.olexweb.meet.app.call.Files.safeType(f.type)
        val u = f.uri ?: f.file?.let { androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", it) } ?: return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { cs?.let { toast(it, "No app on this phone opens this kind of file. Tap Save instead.") } }
    }
    private var dev: Keys.Device? = null
    private var theme = "dark"
    private val prefs by lazy { getSharedPreferences("olexweb-meet", MODE_PRIVATE) }
    private var previewCam: Rtc.Cam? = null
    private var previewTrack: VideoTrack? = null
    private var lastReact = 0L
    private var monthCarried = 0L
    private var net: ConnectivityManager.NetworkCallback? = null
    private var askCb: ((Boolean) -> Unit)? = null
    private var screen: Rtc.Screen? = null
    private var mini by androidx.compose.runtime.mutableStateOf(false)
    private val miniActions = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            val c = cs ?: return; val a = callActions(c)
            when (i.getStringExtra("do")) { "mic" -> a.mic(); "cam" -> a.cam(); "leave" -> { a.leave(); runCatching { moveTaskToBack(false) } } }
            lifecycleScope.launch { delay(400); setMiniParams() }
        }
    }
    private val shareAsk = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val c = cs; val e = engine; val data = r.data
        if (c == null || e == null || r.resultCode != RESULT_OK || data == null) return@registerForActivityResult
        CallService.screen(this, r.resultCode, data, ready = { sc -> runOnUiThread {
            if (sc == null) { toast(c, "Your screen couldn’t be shared. Try again."); return@runOnUiThread }
            screen = sc; e.setScreen(sc.track) { stopScreen() }
        } }, ended = { runOnUiThread { if (screen != null) engine?.setScreen(null) } })
    }
    private fun stopScreen() { val sc = screen; screen = null; CallService.screenStopped(); sc?.let { runCatching { it.stop() } } }
    private fun toggleShare(c: CallState) {
        val e = engine ?: return
        if (deck != null) stopSlides()
        else if (c.sharingMe) { e.setScreen(null); return }
        val pm = getSystemService(MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
        runCatching { shareAsk.launch(pm.createScreenCaptureIntent()) }.onFailure { toast(c, "This phone can’t share its screen.") }
    }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> val f = askCb; askCb = null; f?.invoke(r.values.all { it }) }

    override fun onCreate(b: Bundle?) {
        com.olexweb.meet.app.call.Power.app = applicationContext
        super.onCreate(b)
        val code = intent.getStringExtra("code")?.takeIf { Regex("^[a-z]{3}-[a-z]{4}-[a-z]{3}$").matches(it) } ?: run { finish(); return }
        live?.let { other -> if (other !== this && other.cs != null) { if (other.rs.code == code) { finish(); return } } }
        Fonts.init(assets)
        Rtc.app = applicationContext
        api = Api(this)
        com.olexweb.meet.app.notify.Faults.watch(this)
        Photos.base = api.base; Photos.cookie = { api.token }; Photos.dir = java.io.File(cacheDir, "pics")
        theme = (prefs.getString("meet-theme", null) ?: prefs.getString("theme", null))?.takeIf { it == "light" || it == "dark" } ?: "dark"
        bars(false)   // the waiting room and the call are always dark (as on the website), so the phone's clock and battery stay light on them in light mode too
        rs = RoomState(code)
        rs.name = prefs.getString(SAVED_NAME, "") ?: ""
        fx().let { rs.noise = it.optBoolean("noise", true); rs.blur = it.optBoolean("blur", false) }
        Video.draw = { track, mirror, m -> AndroidView(factory = { VideoView(it) }, modifier = m, update = { it.show(track as? VideoTrack, mirror) }, onRelease = { it.release() }) }
        Video.share = { track, zoom, m -> ShareVideo(track as? VideoTrack, zoom, m) }
        lifecycleScope.launch { load() }
        loadEntry()
        androidx.core.content.ContextCompat.registerReceiver(this, miniActions, android.content.IntentFilter("com.olexweb.meet.app.MINI"), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val c = cs
            if (mini && c != null) { MiniView(c); return@setContent }
            BackHandler(enabled = true) { if (c != null) { if (c.zoom.full) full(c, false) else if (c.pop != null) c.pop = null else if (c.panel != null) c.panel = null else c.leaving = true } else finish() }
            LaunchedEffect(Unit) { while (true) { delay(30_000); rs.now = System.currentTimeMillis() } }
            val still = noMotion()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // the page's screen is what the phone's bars leave, as a browser's is (worked out from the phone's own density, so changing the display size restyles it)
                val bars = androidx.compose.foundation.layout.WindowInsets.Companion.systemBars; val dd = androidx.compose.ui.platform.LocalDensity.current
                val screen = Screen((constraints.maxWidth - bars.getLeft(dd, androidx.compose.ui.platform.LocalLayoutDirection.current) - bars.getRight(dd, androidx.compose.ui.platform.LocalLayoutDirection.current)) / dd.density, (constraints.maxHeight - bars.getTop(dd) - bars.getBottom(dd)) / dd.density, reducedMotion = still)
                val ctx = Ctx(null, emptyList(), theme)
                val tree = if (c != null && callDrawn) { readCall(c); callPage(c, callActions(c), ctx) } else { readRoom(); roomPage(rs, roomActions(), ctx) }
                Page(tree, screen, Modifier.fillMaxSize(), inner = Modifier.systemBarsPadding().imePadding())
            }
        }
    }

    // read here, outside the measured part, so every change redraws the page
    private fun readRoom() { rs.info; rs.phase; rs.name; rs.mic; rs.cam; rs.saver; rs.noise; rs.blur; rs.error; rs.copied; rs.pic; rs.now; rs.preview ; rs.notesReady; rs.held; rs.boss; rs.notes; rs.notes?.n; rs.notes?.step; rs.notes?.err; rs.startedAt; rs.joined; rs.stars; rs.review; rs.share; rs.sent; rs.pub; rs.count; rs.rating; rs.rateErr; rs.connect; rs.det; rs.consent; rs.entryIn; rs.myEntry; rs.needReg; rs.needTicket; rs.buyer; rs.buying; rs.membersOf; rs.reg.name; rs.reg.email; rs.reg.done; rs.reg.err; rs.reg.busy }
    private fun readCall(c: CallState) { c.people; c.speaking; c.wsUp; c.secured; c.keyBad; c.myKeyOk; c.hostAway; c.host; c.boss; c.videoOn; c.bytes; c.monthBytes; c.dataShow; c.now; c.panel; c.pop; c.messages; c.unread; c.toasts; c.floats; c.leaving; c.security; c.safety; c.saver; c.noise; c.toolsNew; c.text; c.picker; c.speakers; c.pro; c.videoSwitch; c.canSpeakNow; c.sharingMe; c.files; c.proAsk; c.proStep; c.reporting; c.repReason; c.repNote; c.repBusy; c.pollMake; c.pmQ; c.pmOpts; c.pmQuiz; c.pmAnswer; c.qaText; c.live?.poll; c.live?.qa; c.ccLines; c.ccHide; c.deckN; c.deckCount ; c.rec; c.askRec; c.recAudio; c.recHigh; c.noting; c.notesReady; c.notes; c.notes?.n; c.notes?.step; c.notes?.err; c.why; c.audioStart ; c.music; c.muList; c.muI; c.muPlaying; c.muVol; c.muDuck; c.muListen ; c.blur ; c.br; c.inRoom; c.brMake; c.brN; c.brMins; c.brBusy }

    private suspend fun load() {
        val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet?code=" + Uri.encode(rs.code)) } }
        r.onSuccess { j ->
            rs.info = j
            if (j.optBoolean("host") && j.optString("hostName").isNotEmpty() && rs.name.isEmpty()) rs.name = j.optString("hostName")
            when (j.optString("state")) { "ended" -> rs.phase = "ended"; "unavailable" -> rs.phase = "unavailable" }
            if (j.optString("mode") == "video" && j.optBoolean("video", true)) rs.cam = false
        }.onFailure { rs.info = JSONObject().put("title", "Meeting"); rs.error = "Couldn\u2019t open this meeting just now. Check your connection and try again." }
        if (api.token != null) withContext(Dispatchers.IO) { runCatching { api.home().optJSONObject("me") } }.getOrNull()?.let { me ->
            rs.pic = me.optString("picture").ifEmpty { null }
            if (rs.name.isEmpty()) rs.name = me.optString("name")
        }
    }

    // ---------- the page before the call ----------
    /** effects.js saved / remember: each person's noise and blur choice, kept on this phone */
    private fun fx() = prefs.getString("olexweb-meet-effects", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
    private fun rememberFx(k: String, v: Boolean) = prefs.edit().putString("olexweb-meet-effects", fx().put(k, v).toString()).apply()
    private fun roomActions() = RoomActions(
        back = { finish() },
        home = { startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish() },
        copy = { copy(link()); rs.copied = true; lifecycleScope.launch { delay(1800); rs.copied = false } },
        mic = { rs.mic = !rs.mic },
        cam = { preview(!rs.cam) },
        saver = { rs.saver = !rs.saver; if (rs.saver && rs.cam) preview(false) },
        noise = { rs.noise = !rs.noise; rememberFx("noise", rs.noise) },
        blur = { rs.blur = !rs.blur; rememberFx("blur", rs.blur) },
        name = { rs.name = it },
        join = { join(false) },
        takeOver = { join(true) },
        toLobby = { rs.phase = "lobby"; rs.error = "" },
        calendar = { kind -> calendar(kind) },
        star = { n -> rs.stars = n }, review = { rs.review = it.take(600) }, share = { rs.share = !rs.share }, rate = { sendRating() },
        cert = { rs.joined?.let { j -> open(api.base + "/api/meet/cert?code=" + Uri.encode(rs.code) + "&id=" + Uri.encode(j.optString("identity")) + "&k=" + Uri.encode(j.optString("rateKey"))) } },
        connect = { rs.connect?.optString("link")?.let { open(it) }; connectDone() }, connectLater = { connectDone() },
        det = { k, v -> rs.det = rs.det + (k to v) }, consent = { rs.consent = !rs.consent }, entry = { rs.entryIn = it.take(12) }, buyer = { rs.buyer = it.take(200) },
        buy = { buyTicket() }, membership = { rs.membersOf?.optString("handle")?.ifEmpty { null }?.let { open(api.base + "/meet/h/" + Uri.encode(it) + "/join") } },
        signIn = { startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) },
        regName = { rs.reg.name = it.take(60) }, regEmail = { rs.reg.email = it.take(200) }, register = { req -> register(req) },
        start = { startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish() },
        saveHeld = { com.olexweb.meet.app.call.RecHold.finish(rs.code) { f -> rs.held = 0L
            say(if (f?.first != null) "Recording saved to this device: ${f.first}" else "Nothing was recorded.")
            if (f != null && f.second > 0 && rs.boss && com.olexweb.meet.app.call.Recorder.notesParts(this, rs.code).isNotEmpty()) rs.notesReady = true } },
        makeNotes = { val ns = NotesState(JSONObject().put("title", rs.info?.optString("title") ?: "").put("code", rs.code)); rs.notes = ns; makeInto(ns, rs.code, rs.info?.optString("title") ?: "", notesWho) },
        notesA = notesActions({ rs.notes }, { rs.notes = null }, rs.info?.optString("title") ?: "") { say(it) },
    )
    /** a short message outside the call (the website's toast on the meeting page) */
    private fun say(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()
    private fun link() = api.base + "/" + rs.code

    private fun preview(on: Boolean) {
        rs.error = ""
        stopPreview()
        if (!on) { rs.cam = false; return }
        allow(listOf(Manifest.permission.CAMERA)) { ok ->
            if (!ok) { rs.cam = false; rs.error = "Your camera is blocked for Meet. Allow it in your phone\u2019s Settings, then try again."; return@allow }
            runCatching { val c = Rtc.Cam(true); previewCam = c; previewTrack = c.track; rs.preview = c.track; rs.cam = true }
                .onFailure { rs.cam = false; rs.error = "Your camera couldn\u2019t start. Close other apps using it, then try again." }
        }
    }
    private fun stopPreview() { rs.preview = null; previewTrack = null; previewCam?.let { runCatching { it.stop() } }; previewCam = null }

    private fun calendar(kind: String) {
        val info = rs.info ?: return
        if (kind == "ics") { open(api.base + "/api/meet?calendar=1&code=" + Uri.encode(rs.code)); return }
        val t = info.optString("startsAt").let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return
        val f = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val end = t + info.optInt("minutes", 60) * 60_000L
        open("https://calendar.google.com/calendar/render?action=TEMPLATE&text=" + Uri.encode(info.optString("title")) + "&dates=" + f.format(java.util.Date(t)) + "/" + f.format(java.util.Date(end)) +
            "&details=" + Uri.encode("Join the meeting: " + link()) + "&location=" + Uri.encode(link()))
    }

    private fun join(takeOver: Boolean) {
        val n = rs.name.replace(Regex("\\s+"), " ").trim()
        if (n.isEmpty()) { rs.error = "Type your name to join."; return }
        // the microphone is asked for once, before joining (a listener in a big talk doesn't need it yet)
        val want = mutableListOf<String>()
        if (rs.mic) want += Manifest.permission.RECORD_AUDIO
        if (rs.cam) want += Manifest.permission.CAMERA
        if (android.os.Build.VERSION.SDK_INT >= 33) want += Manifest.permission.POST_NOTIFICATIONS
        allow(want) { _ ->
            if (rs.mic && !granted(Manifest.permission.RECORD_AUDIO)) rs.mic = false
            if (rs.cam && !granted(Manifest.permission.CAMERA)) { rs.cam = false; stopPreview() }
            joinNow(n, takeOver)
        }
    }

    private fun joinNow(n: String, takeOver: Boolean) {
        rs.error = ""; rs.phase = "joining"
        prefs.edit().putString(SAVED_NAME, n).apply()
        lifecycleScope.launch {
            runCatching {
                val d = withContext(Dispatchers.Default) { Keys.deviceKey() }
                val againKey = "olex-meet-again:" + rs.code
                val again = prefs.getString(againKey, null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { System.currentTimeMillis() - it.optLong("t") < 12 * 3600_000L }
                val body = JSONObject().put("code", rs.code).put("name", n).put("key", d.pub).put("v", 2)   // the call rules this app follows
                if (rs.entryIn.isNotBlank()) prefs.edit().putString("olex-meet-pass:" + rs.code, rs.entryIn.trim().uppercase()).apply()
                prefs.getString("olex-meet-pass:" + rs.code, null)?.let { body.put("pass", it) }
                val form = rs.info?.optJSONObject("form")
                if (form != null && rs.info?.optBoolean("host") != true) body.put("details", JSONObject().put("phone", rs.det["phone"]).put("email", rs.det["email"]).put("org", rs.det["org"]).put("answer", rs.det["answer"]).put("consent", rs.consent))
                if (again != null) { body.put("again", JSONObject().put("as", again.optString("as")).put("seat", again.optString("seat"))); again.optString("hold").ifEmpty { null }?.let { body.put("hold", it) } }
                if (takeOver) body.put("takeOver", true)
                val j = withContext(Dispatchers.IO) { api.call("/api/meet", body) }
                if (j.optString("state") == "elsewhere") { rs.phase = "twice"; return@launch }
                if (j.optString("identity").isNotEmpty() && j.optString("seat").isNotEmpty())
                    prefs.edit().putString(againKey, JSONObject().put("as", j.optString("identity")).put("seat", j.optString("seat")).put("hold", j.optString("hold")).put("t", System.currentTimeMillis()).toString()).apply()
                when (j.optString("state")) {
                    "register" -> { if (!rs.reg.named) { rs.reg.named = true; if (rs.reg.name.isEmpty()) rs.reg.name = n }; rs.needReg = true; rs.phase = "lobby"; rs.error = if (rs.entryIn.isNotBlank()) "That entry code isn\u2019t right for this meeting. Check it, or register below." else "Register to join. You\u2019ll get your own entry code."; return@launch }
                    "ticket" -> { rs.needTicket = true; rs.phase = "lobby"; rs.error = "This is a paid meeting. Get your ticket to join."; return@launch }
                    "members" -> { rs.membersOf = j; rs.phase = "lobby"; val h = j.optString("host").ifEmpty { "the host" }; rs.error = if (j.optBoolean("signedIn")) "This meeting is for members of $h\u2019s community." else "This meeting is for members of $h\u2019s community. Sign in to join."; return@launch }
                    "waiting" -> { rs.phase = "waiting"; waitForHost(); return@launch }
                    "ended" -> { rs.phase = "ended"; return@launch }
                    "unavailable" -> { rs.phase = "unavailable"; return@launch }
                }
                if (j.optString("engine") != "p2p") { rs.phase = "lobby"; rs.error = "Couldn\u2019t join just now. Try again."; return@launch }   // every call runs device to device
                dev = d
                rs.joined = j; rs.startedAt = System.currentTimeMillis()   // the thank-you page: how long, and the rating key
                rs.stars = 0; rs.review = ""; rs.share = false; rs.sent = null; rs.pub = null; rs.count = null; rs.rateErr = ""
                startCall(j, d, n)
            }.onFailure { e -> rs.phase = "lobby"; rs.error = (e as? Api.Fail)?.body?.optString("error")?.takeIf { it.isNotBlank() } ?: "Couldn\u2019t join just now. Try again." }
        }
    }

    // the waiting screen asks every 10 seconds whether the host has started
    private fun waitForHost() = lifecycleScope.launch {
        while (rs.phase == "waiting") {
            delay(10_000)
            val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet?code=" + Uri.encode(rs.code)) }.getOrNull() } ?: continue
            if (r.optString("state") == "open") { join(false); return@launch }
            if (r.optString("state") == "ended") { rs.phase = "ended"; return@launch }
        }
    }

    // ---------- the call ----------
    private fun startCall(info: JSONObject, d: Keys.Device, n: String) {
        stopPreview()
        val title = rs.info?.optString("title")?.ifEmpty { null } ?: "Meeting"
        val c = CallState(rs.code, title, link())
        c.host = info.optBoolean("host"); c.speakers = rs.info?.optString("speakers") ?: "everyone"
        c.pro = info.opt("pro") != false; c.videoSwitch = info.optBoolean("videoSwitch")
        c.toolsNew = prefs.getString("meet-tools-seen", null) != "1"
        c.saver = rs.saver; c.noise = rs.noise; c.blur = rs.blur
        c.inRoom = nextRoom; nextRoom = 0; c.br = info.optJSONObject("breakout"); brSeen = c.br?.optLong("v") ?: 0L; brEnding = false
        monthCarried = 0L; c.monthBytes = month(0)
        // the call's notification first: Android gives it only a few seconds, and drawing the call page comes after
        com.olexweb.meet.app.look.Tick.now = System.currentTimeMillis(); callDrawn = false
        val draw = Runnable { if (cs === c) callDrawn = true }
        CallService.whenUp = { runOnUiThread(draw) }
        window.decorView.postDelayed(draw, 4000)
        CallService.start(this, title, rs.cam)
        cs = c; live = this
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val e = Engine(api, info, d, n, rs.code, phoneLike = true, fxNoise = rs.noise) { t, x -> runOnUiThread { onEvent(c, t, x) } }
        engine = e
        files = com.olexweb.meet.app.call.Files(this, e) { l -> runOnUiThread { if (cs === c) c.files = l } }.also { it.start() }
        e.ccFns += { d -> runOnUiThread { if (cs === c) { val t = d.optString("text").replace(Regex("\\s+"), " ").trim().takeLast(300); if (t.isNotEmpty()) { c.ccLines = (listOf(Triple(d.optString("id"), d.optString("name"), t)) + c.ccLines.filter { it.first != d.optString("id") }).take(2); ccAt[d.optString("id")] = System.currentTimeMillis() } } } }
        c.audioStart = rs.info?.optString("mode") == "audio"
        hadNotes = false
        takeHeld(c)
        c.live = com.olexweb.meet.app.call.Live(e, n) { m -> toast(c, m) }.also { it.boss = info.optBoolean("host") || (info.optJSONArray("cohosts")?.toString()?.contains("\"" + info.optString("identity") + "\"") == true); it.start() }
        c.proPrice = info.optString("proPrice"); c.monthPrice = info.optString("monthPrice")
        if (rs.saver) e.setSaver(true)
        if (rs.blur) e.setBlur(true)
        com.olexweb.meet.app.call.CallService.onHold = { on -> e.hold(on) }
        e.start(rs.mic, rs.cam)
        if (info.optBoolean("back")) lifecycleScope.launch { delay(300); toast(c, "You\u2019re back in the main room.") }
        watchNetwork(e)
        lifecycleScope.launch { while (cs === c) { e.snapshot { s -> runOnUiThread { if (cs === c) fill(c, s) } }; val t = System.currentTimeMillis(); com.olexweb.meet.app.look.Tick.now = t
            // the page itself only needs the time for the "Reconnecting…" line (the clocks follow Tick by themselves)
            if (!c.wsUp || t - c.startedAt < 5000) c.now = t
            brTick(c); delay(500) } }
    }

    /** the call's state onto the screen, twice a second */
    private fun fill(c: CallState, s: Engine.Snapshot) {
        c.people = s.tiles.map { t -> CallPerson(t.id, t.me, t.name, t.host, t.co, t.camOk, t.st.mic, t.camOn, t.st.hand, t.st.speak, t.st.ask, t.link, t.pic ?: t.st.pic, t.keyOk, t.keyChanged, t.cam, t.screen, t.st.rec, t.st.notes, t.st.cc) }
        c.speaking = s.speaking; c.wsUp = s.wsUp; c.secured = s.secured; c.hostAway = s.hostAway; c.boss = s.boss; c.videoOn = s.videoOn
        c.saver = s.saver; c.noise = s.noise; c.sharingMe = s.sharing
        val mine = s.tiles.firstOrNull { it.me }
        c.myKeyOk = mine?.keyOk; c.keyBad = s.tiles.any { it.keyOk == false }
        c.canSpeakNow = (mine?.st?.speak == true) || s.boss
        val before = c.bytes ?: 0L
        if (s.bytes > before) { c.monthBytes = month(s.bytes - before) }
        c.bytes = s.bytes
        if (c.ccLines.isNotEmpty()) { val now = System.currentTimeMillis(); c.ccLines = c.ccLines.filter { now - (ccAt[it.first] ?: 0L) < 7000 } }
        if (deck != null && !s.sharing) { val d = deck; deck = null; c.deckN = 0; c.deckCount = 0; d?.stop() }   // stopped from elsewhere
        c.live?.let { lv -> lv.boss = s.boss; val pn = lv.poll?.takeIf { !it.own && !it.closed }?.id; if (pn != null && pn != pollSeen) { pollSeen = pn; if (c.panel != "chat") c.unread += 1 } }
        com.olexweb.meet.app.call.Tap.micOn = mine?.st?.mic == true
        val sig = "${mine?.st?.mic}${mine?.camOn}"; if (sig != miniSig) { miniSig = sig; setMiniParams() }
    }
    private var miniSig = ""
    private var pollSeen: String? = null
    private val ccAt = HashMap<String, Long>()
    /** this month's data on this device (DataMeter.jsx: kept on the device only) */
    private fun month(add: Long): Long {
        val m = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
        val o = prefs.getString("olexMeetData", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val v = (if (o?.optString("m") == m) o.optLong("b") else 0L) + add
        if (add > 0) prefs.edit().putString("olexMeetData", JSONObject().put("m", m).put("b", v).toString()).apply()
        return v
    }

    private fun onEvent(c: CallState, t: String, d: Any?) {
        when (t) {
            "chat" -> { val m = d as? JSONObject ?: return; c.messages = (c.messages + Msg(System.nanoTime(), m.optString("who"), m.optString("name"), m.optString("text"))).takeLast(200); if (c.panel != "chat") c.unread++ }
            "react" -> { val m = d as? JSONObject ?: return; float(c, m.optString("e"), m.optString("who")) }
            "peer-ready" -> (d as? String)?.let { files?.onJoin(it); c.live?.onJoin(it) }
            "muted-by-host" -> toast(c, "The host muted your microphone.")
            "hold" -> toast(c, if (d == true) "Your phone call has the sound. Meet is on hold: nobody hears you and you hear nobody until it ends." else "Back in the meeting.")
            "may-speak" -> toast(c, "The host let you speak. Turn on your microphone when you\u2019re ready.")
            "stop-speak" -> toast(c, "The host stopped you speaking.")
            "cohost" -> toast(c, if (d == true) "The host made you a co-host. You can now mute, remove, record and take AI notes." else "You\u2019re no longer a co-host.")
            "cam-allowed" -> toast(c, "The host allowed your camera. Tap Start video when you\u2019re ready.")
            "cam-denied" -> toast(c, "The host didn\u2019t allow your camera this time.")
            "cam-stopped" -> toast(c, "Your camera is off now. This meeting is audio first.")
            "cam-ask" -> toast(c, "$d asks to use their camera. Open People to allow it.")
            "video-on" -> toast(c, "Video is on. Everyone can turn on their camera now.")
            "key-warning" -> toast(c, "Warning: $d\u2019s security key isn\u2019t one Olexweb vouched for. Tap the lock at the top for the safety check before sharing anything private.")
            "key-changed" -> toast(c, "$d\u2019s security key changed (they may have rejoined). Compare the safety code again.")
            "alone" -> toast(c, "This network is blocking the call. Meet keeps trying. Switching between Wi-Fi and mobile data usually fixes it.")
            "host-back" -> toast(c, "$d (the host) is back.")
            "host-gone" -> toast(c, "The host hasn\u2019t come back yet. The meeting carries on.")
            "mic-lost" -> toast(c, "Your phone stopped the microphone. Tap Unmute to talk again.")
            "error" -> toast(c, if (d == "cam") "Your camera couldn\u2019t start. Close other apps using it, then try again." else "Your microphone couldn\u2019t start. Close other apps using it, then try again.")
            "breakout" -> brArrived(c, d as? JSONObject)
            "closed" -> if (d == "ended" && c.inRoom != 0 && moving == null) moveTo(c, 0, true) else ended(c, d as? String ?: "left")   // a small room closed: back to the main room (or the ended page)
        }
    }
    private fun toast(c: CallState, text: String) {
        val id = System.nanoTime(); c.toasts = (c.toasts.takeLast(1) + (id to text))
        lifecycleScope.launch { delay(5000); c.toasts = c.toasts.filter { it.first != id } }
    }
    private fun float(c: CallState, e: String, who: String) {
        val id = System.nanoTime(); c.floats = (c.floats.takeLast(11) + Floater(id, e, who, 8 + Math.random() * 30))
        lifecycleScope.launch { delay(3200); c.floats = c.floats.filter { it.id != id } }
    }

    /** the call is over for this phone: back to the meeting's page, with why (P2PRoom onDone) */
    private fun ended(c: CallState, why: String) {
        if (cs !== c) return
        notesWho = if (c.host) null else engine?.let { it.me to it.info.optString("seat") }
        if (recorder != null || noter != null) {   // a recording is saved first (held 10 minutes when the host only left)
            val hold = (why == "left" || why == "elsewhere") && moving == null
            stopAll(c, hold) { notes -> rs.notesReady = (notes || hadNotes) && canNotes(c); rs.boss = c.boss; rs.held = com.olexweb.meet.app.call.RecHold.heldFor(c.code)?.until ?: 0L }
        } else { rs.notesReady = hadNotes && canNotes(c); rs.boss = c.boss; rs.held = com.olexweb.meet.app.call.RecHold.heldFor(c.code)?.until ?: 0L }
        com.olexweb.meet.app.call.Tap.micOn = false
        com.olexweb.meet.app.call.Music.stop()
        files?.close(); files = null; c.live?.close()
        cs = null; engine = null; live = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        CallService.stop(this); unwatchNetwork()
        val mv = moving; moving = null
        if (mv != null && why != "removed" && why != "elsewhere") {   // breakout rooms: the same screen, another room
            rs.mic = mv.mic; rs.cam = mv.cam; nextRoom = mv.k
            val d = dev; if (d != null) { startCall(mv.next, d, mv.name); return }
        }
        rs.now = System.currentTimeMillis()
        if ((why == "ended" || why == "left") && !rs.boss) askConnect()
        when (why) {
            "moved" -> { rs.phase = "joining"; join(false) }
            "full" -> { rs.phase = "lobby"; rs.error = "This call is full (5,000 people)." }
            "ended" -> rs.phase = "ended"
            "removed" -> rs.phase = "removed"
            "elsewhere" -> rs.phase = "away"
            else -> rs.phase = "left"
        }
    }

    /** RegisterBox submit: POST /api/meet/register; a required one gives this phone its own entry code */
    private fun register(required: Boolean) {
        val r = rs.reg; r.busy = true; r.err = ""
        val body = JSONObject().put("code", rs.code).put("name", r.name).put("email", r.email)
        lifecycleScope.launch {
            val x = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/register", body) } }
            r.busy = false
            x.onSuccess { j -> r.done = j; val e = j.optString("entry"); if (required && e.isNotEmpty()) { prefs.edit().putString("olex-meet-pass:" + rs.code, e.replace("-", "")).apply(); rs.myEntry = e; rs.error = "" } }
            x.onFailure { e -> r.err = (e as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Something went wrong on our side." }
        }
    }
    /** buyTicket: Paystack opens in the browser (the entry code also comes by email, to type in here) */
    private fun buyTicket() {
        rs.buying = true; rs.error = ""
        val body = JSONObject().put("action", "ticket").put("code", rs.code).put("name", rs.name).put("email", rs.buyer)
        lifecycleScope.launch {
            val x = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/earn", body) } }
            x.onSuccess { j -> rs.buying = false; j.optString("url").takeIf { it.startsWith("https://") }?.let { open(it) } }
            x.onFailure { e -> rs.buying = false; rs.error = (e as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Something went wrong on our side." }
        }
    }
    /** the entry code this phone was given (kept per meeting): a long pass is swapped for the short code to show */
    private fun loadEntry() {
        val p = prefs.getString("olex-meet-pass:" + rs.code, null) ?: return
        if (p.length != 22) { rs.myEntry = p; return }
        lifecycleScope.launch { withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/earn", JSONObject().put("action", "my-entry").put("code", rs.code).put("pass", p)) } }.getOrNull()?.optString("entry")?.ifEmpty { null }?.let { rs.myEntry = it } }
    }

    /** "connect with the creator" (lib/meet/connect.js): once per device, never for the meeting's host */
    private fun askConnect() {
        if (prefs.getString("olex-meet-connect", null) != null) return
        lifecycleScope.launch {
            val j = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/connect") }.getOrNull() } ?: return@launch
            if (j.optBoolean("on") && Regex("^https://wa\\.me/").containsMatchIn(j.optString("link"))) rs.connect = j
        }
    }
    private fun connectDone() { prefs.edit().putString("olex-meet-connect", System.currentTimeMillis().toString()).apply(); rs.connect = null }
    /** AfterMeeting send(): the stars, the words, and whether to show it on the reviews page */
    private fun sendRating() {
        if (rs.stars == 0) { rs.rateErr = "Choose 1 to 5 stars."; return }
        val info = rs.joined ?: return
        rs.rating = true; rs.rateErr = ""
        val body = JSONObject().put("code", rs.code).put("identity", info.optString("identity")).put("key", info.optString("rateKey")).put("stars", rs.stars).put("review", rs.review)
            .put("share", rs.share && rs.review.trim().length >= 20)
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/rate", body) } }
            rs.rating = false
            r.onSuccess { j -> rs.sent = if (j.optBoolean("rewarded")) "gift" else true; rs.pub = if (j.optBoolean("shared")) (if (j.optBoolean("shown")) "shown" else "check") else null
                rs.count = if (j.isNull("reviews") || !j.has("reviews")) null else j.optInt("reviews") to (j.optInt("reviewsFor", 0).takeIf { it != 0 } ?: 20) }
            r.onFailure { e -> rs.rateErr = (e as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Couldn\u2019t send that. Try again." }
        }
    }

    private fun callActions(c: CallState): CallActions {
        val e = engine
        fun me() = c.people.firstOrNull { it.me }
        return CallActions(
            mic = { val on = me()?.mic != true; if (on && !granted(Manifest.permission.RECORD_AUDIO)) allow(listOf(Manifest.permission.RECORD_AUDIO)) { ok -> if (ok) e?.setMic(true) else toast(c, "Your microphone is blocked for Meet. Allow it in your phone\u2019s Settings, then try again.") } else e?.setMic(on) },
            cam = { val on = me()?.camOn != true; if (on && !granted(Manifest.permission.CAMERA)) allow(listOf(Manifest.permission.CAMERA)) { ok -> if (ok) { CallService.start(this, c.title, true); e?.setCam(true) } else toast(c, "Your camera is blocked for Meet. Allow it in your phone\u2019s Settings, then try again.") } else { if (on) CallService.start(this, c.title, true); e?.setCam(on) } },
            hand = { e?.setHand((me()?.hand ?: 0L) == 0L) },
            react = { x -> val now = System.currentTimeMillis(); if (now - lastReact >= 700) { lastReact = now; e?.react(x); float(c, x, "You"); c.pop = null } },
            send = { val txt = c.text; if (e?.chat(txt) == true) { c.messages = (c.messages + Msg(System.nanoTime(), me()?.id ?: "", "You", txt.trim().take(1000))).takeLast(200); c.text = "" } },
            panel = { p -> c.panel = if (c.panel == p) null else p; if (c.panel == "chat") c.unread = 0; c.pop = null },
            pop = { p -> c.pop = if (c.pop == p) null else p; if (p == "more" && c.toolsNew) { c.toolsNew = false; prefs.edit().putString("meet-tools-seen", "1").apply() } },
            saver = { val v = !c.saver; c.saver = v; e?.setSaver(v); c.pop = null; toast(c, if (v) "Data saver on: you get voices and shared screens, no cameras." else "Data saver off.") },
            leave = { c.leaving = false; e?.leave("left") },
            end = { c.leaving = false; lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/host", JSONObject().put("code", c.code).put("action", "end")) }.isSuccess }
                if (ok) stopAll(c, false) { e?.leave("ended") } else toast(c, "Couldn\u2019t end the meeting. Try again.") } },
            stay = { c.leaving = false },
            security = { on -> c.security = on; if (on && e != null) { e.checkKeysSoon(); e.safetyNow { v -> runOnUiThread { c.safety = v } } } },
            noise = { val v = !c.noise; c.noise = v; e?.setNoise(v); rememberFx("noise", v); c.pop = null; toast(c, if (v) "Noise cancellation is on." else "Noise cancellation is off.") },
            blur = { val v = !c.blur; c.blur = v; e?.setBlur(v); rememberFx("blur", v); c.pop = null
                toast(c, if (v) (if (me()?.camOn == true) "Background blur is on." else "Background blur will be on when your camera starts.") else "Background blur is off.") },
            copyLink = { copy(c.link); toast(c, "Link copied.") },
            home = { startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) },
            invite = { c.pop = null; open("https://wa.me/?text=" + Uri.encode("Join my Olexweb Meet call: " + c.link)) },
            hostDo = { what, p -> hostDo(c, what, p) },
            muteAll = { e?.hostMuteAll(); toast(c, "Asked everyone to mute.") },
            askCam = { val on = !(me()?.ask ?: false); e?.askCam(on) },
            text = { c.text = it },
            picker = { c.picker = !c.picker },
            emoji = { x -> c.text = c.text + x },
            data = { c.dataShow = if (c.dataShow == "call") "month" else "call" },
            video = { if (!c.videoSwitch && !c.pro) toast(c, "Video meetings are part of Pro.") else lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/host", JSONObject().put("code", c.code).put("action", "video")) }.isSuccess }
                if (ok) { e?.setVideoOn(); toast(c, "Video is on. Everyone can turn on their camera now.") } else toast(c, "That didn\u2019t work. Try again.") }; c.pop = null },
            report = { c.pop = null; c.reporting = true },
            pickFile = { runCatching { filePick.launch(arrayOf("*/*")) } },
            getFile = { f -> val F = com.olexweb.meet.app.call.Files; if (f.size > F.ASK_SIZE) confirm("\u201c${f.name}\u201d is ${F.fsize(f.size)}. It downloads straight from the host\u2019s device and uses your data too. Download it?") { files?.get(f.id) } else files?.get(f.id) },
            stopFile = { id -> files?.stop(id) }, unshare = { id -> files?.unshare(id) },
            openFile = { f -> openFile(f) }, saveFile = { f -> saving = f; runCatching { fileSave.launch(f.name) } },
            slides = { runCatching { slidePick.launch(arrayOf("application/pdf", "image/*")) } }, slideGo = { n -> slideGo(n) }, slidesStop = { stopSlides() },
            captions = {
                val on = c.people.firstOrNull { it.me }?.cc != true
                if (on && !c.pro) c.proAsk = "Live captions"
                else { engine?.setMarks(cc = on); toast(c, if (on) "Live captions are on for everyone. Speech is captioned on each speaker\u2019s own device, so the call stays private." else "Live captions are off.") }
            },
            proPay = {
                c.proStep = "go"
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/dash", JSONObject().put("action", "pay").put("kind", "meeting").put("code", rs.code)) } }
                    r.onSuccess { j -> val u = j.optString("url"); if (u.isNotEmpty()) open(u) else { startActivity(Intent(this@Meeting, Main::class.java).putExtra("page", "dashboard")); toast(c, "Bank transfer details are in your dashboard. Once Olexweb confirms it, Pro turns on.") }; c.proStep = "wait" }
                        .onFailure { e -> c.proStep = ""; toast(c, (e as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "That didn\u2019t work. Try again.") }
                }
            },
            proCheck = {
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/dash", JSONObject().put("action", "pro-check").put("code", rs.code)) } }
                    r.onSuccess { j -> if (j.optBoolean("pro")) { toast(c, "Pro is on for this meeting."); c.pro = true; c.proAsk = ""; c.proStep = "" } else toast(c, "Not paid yet. Finish the payment, then check again.") }
                        .onFailure { e -> toast(c, e.message ?: "That didn\u2019t work. Try again.") }
                }
            },
            proMonthly = { startActivity(Intent(this, Main::class.java).putExtra("page", "billing")) },
            sendReport = { reason, note, done ->
                lifecycleScope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/report", JSONObject().put("code", rs.code).put("reason", reason).put("note", note).put("name", c.people.firstOrNull { it.me }?.name ?: "")) } }
                    if (r.isFailure) { toast(c, (r.exceptionOrNull() as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "That didn\u2019t send. Try again."); done(false) }
                    else { toast(c, "Thanks. Your report was sent to Olexweb."); done(true) }
                }
            },
            share = { c.pop = null; toggleShare(c) },
            full = { full(c, !c.zoom.full) },
            mini = { c.pop = null; openMini() },
            moveTo = { k -> moveTo(c, k) }, brStart = { breakout(c) }, brEnd = { breakoutEnd(c) },
            brMins = { val opts = listOf(5, 10, 15, 20, 30, 45, 60)
                android.app.AlertDialog.Builder(this).setSingleChoiceItems(opts.map { "$it minutes" }.toTypedArray(), opts.indexOf(c.brMins)) { dlg, i -> c.brMins = opts[i]; dlg.dismiss() }.show() },
            muPick = { runCatching { musicPick.launch(arrayOf("audio/*")) } },
            muToggle = { val M = com.olexweb.meet.app.call.Music
                if (c.muPlaying) { M.pause(); c.muPlaying = false } else if (c.muList.isNotEmpty()) { if (!M.on) { musicOn(c); musicPlay(c) } else if (M.playing || c.muI >= c.muList.size) musicPlay(c) else { M.resume(); c.muPlaying = true } } },
            muNext = { c.muI = (c.muI + 1) % maxOf(1, c.muList.size); musicPlay(c) },
            muVol = { v -> c.muVol = v; com.olexweb.meet.app.call.Music.vol = v / 100f },
            muDuck = { on -> c.muDuck = on; com.olexweb.meet.app.call.Music.duck = on },
            muListen = { on -> c.muListen = on; com.olexweb.meet.app.call.Music.listen = on },
            muStop = { musicStop(c) },
            rec = { if (c.rec != null) stopRec(c, false, false) else c.askRec = true },
            recPause = { pauseRec(c) },
            recGo = { audio -> startRec(c, audio) },
            aiNotes = { toggleNotes(c) },
            makeNotes = { makeNotes(c) },
            notesA = notesActions(c),
            soon = { what -> c.pop = null; toast(c, "$what comes in the next test version of the app.") },
        )
    }

    // ---------- recording and AI notes (P2PRoom startRec, pauseRec, stopRec, toggleNotes, stopAll; recHold.js) ----------
    private var recorder: com.olexweb.meet.app.call.Recorder? = null
    private var noter: com.olexweb.meet.app.call.Recorder? = null
    /** what the host's screen shows, for the video recording */
    private fun stageOf(c: CallState): com.olexweb.meet.app.call.Recorder.Stage {
        val all = c.people; val me = all.firstOrNull { it.me }; val canSpeak = (me?.speak == true) || c.boss
        val order = all.filter { it.host || it.co || it.speak || (it.me && canSpeak) }.sortedWith(compareByDescending<CallPerson> { if (it.me) 1 else 0 }.thenByDescending { if (it.host) 1 else 0 }).take(8)
        val tiles = order.map { p -> com.olexweb.meet.app.call.Recorder.Tile(p.name, p.host, com.olexweb.meet.app.screens.initials(p.name), android.graphics.Color.parseColor(com.olexweb.meet.app.screens.tone(p.id)), p.id in c.speaking, if (p.camOn) p.video as? VideoTrack else null) }
        return com.olexweb.meet.app.call.Recorder.Stage(tiles, all.firstOrNull { it.screen != null }?.screen as? VideoTrack)
    }
    private fun canNotes(c: CallState) = c.host || c.people.firstOrNull { it.me }?.co == true
    private fun why(c: CallState, w: CallState.Why) { c.why = w }
    private fun ourFault(c: CallState, area: String, e: Throwable?) = why(c, CallState.Why("Something went wrong on our side",
        "It isn\u2019t anything you did. Lodge a complaint and Olexweb is told right away, so we can fix it. Only the technical details of this problem are sent, nothing from your chat or call.",
        actions = listOf(Triple("Lodge a complaint", true) { lodge(c, area, if (e != null) "${e.javaClass.simpleName}: ${(e.message ?: "").take(400)}" else "no details") })))
    private fun lodge(c: CallState, area: String, detail: String) = lifecycleScope.launch {
        val agent = "Meet app ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""} (Android ${android.os.Build.VERSION.RELEASE}; ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL})"
        val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/complaint", JSONObject().put("area", area).put("detail", detail).put("page", "/" + c.code).put("code", c.code).put("agent", agent.take(200))) } }
        why(c, if (r.isSuccess) CallState.Why("Complaint sent", "Thank you. Olexweb has been told and will look into it right away.")
            else CallState.Why("Your complaint didn\u2019t send", (r.exceptionOrNull() as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Meet didn\u2019t answer. Check your internet and try again in a minute."))
    }
    private fun recFailed(c: CallState, e: Throwable) {
        val m = e.message ?: ""
        if (Regex("space|ENOSPC", RegexOption.IGNORE_CASE).containsMatchIn(m)) why(c, CallState.Why("This device is out of space", "Recordings are saved on your device, and it has no room left. Free up some space (old videos or apps), then start recording again."))
        else ourFault(c, "Recording", e)
    }
    /** why.js warnMicForRecording: recording is on, but the phone blocks the microphone */
    private fun warnMic(c: CallState, kind: String) {
        if (granted(Manifest.permission.RECORD_AUDIO)) return
        val n = kind == "notes"
        why(c, CallState.Why("Your voice won\u2019t be in the ${if (n) "AI notes" else "recording"}", "The ${if (n) "AI notes are" else "recording is"} on and picks up everyone else, but your microphone is blocked for the Meet app, so your own voice can\u2019t be included.",
            listOf("Open Android Settings \u2192 Apps \u2192 Olexweb Meet \u2192 Permissions \u2192 Microphone \u2192 Allow.", "Then come back to the call."),
            listOf(Triple("Open app settings", true) { runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } })))
    }
    private fun startRec(c: CallState, audioOnly: Boolean) {
        c.askRec = false
        if (recorder != null) return
        if (android.os.Build.VERSION.SDK_INT < 29 && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) { allow(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)) { ok -> if (ok) startRec(c, audioOnly) else why(c, CallState.Why("Recordings can\u2019t be saved", "Your phone\u2019s settings stop Meet from saving files. Allow storage for Olexweb Meet, then record again.", listOf("Open Android Settings \u2192 Apps \u2192 Olexweb Meet \u2192 Permissions \u2192 Storage \u2192 Allow.", "Then come back to the call."))) }; return }
        val r = com.olexweb.meet.app.call.Recorder(this, c.title, audioOnly, c.code, if (c.recHigh) 96 else 64, stage = { stageOf(c) })
        if (runCatching { r.start() }.onFailure { recFailed(c, it) }.isFailure) return
        recorder = r; c.rec = CallState.Rec(System.currentTimeMillis(), audioOnly); engine?.setMarks(rec = "on")
        toast(c, if (audioOnly) "Recording audio. Everyone can see it\u2019s on." else "Recording. Everyone can see it\u2019s on.")
        warnMic(c, "recording")
    }
    private fun pauseRec(c: CallState) {
        val r = recorder ?: return; val rec = c.rec ?: return
        if (rec.pausedAt != 0L) { r.resume(); c.rec = CallState.Rec(rec.at, rec.audioOnly, 0, rec.pausedTotal + (System.currentTimeMillis() - rec.pausedAt)); engine?.setMarks(rec = "on"); toast(c, "Recording again.") }
        else { r.pause(); c.rec = CallState.Rec(rec.at, rec.audioOnly, System.currentTimeMillis(), rec.pausedTotal); engine?.setMarks(rec = "paused"); toast(c, "Recording paused. Nothing is recorded until you resume.") }
    }
    /** done(true) when there are AI notes pieces to make notes from */
    private fun stopRec(c: CallState, quiet: Boolean, hold: Boolean, done: (Boolean) -> Unit = {}) {
        val r = recorder ?: run { done(false); return }; val rec = c.rec
        recorder = null; c.rec = null; engine?.setMarks(rec = "")
        if (hold && c.host) { com.olexweb.meet.app.call.RecHold.hold(c.code, r, rec?.at ?: System.currentTimeMillis(), rec?.pausedAt ?: 0L, rec?.pausedTotal ?: 0L); done(false); return }   // the host left: paused, not stopped
        lifecycleScope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { r.stop() } }
            f.onSuccess { (name, parts) ->
                if (!quiet) toast(c, if (name != null) "Recording saved to this device: $name" else "Nothing was recorded.")
                if (parts > 0 && canNotes(c) && com.olexweb.meet.app.call.Recorder.notesParts(this@Meeting, c.code).isNotEmpty()) { c.notesReady = true; hadNotes = true; done(true) } else done(false)
            }.onFailure { toast(c, "The recording couldn\u2019t be saved. Reopen this page to try again."); done(false) }
        }
    }
    private var hadNotes = false
    private fun toggleNotes(c: CallState, done: (Boolean) -> Unit = {}) {
        val n = noter
        if (n != null) {
            noter = null; c.noting = false; engine?.setMarks(notes = false)
            lifecycleScope.launch {
                val f = withContext(Dispatchers.IO) { runCatching { n.stop() } }.getOrNull()
                if (f != null && f.second > 0 && com.olexweb.meet.app.call.Recorder.notesParts(this@Meeting, c.code).isNotEmpty()) { hadNotes = true; c.notesReady = true; toast(c, "AI notes stopped. Make the notes when you\u2019re ready."); done(true) } else done(false)
            }
            return
        }
        val r = com.olexweb.meet.app.call.Recorder(this, c.title, true, c.code, notesOnly = true)
        if (runCatching { r.start() }.onFailure { recFailed(c, it) }.isFailure) { done(false); return }
        noter = r; c.noting = true; engine?.setMarks(notes = true); warnMic(c, "notes"); toast(c, "AI notes are on. Everyone can see it.")
        done(false)
    }
    private fun stopAll(c: CallState, hold: Boolean, done: (Boolean) -> Unit) {
        stopRec(c, true, hold) { a -> if (noter != null) toggleNotes(c) { b -> done(a || b) } else done(a) }
    }
    /** P2PRoom: the host comes back within 10 minutes: their recording carries on in the same file */
    private fun takeHeld(c: CallState) = lifecycleScope.launch {
        delay(1200)
        if (cs !== c || recorder != null || !c.host) return@launch
        val h = com.olexweb.meet.app.call.RecHold.take(c.code) ?: return@launch
        h.r.stage = { stageOf(c) }; h.r.resume()
        recorder = h.r; c.rec = CallState.Rec(h.at, h.r.audioOnly, 0, h.pausedTotal + (System.currentTimeMillis() - h.pausedAt)); engine?.setMarks(rec = "on")
        toast(c, "Welcome back. Your recording carries on in the same file.")
    }
    private var notesWho: Pair<String, String>? = null
    private fun makeNotes(c: CallState) {
        val ns = NotesState(JSONObject().put("title", c.title).put("code", c.code)); c.notes = ns
        makeInto(ns, c.code, c.title, if (c.host) null else engine?.let { it.me to it.info.optString("seat") })
    }
    private fun makeInto(ns: NotesState, code: String, title: String, who: Pair<String, String>?) {
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { com.olexweb.meet.app.call.MakeNotes.make(this@Meeting, api, code, who) { st -> runOnUiThread { ns.step = st } } } }
                .onSuccess { ns.step = ""; ns.n = it.put("at", java.time.Instant.now().toString()).put("title", title) }
                .onFailure { ns.err = it.message?.takeIf { x -> x.isNotBlank() && it !is java.io.IOException } ?: "The notes couldn\u2019t be made." }
        }
    }
    private fun notesActions(c: CallState) = notesActions({ c.notes }, { c.notes = null }, c.title) { toast(c, it) }
    private fun notesActions(get: () -> NotesState?, close: () -> Unit, title: String, say: (String) -> Unit) = NotesActions(close = close,
        copy = { val ns = get(); val n = ns?.n
            if (ns != null && n != null) { val t = n.optString("title").ifEmpty { title }
                ns.step = if (runCatching { copy(com.olexweb.meet.app.screens.notesText(t, n.optJSONObject("notes") ?: JSONObject(), n.optString("at"))) }.isSuccess) "Copied." else "Copy didn\u2019t work here. Use Download." } },
        download = { kind -> val ns = get(); val n = ns?.n
            if (ns != null && n != null) { val t = n.optString("title").ifEmpty { title }
                val (name, text, mime) = if (kind == "md") Triple("$t notes.md", com.olexweb.meet.app.screens.notesText(t, n.optJSONObject("notes") ?: JSONObject(), n.optString("at")), "text/markdown") else Triple("$t transcript.txt", n.optString("transcript"), "text/plain")
                val f = java.io.File(cacheDir, "dl.txt"); f.writeText(text)
                val ok = runCatching { com.olexweb.meet.app.call.Recorder.save(this, f, name, mime) }.isSuccess; f.delete()
                say(if (ok) "Saved in Downloads: $name" else "That didn\u2019t save. Try again.") } })

    // ---------- breakout rooms (P2PRoom moveTo, brRef, breakout, breakoutEnd) ----------
    private class Move(val k: Int, val mic: Boolean, val cam: Boolean, val next: JSONObject, val name: String)
    private var moving: Move? = null
    private var nextRoom = 0
    private var brSeen = 0L; private var brEnding = false
    /** Olexweb gives a ticket for the other room; this call ends and the screen starts again in that room */
    private fun moveTo(c: CallState, k: Int, fromEnded: Boolean = false) {
        if (moving != null || (k == c.inRoom && !fromEnded)) return
        val e = engine; val d = dev ?: return
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet", JSONObject().put("code", c.code).put("name", e?.name ?: rs.name).put("room", k).put("as", e?.me).put("seat", e?.info?.opt("seat")).put("key", d.pub).put("v", 2)) } }
            val j = r.getOrNull()
            if (j == null || j.optString("engine") != "p2p") {
                if (fromEnded) { ended(c, "ended"); return@launch }   // the whole meeting ended
                toast(c, (r.exceptionOrNull() as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: (if (j != null) j.optString("error").ifEmpty { null } else null) ?: "Couldn\u2019t move rooms. Try again."); return@launch
            }
            val info = e?.info ?: JSONObject()
            val next = JSONObject(info.toString()); for (key in j.keys()) next.put(key, j.get(key))
            next.put("speaker", j.opt("speaker") ?: info.opt("speaker")); next.put("cohosts", org.json.JSONArray(c.people.filter { it.co }.map { it.id }))
            (if (fromEnded && k == 0) null else c.br)?.let { next.put("breakout", it) } ?: next.remove("breakout"); next.put("back", k == 0 && c.inRoom != 0)
            val me = c.people.firstOrNull { it.me }
            moving = Move(k, me?.mic == true, me?.camOn == true, next, e?.name ?: rs.name)
            if (fromEnded) ended(c, "room") else e?.leave("left")
        }
    }
    private fun brArrived(c: CallState, b: JSONObject?) {
        if (b == null) { val had = c.br != null; c.br = null; if (c.inRoom != 0 && moving == null) { toast(c, "Breakout rooms are closed. Back to the main room."); moveTo(c, 0) }; if (!had) return; return }
        c.br = b
        val v = b.optLong("v"); if (v == brSeen) return
        brSeen = v
        val k = b.optJSONObject("assign")?.optInt(engine?.me ?: "", 0) ?: 0
        if (k != 0 && c.inRoom == 0) { toast(c, "Breakout rooms are open. Taking you to Room $k."); lifecycleScope.launch { delay(1500); if (cs === c) moveTo(c, k) } }
    }
    private fun breakout(c: CallState) {
        c.brBusy = true
        lifecycleScope.launch {
            val body = JSONObject().put("code", c.code).put("action", "breakout").put("rooms", c.brN).put("minutes", c.brMins)
            if (!c.host) engine?.let { body.put("as", it.me).put("seat", it.info.opt("seat")) }
            val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/host", body) } }
            c.brBusy = false
            r.onSuccess { j -> val b = j.optJSONObject("breakout"); c.brMake = false; if (b != null) { brSeen = b.optLong("v"); c.br = b; engine?.sendBreakout(b) }; toast(c, "${j.optInt("people")} people are going into ${j.optInt("rooms")} rooms.") }
                .onFailure { toast(c, (it as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Breakout rooms couldn\u2019t open. Try again.") }
        }
    }
    private fun breakoutEnd(c: CallState) = lifecycleScope.launch {
        val body = JSONObject().put("code", c.code).put("action", "breakout-end")
        if (!c.host) engine?.let { body.put("as", it.me).put("seat", it.info.opt("seat")) }
        val r = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/host", body) } }
        r.onSuccess { c.br = null; engine?.sendBreakout(null); if (c.inRoom != 0) moveTo(c, 0) }
            .onFailure { toast(c, (it as? Api.Fail)?.body?.optString("error")?.ifEmpty { null } ?: "Couldn\u2019t bring everyone back. Try again.") }
    }
    /** the host's phone closes the rooms when time's up; anyone still in a small room 20 s later goes back by themselves */
    private fun brTick(c: CallState) {
        val b = c.br ?: return; val left = b.optLong("until") - System.currentTimeMillis()
        if (left < 0 && c.host && c.inRoom == 0 && !brEnding) { brEnding = true; breakoutEnd(c) }
        else if (left < -20_000 && c.inRoom != 0) moveTo(c, 0)
    }

    private fun hostDo(c: CallState, what: String, p: CallPerson) {
        val e = engine ?: return
        when (what) {
            "mute" -> { e.hostMute(p.id); toast(c, "Asked ${p.name}\u2019s device to mute.") }
            "allow-speak" -> e.hostSpeak(p.id, true)
            "stop-speak" -> { e.hostSpeak(p.id, false); if (p.camOk && !p.co) e.bossCam(p.id, false) }
            "remove" -> android.app.AlertDialog.Builder(this).setMessage("Remove ${p.name.ifEmpty { "this person" }} from the meeting?")
                .setPositiveButton("OK") { _, _ -> e.bossRemove(p.id); toast(c, "${p.name} was removed. They can\u2019t come back to this meeting.") }.setNegativeButton("Cancel", null).show()
            "allow-cam" -> toast(c, if (e.bossCam(p.id, true)) "${p.name.ifEmpty { "They" }} can use their camera now." else "${Engine.FREE_CAMERAS} people can already use their camera, the most a meeting allows for now. Stop someone\u2019s camera first.")
            "deny-cam" -> { e.bossCam(p.id, false, true); toast(c, "You said no to ${p.name.ifEmpty { "their" }} camera.") }
            "stop-cam" -> { e.bossCam(p.id, false); toast(c, "${p.name.ifEmpty { "Their" }} camera is off.") }
            "make-cohost", "unmake-cohost" -> lifecycleScope.launch {
                val make = what == "make-cohost"
                val ok = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/host", JSONObject().put("code", c.code).put("action", what).put("identity", p.id)) }.isSuccess }
                if (!ok) { toast(c, "That didn\u2019t work. Try again."); return@launch }
                e.setCohost(p.id, make); toast(c, if (make) "${p.name.ifEmpty { "They" }} is a co-host now." else "${p.name.ifEmpty { "They" }} is no longer a co-host.")
            }
        }
    }

    // ---------- the mini window (pip.js: the speaker's picture in a small floating window, with the call's buttons) ----------
    private fun miniParams(): android.app.PictureInPictureParams? {
        if (android.os.Build.VERSION.SDK_INT < 26) return null
        val c = cs; val me = c?.people?.firstOrNull { it.me }
        fun act(id: String, icon: Int, label: String, n: Int) = android.app.RemoteAction(android.graphics.drawable.Icon.createWithResource(this, icon), label, label,
            android.app.PendingIntent.getBroadcast(this, n, Intent("com.olexweb.meet.app.MINI").setPackage(packageName).putExtra("do", id), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
        val b = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9))
        if (c != null) b.setActions(listOf(act("mic", R.drawable.ic_call, if (me?.mic == true) "Mute" else "Unmute", 1), act("cam", R.drawable.ic_cam, if (me?.camOn == true) "Camera off" else "Camera on", 2), act("leave", R.drawable.ic_leave, "Leave", 3)))
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(c != null).setSeamlessResizeEnabled(true)
        return b.build()
    }
    private fun setMiniParams() { if (android.os.Build.VERSION.SDK_INT >= 26) miniParams()?.let { runCatching { setPictureInPictureParams(it) } } }
    private fun openMini() { if (android.os.Build.VERSION.SDK_INT >= 26 && cs != null) miniParams()?.let { p -> runCatching { enterPictureInPictureMode(p) }.onFailure { cs?.let { toast(it, "This phone can\u2019t open a mini window.") } } } }
    // Chrome's automatic picture-in-picture for calls: switching away during a call opens the mini window by itself
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (android.os.Build.VERSION.SDK_INT in 26..30 && cs != null) openMini() }
    override fun onPictureInPictureModeChanged(on: Boolean, cfg: android.content.res.Configuration) { super.onPictureInPictureModeChanged(on, cfg); mini = on }

    /** full screen for someone's shared screen: the system bars hide, like the browser's full screen */
    private fun full(c: CallState, on: Boolean) {
        c.zoom.full = on
        val ctl = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (on) { ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
        else ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        c.zoom.zoomAt(1f)
    }

    // ---------- the phone ----------
    private fun watchNetwork(e: Engine) {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        var first = true
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { if (first) { first = false; return }; e.networkChanged() }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb); net = cb }
    }
    private fun unwatchNetwork() { net?.let { cb -> runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) } }; net = null }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun allow(perms: List<String>, done: (Boolean) -> Unit) {
        val need = perms.filter { !granted(it) }
        if (need.isEmpty()) { done(true); return }
        askCb = done; ask.launch(need.toTypedArray())
    }
    private fun copy(t: String) = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Meet", t))
    private fun open(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    override fun onStop() { super.onStop(); engine?.background(true) }
    override fun onStart() { super.onStart(); engine?.background(false) }
    override fun onDestroy() {
        cs?.let { c -> val r = recorder; recorder = null; val n = noter; noter = null
            if (r != null) { if (c.host) com.olexweb.meet.app.call.RecHold.hold(c.code, r, c.rec?.at ?: System.currentTimeMillis(), c.rec?.pausedAt ?: 0L, c.rec?.pausedTotal ?: 0L) else kotlin.concurrent.thread { runCatching { r.stop() } } }
            if (n != null) kotlin.concurrent.thread { runCatching { n.stop() } } }
        stopPreview()
        com.olexweb.meet.app.call.CallService.onHold = null
        if (cs != null) { engine?.leave("left"); files?.close(); files = null; cs = null; engine = null; CallService.stop(this); unwatchNetwork() }
        if (live === this) live = null
        runCatching { unregisterReceiver(miniActions) }
        super.onDestroy()
    }
}

/** a shared screen, whole (contain), with pinch, drag and double-tap zoom when [zoom] is given (ShareZoom.jsx) */
@androidx.compose.runtime.Composable
private fun ShareVideo(track: VideoTrack?, zoom: com.olexweb.meet.app.screens.Zoom?, m: Modifier) {
    var vw by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var vh by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // the hint shows once on this device, for 6 seconds
    if (zoom != null) androidx.compose.runtime.LaunchedEffect(Unit) {
        val p = ctx.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE)
        if (p.getString("meet-zoom-hint", null) != "1") { zoom.hint = true; delay(6000); zoom.hint = false; p.edit().putString("meet-zoom-hint", "1").apply() }
    }
    BoxWithConstraints(m.fillMaxSize().then(if (zoom == null) Modifier else Modifier.androidx_pointer(zoom))) {
        val d = androidx.compose.ui.platform.LocalDensity.current.density
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat()
        val f = if (vw > 0 && vh > 0) minOf(W / vw, H / vh) else 1f
        val cw = if (vw > 0) vw * f else W; val ch = if (vh > 0) vh * f else H
        val s = zoom?.s ?: 1f
        if (zoom != null) { zoom.W = W; zoom.H = H; zoom.cw = cw; zoom.ch = ch }
        val x = if (zoom != null && s > 1f) zoom.x else (W - cw) / 2
        val y = if (zoom != null && s > 1f) zoom.y else (H - ch) / 2
        AndroidView(factory = { VideoView(it).apply { cover = false; onSize = { w, h -> vw = w; vh = h } } },
            modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) }.size(((cw * s) / d).dp, ((ch * s) / d).dp),
            update = { it.show(track, false) }, onRelease = { it.release() })
    }
}

/** pinch to zoom, drag to move around, double-tap to zoom in there or back to fit */
private fun Modifier.androidx_pointer(zoom: com.olexweb.meet.app.screens.Zoom): Modifier = this
    .pointerInput(zoom) { detectTapGestures(onDoubleTap = { o -> zoom.zoomAt(if (zoom.s > 1f) 1f else 2.5f, o.x, o.y) }) }
    .pointerInput(zoom) { detectTransformGestures { c, pan, z, _ -> if (z != 1f) zoom.zoomAt(zoom.s * z, c.x, c.y); zoom.pan(pan.x, pan.y) } }

/**
 * The mini window's picture (pip.js showVideo, drawn on its 640x360 canvas): the person talking now, else someone
 * sharing or with their camera on, else whoever is here; their video fills it, or the first letter of their name in
 * a green circle; their name on a dark strip along the bottom.
 */
@androidx.compose.runtime.Composable
private fun MiniView(c: CallState) {
    val all = c.people; val others = all.drop(1)
    val talking = others.firstOrNull { it.id in c.speaking }
    val p = talking ?: others.firstOrNull { it.screen != null || it.video != null } ?: others.firstOrNull() ?: all.firstOrNull()
    val track = (p?.screen ?: p?.video) as? VideoTrack
    val name = if (p?.me == true) "You" else p?.name?.ifEmpty { null } ?: "Guest"
    BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF151815))) {
        val k = maxWidth.value / 640f
        if (track != null) AndroidView(factory = { VideoView(it) }, modifier = Modifier.fillMaxSize(), update = { it.show(track, false) }, onRelease = { it.release() })
        else androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 640f
            drawCircle(androidx.compose.ui.graphics.Color(0xFF1F2A1C), 62 * s, androidx.compose.ui.geometry.Offset(320 * s, 165 * s))
            drawContext.canvas.nativeCanvas.drawText(name.trim().take(1).uppercase(), 320 * s, 168 * s + 58 * s * 0.35f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF8FE36A.toInt(); textSize = 58 * s; textAlign = android.graphics.Paint.Align.CENTER; typeface = if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 800, false) else android.graphics.Typeface.DEFAULT_BOLD })
        }
        androidx.compose.foundation.layout.Box(Modifier.align(androidx.compose.ui.Alignment.BottomStart).fillMaxWidth().height((48 * k).dp).background(androidx.compose.ui.graphics.Color(0xB30A0B0A))) {
            androidx.compose.foundation.text.BasicText(name, Modifier.align(androidx.compose.ui.Alignment.CenterStart).padding(start = (18 * k).dp),
                style = androidx.compose.ui.text.TextStyle(color = androidx.compose.ui.graphics.Color(0xFFF2EFE9), fontSize = (24 * k).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1)
        }
    }
}
