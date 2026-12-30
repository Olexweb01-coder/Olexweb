package com.olexweb.meet.app

import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import com.olexweb.meet.app.look.Dom
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Node
import com.olexweb.meet.app.look.PageRender
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.look.h
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.home
import com.olexweb.meet.app.screens.profile
import com.olexweb.meet.app.screens.settings
import com.olexweb.meet.app.screens.billing
import com.olexweb.meet.app.screens.leaders
import com.olexweb.meet.app.screens.community
import com.olexweb.meet.app.screens.help
import com.olexweb.meet.app.screens.earn
import com.olexweb.meet.app.screens.meetings
import com.olexweb.meet.app.screens.memory
import com.olexweb.meet.app.screens.sheet
import com.olexweb.meet.app.screens.lockedFor
import com.olexweb.meet.app.screens.menu
import com.olexweb.meet.app.screens.notifications
import com.olexweb.meet.app.screens.topBar
import com.olexweb.meet.app.screens.pops
import com.olexweb.meet.app.screens.tour
import com.olexweb.meet.app.screens.paused
import com.olexweb.meet.app.screens.pushAsk
import com.olexweb.meet.app.screens.pushWhy

/** MeetApp.jsx: the signed-in app (menu, top bar, the page). */
fun meetApp(ctx: Ctx, page: String, drawer: Boolean = false, onMenu: (Boolean) -> Unit = {}): E = h("div", "ma", attrs = mapOf("data-theme" to ctx.theme, "id" to "meet-app")) {
    h("div", "mesh")
    h("div", if (drawer) "app drawer" else "app") {
        h("div", "scrim", click = { onMenu(false) })
        menu(ctx, page, onMenu)
        h("main", "main") {
            topBar(ctx, onMenu = { onMenu(true) }, onTheme = ctx.toggleTheme, onBell = ctx.onBell)
            if (ctx.bell) notifications(ctx)
            ctx.h?.optJSONObject("pause")?.takeIf { it.optBoolean("restricted") }?.let { paused(it, ctx.paused, ctx.appeal) }
            h("div", "page on") { when (page) { "leaders" -> leaders(ctx, ctx.leaders ?: com.olexweb.meet.app.screens.LeadersState(), ctx.openLink); "earn" -> earn(ctx, ctx.earn ?: com.olexweb.meet.app.screens.EarnState(), ctx.earnA ?: com.olexweb.meet.app.screens.EarnActions()); "help" -> help(ctx, ctx.help ?: com.olexweb.meet.app.screens.HelpState(), ctx.helpA ?: com.olexweb.meet.app.screens.HelpActions()); "community" -> community(ctx, ctx.cmty ?: com.olexweb.meet.app.screens.CommunityState(), ctx.comA ?: com.olexweb.meet.app.screens.CommunityActions()); "billing" -> billing(ctx, ctx.bill ?: com.olexweb.meet.app.screens.BillState(), ctx.billA ?: com.olexweb.meet.app.screens.BillActions()); "settings" -> settings(ctx, ctx.user, ctx.del, ctx.setA ?: com.olexweb.meet.app.screens.SettingsActions()); "profile" -> profile(ctx, ctx.prof ?: com.olexweb.meet.app.screens.ProfileState(), ctx.profA ?: com.olexweb.meet.app.screens.ProfileActions()); "meetings", "notes" -> meetings(ctx, ctx.meet, notes = page == "notes", local = ctx.localNotes, memory = { memory(ctx.h, ctx.mem, ctx.memGo) { r -> ctx.meet.notes(ctx.list.firstOrNull { it.optString("code") == r.optString("code") } ?: r, false) } }); else -> home(ctx) } }
        }
    }
    ctx.overlay?.invoke(this)
    if (ctx.newMenu) sheet("New meeting", { ctx.setNewMenu(false) }) {
        val locked = lockedFor(ctx.h)
        h("button", "opt", click = { ctx.startNow("audio") }) { h("span", "ni bg-b") { i("mic") }; h("span") { h("b") { t("Start a meeting now") }; h("br"); h("small") { t("Audio first, light on data. You can still share your screen") } } }
        h("button", "opt", click = { if (locked) { ctx.setNewMenu(false); ctx.askPro("Video meetings") } else ctx.startNow("video") }) {
            h("span", "ni bg-g") { i("video") }; h("span") { h("b") { t("Start a video meeting now") }; if (locked) h("b", "probadge") { t("PRO") }; h("br"); h("small") { t("Everyone can turn on their camera") } }
        }
        h("button", "opt", click = { ctx.setNewMenu(false); ctx.openRoom() }) { h("span", "ni bg-v") { i("door") }; h("span") { h("b") { t("Open my room") }; h("br"); h("small") { t("Your own link that never changes") } } }
        h("button", "opt", click = { ctx.setNewMenu(false); ctx.nav("schedule") }) { h("span", "ni bg-o") { i("cal") }; h("span") { h("b") { t("Schedule a meeting") }; h("br"); h("small") { t("Pick a time, share the invite") } } }
    }
    val touring = (ctx.tour?.i ?: -1) >= 0      // while the tour is open, badges and news wait until it ends
    if (!touring) ctx.pops?.let { pops(ctx.h, it, ctx.popA) }
    ctx.tour?.let { tour(it, ctx.tourA) }
    ctx.push?.let { if (page != "settings" && !touring && ctx.pops?.let { p -> p.queue.isEmpty() && p.news == null && p.ann == "" } != false) pushAsk(it, ctx.pushA) }
    if (ctx.toastText.isNotEmpty()) h("p", "toast", attrs = mapOf("role" to "status")) { t(ctx.toastText) }
    ctx.push?.let { pushWhy(it, ctx.pushA) }
}

