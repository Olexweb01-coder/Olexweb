package com.olexweb.meet.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.olexweb.meet.app.look.Dom
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Node
import com.olexweb.meet.app.look.PageRender
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.look.h
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.home
import com.olexweb.meet.app.screens.meetings
import com.olexweb.meet.app.screens.memory
import com.olexweb.meet.app.screens.menu
import com.olexweb.meet.app.screens.topBar

/** MeetApp.jsx: the signed-in app (menu, top bar, the page). */
fun meetApp(ctx: Ctx, page: String, drawer: Boolean = false, onMenu: (Boolean) -> Unit = {}): E = h("div", "ma", attrs = mapOf("data-theme" to ctx.theme, "id" to "meet-app")) {
    h("div", "mesh")
    h("div", if (drawer) "app drawer" else "app") {
        h("div", "scrim", click = { onMenu(false) })
        menu(ctx, page, onMenu)
        h("main", "main") {
            topBar(ctx, onMenu = { onMenu(true) }, onTheme = {}, onBell = {})
            h("div", "page on") { when (page) { "meetings", "notes" -> meetings(ctx, ctx.meet, notes = page == "notes", memory = { memory(ctx.h, ctx.mem, ctx.memGo) { r -> ctx.meet.notes(ctx.list.firstOrNull { it.optString("code") == r.optString("code") } ?: r, false) } }); else -> home(ctx) } }
        }
    }
}

@Composable
fun Page(tree: E, screen: Screen, modifier: Modifier = Modifier) {
    val body = E("body").also { it.kids += tree }
    val html = Node("html"); val styled = Dom.style(body, html, com.olexweb.meet.app.look.Css.of(html, screen, null), screen, "")
    PageRender(styled, modifier)
}
