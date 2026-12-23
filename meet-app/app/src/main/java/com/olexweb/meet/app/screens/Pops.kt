package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.ReleaseData
import org.json.JSONArray
import org.json.JSONObject

/** The pop-ups over the app, in MeetApp.jsx's order: celebrations, then What's new, then the big update. */
class PopState {
    /** Celebrate.jsx's queue: welcome, or new badges and a new level (each celebrated once). */
    var queue by mutableStateOf<List<JSONObject>>(emptyList())
    var news by mutableStateOf<JSONObject?>(null)
    /** Announce.jsx: null = not checked yet, "" = not showing, "one" = the newest update, "all" = every update. */
    var ann by mutableStateOf<String?>(null)
    var never by mutableStateOf(false)
    var read by mutableStateOf(false)
    var msg by mutableStateOf("")
}

class PopActions(
    val closeCelebration: () -> Unit = {}, val share: (JSONObject) -> Unit = {}, val saveCard: (String) -> Unit = {},
    val closeNews: () -> Unit = {}, val newsRead: () -> Unit = {},
    val closeAnn: (Boolean) -> Unit = {}, val setNever: (Boolean) -> Unit = {},
)

object Releases {
    val announce = JSONObject(ReleaseData.announce)
    val all: List<JSONObject> = JSONArray(ReleaseData.releases).objs()
    val latest get() = all.first()
}

/** MeetApp.jsx's effect on new home data: what to celebrate, in order. */
fun celebrations(h: JSONObject): List<JSONObject> {
    val c = h.optJSONObject("celebrate") ?: return emptyList()
    val badges = c.optJSONArray("badges") ?: JSONArray()
    val q = mutableListOf<JSONObject>()
    if (c.optBoolean("welcome")) q += JSONObject().put("kind", "welcome").put("badges", badges).put("level", h.opt("level"))
    else {
        if (badges.length() > 0) q += JSONObject().put("kind", "badges").put("badges", badges).put("level", h.opt("level"))
        if (!c.isNull("level") && c.opt("level") != null && c.opt("level") != false) q += JSONObject().put("kind", "level").put("level", h.opt("level"))
    }
    return q
}

private val COMBO = listOf("", "", "Double win", "Triple win")
private val PAPER = listOf("#8fe36a", "#e9c46a", "#f2efe9", "#c9f2a8")

private fun E.confetti(n: Int, step: Int, delay: Double, base: Double, durMod: Int, durStep: Double, delayMod: Int) = h("div", "conf", attrs = mapOf("aria-hidden" to "true")) {
    for (i in 0 until n) h("i", style = mapOf("left" to "${(i * step) % 100}%", "background" to PAPER[i % 4], "animation-delay" to "${js((i % delayMod) * delay)}s", "animation-duration" to "${js(base + (i % durMod) * durStep)}s"))
}

/** A number the way JavaScript writes it ("0.25", "3", "2.6"). */
private fun js(v: Double): String { val r = Math.round(v * 1e6) / 1e6; return if (r == Math.floor(r)) r.toLong().toString() else r.toString() }

/** Celebrate.jsx */
fun E.celebrate(c: JSONObject, me: JSONObject?, s: PopState, a: PopActions) {
    val kind = c.optString("kind")
    val badges = c.optJSONArray("badges")?.objs() ?: emptyList()
    val one = badges.firstOrNull()
    val lvl = c.optJSONObject("level")
    val combo = if (kind == "badges" && badges.size >= 2) COMBO.getOrNull(badges.size) ?: "${badges.size} wins" else ""
    val title = when { kind == "welcome" -> "Welcome to the new Meet"; kind == "level" -> "Level ${lvl?.optInt("level")}: ${lvl?.optString("title")}"; combo.isNotEmpty() -> "$combo!"; one != null -> one.optString("name"); else -> "Well done" }
    val text = when {
        kind == "welcome" -> if (badges.isNotEmpty()) "You\u2019ve already earned ${badges.size} achievement${if (badges.size == 1) "" else "s"}. They\u2019re yours now, on your profile." else "Host meetings to earn achievements, levels and rewards. Every milestone is celebrated here."
        kind == "level" -> "You reached level ${lvl?.optInt("level")}. " + (lvl?.opt("toNext").let { tn -> if (tn is Number && tn.toDouble() != 0.0) "${n(tn)} XP to the next one." else "The top level. Legendary." })
        combo.isNotEmpty() -> "You unlocked these together."
        one != null -> one.optString("desc") + "."
        else -> ""
    }
    h("div", "cele on", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to title)) {
        h("div", "cele-card") {
            confetti(36, 97, 0.25, 2.6, 5, 0.5, 12)
            h("div", "rays", attrs = mapOf("aria-hidden" to "true"))
            if (combo.isNotEmpty()) h("span", "combo-tag") { i("star"); t(combo) }
            h("div", "medal") { when (kind) { "level" -> t("${lvl?.optInt("level")}"); "welcome" -> i("rocket"); else -> i("trophy") } }
            h("h2") { t(title) }; h("p") { t(text) }
            for (b in badges.take(6)) h("div", "perk") { h("span", "ni bg-y") { i("trophy") }; h("span") { h("b") { t(b.optString("name")) }; h("br"); h("small") { t(b.optString("desc")) } }; h("span", "xp") { t("+100 XP") } }
            if (badges.size > 6) h("p", "dim") { t("and ${badges.size - 6} more on your profile") }
            if (kind == "welcome" && lvl != null) h("div", "perk") { h("span", "ni bg-g") { i("star") }; h("span") { h("b") { t("Level ${lvl.optInt("level")}: ${lvl.optString("title")}") }; h("br"); h("small") { t("${n(lvl.optLong("xp"))} XP from everything you\u2019ve hosted") } } }
            h("div", "row") {
                h("button", "btn go", click = a.closeCelebration) { t(if (kind == "welcome") "Let\u2019s go" else "Keep going") }
                h("button", "btn w", click = { a.share(c) }) { i("out"); t("Share") }
                if (one != null && kind == "badges" && badges.size == 1) h("a", "btn", style = mapOf("color" to "#fff", "border-color" to "rgba(255,255,255,.3)"), click = { a.saveCard(one.optString("id")) }) { t("Save card") }
            }
            if (s.msg.isNotEmpty()) h("p", style = mapOf("margin" to "10px 0 0")) { t(s.msg) }
        }
    }
}

