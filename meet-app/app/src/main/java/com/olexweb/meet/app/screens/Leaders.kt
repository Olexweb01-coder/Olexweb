package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import org.json.JSONObject
import java.util.Date

/** LeadersPage.jsx: the boards (read fresh when the page opens) and which one is showing. */
class LeadersState {
    var lb by mutableStateOf<JSONObject?>(null)
    var k by mutableStateOf("hours")
}

private val BOARDS = listOf(Triple("hours", "Most hours", " h"), Triple("biggest", "Biggest meeting", " people"), Triple("rated", "Best rated", "\u2605"), Triple("loved", "Most 5-star reviews", ""))

/** A number the way JavaScript writes it (2.8, 22). */
internal fun jsNum(v: Any?): String = when (v) {
    null, JSONObject.NULL -> ""
    is Number -> v.toDouble().let { d -> if (d % 1.0 == 0.0 && Math.abs(d) < 1e15) d.toLong().toString() else d.toString() }
    else -> v.toString()
}

fun E.leaders(ctx: Ctx, s: LeadersState, open: (String) -> Unit = {}) = h("div", "wrap") {
    val h0 = ctx.h
    val lb = s.lb ?: h0?.optJSONObject("community")?.optJSONObject("leaderboard")
    val rows = lb?.optJSONArray(s.k).objs(); val unit = BOARDS.first { it.first == s.k }.third; val me = h0?.optJSONObject("me")
    val month = Intl.date(Date(), "MMMM")
    h("section", "lbhero") {
        h("h1", style = mapOf("font-size" to "clamp(24px,3.4vw,34px)")) { t("$month leaderboard") }
        h("p", style = mapOf("margin" to "6px 0 0", "opacity" to ".8")) { t("Top hosts on the 1st get 3 days of Pro, a badge and the spotlight.") }
        h("div", "tabs") { for ((id, l, _) in BOARDS) h("button", if (s.k == id) "on" else "", attrs = mapOf("aria-pressed" to "${s.k == id}"), click = { s.k = id }) { t(l) } }
        if (rows.isNotEmpty()) h("div", "podium") {
            val pod = listOf(rows.getOrNull(1), rows.getOrNull(0), rows.getOrNull(2))
            pod.forEachIndexed { i, x ->
                if (x == null) { h("div"); return@forEachIndexed }
                h("div", "pd " + listOf("second", "first", "third")[i]) {
                    if (i == 1) i("trophy", "i crown")
                    avatar(x.str("name"), x.str("picture"), if (i == 1) 78 else 58, ctx = ctx)
                    h("b") { t(x.optString("name")) }
                    h("small") { t(jsNum(x.opt("value")) + unit) }
                    h("div", "stand") { t("${listOf(2, 1, 3)[i]}") }
                }
            }
        } else h("div", style = mapOf("padding-bottom" to "22px")) { h("p", style = mapOf("opacity" to ".8")) { t("No leaders yet this month. Host a meeting to be the first.") } }
    }
    val rank = h0?.optJSONObject("rank")
    if (rank != null) h("div", "nudge") {
        h("span", "ni bg-y") { i("trophy") }
        h("div") {
            h("b") { t("You\u2019re #${rank.optInt("rank")} for hours this month") }; h("br")
            val gap = rank.opt("gap")?.takeIf { it != JSONObject.NULL && jsNum(it) != "0" }
            h("small", "dim") { t(if (gap != null) "${jsNum(gap)} more hour${if (jsNum(gap) == "1") "" else "s"} passes the person above you." else "You\u2019re at the top. Keep it up.") }
        }
    } else if (me != null && !me.optBoolean("public")) h("div", "nudge") {
        h("span", "ni bg-b") { i("user") }
        h("div", style = mapOf("flex" to "1")) { h("b") { t("You\u2019re not on the leaderboard") }; h("br"); h("small", "dim") { t("Only public profiles appear. Turn yours on to take part.") } }
        h("button", "btn sm go", click = { ctx.nav("profile") }) { t("Edit profile") }
    }
    h("section", "card") {
        if (rows.isNotEmpty()) rows.forEachIndexed { i, x ->
            val handle = x.optString("handle")
            h("a", "lbrow" + if (me != null && handle == me.optString("handle")) " me" else "", attrs = mapOf("href" to "/meet/h/$handle"), click = { open("/meet/h/$handle") }) {
                h("span", "rk") { t("${i + 1}") }
                avatar(x.str("name"), x.str("picture"), 40, ctx = ctx)
                h("b") { t(x.optString("name")) }
                h("span", "v") { t(jsNum(x.opt("value")) + unit) }
            }
        } else empty("trophy", "The board is empty", "Be the first this month.")
    }
    h("p", "dim sm") { t("Only people who turned on their public profile appear here. Numbers are counted by Olexweb Meet.") }
}
