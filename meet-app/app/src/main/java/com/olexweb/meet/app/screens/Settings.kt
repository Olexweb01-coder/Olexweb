package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field

/** HelpPage.jsx DeleteAccount: the two steps of deleting an account. */
class DeleteState {
    var step by mutableStateOf(1)
    var blockers by mutableStateOf<List<String>?>(null)
    var typed by mutableStateOf("")
    var busy by mutableStateOf(false)
    var err by mutableStateOf("")
}

class SettingsActions(
    val signOut: () -> Unit = {},
    val admin: () -> Unit = {},               // "Open the admin" (owner): the website's admin in the browser
    val openDelete: () -> Unit = {},          // "Delete my account": opens the window and asks what stands in the way
    val closeDelete: () -> Unit = {},
    val deleteNow: () -> Unit = {},
)

private val GONE = listOf("Your profile, photo, banner and sign-ins", "Every meeting you made, with its notes, guest lists, sign-ups, ratings and certificates", "Your course bundles, links, community and memberships", "Your badges, levels, rewards, free Pro and notifications", "Your bookings, reviews, follows and support messages")

/** HelpPage.jsx SettingsPage. Install button: the website hides it inside the app. Phone notifications: the phone's own (PushCard.jsx in Push.kt). */
fun E.settings(ctx: Ctx, user: org.json.JSONObject?, del: DeleteState?, a: SettingsActions) = h("div", "wrap") {
    val h0 = ctx.h ?: return@h
    val plan = h0.optJSONObject("dash")?.optJSONObject("plan")
    h("div", "pghead") { h("div") { h("h1") { t("Settings") }; h("p", "dim") { t(user?.str("email") ?: "") } } }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Plan and payments") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) { t("You\u2019re on ${if (plan?.optBoolean("owner") == true) "the owner plan" else if (plan?.optBoolean("pro") == true) "Pro" else "Free"}. Your plan, buying Pro and your payments are on the Billing page.") }
        h("div", "row-btns") { h("button", "btn", click = { ctx.nav("billing") }) { i("coin"); t("Open Billing") } }
    }
    ctx.push?.let { pushCard(it, ctx.pushA) }
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Look") } }
        h("div", "row-btns") { h("button", "btn", click = ctx.toggleTheme) { i("sun"); t(if (ctx.theme == "dark") "Switch to light" else "Switch to dark") } }
    }
    val owner = user?.optString("role") == "owner"
    h("section", "card") {
        h("div", "ch") { h("h3") { t("Account") } }
        h("div", "row-btns") {
            if (owner) h("a", "btn", attrs = mapOf("href" to "https://olexweb.com/admin"), click = a.admin) { t("Open the admin") }
            h("button", "btn quiet", click = a.signOut) { t("Sign out") }
        }
        if (!owner) h("button", "lnk del-link", click = a.openDelete) { t("Delete my account") }
    }
    if (del != null) sheet(if (del.step == 1) "Delete your account?" else "This can\u2019t be undone", if (del.busy) ({}) else a.closeDelete) {
        h("div", "del") {
            if (del.step == 1) {
                h("p", "del-warn") { h("b") { t("Warning:") }; t(" deleting your account removes everything you have on Olexweb Meet, for good.") }
                h("ul", "del-list") { for (x in GONE) h("li") { t(x) } }
                h("p", "dim sm") { t("Payment records stay, without your name or email, because they\u2019re needed for the accounts, refunds and Paystack disputes.") }
                if (del.blockers == null && del.err.isEmpty()) h("p", "dim") { t("Checking your account\u2026") }
                del.blockers?.takeIf { it.isNotEmpty() }?.let { bl -> h("div", "del-stop") { h("b") { t("You can\u2019t delete your account yet:") }; h("ul") { for (x in bl) h("li") { t(x) } } } }
                h("div", "row-btns") {
                    h("button", "btn", click = a.closeDelete) { t("Keep my account") }
                    val off = del.blockers == null || del.blockers!!.isNotEmpty()
                    h("button", "btn del-btn", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else ({ del.step = 2 })) { t("Continue") }
                }
            } else {
                h("div", "del-crit") { h("b") { t("Final warning.") }; t(" Your account and everything in it will be deleted forever. We can\u2019t bring any of it back, not even if you ask us.") }
                h("label", "fld") {
                    h("span") { t("Type "); h("b") { t("DELETE") }; t(" to confirm") }
                    h("input", "in", attrs = mapOf("autocomplete" to "off", "placeholder" to "DELETE")).field = Field(del.typed, "caps", { del.typed = it }, null, "deltyped")
                }
                h("div", "row-btns") {
                    h("button", "btn", attrs = if (del.busy) mapOf("disabled" to "") else emptyMap(), click = if (del.busy) null else a.closeDelete) { t("Keep my account") }
                    val off = del.busy || del.typed.trim() != "DELETE"
                    h("button", "btn del-btn", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.deleteNow) { t(if (del.busy) "Deleting\u2026" else "Delete my account forever") }
                }
            }
            if (del.err.isNotEmpty()) h("p", "err", attrs = mapOf("role" to "alert")) { t(del.err) }
        }
    }
}