/** MeetApp.jsx's WhatsNew: every update they haven't read; "Got it" wakes up once they've scrolled to the end. */
fun E.whatsNew(news: JSONObject, s: PopState, a: PopActions) {
    val list = news.optJSONArray("items")?.objs()?.takeIf { it.isNotEmpty() } ?: listOf(news)
    sheet("What\u2019s new", null) {
        val box = h("div", "whatsnew wn-list") {
            list.forEachIndexed { i, it -> h("article", "wn-item") { h("span", "pill") { h("i"); t(if (i == 0) "New" else "Also new") }; h("h2") { t(it.optString("title")) }; it.str("body")?.takeIf { b -> b.isNotEmpty() }?.let { b -> h("p") { t(b) } } } }
        }
        box.onScrollEnd = a.newsRead
        h("div", "wn-foot") { h("button", "btn go", attrs = if (s.read) emptyMap() else mapOf("disabled" to ""), click = if (s.read) a.closeNews else null) { t(if (s.read) "Got it" else "Scroll to read it all") } }
    }
}

/** Announce.jsx: the big update (the newest release, or every release from the side menu). */
fun E.announce(all: Boolean, s: PopState, a: PopActions) {
    val latest = Releases.latest
    h("div", "cele on ann", attrs = mapOf("role" to "dialog", "aria-modal" to "true", "aria-label" to "What\u2019s new in Olexweb Meet")) {
        h("div", "cele-card ann-card" + if (!all && latest.optBoolean("six")) " ann-six" else "") {
            confetti(30, 89, 0.3, 2.8, 4, 0.5, 10)
            h("div", "rays", attrs = mapOf("aria-hidden" to "true"))
            h("span", "combo-tag") { i("rocket"); t(if (all) "What\u2019s new" else "New update") }
            h("h2") { t(if (all) "Everything new in Meet" else latest.optString("title")) }
            h("p") { t(if (all) "Every update, newest first." else latest.str("intro")?.takeIf { it.isNotEmpty() } ?: "Here\u2019s everything new, in one place. You can see it again any time from What\u2019s new.") }
            h("div", "ann-list") {
                for (r in if (all) Releases.all else listOf(latest)) h("div") {
                    if (all) h("p", "dim", style = mapOf("margin" to "10px 0 4px", "font-size" to "13px")) { h("b") { t(r.optString("title")) }; t(" \u00b7 " + r.optString("date")) }
                    r.optJSONArray("groups")!!.objs().forEachIndexed { i, g ->
                        h("div", "perk ann-item", style = mapOf("animation-delay" to "${js(0.15 + i * 0.09)}s")) {
                            h("span", "ni " + g.optString("bg")) { i(g.optString("icon")) }
                            h("span") { h("b") { t(g.optString("t")) }; if (g.optBoolean("pro")) h("b", "ann-pro") { t("PRO") }; h("br"); h("small") { t(g.optString("d")) } }
                        }
                    }
                }
            }
            h("div", "row") {
                h("button", "btn go", click = { a.closeAnn(false) }) { t("Let\u2019s go") }
                h("button", "btn w", click = { a.closeAnn(true) }) { i("spark"); t("Take the tour") }
            }
            if (!all) h("label", "ann-never", click = { a.setNever(!s.never) }) {
                h("input", attrs = if (s.never) mapOf("type" to "checkbox", "checked" to "") else mapOf("type" to "checkbox"))
                t(" Don\u2019t show this again")
            }
        }
    }
}

/** The pop-up that shows now, if any (MeetApp.jsx's order). */
fun E.pops(h: JSONObject?, s: PopState, a: PopActions) {
    if (h == null) return
    val q = s.queue
    if (q.isNotEmpty()) celebrate(q[0], h.optJSONObject("me"), s, a)
    else if (s.news != null) whatsNew(s.news!!, s, a)
    else if (!s.ann.isNullOrEmpty()) announce(s.ann == "all", s, a)
}
