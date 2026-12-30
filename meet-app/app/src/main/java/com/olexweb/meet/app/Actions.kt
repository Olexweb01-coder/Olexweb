package com.olexweb.meet.app

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.olexweb.meet.app.net.Api
import com.olexweb.meet.app.notify.Phone
import com.olexweb.meet.app.screens.MeetingActions
import com.olexweb.meet.app.screens.MarkActions
import com.olexweb.meet.app.screens.MarkState
import com.olexweb.meet.app.screens.NotesState
import com.olexweb.meet.app.screens.NotesActions
import com.olexweb.meet.app.screens.AttendanceState
import com.olexweb.meet.app.screens.AttendanceActions
import com.olexweb.meet.app.screens.notesText
import com.olexweb.meet.app.screens.PopActions
import com.olexweb.meet.app.screens.Releases
import com.olexweb.meet.app.screens.TOUR_ALL
import com.olexweb.meet.app.screens.TourActions
import com.olexweb.meet.app.screens.tourSpot
import com.olexweb.meet.app.screens.celebrations
import com.olexweb.meet.app.screens.Sched
import com.olexweb.meet.app.screens.SchedActions
import com.olexweb.meet.app.screens.fmtLong
import com.olexweb.meet.app.screens.iso
import com.olexweb.meet.app.screens.lockedFor
import com.olexweb.meet.app.screens.tzName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** What the buttons on Meet's pages do, the same steps the website takes (MeetApp.jsx, MeetingsPage.jsx). */
class Actions(private val act: ComponentActivity, private val api: Api, private val s: AppState) {
    private val origin get() = api.base
    private val host get() = Uri.parse(api.base).host + (Uri.parse(api.base).port.takeIf { it > 0 }?.let { ":$it" } ?: "")
    fun linkFor(code: String) = "$origin/$code"
    private fun link(m: JSONObject) = m.optString("link").takeIf { it.isNotEmpty() && it != "null" } ?: linkFor(m.optString("code"))

