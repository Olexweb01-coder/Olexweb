package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.Dom
import com.olexweb.meet.app.look.E

/** Tour.jsx: the guided "how to use" tour, one part of the screen lit up at a time. */
class TourStep(val at: String, val t: String, val d: String, val menu: Boolean = false)

val TOUR_ALL = listOf(
    TourStep(".sb .newbtn", "Start or schedule a meeting", "Start a meeting right now (audio first, up to 5 cameras), open your own room, or schedule one for later and share the invite.", true),
    TourStep(".sb a.nl[href=\"#home\"]", "Home", "Your meetings coming up, your progress and quick things to do next.", true),
    TourStep(".sb a.nl[href=\"#meetings\"]", "Meetings", "Every meeting you made: copy the link, edit it, see who signed up and who came.", true),
    TourStep(".sb a.nl[href=\"#room\"]", "My room", "Your own meeting link that never changes. Tap it to go in, and the link is copied for you.", true),
    TourStep(".sb a.nl[href=\"#notes\"]", "Recordings and notes", "Recordings, transcripts and AI notes from your meetings.", true),
    TourStep(".sb a.nl[href=\"#profile\"]", "My profile", "Your photo, your badges and your public page that people can follow.", true),
    TourStep(".sb a.nl[href=\"#leaders\"]", "Leaderboard", "The top hosts this month. Winners get Pro days and the spotlight.", true),
    TourStep(".sb a.nl[href=\"#earn\"]", "Earn", "Sell tickets, course bundles, one-on-one sessions and memberships, and earn from people you invite.", true),
    TourStep(".sb a.nl[href=\"#billing\"]", "Billing", "Your plan, buying Pro, your free Pro meetings and your payments.", true),
    TourStep(".sb a.nl[href=\"#help\"]", "Help", "Ask Olex AI anything about Meet, or send a question to the Olexweb team.", true),
    TourStep(".sb a.nl[href=\"#settings\"]", "Settings", "Light or dark look, installing the app, signing out and your account.", true),
    TourStep(".top .search", "Join with a code", "Got a meeting code or link from someone? Type it here to join."),
    TourStep(".top button[aria-label*=\"otification\"]", "Notifications", "New badges, rewards, payments and meetings starting soon show up here."),
)

class TourState {
    var i by mutableIntStateOf(-1)
    var steps by mutableStateOf(TOUR_ALL)
    /** The lit-up place (dp, already widened by 6 on each side), or null while it is found. */
    var box by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var vw = 390f; var vh = 844f
}

class TourActions(val next: (Int) -> Unit = {}, val end: () -> Unit = {})

private fun js(v: Float): String { val r = Math.round(v * 1000) / 1000.0; return if (r == Math.floor(r)) r.toLong().toString() else r.toString() }

fun E.tour(s: TourState, a: TourActions) {
    val i = s.i; if (i < 0) return
    val st = s.steps[i]; val last = i == s.steps.size - 1
    val vw = s.vw; val vh = s.vh; val w = minOf(340f, vw - 32)
    val box = s.box
    var card = mapOf("left" to "16px", "bottom" to "16px")
    if (box != null) {
        val right = box.left + box.width + 14; val below = box.top + box.height + 12
        card = if (vw > 700 && right + w < vw - 8) mapOf("left" to js(right) + "px", "top" to js(maxOf(12f, minOf(box.top, vh - 240))) + "px")
        else if (below + 200 < vh) mapOf("left" to js(maxOf(16f, minOf(box.left, vw - w - 16))) + "px", "top" to js(below) + "px")
        else mapOf("left" to js(maxOf(16f, minOf(box.left, vw - w - 16))) + "px", "bottom" to js(maxOf(12f, vh - box.top + 12)) + "px")
    }
    h("div", "tour", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to "How to use Olexweb Meet")) {
        h("div", "tour-block", click = {})
        if (box != null) h("div", "tour-hole", style = mapOf("left" to js(box.left) + "px", "top" to js(box.top) + "px", "width" to js(box.width) + "px", "height" to js(box.height) + "px"))
        else h("div", "tour-dim")
        h("div", "tour-card", style = card + ("width" to js(w) + "px")) {
            h("small", "dim") { t("${i + 1} of ${s.steps.size}") }
            h("h3") { t(st.t) }; h("p") { t(st.d) }
            h("div", "tour-btns") {
                h("button", "btn sm quiet", click = a.end) { t("Skip") }
                h("span", style = mapOf("flex" to "1"))
                if (i > 0) h("button", "btn sm", click = { a.next(-1) }) { t("Back") }
                h("button", "btn sm go", click = { if (last) a.end() else a.next(1) }) { t(if (last) "Finish" else "Next") }
            }
        }
    }
}

/** Where a step's element is now (dp), or null when it isn't on the screen. */
fun tourSpot(sel: String): androidx.compose.ui.geometry.Rect? = Dom.spots[sel]?.takeIf { it.width > 0 && it.height > 0 }
