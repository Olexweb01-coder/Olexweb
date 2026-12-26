package com.olexweb.meet.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.Photos
import com.olexweb.meet.app.screens.objs
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures of the app's screens with real account content, to put beside Meet's own (tools/compare). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class Shots {
    @get:Rule val rule = createComposeRule()
    private fun json(p: String) = JSONObject(File(p).readText())
    private fun ctx(): Ctx {
        Fonts.init(org.robolectric.RuntimeEnvironment.getApplication().assets)
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1"); Photos.base = System.getProperty("site", "http://localhost:3100")
        Photos.cookie = { System.getProperty("tok")?.let { File(it).readText().trim() } }
        val h = json(System.getProperty("homefx", "/tmp/fx/home-now.json"))
        val mine = json(System.getProperty("minefx", "/tmp/fx/mine-now.json"))
        return Ctx(h, mine.optJSONArray("meetings").objs(), System.getProperty("theme", "dark"), morePast = mine.optInt("morePast"))
    }
    private fun shot(name: String, page: String, tall: Int = 844) = shotOf(name) { meetApp(ctx(), page) }
    private fun shotOf(name: String, tree: () -> com.olexweb.meet.app.look.E) {
        ctx(); com.olexweb.meet.app.look.Anim.off = moving == null; com.olexweb.meet.app.look.Anim.frozenAt = moving
        com.olexweb.meet.app.look.Dom.probe = java.util.concurrent.ConcurrentHashMap()
        com.olexweb.meet.app.look.Dom.styles = java.util.concurrent.ConcurrentHashMap()
        rule.setContent { Box(Modifier.fillMaxSize()) { Page(tree(), Screen(390f, 844f), Modifier) } }
        rule.waitForIdle(); Thread.sleep(1500); rule.waitForIdle()
        rule.onRoot().captureRoboImage("/tmp/nshots/$name.png")
        File("/tmp/nshots/$name.styles").writeText(com.olexweb.meet.app.look.Dom.styles!!.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> "${k.removePrefix("/div.ms:0")}  $v" })
        File("/tmp/nshots/$name.boxes").writeText(com.olexweb.meet.app.look.Dom.probe!!.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> k.removePrefix("/div.ms:0") + " " + v.joinToString(" ") { "%.1f".format(it) } })
    }
    @Test fun home() = shot("home", "home")
    @Test fun meetings() = shot("meetings", "meetings")
    @Test fun notes() = shot("notes", "notes")
    @Test fun bell() = shotOf("bell") { val c = ctx(); meetApp(Ctx(c.h, c.list, c.theme, bell = true), "home") }
    @Test fun schedule() = shotOf("schedule") {
        val c = ctx(); val sc = com.olexweb.meet.app.screens.Sched(null)
        val a = com.olexweb.meet.app.screens.SchedActions({}, {}, {}, {}, { _, _, _, _ -> }, {}, {}, {}, {}, { "" }, "localhost:3100/meet/r")
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, sched = sc, schedA = a), "meetings")
    }
    private fun mark(name: String, kind: String, text: String = "", corner: Boolean = false, pic: Boolean = false) = shotOf(name) {
        val c = ctx(); val m = c.list.first { it.optString("title") == "Team catch-up" }
        val ms = com.olexweb.meet.app.screens.MarkState(m); ms.from(null); ms.kind = kind; ms.text = text
        if (corner) { ms.style = "corner"; ms.fade = 80 }
        if (pic) { ms.data = File("../tools/check/pops-fx/mark-logo.txt").readText().trim(); ms.src = ms.data; ms.fileName = "logo.png" }
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, mark = ms, markA = com.olexweb.meet.app.screens.MarkActions()), "meetings")
    }
    @Test fun markOff() = mark("mark-off", "off")
    @Test fun markText() = mark("mark-text", "text", "Grace Academy")
    @Test fun markImage() = mark("mark-image", "image")
    @Test fun markPicBg() = mark("mark-pic-bg", "image", pic = true)
    @Test fun markPicCorner() = mark("mark-pic-corner", "image", corner = true, pic = true)
    private fun ga(name: String, notes: Boolean) = shotOf(name) {
        val c = ctx(); val m = c.list.first { it.optString("title") == "Host test" }
        val j = json("../tools/check/pops-fx/$name.json")
        if (notes) { val ns = com.olexweb.meet.app.screens.NotesState(m); ns.n = j
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, notes = ns, notesA = com.olexweb.meet.app.screens.NotesActions()), "meetings") }
        else { val st = com.olexweb.meet.app.screens.AttendanceState(m.optString("code")); st.a = j
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, att = st, attA = com.olexweb.meet.app.screens.AttendanceActions()), "meetings") }
    }
    @Test fun gaNotes() = ga("ga-notes", true)
    @Test fun gaNotesRich() = ga("ga-notes-rich", true)
    @Test fun gaAtt() = ga("ga-att", false)
    @Test fun gaAttRich() = ga("ga-att-rich", false)
    // My profile: the page, its two windows, and the other banners
    private fun prof(name: String, fx: String? = null, set: (com.olexweb.meet.app.screens.ProfileState) -> Unit = {}) = shotOf(name) {
        val c = ctx(); if (fx != null) { val j = json("../tools/check/pops-fx/$fx.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) } }
        val ps = com.olexweb.meet.app.screens.ProfileState(); set(ps)
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, origin = "http://localhost:3100", prof = ps, profA = com.olexweb.meet.app.screens.ProfileActions()), "profile")
    }
    @Test fun profile() = prof("profile")
    @Test fun profileBanner() = prof("profile-banner") { it.banner = com.olexweb.meet.app.screens.ProfileState.Banner("image", "p1") }
    @Test fun profilePat() = prof("profile-pat") { it.banner = com.olexweb.meet.app.screens.ProfileState.Banner("pattern", "p1") }
    @Test fun profileEdit() = prof("profile-edit") { val me = json(System.getProperty("homefx", "/tmp/fx/home-now.json")).getJSONObject("me"); it.edit = com.olexweb.meet.app.screens.ProfileState.Edit(me.optString("handle"), me.optString("bio"), me.optBoolean("public")) }
    @Test fun profileLow() { com.olexweb.meet.app.look.Dom.startScroll = 1100f; try { prof("profile-low") } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f } }
    @Test fun profBio() = prof("prof-bio", "prof-bio")
    @Test fun profP5() = prof("prof-p5", "prof-p5")
    @Test fun profP6() = prof("prof-p6", "prof-p6")
    @Test fun lightProfile() = light { prof("light-profile") }
    // Settings: as the owner, as everyone else, and the two steps of deleting an account
    private fun sets(name: String, role: String = "owner", del: com.olexweb.meet.app.screens.DeleteState? = null, push: com.olexweb.meet.app.screens.PushState? = null) = shotOf(name) {
        val c = ctx(); val user = JSONObject().put("email", "apptester@sandbox.olexweb.test").put("role", role)
        if (role != "owner") c.h!!.getJSONObject("dash").put("plan", JSONObject().put("pro", false).put("owner", false))   // what the server says for everyone else
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, user = user, del = del, setA = com.olexweb.meet.app.screens.SettingsActions(), push = push), "settings")
    }
    // The meeting's page before the call (MeetRoom.jsx lobby): the host (their photo, name filled in) and a guest
    private fun roomShot(name: String, fx: String, scroll: Float = 0f, code: String = "qrs-dmwz-utg", set: (com.olexweb.meet.app.screens.RoomState) -> Unit = {}) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); val r = com.olexweb.meet.app.screens.RoomState(code); val info = json("../tools/check/pops-fx/$fx.json"); r.info = info
            r.name = info.optString("hostName"); if (info.optBoolean("host")) r.pic = c.h!!.getJSONObject("me").optString("picture")
            r.now = java.time.Instant.parse("2026-12-23T18:00:00Z").toEpochMilli(); set(r)
            com.olexweb.meet.app.screens.roomPage(r, com.olexweb.meet.app.screens.RoomActions(), Ctx(c.h, c.list, c.theme, picture = c.picture))
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f }
    }
    // The call screen (P2PRoom.jsx): the host and one guest, as the website showed it in a real call (rig/callshot.mjs)
    private fun callShot(name: String, secs: Int = 24, kb: Int = 14, set: (com.olexweb.meet.app.screens.CallState) -> Unit = {}) = shotOf(name) {
        val c = ctx(); val pic = c.h!!.getJSONObject("me").optString("picture")
        val s = com.olexweb.meet.app.screens.CallState("djn-ddfj-npr", "Design review", "https://olexweb.com/meet/djn-ddfj-npr")
        s.host = true; s.boss = true; s.secured = true; s.bytes = kb * 1024L; s.now = 1_000_000L; s.startedAt = s.now - secs * 1000L
        s.people = listOf(com.olexweb.meet.app.screens.CallPerson("h_f50991f37f", me = true, name = "Olaitan A", host = true, speak = true, pic = pic),
            com.olexweb.meet.app.screens.CallPerson("g_53357f1687", name = "Ada Obi", speak = true))
        set(s)
        com.olexweb.meet.app.screens.callPage(s, com.olexweb.meet.app.screens.CallActions(), Ctx(c.h, c.list, c.theme, picture = c.picture))
    }
    @Test fun callMain() = callShot("call-main")
    @Test fun callPeople() = callShot("call-people", 25) { it.panel = "people" }
    @Test fun callChat() = callShot("call-chat", 26) { it.panel = "chat"; it.messages = listOf(com.olexweb.meet.app.screens.Msg(1, "g_53357f1687", "Ada Obi", "Hello from Lagos"), com.olexweb.meet.app.screens.Msg(2, "h_f50991f37f", "You", "Hi Ada")) }
    @Test fun callTools() = callShot("call-tools", 27) { it.pop = "more" }
    @Test fun callPro() = callShot("call-pro", 24, 13) { it.pro = false; it.proAsk = "Breakout rooms"; it.proPrice = "1,000"; it.monthPrice = "4,500" }
    @Test fun callReport() = callShot("call-report", 17, 13) { it.host = false; it.boss = false; it.reporting = true; it.videoOn = true
        it.people = listOf(com.olexweb.meet.app.screens.CallPerson("g_53357f1687", me = true, name = "Ada Obi", camOk = false, speak = true), com.olexweb.meet.app.screens.CallPerson("h_f50991f37f", name = "Olaitan A", host = true, speak = true, pic = it.people[0].pic)) }
    @Test fun callBreakout() = callShot("call-breakout", 24) { it.pro = true; it.brMake = true; it.brN = 2; it.brMins = 10 }
    @Test fun callPoll() = callShot("call-poll", 25) { it.pro = true; it.pollMake = true }
    @Test fun callMusic() = callShot("call-music", 27) { it.pro = true; it.music = 1 }
    @Test fun callRec() = callShot("call-rec", 28, 16) { it.pro = true; it.askRec = true; it.audioStart = true }
    @Test fun callBrbar() = callShot("call-brbar", 27, 13) { it.pro = true; it.people = it.people.take(1); it.br = JSONObject().put("v", 1).put("n", 2).put("until", it.now + 596_500L); it.toasts = listOf(1L to "1 people are going into 2 rooms.") }
    @Test fun callHand() = callShot("call-hand", 30, 16) { it.people = it.people.mapIndexed { k, p -> if (k == 1) com.olexweb.meet.app.screens.CallPerson(p.id, name = p.name, speak = true, hand = 1) else p } }
    @Test fun callLeave() = callShot("call-leave", 30, 16) { it.leaving = true; it.people = it.people.mapIndexed { k, p -> if (k == 1) com.olexweb.meet.app.screens.CallPerson(p.id, name = p.name, speak = true, hand = 1) else p } }
    @Test fun roomHost() = roomShot("room-host", "room-host")
    @Test fun roomGuest() = roomShot("room-guest", "room-guest")
    // the thank-you page after a call (WrapHead + AfterMeeting), as the website showed it (rig/callshot3.mjs)
    private fun wrapShot(name: String, code: String, host: Boolean, set: (com.olexweb.meet.app.screens.RoomState) -> Unit) = roomShot(name, if (host) "room-host" else "room-guest", code = code) { r ->
        r.info = org.json.JSONObject(r.info.toString()).put("title", "Design review"); r.startedAt = r.now - 62_000
        r.joined = org.json.JSONObject().put("identity", if (host) "h_f50991f37f" else "g_53357f1687").put("rateKey", "k").put("certs", false); r.boss = host
        if (!host) r.connect = org.json.JSONObject().put("on", true).put("name", "Olaitan Adebayo").put("link", "https://wa.me/2347011726321"); set(r) }
    // the meeting page for a guest: the host's details form, a paid meeting, a meeting you must register for (rig meetings made for these)
    @Test fun roomForm() = roomShot("room-form", "room-form", code = "fmz-aaaa-bbb")
    @Test fun roomPaid() = roomShot("room-paid", "room-paid", code = "pdz-aaaa-bbb")
    @Test fun roomReg() = roomShot("room-reg", "room-reg", code = "rgz-aaaa-bbb")
    @Test fun roomLeft() = wrapShot("room-left", "zvj-xrzd-vhf", false) { it.phase = "left" }
    @Test fun roomRate() = wrapShot("room-rate", "zvj-xrzd-vhf", false) { it.phase = "left"; it.stars = 4 }
    @Test fun roomEnded() = wrapShot("room-ended", "afv-gvzx-cyy", true) { it.phase = "ended" }
    // Phone notifications (the website's card with Meet's notification keys set: STUB /api/meet/push)
    private fun push(fx: String, on: Boolean = false, ask: Boolean = false) = com.olexweb.meet.app.screens.PushState().apply { s = json("../tools/check/pops-fx/$fx.json"); this.on = on; this.ask = ask }
    @Test fun pushCard() = sets("push-card", push = push("push-off"))
    @Test fun pushPrefs() { com.olexweb.meet.app.look.Dom.startScroll = 700f; try { sets("push-prefs", push = push("push-prefs")) } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f } }
    @Test fun pushAsk() { try { shotOf("push-ask") { com.olexweb.meet.app.look.Focus.name = "push-yes"; val c = ctx(); meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, push = push("push-off", ask = true)), "home") } } finally { com.olexweb.meet.app.look.Focus.name = null } }
    @Test fun settings() = sets("settings")
    @Test fun settingsUser() = sets("settings-user", "user")
    @Test fun settingsDel() = sets("settings-del", "user", com.olexweb.meet.app.screens.DeleteState().apply { blockers = emptyList() })
    @Test fun settingsDel2() = sets("settings-del2", "user", com.olexweb.meet.app.screens.DeleteState().apply { blockers = emptyList(); step = 2 })
    @Test fun lightSettings() = light { sets("light-settings") }
    // Billing: the owner, Free with everything due, Pro; the one-meeting windows and the "How would you like to pay?" row
    private fun bill(name: String, fx: String? = null, scroll: Float = 0f, set: (com.olexweb.meet.app.screens.BillState) -> Unit = {}) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); if (fx != null) { val j = json("../tools/check/pops-fx/$fx.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) } }
            val b = com.olexweb.meet.app.screens.BillState(); set(b)
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, bill = b, billA = com.olexweb.meet.app.screens.BillActions()), "billing")
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f }
    }
    @Test fun billing() = bill("billing")
    @Test fun billFree() = bill("bill-free", "bill-free")
    @Test fun billFreeLow() = bill("bill-free-low", "bill-free", 700f)
    @Test fun billOne() = bill("bill-one", "bill-free") { it.one = "pay" }
    @Test fun billOneFree() = bill("bill-onefree", "bill-free") { it.one = "free" }
    @Test fun billChoose() = bill("bill-choose", "bill-free", 500f) { it.choose = JSONObject().put("kind", "month") }
    @Test fun billPro() = bill("bill-pro", "bill-pro")
    @Test fun lightBillFree() = light { bill("light-bill-free", "bill-free") }
    // Leaderboard: the rig's own board, then a fuller one (each board, ranked, not public, empty)
    private fun lead(name: String, fx: String? = null, board: String = "hours", rich: Boolean = true, scroll: Float = 0f) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); if (fx != null) { val j = json("../tools/check/pops-fx/$fx.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) } }
            val ls = com.olexweb.meet.app.screens.LeadersState(); ls.k = board
            if (rich) ls.lb = json("../tools/check/pops-fx/lb-rich.json").getJSONObject("leaderboard")
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, leaders = ls), "leaders")
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f }
    }
    @Test fun leaders() = lead("leaders", rich = false)
    @Test fun lbRich() = lead("lb-rich", "lb-rank")
    @Test fun lbRichLow() = lead("lb-rich-low", "lb-rank", scroll = 500f)
    @Test fun lbBig() = lead("lb-big", "lb-private", "biggest")
    @Test fun lbEmpty() = lead("lb-empty", board = "rated")
    @Test fun lightLb() = light { lead("light-lb", "lb-rank") }
    // Community: the rig's own, then live, paid, dated and open meetings (a filter picked; nothing public)
    private fun com(name: String, fx: String? = null, scroll: Float = 0f, set: (com.olexweb.meet.app.screens.CommunityState) -> Unit = {}) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); val cs = com.olexweb.meet.app.screens.CommunityState(); set(cs)
            cs.d = json(if (fx != null) "../tools/check/pops-fx/$fx.json" else "/tmp/fx/community-now.json"); cs.busy = false
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, cmty = cs), "community")
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f }
    }
    @Test fun community() = com("community")
    @Test fun comRich() = com("com-rich", "com-rich")
    @Test fun comRichLow() = com("com-rich-low", "com-rich", 700f)
    @Test fun comLive() = com("com-live", "com-rich") { it.whenK = "live" }
    @Test fun comNone() = com("com-none", "com-none")
    @Test fun comNoneLow() = com("com-none-low", "com-none", 400f)
    @Test fun lightCom() = light { com("light-com", "com-rich") }
    // Help: the rig's own; Olex AI's answer (not solved, solved); sent to the team; past requests
    private val helpQ = "How do I record only the sound?"
    private fun helpShot(name: String, fx: String? = null, scroll: Float = 0f, set: (com.olexweb.meet.app.screens.HelpState) -> Unit = {}) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); if (fx != null) { val j = json("../tools/check/pops-fx/$fx.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) } }
            val hs = com.olexweb.meet.app.screens.HelpState(); set(hs)
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, help = hs), "help")
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f }
    }
    private fun answered(fx: String): (com.olexweb.meet.app.screens.HelpState) -> Unit = { hs -> val r = json("../tools/check/pops-fx/$fx.json"); hs.q = helpQ; hs.a = r.getString("answer"); hs.solved = r.getBoolean("solved") }
    @Test fun help() = helpShot("help")
    @Test fun lightHelp() = light { helpShot("light-help") }
    @Test fun helpTk() = helpShot("help-tk", "help-tk")
    @Test fun helpTkLow() = helpShot("help-tk-low", "help-tk", 500f)
    @Test fun helpAns() = helpShot("help-ans", set = answered("help-ans"))
    @Test fun helpAnsLow() = helpShot("help-ans-low", scroll = 400f, set = answered("help-ans"))
    @Test fun helpOk() = helpShot("help-ok", set = answered("help-ok"))
    @Test fun helpSent() = helpShot("help-sent") { it.q = helpQ; it.sent = true }
    // Earn: the rig's own; then a full account (every tab, Free, each window)
    private fun earnShot(name: String, tab: String = "overview", rich: Boolean = true, scroll: Float = 0f, home: String? = null, set: (com.olexweb.meet.app.screens.EarnState) -> Unit = {}) {
        com.olexweb.meet.app.look.Dom.startScroll = scroll
        try { shotOf(name) {
            val c = ctx(); if (home != null) { val j = json("../tools/check/pops-fx/$home.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) } }
            val es = com.olexweb.meet.app.screens.EarnState(); es.e = json(if (rich) "../tools/check/pops-fx/earn-rich.json" else "/tmp/fx/earn-now.json"); es.openTab(tab); set(es)
            meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, earn = es), "earn")
        } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f; com.olexweb.meet.app.look.Focus.name = null }
    }
    private fun rich(k: String) = json("../tools/check/pops-fx/earn-rich.json").optJSONArray(k).objs()
    @Test fun earn() = earnShot("earn", rich = false)
    @Test fun lightEarn() = light { earnShot("light-earn", rich = false) }
    @Test fun earnRich() = earnShot("earn-rich")
    @Test fun earnRichLow() = earnShot("earn-rich-low", scroll = 600f)
    @Test fun earnSell() = earnShot("earn-sell", "sell")
    @Test fun earnSellLow() = earnShot("earn-sell-low", "sell", scroll = 700f)
    @Test fun earnSellLow2() = earnShot("earn-sell-low2", "sell", scroll = 1400f)
    @Test fun earnMembers() = earnShot("earn-members", "members")
    @Test fun earnMembersLow() = earnShot("earn-members-low", "members", scroll = 700f)
    @Test fun earnMentor() = earnShot("earn-mentor", "mentor")
    @Test fun earnMentorLow() = earnShot("earn-mentor-low", "mentor", scroll = 700f)
    @Test fun earnMentorLow2() = earnShot("earn-mentor-low2", "mentor", scroll = 1400f)
    @Test fun earnCerts() = earnShot("earn-certs", "certs")
    @Test fun earnCertsLow() = earnShot("earn-certs-low", "certs", scroll = 700f)
    @Test fun earnInvite() = earnShot("earn-invite", "invite")
    @Test fun earnInviteLow() = earnShot("earn-invite-low", "invite", scroll = 700f)
    @Test fun earnSellFree() = earnShot("earn-sell-free", "sell", home = "bill-free")
    @Test fun earnMentorFree() = earnShot("earn-mentor-free", "mentor", scroll = 700f, home = "bill-free")
    @Test fun earnBank() = earnShot("earn-bank") { it.banks = rich("banks"); it.sheet = androidx.compose.runtime.mutableStateMapOf("kind" to "bank", "bankCode" to "", "accountNumber" to ""); com.olexweb.meet.app.look.Focus.name = "earn-bank" }
    @Test fun earnBundle() = earnShot("earn-bundle", "sell") { it.sheet = androidx.compose.runtime.mutableStateMapOf("kind" to "bundle", "title" to "", "blurb" to "", "codes" to "", "price" to "", "earlyPrice" to "", "earlyUntil" to "", "groupSize" to "", "groupPrice" to "") }
    @Test fun earnBundleEdit() = earnShot("earn-bundle-edit", "sell") { it.sheet = androidx.compose.runtime.mutableStateMapOf("kind" to "bundle", "id" to "7", "title" to "Product Design Masterclass", "blurb" to "Six live sessions, from research to a finished portfolio piece.",
        "codes" to "tnp-hwym-wxn,qrs-dmwz-utg,ryj-aedj-wdu", "price" to "25000", "earlyPrice" to "18000", "earlyUntil" to "2027-01-10", "groupSize" to "3", "groupPrice" to "60000", "onSale" to "1") }
    @Test fun earnLink() = earnShot("earn-link", "sell") { it.sheet = androidx.compose.runtime.mutableStateMapOf("kind" to "link", "label" to "", "what" to "meeting", "target" to "") }
    @Test fun earnIssued() = earnShot("earn-issued", "certs") { val m = json("../tools/check/pops-fx/earn-rich.json").getJSONArray("meetings").getJSONObject(0); it.list = m to rich("certs"); com.olexweb.meet.app.look.Focus.name = "earn-aw-0" }
    @Test fun unread() = shotOf("unread") { val c = ctx(); val j = json("../tools/check/pops-fx/unread.json"); j.keys().forEach { k -> c.h!!.put(k, j.get(k)) }; meetApp(c, "home") }
    // the light look (the sun button): the same windows
    private fun light(body: () -> Unit) { System.setProperty("theme", "light"); try { body() } finally { System.clearProperty("theme") } }
    @Test fun lightHome() = light { shot("light-home", "home") }
    @Test fun lightMeetings() = light { shot("light-meetings", "meetings") }
    @Test fun lightNotes() = light { shot("light-notes", "notes") }
    @Test fun lightSchedule() = light { shotOf("light-schedule") {
        val c = ctx(); val sc = com.olexweb.meet.app.screens.Sched(null)
        val a = com.olexweb.meet.app.screens.SchedActions({}, {}, {}, {}, { _, _, _, _ -> }, {}, {}, {}, {}, { "" }, "localhost:3100/meet/r")
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, sched = sc, schedA = a), "meetings") } }
    @Test fun lightMark() = light { mark("light-mark", "text") }
    @Test fun lightAtt() = light { shotOf("light-att") {
        val c = ctx(); val m = c.list.first { it.optString("title") == "Host test" }
        val st = com.olexweb.meet.app.screens.AttendanceState(m.optString("code")); st.a = json("../tools/check/pops-fx/ga-att-rich.json")
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, att = st, attA = com.olexweb.meet.app.screens.AttendanceActions()), "meetings") } }
    @Test fun signin() {
        val s = com.olexweb.meet.app.screens.SignIn()
        s.providers = listOf("google" to "Google", "linkedin" to "LinkedIn", "github" to "GitHub").map { JSONObject().put("id", it.first).put("name", it.second) }
        shotOf("signin") { visitor(sheet = true, s = s) }
    }
    /** the front page for visitors, with the prices and hosts of the month the website's own page shows */
    private val front by lazy { java.net.URL(System.getProperty("site", "http://localhost:3100") + "/meet").readText() }
    private fun visitor(sheet: Boolean = false, s: com.olexweb.meet.app.screens.SignIn = com.olexweb.meet.app.screens.SignIn(), sticky: Boolean = false): com.olexweb.meet.app.look.E {
        val v = com.olexweb.meet.app.screens.Visitor(); v.sheet = sheet; v.sticky = sticky
        com.olexweb.meet.app.screens.FrontPage.pricing(front)?.let { v.pricing = it }; v.winners = com.olexweb.meet.app.screens.FrontPage.winners(front)
        if (s.providers.isEmpty()) s.providers = listOf("google" to "Google", "linkedin" to "LinkedIn", "github" to "GitHub").map { JSONObject().put("id", it.first).put("name", it.second) }
        return com.olexweb.meet.app.screens.visitorScreen(v, s, com.olexweb.meet.app.screens.SignActions({}, { _, _ -> }, {}), com.olexweb.meet.app.screens.VisitorActions({}, {}, {}, {}))
    }
    private fun land(y: Int) { com.olexweb.meet.app.look.Dom.startScroll = y.toFloat(); moving = 5000; try { shotOf("land-$y") { visitor(sticky = y > 844 * 0.9f && 844 + y < 9228 + 844 - 400) } } finally { com.olexweb.meet.app.look.Dom.startScroll = 0f; moving = null } }
    @Test fun land0() = land(0)
    @Test fun land800() = land(800)
    @Test fun land1600() = land(1600)
    @Test fun land2400() = land(2400)
    @Test fun land3200() = land(3200)
    @Test fun land4000() = land(4000)
    @Test fun land4800() = land(4800)
    @Test fun land5600() = land(5600)
    @Test fun land6400() = land(6400)
    @Test fun land7200() = land(7200)
    @Test fun land8000() = land(8000)
    @Test fun land8800() = land(8800)
    @Test fun land9228() = land(9228)

    /** The pop-ups, with the same made-up home data the website's pictures were taken with (/tmp/fx/pops). */
    private fun pop(fxName: String, ann: String = "", name: String = fxName) = shotOf(name) {
        val c = ctx(); val h = JSONObject(c.h.toString())
        val fx = json(System.getProperty("popsfx", "../tools/check/pops-fx") + "/${if (ann.isEmpty()) fxName else "ann"}.json"); fx.keys().forEach { k -> h.put(k, fx.get(k)) }
        val s = pops.getOrPut(name) { com.olexweb.meet.app.screens.PopState().also { p -> p.queue = com.olexweb.meet.app.screens.celebrations(h); p.news = h.optJSONObject("news")?.takeIf { h.optJSONObject("celebrate")?.optBoolean("welcome") != true }; p.ann = ann } }
        meetApp(Ctx(h, c.list, c.theme, morePast = c.morePast, pops = s, popA = com.olexweb.meet.app.screens.PopActions(newsRead = { s.read = true })), "home")
    }
    /** Movements stopped at the same moment as the website's picture (ms after they started), or null for none. */
    private var moving: Long? = null
    @Test fun celeMove250() { moving = 250; pop("cele-badge", name = "cele-move-250") }
    @Test fun celeMove1500() { moving = 1500; pop("cele-badge", name = "cele-move-1500") }
    private val pops = HashMap<String, com.olexweb.meet.app.screens.PopState>()
    @Test fun celeWelcome() = pop("cele-welcome")
    @Test fun celeWelcome0() = pop("cele-welcome0")
    @Test fun celeBadge() = pop("cele-badge")
    @Test fun celeCombo() = pop("cele-combo")
    @Test fun celeLevel() = pop("cele-level")
    @Test fun news() = pop("news")
    @Test fun newsLong() = pop("newslong")
    @Test fun ann() = pop("ann", "one")
    @Test fun paused() = pop("paused")
    @Test fun pausedSent() = pop("paused-sent")
}
