package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONObject
import java.text.NumberFormat

/** ProfilePage.jsx: what the page's windows hold (Edit profile, Your banner) and what is being saved. */
class ProfileState {
    var edit by mutableStateOf<Edit?>(null)
    var banner by mutableStateOf<Banner?>(null)
    var busy by mutableStateOf("")
    data class Edit(val handle: String, val bio: String, val public: Boolean)
    data class Banner(val kind: String, val pattern: String)
}

class ProfileActions(
    val photo: () -> Unit = {},                 // the camera on the photo: pick a picture
    val bannerPicture: () -> Unit = {},         // "My own picture" in Your banner
    val saveBanner: () -> Unit = {},
    val saveEdit: () -> Unit = {},
    val copy: (String, String) -> Unit = { _, _ -> },   // text, what the toast says
    val share: (String, String) -> Unit = { _, _ -> },  // text, link
    val saveCard: (String) -> Unit = {},
    val open: (String) -> Unit = {},            // a website address (View public)
)

val PATTERN_LIST = listOf("p1", "p2", "p3", "p4", "p5", "p6")

fun E.profile(ctx: Ctx, s: ProfileState, a: ProfileActions) = h("div", "wrap") {
    val h0 = ctx.h
    if (h0 == null) { h("div", "cover skel"); return@h }
    val me = h0.optJSONObject("me") ?: JSONObject(); val lvl = h0.optJSONObject("level") ?: JSONObject(); val c = h0.optJSONObject("community") ?: JSONObject()
    val st = h0.optJSONObject("dash")?.optJSONObject("stats") ?: JSONObject()
    val badges = c.optJSONArray("badges").objs(); val earned = badges.filter { it.optBoolean("earned") }
    val banner = me.optJSONObject("banner") ?: JSONObject(); val bk = banner.optString("kind")
    val handle = me.str("handle")?.takeIf { it.isNotEmpty() }; val public = me.optBoolean("public")
    val origin = ctx.origin
    val publicUrl = if (handle != null) "$origin/meet/h/$handle" else ""
    val bio = me.str("bio") ?: ""
    // the banner: a pattern, their own picture, or their bio
    val coverStyle = if (bk == "image" && me.optBoolean("bannerImg")) mapOf("background-image" to "url($origin/api/meet/pic/${me.opt("id")}?b=1&v=${banner.str("v") ?: ""})", "background-size" to "cover", "background-position" to "center") else emptyMap()
    h("div", "cover " + (if (bk == "bio") "bio " else "") + (if (bk == "pattern") banner.optString("pattern") else ""), style = coverStyle) {
        if (bk == "bio") h("span") { t(bio.ifEmpty { "Add a line about you in Edit profile." }) }
        h("button", "edit", click = { s.banner = ProfileState.Banner(bk, banner.str("pattern")?.takeIf { it.isNotEmpty() } ?: "p1") }) { i("cam"); t("Banner") }
    }
    h("div", "ph") {
        h("div", "avwrap") {
            h("div", "ring", style = mapOf("--p" to "${lvl.optInt("pct")}")) { ringInside(lvl.optInt("level").takeIf { it > 0 }, me.str("name"), me.str("picture"), ctx) }
            h("label", "cam", attrs = mapOf("aria-label" to "Change your photo", "title" to "Change your photo"), click = if (s.busy == "photo") null else a.photo) { i("cam"); h("input", attrs = mapOf("type" to "file", "accept" to "image/*", "hidden" to "")) }
        }
        h("div", "info") {
            h("h1") { t(me.optString("name")) }
            h("div", "meta") { t("${lvl.optString("title")} \u00b7 Level ${lvl.optInt("level")} \u00b7 ${NumberFormat.getIntegerInstance().format(lvl.optLong("xp"))} XP \u00b7 since ${day(me.str("since"))}") }
            if (bio.isNotEmpty() && bk != "bio") h("p", "dim", style = mapOf("margin" to "6px 0 0")) { t(bio) }
        }
        h("div", "acts") {
            h("button", "btn sm", click = { s.edit = ProfileState.Edit(handle ?: "", bio, public) }) { t("Edit profile") }
            if (public && handle != null) h("a", "btn sm go", attrs = mapOf("href" to "/meet/h/$handle"), click = { a.open("/meet/h/$handle") }) { t("View public") }
        }
    }
    // the link to share sits at the top, where it's seen first
    val invite = c.str("invite")?.takeIf { it.isNotEmpty() }
    if (invite != null) h("section", "card") {
        h("div", "ch") { h("h3") { t("Your invite link") } }
        h("p", "dim", style = mapOf("margin" to "0 0 10px")) { t("Share it. Everyone who joins Olexweb Meet through it counts as your invite: you earn 15% of their Pro payments for their first 6 months, and when 10 of them host a meeting within 15 days of joining, you get a spotlight, a badge and a day of Pro.") }
        h("div", "reflink light") { h("code") { t(invite) }; h("button", "btn sm go", click = { a.copy(invite, "Invite link copied.") }) { t("Copy") } }
        if (publicUrl.isNotEmpty() && public) {
            h("p", "dim", style = mapOf("margin" to "12px 0 6px")) { t("Your public profile") }
            h("div", "reflink light") { h("code") { t(publicUrl) }; h("button", "btn sm", click = { a.copy(publicUrl, "Copied.") }) { t("Copy") } }
        }
    } else if (publicUrl.isNotEmpty() && public) h("section", "card") {
        h("div", "ch") { h("h3") { t("Your public link") } }
        h("div", "reflink light") { h("code") { t(publicUrl) }; h("button", "btn sm go", click = { a.copy(publicUrl, "Copied.") }) { t("Copy") } }
    }
    h("div", "stats") {
        val mins = st.optDouble("minutes", 0.0); val hours = Math.round(mins / 60 * 10) / 10.0
        stat("Meetings", st.optInt("meetings").toString(), "${st.optInt("people")} joins")
        stat("Hours", if (hours % 1.0 == 0.0) hours.toLong().toString() else hours.toString(), "hosted")
        stat("Rating", st.opt("rating")?.takeIf { it != JSONObject.NULL && it.toString() != "0" }?.let { "\u2605 $it" } ?: "\u2013", "${st.optInt("ratings")} ratings")
        stat("Streak", c.optInt("streak").toString(), "weeks in a row")
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Activity") }; h("small", "dim") { t("Meetings per week, last 26 weeks") } }
        h("div", "heat") { val heat = h0.optJSONArray("heat"); for (k in 0 until (heat?.length() ?: 0)) { val n = heat!!.optInt(k); h("i", if (n >= 3) "l3" else if (n == 2) "l2" else if (n > 0) "l1" else "", attrs = mapOf("title" to "$n meeting${if (n == 1) "" else "s"}")) } }
    }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Achievements") }; h("small", "dim") { t("${earned.size} of ${badges.size} \u00b7 10 earn a free Pro meeting") } }
        h("div", "cards") {
            badges.forEachIndexed { i, b ->
                val on = b.optBoolean("earned"); val id = b.optString("id"); val name = b.optString("name")
                h("div", "acard " + if (on) "g${i % 4}" else "off") {
                    if (on) h("button", "shr", attrs = mapOf("aria-label" to "Share $name"), click = { a.share("I earned \u201c$name\u201d on Olexweb Meet", if (public && handle != null) "$origin/meet/h/$handle/a/$id" else origin) }) { i("out") }
                    h("span", "big") { i(if (on) "trophy" else "lock") }
                    h("div") { h("h4") { t(name) }; h("small") { t(b.optString("desc")) } }
                    h("div", "who") {
                        h("span") { t(if (on) me.optString("name") else "Locked") }
                        if (on) h("a", attrs = mapOf("href" to "/api/meet/card?b=$id", "download" to ""), click = { a.saveCard(id) }) { t("Save") } else h("span") { t("+100 XP") }
                    }
                }
            }
        }
    }
    val e = s.edit
    if (e != null) sheet("Edit profile", { s.edit = null }) {
        h("form", "stack") {
            fld("Profile name (your address: /meet/h/name)") { h("input", "in", attrs = mapOf("maxlength" to "30", "placeholder" to "ada-teaches")).field = Field(e.handle, "text", { v -> s.edit = e.copy(handle = v.lowercase().replace(Regex("[^a-z0-9-]"), "").take(30)) }, null, "phandle", true) }
            fld("About you") { h("textarea", "in", attrs = mapOf("rows" to "3", "maxlength" to "300")).field = Field(e.bio, "text", { v -> s.edit = e.copy(bio = v.take(300)) }, null, "pbio") }
            h("label", "check", click = { s.edit = e.copy(public = !e.public) }) {
                h("input", attrs = mapOf("type" to "checkbox") + if (e.public) mapOf("checked" to "") else emptyMap())
                h("span") { t("Show me publicly: my profile, ratings and reviews, the leaderboard, and people can follow me.") }
            }
            h("div", "row-btns") { h("button", "btn go", attrs = if (s.busy == "save") mapOf("disabled" to "") else emptyMap(), click = if (s.busy == "save") null else a.saveEdit) { t(if (s.busy == "save") "Saving\u2026" else "Save") } }
        }
    }
    val b = s.banner
    if (b != null) sheet("Your banner", { s.banner = null }) {
        h("button", "opt" + if (b.kind == "pattern") " on" else "", click = { s.banner = b.copy(kind = "pattern") }) { h("span", "ni bg-g") { i("spark") }; h("span") { h("b") { t("A pattern") }; h("br"); h("small") { t("In Olexweb\u2019s colours") } } }
        if (b.kind == "pattern") h("div", "pick") { for (p in PATTERN_LIST) h("span", "cover $p" + if (b.pattern == p) " on" else "", attrs = mapOf("role" to "button", "tabindex" to "0", "aria-label" to "Pattern " + p.drop(1)), click = { s.banner = b.copy(pattern = p) }) }
        h("label", "opt" + if (b.kind == "image") " on" else "", click = a.bannerPicture) { h("span", "ni bg-o") { i("cam") }; h("span") { h("b") { t("My own picture") }; h("br"); h("small") { t("From your phone or computer") } }; h("input", attrs = mapOf("type" to "file", "accept" to "image/*", "hidden" to "")) }
        h("button", "opt" + if (b.kind == "bio") " on" else "", click = { s.banner = b.copy(kind = "bio") }) { h("span", "ni bg-b") { i("chat") }; h("span") { h("b") { t("My bio") }; h("br"); h("small") { t(if (bio.isNotEmpty()) "\u201c${bio.take(60)}${if (bio.length > 60) "\u2026" else ""}\u201d" else "Add a line about you in Edit profile first") } } }
        val off = s.busy == "banner" || b.kind == "image"
        h("div", "row-btns") { h("button", "btn go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.saveBanner) { t(if (s.busy == "banner") "Saving\u2026" else "Save") } }
    }
}

private fun E.stat(label: String, value: String, small: String) = h("div", "stat") { h("span") { t(label) }; h("b") { t(value) }; h("small") { t(small) } }