@Composable
/** [inner]: room kept clear inside the page's colour (the phone's status and navigation bars, the keyboard), like a browser's page sits between its bars */
fun Page(tree: E, screen: Screen, modifier: Modifier = Modifier, inner: Modifier = Modifier) {
    val body = E("body").also { it.kids += tree }
    // app/layout.js colours the page edge on <html> (style="background-color:#0a0b0a"); Meet's light look overrides it
    val inline = mapOf("background-color" to "#0a0b0a")
    val html = Node("html"); val fresh = Dom.style(body, html, com.olexweb.meet.app.look.Css.of(html, screen, null, inline), screen, "")
    // what didn't change since the last time is kept as it was (see Reuse)
    val last = androidx.compose.runtime.remember { arrayOfNulls<Any>(2) }
    val styled = if (last[1] == screen) com.olexweb.meet.app.look.Reuse.mergePage(fresh, last[0] as? com.olexweb.meet.app.look.S) else fresh
    last[0] = styled; last[1] = screen
    val canvas = com.olexweb.meet.app.look.Css.of(html, screen, null, inline)["background-color"]?.let { com.olexweb.meet.app.look.CssValue.color(it) }
    PageRender(styled, (if (canvas != null) modifier.background(androidx.compose.ui.graphics.Color(canvas)) else modifier).then(inner))
}

/** The phone's own top and bottom bars in the page's colours, their icons readable on it (light icons on the dark look, dark on the light) */
fun androidx.activity.ComponentActivity.bars(light: Boolean) {
    val t = android.graphics.Color.TRANSPARENT
    val style = if (light) androidx.activity.SystemBarStyle.light(t, 0x801b1b1b.toInt()) else androidx.activity.SystemBarStyle.dark(t)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}

/** The phone's "Remove animations" (animation scale off): Chrome on Android then tells pages prefers-reduced-motion, so Meet's styles stop their movement. Followed live. */
@Composable
fun noMotion(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cr = ctx.contentResolver
    fun read() = runCatching { android.provider.Settings.Global.getFloat(cr, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    var off by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(read()) }
    androidx.compose.runtime.DisposableEffect(cr) {
        val o = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) { override fun onChange(self: Boolean) { off = read() } }
        runCatching { cr.registerContentObserver(android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE), false, o) }
        onDispose { runCatching { cr.unregisterContentObserver(o) } }
    }
    return off
}
