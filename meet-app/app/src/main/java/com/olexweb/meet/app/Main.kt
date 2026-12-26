package com.olexweb.meet.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.net.Api
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.Photos
import com.olexweb.meet.app.screens.SignActions
import com.olexweb.meet.app.screens.SignIn
import com.olexweb.meet.app.screens.objs
import com.olexweb.meet.app.screens.signInScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

class Main : ComponentActivity() {
    private lateinit var api: Api
    private val st = AppState()
    private lateinit var act: Actions
    private val sign = SignIn()
    private val vis = com.olexweb.meet.app.screens.Visitor()
    internal val loaded get() = st.home != null && st.list.isNotEmpty()
    internal val state get() = st          // for the tests
    internal val actions get() = act
    internal val signState get() = sign   // for the speed test
    internal val visitor get() = vis

    override fun onCreate(b: Bundle?) {
        com.olexweb.meet.app.call.Power.app = applicationContext
        super.onCreate(b)
        enableEdgeToEdge()
        Fonts.init(assets)
        // the front page rises in as you scroll, unless the phone has animations removed (the website does the same for reduced motion)
        com.olexweb.meet.app.look.Dom.reveal = runCatching { android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) != 0f
        api = Api(this)
        com.olexweb.meet.app.notify.Faults.watch(this); com.olexweb.meet.app.notify.Faults.sendWaiting(this, api, "Meet app (new)")
        // a recording left unfinished when the app closed is saved now, so nothing is lost
        kotlin.concurrent.thread { val l = runCatching { com.olexweb.meet.app.call.Recorder.rescue(applicationContext) }.getOrDefault(emptyList()); if (l.isNotEmpty()) runOnUiThread { act.toast("Recording saved to this device: " + l.first()) } }
        act = Actions(this, api, st)
        act.loadTheme()
        val pick = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u -> val f = act.onPicked; act.onPicked = null; if (f != null) { if (u != null) f(u) } else act.picked(u) }
        act.pickImage = { pick.launch("image/*") }
        var allowCb: ((Boolean) -> Unit)? = null
        val allow = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> val f = allowCb; allowCb = null; f?.invoke(ok) }
        act.askNotifications = { done -> if (android.os.Build.VERSION.SDK_INT >= 33 && !com.olexweb.meet.app.notify.Phone.allowed(this)) { allowCb = done; allow.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else done(com.olexweb.meet.app.notify.Phone.allowed(this)) }
        Photos.base = api.base; Photos.cookie = { api.token }
        st.signedIn = api.token != null
        handle(intent)
        // the window's ✕ closes it over the front page, like the website
        val actions = SignActions(provider = ::signInOutside, email = ::email, link = { open(it) }, close = { vis.sheet = false })
        val visA = com.olexweb.meet.app.screens.VisitorActions(signIn = { vis.drawer = false; vis.sheet = true }, join = { Meeting.open(this, it) },
            page = { p -> open(if (p.startsWith("http")) p else api.base + p) },
            pickSell = { com.olexweb.meet.app.look.Focus.name = "calc-sell"
                android.app.AlertDialog.Builder(this).setTitle("What you sell").setSingleChoiceItems(com.olexweb.meet.app.screens.SELL.map { it.second }.toTypedArray(), com.olexweb.meet.app.screens.SELL.indexOfFirst { it.first == vis.sell }) { d, i -> vis.sell = com.olexweb.meet.app.screens.SELL[i].first; d.dismiss() }
                    .setOnDismissListener { if (com.olexweb.meet.app.look.Focus.name == "calc-sell") com.olexweb.meet.app.look.Focus.name = null }.show() })
        setContent {
            val inside = st.signedIn
            LaunchedEffect(inside) { if (inside) load() else providers() }
            LaunchedEffect(sign.wait) { if (sign.wait > 0) { delay(1000); sign.wait-- } }
            // the front page for visitors (read here, so every change redraws it)
            val vSheet = vis.sheet; vis.code; vis.find; vis.toast; vis.tab; vis.drawer; vis.sticky; vis.price; vis.sell; vis.pricing; vis.winners
            LaunchedEffect(vis.toastAt) { if (vis.toastAt > 0) { delay(6000); vis.toast = "" } }
            com.olexweb.meet.app.look.Dom.onScroll = if (inside) null else { y, max, view, d -> vis.sticky = y > view * 0.9f && view + y < max + view - 400 * d }
            BackHandler(!inside && (vSheet || vis.drawer)) { if (vis.drawer) vis.drawer = false else vis.sheet = false }
            val toastAt = st.toastAt
            LaunchedEffect(toastAt) { if (toastAt > 0) { delay(6000); st.toast = "" } }
            BackHandler(st.tour.i >= 0 || st.drawer || st.page != "home" || st.sched != null || st.mark != null || st.del != null || st.bill.one.isNotEmpty() || st.prof.edit != null || st.prof.banner != null || st.notes != null || st.att != null || st.newMenu || st.bell) {
                when { st.tour.i >= 0 -> act.tourEnd(); st.bell -> st.bell = false; st.notes != null -> act.notesA.close(); st.att != null -> st.att = null; st.mark != null -> st.mark = null; st.del != null -> { if (st.del?.busy != true) st.del = null }; st.bill.one.isNotEmpty() -> st.bill.one = ""; st.prof.edit != null -> st.prof.edit = null; st.prof.banner != null -> st.prof.banner = null; st.sched != null -> st.sched = null; st.newMenu -> st.newMenu = false; st.drawer -> st.drawer = false; else -> st.page = "home" }
            }
            // read here, outside the measured part, so every change redraws the page
            val h = st.home; val l = st.list; val pg = st.page; val dr = st.drawer; val tt = st.toast; val nm = st.newMenu; val sc = st.sched; val mp = st.morePast; val busy = st.busy; val bell = st.bell; val jt = st.join
            val ps = st.pops; ps.queue; ps.news; ps.ann; ps.never; ps.read; ps.msg
            val tr = st.tour; tr.i; tr.box; tr.steps
            val pz = st.paused; pz.text; pz.busy
            val mk = st.mark; mk?.apply { loaded; kind; style; fade; text; src; data; fileName; busy; err }
            val th = st.theme
            val pf = st.prof; pf.edit; pf.banner; pf.busy
            val bl = st.bill; bl.busy; bl.choose; bl.one
            val lbs = st.leaders; lbs.lb; lbs.k
            androidx.compose.runtime.LaunchedEffect(st.page) { if (st.page == "leaders") act.loadLeaders() }
            val cm = st.cmty; cm.d; cm.err; cm.busy; val cmPath = cm.path
            val hp = st.help; hp.q; hp.a; hp.solved; hp.phone; hp.sent; hp.busy
            val en = st.earn; en.e; en.tab; en.busy; en.sheet; en.banks; en.sig; en.list; en.f.toMap(); en.sheet?.toMap(); en.pad.lines.toList(); en.pad.has
            androidx.compose.runtime.LaunchedEffect(st.page) { if (st.page == "earn") act.loadEarn(true) }
            androidx.compose.runtime.LaunchedEffect(st.page, cmPath) { if (st.page == "community") act.loadCommunity() }
            val dl = st.del; dl?.step; dl?.blockers; dl?.typed; dl?.busy; dl?.err; st.user
            // the clock and battery at the top: dark letters on the light look, light ones on the dark look
            LaunchedEffect(th) { androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).let { it.isAppearanceLightStatusBars = th == "light"; it.isAppearanceLightNavigationBars = th == "light" } }
            val ns = st.notes; ns?.apply { n; step; err }
            val at = st.att; at?.apply { a; err; busy }
            LaunchedEffect(h, ps.queue, ps.news, ps.ann) { act.maybeTour() }
            val pu = st.push; pu.s; pu.on; pu.busy; pu.dirty; pu.ask; pu.why
            // PushAsk (MeetApp.jsx): once the home is in and no other window is up, and not on the Settings page
            val pushReady = h != null && ps.queue.isEmpty() && ps.news == null && ps.ann == "" && pg != "settings" && tr.i < 0
            LaunchedEffect(pushReady) { if (pushReady) act.pushCheck() }
            LaunchedEffect(pg) { if (pg == "settings") act.loadPush() }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val screen = Screen(maxWidth.value, maxHeight.value); tr.vw = screen.width; tr.vh = screen.height
                val tree = if (inside) {
                    val ctx = Ctx(h, l, th, toggleTheme = act::toggleTheme, nav = { p -> st.drawer = false; if (p == "schedule") act.schedule(null) else if (p == "room") act.openRoom() else if (p == "whatsnew") act.whatsNew() else st.page = p },
                        startNow = { act.startNow(it) }, openRoom = { act.openRoom() }, open = { act.openMeeting(it) }, toast = act::toast,
                        morePast = mp, meet = act.meetings, mem = st.mem, toastText = tt, newMenu = nm, setNewMenu = { st.newMenu = it }, askPro = act::askPro,
                        sched = sc, schedA = if (sc != null) act.sched else null, mark = mk, markA = if (mk != null) act.mark else null, origin = api.base, prof = pf, profA = act.profA, user = st.user, del = dl, setA = act.setA, bill = bl, billA = act.billA, leaders = lbs, cmty = cm, comA = act.comA, help = hp, helpA = act.helpA, earn = en, earnA = act.earnA, notes = ns, notesA = if (ns != null) act.notesA else null, att = at, attA = if (at != null) act.attA else null,
                        bell = bell, onBell = act::bell, joinText = jt, setJoin = { st.join = it }, copyLink = act::copyLink, openLink = act::openLink, pops = ps, popA = act.pops, tour = tr, tourA = act.tourA, paused = pz, appeal = act::appeal, push = pu, pushA = act.pushA, localNotes = st.localNotes)
                    meetApp(ctx, pg, dr) { st.drawer = it }
                } else com.olexweb.meet.app.screens.visitorScreen(vis, sign, actions, visA)
                Page(tree, screen, Modifier.fillMaxSize())
            }
        }
    }

    override fun onResume() { super.onResume(); if (::act.isInitialized) { lifecycleScope.launch { act.afterPay() }; act.pushResume() } }
    override fun onStop() { super.onStop(); if (::act.isInitialized) act.pushStop() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private suspend fun load() {
        val h = withContext(Dispatchers.IO) { runCatching { api.home() } }
        h.onSuccess { st.home = it; act.onHome(it) }.onFailure { if (api.token == null) st.signedIn = false }
        if (st.signedIn) withContext(Dispatchers.IO) { runCatching { api.me().optJSONObject("user") } }.onSuccess { st.user = it }
        act.refresh()
    }
    private suspend fun providers() {
        withContext(Dispatchers.IO) { runCatching { api.me().optJSONArray("providers").objs() } }.onSuccess { sign.providers = it }
        // the prices and hosts of the month, as the website's own front page shows them
        withContext(Dispatchers.IO) { runCatching { api.page("/").takeIf { it.contains("class=\"ms\"") } ?: api.page("/meet") } }.onSuccess { html ->
            com.olexweb.meet.app.screens.FrontPage.pricing(html)?.let { vis.pricing = it }; vis.winners = com.olexweb.meet.app.screens.FrontPage.winners(html) }
    }

    private fun email(body: JSONObject, done: (JSONObject) -> Unit) {
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { api.call("/api/meet/email", body) }.getOrElse { e -> JSONObject().put("error", (e as? Api.Fail)?.body?.optString("error")?.takeIf { it.isNotEmpty() } ?: "That didn\u2019t work. Try again.") }
            }
            val token = r.optString("token")
            if (token.isNotEmpty()) { api.token = token; st.signedIn = true }
            done(r)
        }
    }

    // Google, LinkedIn and GitHub sign in in the phone's browser and come back with a one-time code (lib/meet/apphandoff.js)
    private fun signInOutside(provider: String) {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = b64u(raw)
        val challenge = b64u(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        getSharedPreferences("olexweb-meet", MODE_PRIVATE).edit().putString("verifier", verifier).apply()
        open(api.base + "/api/meet/auth/" + provider + "?app=" + challenge)
    }
    private fun handle(intent: Intent?) {
        intent?.getStringExtra("page")?.let { pg -> intent.removeExtra("page"); if (pg == "billing" || pg == "dashboard") { st.sched = null; st.page = if (pg == "billing") "billing" else "home" } }
        val u = intent?.data ?: return
        setIntent(Intent(this, Main::class.java))
        // a tap on one of Meet's notifications (notify/Phone.kt): only Meet's own pages and meetings
        if (u.scheme == "olexwebmeet" && u.host == "open") {
            val to = Uri.parse(u.getQueryParameter("u") ?: return)
            if (to.host != Uri.parse(api.base).host && to.host?.endsWith("olexweb.com") != true) return
            val code = to.path?.trim('/')?.substringAfterLast('/')?.takeIf { Regex("^[a-z]{3}-[a-z]{4}-[a-z]{3}$").matches(it) }
            if (code != null) act.openMeeting(code) else act.openLink(to.toString())
            return
        }
        if (u.scheme == "olexwebmeet" && u.host == "signin") {
            val prefs = getSharedPreferences("olexweb-meet", MODE_PRIVATE)
            val c = u.getQueryParameter("c"); val v = prefs.getString("verifier", null)
            if (c == null || v == null) return
            prefs.edit().remove("verifier").apply()
            lifecycleScope.launch {
                val token = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/auth/app?json=1&c=" + Uri.encode(c) + "&v=" + Uri.encode(v)).optString("token") }.getOrNull() }
                if (token.isNullOrEmpty()) say("That sign-in didn\u2019t finish. Try again.") else { api.token = token; st.signedIn = true }
            }
        }
    }
    private fun open(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { say("Couldn\u2019t open the browser.") }
    private fun say(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private fun b64u(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)
}