    // ---- pop-ups (MeetApp.jsx, Celebrate.jsx, Announce.jsx)
    private val prefs get() = act.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE)
    private val annKey get() = "meet-announce-" + Releases.latest.optString("id")
    private fun annLoad() = runCatching { JSONObject(prefs.getString(annKey, null) ?: "{}") }.getOrElse { JSONObject().put("off", true) }
    private fun annSave(o: JSONObject) { prefs.edit().putString(annKey, o.toString()).apply() }
    /** Announce.jsx announceDue(): the newest update shows the first time the app opens in each 24 hours, 7 times, unless turned off. */
    fun announceDue(): Boolean { val o = annLoad(); if (o.optBoolean("off") || o.optInt("times") >= 7) return false; val last = o.optLong("last"); return last == 0L || System.currentTimeMillis() - last >= 86_400_000L }
    /** New home data: what to celebrate, the unread news, and (once per opening) the big update. */
    fun onHome(h: JSONObject) {
        val p = s.pops; val c = h.optJSONObject("celebrate"); val welcome = c?.optBoolean("welcome") == true
        p.queue = celebrations(h)
        p.news = h.optJSONObject("news")?.takeIf { !welcome }
        p.read = false
        if (p.ann == null) { p.ann = if (announceDue()) "one" else ""; if (p.ann == "one") { val o = annLoad(); annSave(o.put("times", o.optInt("times") + 1).put("last", System.currentTimeMillis())) } }
        com.olexweb.meet.app.look.Dom.watch = TOUR_ALL.map { it.at }
        if (welcome) h.optJSONObject("news")?.let { n -> quiet("/api/meet/home", JSONObject().put("action", "seen").put("news", n.optLong("id"))) }
    }
    private fun quiet(path: String, body: JSONObject) { act.lifecycleScope.launch { runCatching { call(path, body) } } }
    val pops = PopActions(
        closeCelebration = {
            val q = s.pops.queue; val c = q.firstOrNull()
            if (c != null) { s.pops.queue = q.drop(1); s.pops.msg = ""
                quiet("/api/meet/home", JSONObject().put("action", "seen").put("badges", c.optString("kind") != "level").put("level", s.home?.optJSONObject("level")?.optInt("level")).put("welcome", c.optString("kind") == "welcome")) }
        },
        share = { c -> shareCelebration(c) },
        saveCard = { id -> saveCard(id) },
        closeNews = { val n = s.pops.news; s.pops.news = null; if (n != null) quiet("/api/meet/home", JSONObject().put("action", "seen").put("news", n.optLong("id"))) },
        newsRead = { s.pops.read = true },
        closeAnn = { tour -> if (s.pops.never) annSave(annLoad().put("off", true)); s.pops.ann = ""; s.pops.never = false; if (tour) startTour() },
        setNever = { s.pops.never = it },
    )
    // ---- the guided tour (Tour.jsx)
    private val tourKey = "meet-tour-v1"
    private var tourDir = 1
    private var tourJob: kotlinx.coroutines.Job? = null
    private fun phone() = s.tour.vw <= 900f
    /** Help's and the update's "Take the tour". */
    fun startTour() { s.drawer = false; tourBegin() }
    private fun tourBegin() {
        val t = s.tour; tourDir = 1
        t.steps = TOUR_ALL.filter { it.menu || tourSpot(it.at) != null }
        t.i = 0; tourShow()
    }
    /** The first time on this phone: once everything else is closed (new accounts only, as on the website). */
    fun maybeTour() {
        val h = s.home ?: return; val p = s.pops
        if (s.tour.i >= 0 || p.queue.isNotEmpty() || p.news != null || p.ann != "") return
        val since = iso(h.optJSONObject("me")?.optString("since")); val from = Releases.announce.optString("newFrom")
        val newFrom = runCatching { java.time.OffsetDateTime.parse(from).toInstant().toEpochMilli() }.getOrDefault(Long.MAX_VALUE)
        if (since == null || since.time < newFrom) return
        if (!prefs.getString(tourKey, "").isNullOrEmpty()) return
        act.lifecycleScope.launch { kotlinx.coroutines.delay(700); if (s.tour.i < 0 && prefs.getString(tourKey, "").isNullOrEmpty()) tourBegin() }
    }
    private fun tourShow() {
        val t = s.tour; val st = t.steps.getOrNull(t.i) ?: return
        if (phone()) s.drawer = st.menu
        tourJob?.cancel()
        tourJob = act.lifecycleScope.launch {
            // the menu slides in on phones first
            kotlinx.coroutines.delay(if (phone() && st.menu) 420 else 60)
            if (tourSpot(st.at) == null) { tourNext(tourDir); return@launch }   // not on this screen size: skip it
            // scrolled into sight first (a long menu on a short screen), then followed while the menu settles, like the website
            if (com.olexweb.meet.app.look.Dom.bring(st.at, t.vh)) kotlinx.coroutines.delay(80)
            repeat(20) { n ->
                val r = tourSpot(st.at) ?: return@repeat
                if (n == 3 && com.olexweb.meet.app.look.Dom.bring(st.at, t.vh)) kotlinx.coroutines.delay(80)
                val b = androidx.compose.ui.geometry.Rect(r.left - 6, r.top - 6, r.right + 6, r.bottom + 6)
                if (t.box != b) t.box = b
                kotlinx.coroutines.delay(100)
            }
        }
    }
    fun tourNext(d: Int) {
        val t = s.tour; tourDir = d; val m = t.i + d
        if (m >= t.steps.size) { tourEnd(); return }
        t.i = maxOf(0, m); tourShow()
    }
    fun tourEnd() { prefs.edit().putString(tourKey, "done").apply(); tourJob?.cancel(); s.tour.i = -1; s.tour.box = null; s.drawer = false }
    val tourA = TourActions(next = ::tourNext, end = ::tourEnd)
    private fun shareCelebration(c: JSONObject) {
        val kind = c.optString("kind"); val lvl = c.optJSONObject("level"); val one = c.optJSONArray("badges")?.optJSONObject(0)
        val me = s.home?.optJSONObject("me")
        val what = if (kind == "level") "I reached level ${lvl?.optInt("level")} (${lvl?.optString("title")}) on Olexweb Meet" else if (one != null) "I earned \u201c${one.optString("name")}\u201d on Olexweb Meet" else "I\u2019m on the new Olexweb Meet"
        val handle = me?.optString("handle")?.takeIf { it.isNotEmpty() && it != "null" }
        val url = if (handle != null && me.optBoolean("public") && one != null && kind != "level") "$origin/meet/h/$handle/a/${one.optString("id")}" else origin
        // the website opens the phone's share sheet (navigator.share), and the app does the same
        act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$what $url"), null))
    }
    private fun saveCard(id: String) {
        // the website downloads the card picture; the phone's download manager does the same, signed in
        val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val r = android.app.DownloadManager.Request(Uri.parse("$origin/api/meet/card?b=" + Uri.encode(id)))
            .addRequestHeader("Cookie", "__Host-meet_sess=" + (api.token ?: "")).addRequestHeader("x-olexweb-app", "1")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "olexweb-meet-$id.png")
        runCatching { dm.enqueue(r) }
    }

    /** The Paused card's appeal (MeetApp.jsx send): sent, the home data again, and a toast. */
    fun appeal() {
        val p = s.paused; p.busy = true
        act.lifecycleScope.launch {
            runCatching { call("/api/meet/dash", JSONObject().put("action", "appeal").put("text", p.text)) }
                .onSuccess { p.text = ""; runCatching { withContext(Dispatchers.IO) { api.home() } }.onSuccess { s.home = it }; toast("Sent. Olexweb will check it and tell you.") }
                .onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") }
            p.busy = false
        }
    }

    fun toast(t: String) { s.toast = t; s.toastAt = System.currentTimeMillis() }
    private fun go(block: suspend () -> Unit) { act.lifecycleScope.launch { runCatching { block() }.onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") } } }
    private suspend fun call(path: String, body: JSONObject) = withContext(Dispatchers.IO) { api.call(path, body) }
    suspend fun refresh() { runCatching { withContext(Dispatchers.IO) { api.mine() } }.onSuccess { showList(it) } }
    fun showList(it: JSONObject) { s.localNotes = com.olexweb.meet.app.call.MakeNotes.waiting(act); s.list = it.optJSONArray("meetings").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { i -> a!!.optJSONObject(i) } }; s.morePast = it.optInt("morePast") }
    fun confirm(text: String, yes: () -> Unit) { AlertDialog.Builder(act).setMessage(text).setPositiveButton("OK") { _, _ -> yes() }.setNegativeButton("Cancel", null).show() }
    /** a web address in the phone's browser (only web addresses: a link can't open another app's private page) */
    fun open(url: String) = runCatching { val u = Uri.parse(url); if (u.scheme == "https" || u.scheme == "http") act.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)) }
    private fun copyText(t: String) { (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Meet", t)) }

    /** A meeting opens in the app's own meeting page and call screen. */
    fun openMeeting(code: String) { Meeting.open(act, code) }

    fun startNow(mode: String = "audio") = go {
        val first = (s.home?.optJSONObject("me")?.optString("name") ?: "").split(" ")[0].ifEmpty { "My" }
        val r = call("/api/meet/mine", JSONObject().put("action", "create").put("mode", mode).put("kind", "instant").put("title", "$first\u2019s ${if (mode == "audio") "call" else "meeting"}"))
        s.newMenu = false; openMeeting(r.optString("code"))
    }
    fun openRoom() = go {
        val r = call("/api/meet/mine", JSONObject().put("action", "room"))
        copyText("$origin/" + r.optString("handle")); openMeeting(r.optString("code"))
    }
    /** The bell: open or close the list; opening it marks everything read (MeetApp.jsx openBell). */
    fun bell() {
        s.bell = !s.bell
        val h = s.home ?: return
        if ((h.optJSONObject("dash")?.optInt("unread") ?: 0) > 0) {
            s.home = JSONObject(h.toString()).apply { getJSONObject("dash").put("unread", 0) }
            act.lifecycleScope.launch { runCatching { call("/api/meet/dash", JSONObject().put("action", "read")) } }
        }
    }
    fun copyLink(code: String) = copyText(linkFor(code))
    /** A notice's link: Meet's own pages open in the app, anything else in the browser. */
    fun openLink(l: String) {
        val u = Uri.parse(if (l.startsWith("/")) origin + l else l)
        val frag = u.fragment
        if (u.host == Uri.parse(origin).host && (u.path ?: "/").let { it == "/" || it == "" || it == "/meet" } && frag != null) { s.bell = false; s.page = frag } else open(u.toString())
    }
    fun askPro(feature: String) {
        val p = s.home?.optJSONObject("dash")?.optJSONObject("pricing")?.optJSONObject("prices") ?: JSONObject()
        confirm("$feature is a Pro feature. Go Pro for ${com.olexweb.meet.app.screens.naira(p.optDouble("month", 0.0))} a month, or get Pro for one meeting for ${com.olexweb.meet.app.screens.naira(p.optDouble("meeting", 0.0))}. Open Billing now?") { s.page = "billing" }
    }

    fun copyInvite(m: JSONObject) {
        val at = iso(m.optString("startsAt").takeIf { it.isNotEmpty() && it != "null" })
        copyText(if (at != null) "You\u2019re invited: ${m.optString("title")}\n${fmtLong(at)} (${tzName()} time)\nJoin: ${link(m)}" else "Join my meeting: ${link(m)}")
        toast(if (at != null) "Invite copied." else "Link copied.")
    }
    private fun waText(m: JSONObject): String {
        val t = m.optString("title", "Meeting").take(120); val l = link(m); val at = iso(m.optString("startsAt").takeIf { it.isNotEmpty() && it != "null" })
        val live = !m.isNull("startedAt") && m.has("startedAt"); val future = !live && at != null && at.after(java.util.Date())
        val whenTxt = if (at != null) "${fmtLong(at)} (${tzName()} time)" else ""
        return if (live) "\ud83d\udd34 *We\u2019ve started:* $t\n\n\ud83d\udc49 *ENTER NOW:* $l"
        else if (future && m.optBoolean("regRequired")) "\ud83d\udcc5 *$t*\n$whenTxt\n\n\ud83d\udc49 *REGISTER NOW:* $l"
        else if (future) "\ud83d\udcc5 *$t*\n$whenTxt\n\n\ud83d\udc49 *JOIN HERE* when it starts: $l"
        else "\ud83d\udcde *$t*\n\n\ud83d\udc49 *JOIN NOW:* $l"
    }

    val meetings = MeetingActions(
        start = { openMeeting(it.optString("code")) },
        copy = ::copyInvite,
        whatsapp = { open("https://api.whatsapp.com/send?text=" + Uri.encode(waText(it))) },
        watermark = { watermark(it) },
        flyer = { open("$origin/api/meet/flyer/${it.optString("code")}?download") },
        schedule = { schedule(it) },
        end = { m -> confirm("End \u201c${m.optString("title")}\u201d for everyone? The link stops working.") { change(m, "end") } },
        delete = { m -> confirm(if (!m.isNull("endedAt")) "Delete \u201c${m.optString("title")}\u201d? This can\u2019t be undone." else "Delete \u201c${m.optString("title")}\u201d? Use this for a meeting made by mistake: its link stops working. This can\u2019t be undone.") { change(m, "delete") } },
        notes = { m, make -> notes(m, make) },
        attendance = { attendance(it) },
        share = { share(waText(it).replace("*", ""), "") },
        more = { s.more = it },
    )
    private fun change(m: JSONObject, action: String) {
        s.busy = true
        go { try { call("/api/meet/mine", JSONObject().put("action", action).put("code", m.optString("code"))); refresh(); toast(if (action == "end") "Meeting ended." else "Deleted.") } finally { s.busy = false } }
    }

    // ---- the Schedule window
    fun schedule(m: JSONObject?) { s.page = "meetings"; s.sched = Sched(m) }
    val sched get() = SchedActions(
        save = ::save, close = { s.sched = null },
        pickDate = { s.sched?.let { c -> val (y, mo, d) = c.date.split("-").map { it.toInt() }
            DatePickerDialog(act, { _, yy, mm, dd -> c.date = "%04d-%02d-%02d".format(yy, mm + 1, dd) }, y, mo - 1, d).show() } },
        pickTime = { s.sched?.let { c -> val (hh, mi) = c.time.split(":").map { it.toInt() }
            TimePickerDialog(act, { _, h2, m2 -> c.time = "%02d:%02d".format(h2, m2 - m2 % 5) }, hh, mi, android.text.format.DateFormat.is24HourFormat(act)).show() } },
        pick = { title, options, chosen, done -> AlertDialog.Builder(act).setTitle(title).setSingleChoiceItems(options.toTypedArray(), chosen) { d, i -> done(i); d.dismiss() }.show() },
        askPro = ::askPro, billing = { s.sched = null; s.page = "billing" },
        copyInvite = ::copyInvite,
        open = { k -> val code = k.substringAfter(":"); val d = s.sched?.done
            if (k.startsWith("ics:")) open("$origin/api/meet?calendar=1&code=$code") else if (d != null) open(google(d)) },
        link = ::link, host = host,
    )
    private fun google(m: JSONObject): String {
        val f = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val t = iso(m.optString("startsAt"))?.time ?: return ""; val url = link(m)
        return "https://calendar.google.com/calendar/render?" + listOf("action" to "TEMPLATE", "text" to m.optString("title"), "dates" to "${f.format(t)}/${f.format(t + m.optInt("minutes", 60) * 60_000L)}", "details" to "Join the meeting: $url", "location" to url)
            .joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, "UTF-8") }
    }
    // ---- the light and dark look (MeetApp.jsx toggleTheme)
    fun loadTheme() { (prefs.getString("meet-theme", null) ?: prefs.getString("theme", null))?.takeIf { it == "light" || it == "dark" }?.let { s.theme = it } }   // "theme": the light/dark choice made in the app before this one
    fun toggleTheme() { val t = if (s.theme == "dark") "light" else "dark"; s.theme = t; prefs.edit().putString("meet-theme", t).apply() }

    // ---- the watermark window (Mark.jsx MarkSheet)
    /** Opens the phone's picture chooser; Main fills it in, and hands the chosen picture to [picked]. */
    var pickImage: () -> Unit = {}
    /** Where the next chosen picture goes (the profile photo, the banner); none: the watermark. */
    var onPicked: ((Uri) -> Unit)? = null
    private fun fail(e: Throwable) = (e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again."
    fun watermark(m: JSONObject) {
        val ms = MarkState(m); s.mark = ms
        act.lifecycleScope.launch { runCatching { call("/api/meet/mine", JSONObject().put("action", "mark").put("code", m.optString("code")).put("get", true)) }
            .onSuccess { ms.from(it.optJSONObject("mark")) }.onFailure { ms.err = fail(it) } }
    }
    /** Mark.jsx shrink(): at most 900 px, WEBP at 0.85, made smaller until it is under 390 KB. */
    fun picked(uri: Uri?) {
        val ms = s.mark ?: return; uri ?: return; ms.err = ""
        act.lifecycleScope.launch {
            val r = withContext(Dispatchers.Default) { runCatching {
                val bmp = act.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw Exception("That file isn\u2019t a picture.")
                var max = 900; var out: String? = null
                for (k in 0 until 4) {
                    val sc = minOf(1f, max.toFloat() / maxOf(bmp.width, bmp.height))
                    val b = android.graphics.Bitmap.createScaledBitmap(bmp, maxOf(1, Math.round(bmp.width * sc)), maxOf(1, Math.round(bmp.height * sc)), true)
                    val o = java.io.ByteArrayOutputStream()
                    @Suppress("DEPRECATION") val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) android.graphics.Bitmap.CompressFormat.WEBP_LOSSY else android.graphics.Bitmap.CompressFormat.WEBP
                    b.compress(fmt, 85, o)
                    val d = "data:image/webp;base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP)
                    if (d.length * 0.75 < 390_000) { out = d; break }
                    max = Math.round(max * 0.7f)
                }
                out ?: throw Exception("That picture is too big. Try a smaller one.")
            } }
            r.onSuccess { d -> ms.data = d; ms.src = d; ms.fileName = name(uri) }.onFailure { ms.err = it.message ?: "That file isn\u2019t a picture." }
        }
    }
    private fun name(uri: Uri) = runCatching { act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment ?: ""
    val mark get() = MarkActions(close = { s.mark = null }, pick = { pickImage() }, save = {
        val ms = s.mark
        if (ms != null) { ms.busy = true; ms.err = ""
            act.lifecycleScope.launch {
                runCatching { call("/api/meet/mine", JSONObject().put("action", "mark").put("code", ms.meeting.optString("code")).put("kind", ms.kind).put("text", ms.text).put("style", ms.style).put("fade", ms.fade).apply { ms.data?.let { put("data", it) } }) }
                    .onSuccess { toast(if (ms.kind == "off") "Watermark removed." else "Watermark saved. People who join from now on see it."); s.mark = null }
                    .onFailure { ms.err = fail(it) }
                ms.busy = false
            }
        }
    })

    // ---- AI notes and attendance (Guests.jsx NotesPanel, Attendance)
    fun notes(m: JSONObject, make: Boolean = false) {
        val ns = NotesState(m); s.notes = ns; val code = m.optString("code")
        act.lifecycleScope.launch {
            if (make) runCatching { withContext(Dispatchers.IO) { com.olexweb.meet.app.call.MakeNotes.make(act, api, code, null) { st -> act.runOnUiThread { ns.step = st } } } }
                .onSuccess { ns.step = ""; ns.n = it.put("at", java.time.Instant.now().toString()).put("title", m.optString("title")) }
                .onFailure { ns.err = it.message?.takeIf { x -> x.isNotBlank() && it !is java.io.IOException } ?: "The notes couldn\u2019t be made." }
            else runCatching { withContext(Dispatchers.IO) { api.call("/api/meet/notes?code=" + Uri.encode(code)) } }
                .onSuccess { ns.n = it }.onFailure { ns.err = (it as? Api.Fail)?.message ?: "The notes couldn\u2019t be made." }
        }
    }
    /** A file the website would download: saved in the phone's Downloads. */
    private fun saveText(name: String, text: String, mime: String) {
        val ok = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val v = android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime); put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS) }
                val u = act.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no place")
                act.contentResolver.openOutputStream(u)!!.use { it.write(text.toByteArray()) }
            } else act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, name), null))
        }.isSuccess
        if (ok && android.os.Build.VERSION.SDK_INT >= 29) toast("Saved in Downloads: $name")
    }
    val notesA get() = NotesActions(close = { s.notes = null; act.lifecycleScope.launch { refresh() } },
        copy = { val ns = s.notes; val n = ns?.n
            if (ns != null && n != null) { val title = n.optString("title").ifEmpty { ns.meeting.optString("title") }
                val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                ns.step = if (runCatching { cb.setPrimaryClip(ClipData.newPlainText(title, notesText(title, n.optJSONObject("notes") ?: JSONObject(), n.optString("at")))) }.isSuccess) "Copied." else "Copy didn\u2019t work here. Use Download." } },
        download = { kind -> val ns = s.notes; val n = ns?.n
            if (ns != null && n != null) { val title = n.optString("title").ifEmpty { ns.meeting.optString("title") }
                if (kind == "md") saveText("$title notes.md", notesText(title, n.optJSONObject("notes") ?: JSONObject(), n.optString("at")), "text/markdown")
                else saveText("$title transcript.txt", n.optString("transcript"), "text/plain") } })
    fun attendance(m: JSONObject) {
        val code = m.optString("code"); val st = AttendanceState(code); s.att = st
        act.lifecycleScope.launch { runCatching { withContext(Dispatchers.IO) { api.call("/api/meet/attendance?code=" + Uri.encode(code)) } }
            .onSuccess { st.a = it }.onFailure { st.err = if (it is Api.Fail) it.message ?: "Couldn\u2019t open the list." else "No connection. Try again." } }
    }
    val attA get() = AttendanceActions(close = { s.att = null },
        csv = { val st = s.att
            if (st != null) { val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                val r = android.app.DownloadManager.Request(Uri.parse("$origin/api/meet/attendance?code=" + Uri.encode(st.code) + "&format=csv"))
                    .addRequestHeader("Cookie", "__Host-meet_sess=" + (api.token ?: "")).addRequestHeader("x-olexweb-app", "1")
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, (st.a?.optString("title")?.ifEmpty { null } ?: st.code) + " attendance.csv")
                runCatching { dm.enqueue(r) } } },
        remove = { val st = s.att
            if (st != null) confirm("Delete this attendance list and everyone\u2019s details now? This can\u2019t be undone.") {
                st.busy = true
                act.lifecycleScope.launch {
                    val ok = runCatching { call("/api/meet/attendance", JSONObject().put("action", "delete").put("code", st.code)) }.isSuccess
                    st.busy = false
                    if (ok) { toast("The attendance list was deleted."); s.att = null } else st.err = "Couldn\u2019t delete it. Try again."
                }
            } })

    // ---- Leaderboard (LeadersPage.jsx): the boards read fresh each time the page opens
    suspend fun loadLeaders() {
        if (s.leaders.lb == null) withContext(Dispatchers.IO) { com.olexweb.meet.app.net.Saved.get("leaders") }?.let { s.leaders.lb = it }   // the last one at once
        runCatching { withContext(Dispatchers.IO) { api.call("/api/meet/community?board=10") } }.onSuccess { r -> r.optJSONObject("leaderboard")?.let { s.leaders.lb = it; withContext(Dispatchers.IO) { com.olexweb.meet.app.net.Saved.put("leaders", it) } } }
    }

    // ---- Community (CommunityPage.jsx): each search seen before shows at once and is read again behind it
    private val comSeen = HashMap<String, JSONObject>()
    suspend fun loadCommunity() {
        val c = s.cmty; val path = c.path
        comSeen[path]?.let { c.d = it }; c.busy = !comSeen.containsKey(path)
        if (c.q.isNotEmpty()) kotlinx.coroutines.delay(350)
        runCatching { withContext(Dispatchers.IO) { api.call(path) } }
            .onSuccess { r -> comSeen[path] = r; if (c.path == path) { c.d = r; c.err = "" } }
            .onFailure { e -> if (c.path == path) c.err = e.message ?: "Something went wrong." }
        if (c.path == path) c.busy = false
    }
    val comA get() = com.olexweb.meet.app.screens.CommunityActions(
        join = { m -> openMeeting(m.optString("code")) },
        open = { openLink(it) },
        invite = { open("https://api.whatsapp.com/send?text=" + Uri.encode(it)) },
        pick = sched.pick,
    )

    // ---- Help (HelpPage.jsx): Olex AI first, then the Olexweb team
    /** MeetApp.jsx openWhatsNew(): every update, in the What's new window */
    fun whatsNew() { s.drawer = false; s.pops.ann = "all" }
    val helpA get() = com.olexweb.meet.app.screens.HelpActions(
        ask = { val hs = s.help; if (hs.q.isNotBlank()) { hs.busy = "help"; act.lifecycleScope.launch {
            runCatching { call("/api/meet/dash", JSONObject().put("action", "help").put("question", hs.q)) }
                .onSuccess { r -> hs.a = r.optString("answer"); hs.solved = r.optBoolean("solved") }.onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") }
            hs.busy = "" } } },
        toTeam = { val hs = s.help; hs.busy = "ticket"; act.lifecycleScope.launch {
            val phone = hs.phone.ifEmpty { s.home?.optJSONObject("dash")?.optString("phone")?.takeIf { it != "null" } ?: "" }
            runCatching { call("/api/meet/dash", JSONObject().put("action", "ticket").put("question", hs.q).put("aiAnswer", hs.a ?: "").put("phone", phone)) }
                .onSuccess { hs.sent = true; reloadHome() }.onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") }
            hs.busy = "" } },
        tour = { startTour() },
        whatsNew = { whatsNew() },
        open = { openLink(it) },
    )

    // ---- Earn (EarnPage.jsx): kept in memory only, like the website (payout details stay off the device)
    suspend fun loadEarn(first: Boolean = false) {
        val es = s.earn
        runCatching { withContext(Dispatchers.IO) { api.call("/api/meet/earn") } }
            .onSuccess { r -> val had = es.e != null; es.e = r; if (first || !had) es.openTab(if (first) "overview" else es.tab) }
            .onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") }
    }
    val earnA get() = com.olexweb.meet.app.screens.EarnActions(
        run = { key, body, ok, done -> val es = s.earn; es.busy = key; act.lifecycleScope.launch {
            val r = runCatching { call("/api/meet/earn", body) }
            r.onFailure { e -> toast((e as? Api.Fail)?.message ?: "That didn\u2019t work. Try again.") }
            if (r.isSuccess) { if (ok != null) toast(ok); loadEarn() }
            es.busy = ""; done(r.isSuccess) } },
        openBank = { val es = s.earn; com.olexweb.meet.app.look.Focus.name = "earn-bank"; es.sheet = androidx.compose.runtime.mutableStateMapOf("kind" to "bank", "bankCode" to "", "accountNumber" to "")
            if (es.banks == null) go { val r = call("/api/meet/earn", JSONObject().put("action", "banks")); es.banks = r.optJSONArray("banks").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) } } } },
        certList = { m -> go { val r = call("/api/meet/earn", JSONObject().put("action", "cert-list").put("code", m.optString("code"))); com.olexweb.meet.app.look.Focus.name = "earn-aw-0"; s.earn.list = m to r.optJSONArray("certs").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) } } } },
        copy = { text, say -> copyText(text); toast(say) },
        pick = sched.pick,
        pickDate = { v, done -> val c = java.util.Calendar.getInstance(); v.split("-").takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y.toInt(), m.toInt() - 1, d.toInt()) }
            DatePickerDialog(act, { _, yy, mm, dd -> done("%04d-%02d-%02d".format(yy, mm + 1, dd)) }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show() },
        pickTime = { v, done -> val (hh, mi) = v.split(":").let { (it.getOrNull(0)?.toIntOrNull() ?: 9) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
            TimePickerDialog(act, { _, h2, m2 -> done("%02d:%02d".format(h2, m2)) }, hh, mi, android.text.format.DateFormat.is24HourFormat(act)).show() },
        open = { openLink(it) },
        toast = { toast(it) },
        reload = { go { reloadHome() } },
    )

    // ---- Billing (HelpPage.jsx BillingPage)
    /** A payment page was opened in the browser: when the app comes back, its plan and payments are read again. */
    var paying = false
    suspend fun afterPay() { if (paying) { paying = false; reloadHome(); refresh() } }
    val billA get() = com.olexweb.meet.app.screens.BillActions(
        pay = { body, via -> val b = s.bill; b.choose = null
            val d = s.home?.optJSONObject("dash"); val how = via ?: d?.optJSONArray("payOptions")?.optJSONObject(0)?.optString("id") ?: ""
            b.busy = body.optString("kind") + (body.opt("invoiceId")?.toString() ?: "")
            act.lifecycleScope.launch {
                runCatching { call("/api/meet/dash", JSONObject(body.toString()).put("action", "pay").put("via", how)) }
                    .onSuccess { r -> val u = r.optString("url"); if (u.isNotEmpty()) { paying = true; open(u); b.busy = "" } else { reloadHome(); refresh(); b.busy = "" } }
                    .onFailure { toast(fail2(it)); b.busy = "" }
            } },
        useFree = { code -> val b = s.bill; b.busy = "free"
            act.lifecycleScope.launch { runCatching { call("/api/meet/dash", JSONObject().put("action", "use-free").put("code", code)) }
                .onSuccess { reloadHome(); refresh(); toast("Pro is on for that meeting.") }.onFailure { toast(fail2(it)) }; b.busy = "" } },
        claim = { ref -> val b = s.bill; b.busy = "claim$ref"
            act.lifecycleScope.launch { runCatching { call("/api/meet/dash", JSONObject().put("action", "claim").put("ref", ref)) }
                .onSuccess { reloadHome(); refresh() }.onFailure { toast(fail2(it)) }; b.busy = "" } },
        schedule = { s.page = "meetings"; schedule(null) })

    // ---- Phone notifications (PushCard.jsx): the phone's own, see notify/Phone.kt
    /** Asks Android for notifications (Android 13 and later); answers whether they're allowed. Set by Main. */
    var askNotifications: ((Boolean) -> Unit) -> Unit = { it(Phone.allowed(act)) }
    private var pushAway = 0L
    /** Settings and the ask read Meet's choices; the phone says whether it's on here. */
    fun loadPush(then: (() -> Unit)? = null) {
        act.lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { api.call("/api/meet/push") } }.onSuccess { r ->
                s.push.s = r; s.push.dirty = false; s.push.on = Phone.isOn(act)
                Phone.prefs(act).edit().putString("choices", r.toString()).apply()
                if (s.push.on) Phone.start(act)
                then?.invoke()
            }
        }
    }
    /** Phones that BLOCKED notifications aren't asked (the website's Notification.permission === 'denied'). */
    private fun blockedHere(): Boolean = Phone.prefs(act).getBoolean("asked", false) && !Phone.allowed(act) &&
        (android.os.Build.VERSION.SDK_INT < 33 || !act.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS))
    /** PushAsk's check: on opening the app and on coming back after 10 seconds away. */
    fun pushCheck() {
        if (!s.signedIn || s.home == null) return
        if (blockedHere() && android.os.Build.VERSION.SDK_INT >= 33) return
        val since = iso(s.home?.optJSONObject("me")?.optString("since")); val from = Releases.announce.optString("newFrom")
        val newFrom = runCatching { java.time.OffsetDateTime.parse(from).toInstant().toEpochMilli() }.getOrDefault(Long.MAX_VALUE)
        if (since != null && since.time >= newFrom && prefs.getString(tourKey, "") != "done") return   // never on top of the welcome tour
        if (Phone.isOn(act)) { s.push.ask = false; s.push.on = true; return }
        loadPush { val r = s.push.s; if (r != null && r.optBoolean("ready") && r.optString("key").isNotEmpty()) { s.push.ask = true; com.olexweb.meet.app.look.Focus.name = "push-yes" } }
    }
    fun pushStop() { pushAway = System.currentTimeMillis() }
    fun pushResume() { if (pushAway > 0 && System.currentTimeMillis() - pushAway > 10_000) { pushAway = 0; pushCheck() } }
    private fun turnOn(done: (Boolean) -> Unit) {
        Phone.prefs(act).edit().putBoolean("asked", true).apply()
        askNotifications { ok ->
            if (!ok) { s.push.why = true; done(false); return@askNotifications }
            Phone.turnOn(act); s.push.on = true
            done(true)
        }
    }
    val pushA get() = com.olexweb.meet.app.screens.PushActions(
        enable = { val p = s.push; p.busy = true
            turnOn { ok -> p.busy = false; if (ok) toast("Notifications are on for this phone.") else toast("Notifications are blocked for Meet on this device. The steps to allow them are on screen.") } },
        disable = { val p = s.push; p.busy = true; Phone.turnOff(act); p.on = false; p.busy = false; toast("Notifications are off for this phone.") },
        save = { val p = s.push; val r = p.s
            if (r != null) { p.busy = true
                val kinds = JSONObject(); r.optJSONArray("kinds")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { kinds.put(it.optString("id"), it.optBoolean("on")) } }
                act.lifecycleScope.launch { runCatching { call("/api/meet/push", JSONObject().put("action", "prefs").put("kinds", kinds).put("quietFrom", r.optInt("quietFrom")).put("quietTo", r.optInt("quietTo")).put("cap", r.optInt("cap"))) }
                    .onSuccess { n -> p.s = n; p.dirty = false; Phone.prefs(act).edit().putString("choices", n.toString()).apply(); toast("Saved.") }.onFailure { toast(fail2(it)) }; p.busy = false } } },
        set = { k, v -> val p = s.push; p.s?.let { p.s = JSONObject(it.toString()).put(k, v); p.dirty = true } },
        kind = { id, on -> val p = s.push; p.s?.let { o -> val n = JSONObject(o.toString()); n.optJSONArray("kinds")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("id") == id) it.put("on", on) } }; p.s = n; p.dirty = true } },
        pickHour = { k -> val p = s.push; val r = p.s
            if (r != null) { com.olexweb.meet.app.look.Focus.name = if (k == "quietFrom") "quiet-from" else "quiet-to"
                AlertDialog.Builder(act).setTitle(if (k == "quietFrom") "Quiet from" else "Quiet until").setSingleChoiceItems(com.olexweb.meet.app.screens.HOURS.map { it.second }.toTypedArray(), r.optInt(k)) { d, i -> p.s = JSONObject(r.toString()).put(k, i); p.dirty = true; d.dismiss() }.show() } },
        askYes = { val p = s.push; p.busy = true
            turnOn { ok -> p.busy = false; if (ok) toast("Done. You’ll get reminders on this phone. Change what you get in Settings.") else toast("Notifications are blocked for Meet on this device. The steps to allow them are on screen."); p.ask = false } },
        askLater = { s.push.ask = false; if (com.olexweb.meet.app.look.Focus.name == "push-yes") com.olexweb.meet.app.look.Focus.name = null },
        openSettings = { runCatching { act.startActivity(if (android.os.Build.VERSION.SDK_INT >= 26) Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, act.packageName)
            else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + act.packageName))) } },
        closeWhy = { s.push.why = false })

    // ---- Settings (HelpPage.jsx SettingsPage)
    /** Signs out on the server, forgets the sign-in, and shows the sign-in screen. */
    fun signOut() {
        act.lifecycleScope.launch {
            runCatching { call("/api/meet/me", JSONObject().put("action", "sign-out")) }
            gone()
        }
    }
    private fun gone() { Phone.forget(act); s.push.on = false; s.push.ask = false; api.token = null; s.home = null; s.list = emptyList(); s.user = null; s.del = null; s.page = "home"; s.drawer = false; s.signedIn = false }
    val setA get() = com.olexweb.meet.app.screens.SettingsActions(
        signOut = { signOut() }, admin = { open("https://olexweb.com/admin") },
        openDelete = { val d = com.olexweb.meet.app.screens.DeleteState(); s.del = d
            act.lifecycleScope.launch { runCatching { call("/api/meet/me", JSONObject().put("action", "delete-check")) }
                .onSuccess { r -> d.blockers = r.optJSONArray("blockers")?.let { b -> (0 until b.length()).map { b.optString(it) } } ?: emptyList() }.onFailure { d.err = fail2(it) } } },
        closeDelete = { s.del = null },
        deleteNow = { val d = s.del
            if (d != null) { d.busy = true; d.err = ""
                act.lifecycleScope.launch { runCatching { call("/api/meet/me", JSONObject().put("action", "delete").put("confirm", d.typed.trim())) }
                    .onSuccess { gone() }.onFailure { d.err = fail2(it); d.busy = false } } } })

    // ---- My profile (ProfilePage.jsx)
    /** ProfilePage.jsx shrink(): cropped to fill w by h over white, JPEG at 0.86, 0.76, 0.64 or 0.5 until it is small enough. */
    private fun shrinkTo(uri: Uri, w: Int, h: Int, maxBytes: Int): String {
        val src = act.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw Exception("That picture couldn\u2019t be opened.")
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.WHITE)
        val sc = maxOf(w.toFloat() / src.width, h.toFloat() / src.height); val dw = src.width * sc; val dh = src.height * sc
        c.drawBitmap(src, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        for (q in listOf(86, 76, 64, 50)) { val o = java.io.ByteArrayOutputStream(); out.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, o)
            val d = "data:image/jpeg;base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP); if (d.length * 0.75 < maxBytes) return d }
        throw Exception("That picture is too big. Try another.")
    }
    private suspend fun reloadHome() { runCatching { withContext(Dispatchers.IO) { api.home() } }.onSuccess { s.home = it } }
    private fun fail2(e: Throwable) = (e as? Api.Fail)?.message ?: e.message ?: "That didn\u2019t work. Try again."
    fun share(text: String, url: String) { act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, if (url.isNotEmpty()) "$text $url" else text), null)) }
    val profA get() = com.olexweb.meet.app.screens.ProfileActions(
        photo = { onPicked = { u -> val p = s.prof; p.busy = "photo"
            act.lifecycleScope.launch { runCatching { val d = withContext(Dispatchers.Default) { shrinkTo(u, 320, 320, 140_000) }; call("/api/meet/home", JSONObject().put("action", "photo").put("data", d)) }
                .onSuccess { com.olexweb.meet.app.screens.Photos.forget(); toast("Photo saved."); reloadHome() }.onFailure { toast(fail2(it)) }; p.busy = "" } }; pickImage() },
        bannerPicture = { onPicked = { u -> val p = s.prof; val b = p.banner
            act.lifecycleScope.launch { runCatching { val d = withContext(Dispatchers.Default) { shrinkTo(u, 1500, 420, 380_000) }
                    p.banner = b?.copy(kind = "image"); p.busy = "banner"
                    call("/api/meet/home", JSONObject().put("action", "banner").put("kind", "image").put("pattern", b?.pattern ?: "p1").put("data", d)) }
                .onSuccess { toast("Banner saved."); p.banner = null; reloadHome() }.onFailure { toast(fail2(it)) }; p.busy = "" } }; pickImage() },
        saveBanner = { val p = s.prof; val b = p.banner
            if (b != null) { p.busy = "banner"; act.lifecycleScope.launch { runCatching { call("/api/meet/home", JSONObject().put("action", "banner").put("kind", b.kind).put("pattern", b.pattern)) }
                .onSuccess { toast("Banner saved."); p.banner = null; reloadHome() }.onFailure { toast(fail2(it)) }; p.busy = "" } } },
        saveEdit = { val p = s.prof; val e = p.edit
            if (e != null) { p.busy = "save"; act.lifecycleScope.launch { runCatching { call("/api/meet/community", JSONObject().put("action", "profile").put("handle", e.handle).put("bio", e.bio).put("public", e.public)) }
                .onSuccess { p.edit = null; toast("Profile saved."); reloadHome() }.onFailure { toast(fail2(it)) }; p.busy = "" } } },
        copy = { text, said -> val cb = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager; cb.setPrimaryClip(ClipData.newPlainText("Olexweb Meet", text)); toast(said) },
        share = ::share, saveCard = { saveCard(it) }, open = { open(origin + it) })

    internal fun save() {
        val sc = s.sched ?: return; val at = sc.startsAt() ?: return toast("Choose a date and time.")
        val pricing = s.home?.optJSONObject("dash")?.optJSONObject("pricing")
        sc.busy = true
        go {
            try {
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(at)
                val body = JSONObject().put("title", sc.title).put("startsAt", iso).put("minutes", sc.minutes).put("speakers", sc.speakers).put("form", sc.form.json())
                if (sc.edit == null) body.put("mode", sc.mode).put("private", sc.private).put("certs", sc.certs).put("followup", false)
                val slug = sc.slug.trim().lowercase()
                val e0 = sc.edit
                if (e0 != null) {
                    val k0 = e0.optString("kind").let { if (it == "instant" || it.isEmpty()) "meeting" else it }
                    if (sc.kind != k0 || sc.regRequired != e0.optBoolean("regRequired") || slug != (e0.optString("slug").takeIf { it != "null" } ?: ""))
                        call("/api/meet/mine", JSONObject().put("action", "options").put("code", e0.optString("code")).put("kind", sc.kind).put("regRequired", sc.regRequired).put("slug", slug))
                }
                val r = if (e0 != null) call("/api/meet/mine", JSONObject(body.toString()).put("action", "update").put("code", e0.optString("code")))
                    else call("/api/meet/mine", JSONObject(body.toString()).put("action", "create").put("kind", sc.kind).put("regRequired", sc.regRequired).apply { if (slug.isNotEmpty()) put("slug", slug) })
                val code = e0?.optString("code") ?: r.optString("code")
                val m = JSONObject().put("code", code).put("title", sc.title.ifEmpty { "Meeting" }).put("startsAt", iso).put("minutes", sc.minutes).put("link", if (slug.isNotEmpty()) "${Uri.parse(origin).scheme}://$host/$slug" else JSONObject.NULL)
                val warn = mutableListOf<String>()
                suspend fun soft(path: String, b: JSONObject) = runCatching { call(path, b) }.onFailure { warn += (it.message ?: "") }
                if (pricing?.optBoolean("on") == true && sc.price != (e0?.optDouble("price", 0.0)?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""))
                    soft("/api/meet/earn", JSONObject().put("action", "price").put("code", code).put("price", sc.price.toDoubleOrNull() ?: 0.0))
                if (sc.membersOnly != (e0?.optBoolean("membersOnly") == true)) soft("/api/meet/earn", JSONObject().put("action", "members-only").put("code", code).put("on", sc.membersOnly))
                if (sc.listed != (e0?.optBoolean("listed") == true) || (sc.listed && sc.topic != (e0?.optString("topic")?.takeIf { it != "null" } ?: "")))
                    soft("/api/meet/mine", JSONObject().put("action", "listing").put("code", code).put("listed", sc.listed).put("topic", sc.topic))
                if (warn.isNotEmpty()) toast(warn.joinToString(" "))
                sc.done = m; refresh()
            } finally { sc.busy = false }
        }
    }
}
