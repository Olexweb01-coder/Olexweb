package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** PushCard.jsx: Settings → Phone notifications, and the ask (PushAsk). The phone's own notifications, no browser needed. */
class PushState {
    var s by mutableStateOf<JSONObject?>(null)     // GET /api/meet/push
    var on by mutableStateOf(false)               // on for this phone
    var busy by mutableStateOf(false)
    var dirty by mutableStateOf(false)
    var ask by mutableStateOf(false)              // PushAsk showing
    var why by mutableStateOf(false)              // WhyCard: notifications are off in the phone's settings
}

class PushActions(
    val enable: () -> Unit = {}, val disable: () -> Unit = {}, val save: () -> Unit = {},
    val set: (String, Any) -> Unit = { _, _ -> }, val kind: (String, Boolean) -> Unit = { _, _ -> },
    val pickHour: (String) -> Unit = {}, val askYes: () -> Unit = {}, val askLater: () -> Unit = {},
    val openSettings: () -> Unit = {}, val closeWhy: () -> Unit = {},
)

private fun hourName(h: Int) = SimpleDateFormat("h a", Locale.US).format(Calendar.getInstance().apply { set(2000, 0, 1, h, 0, 0) }.time)
/** toLocaleTimeString(undefined, { hour: 'numeric' }) for every hour, as the drop-downs list them */
internal val HOURS = (0..23).map { it to hourName(it) }

fun E.pushCard(p: PushState, a: PushActions) {
    val s = p.s ?: return
    if (!s.optBoolean("ready")) return                                       // the server has no notification keys yet
    val devices = s.optInt("devices") + if (p.on) 1 else 0                  // the website counts this phone among the devices
    h("section", "card push-card") {
        h("div", "ch") { h("h3") { t("Phone notifications") } }
        h("p", "dim", style = mapOf("margin-top" to "0")) {
            t(if (p.on) "On for this phone${if (devices > 1) " and ${devices - 1} other device${if (devices > 2) "s" else ""}" else ""}. Reminders before your meetings, people you follow going live, and a little push to keep your streak."
              else "Get reminders before your meetings, know when people you follow go live, and keep your streak going.")
        }
        h("div", "row-btns") {
            if (p.on) h("button", "btn quiet", attrs = if (p.busy) mapOf("disabled" to "") else emptyMap(), click = if (p.busy) null else a.disable) { t("Turn off for this phone") }
            else h("button", "btn go", attrs = if (p.busy) mapOf("disabled" to "") else emptyMap(), click = if (p.busy) null else a.enable) { i("bell"); t(if (p.busy) "Turning on\u2026" else "Turn on for this phone") }
        }
        if (devices > 0) h("div", "push-prefs") {
            h("p", "sl-h") { t("What to send") }
            val kinds = s.optJSONArray("kinds")
            for (k in 0 until (kinds?.length() ?: 0)) { val o = kinds!!.getJSONObject(k); val on = o.optBoolean("on")
                h("label", "check", click = { a.kind(o.optString("id"), !on) }) {
                    h("input", attrs = mapOf("type" to "checkbox") + if (on) mapOf("checked" to "") else emptyMap())
                    h("span") { h("b") { t(o.optString("name")) }; h("br"); t(o.optString("desc")) }
                }
            }
            h("p", "sl-h") { t("Quiet hours "); h("span", "dim sm") { t("(meeting reminders still come)") } }
            val opts = HOURS.joinToString("\n") { it.second }
            h("div", "row-btns") {
                h("select", "in sm", attrs = mapOf("value" to hourName(s.optInt("quietFrom")), "aria-label" to "Quiet from", "options" to opts, "data-focus" to "quiet-from"), click = { a.pickHour("quietFrom") })
                h("span", "dim") { t("to") }
                h("select", "in sm", attrs = mapOf("value" to hourName(s.optInt("quietTo")), "aria-label" to "Quiet until", "options" to opts, "data-focus" to "quiet-to"), click = { a.pickHour("quietTo") })
            }
            h("p", "sl-h") { t("At most a day "); h("span", "dim sm") { t("(besides meeting reminders)") } }
            h("div", "row-btns") { for (n in 1..3) h("button", "btn sm" + if (s.optInt("cap") == n) " go" else "", attrs = mapOf("aria-pressed" to (s.optInt("cap") == n).toString()), click = { a.set("cap", n) }) { t("$n") } }
            h("div", "row-btns", style = mapOf("margin-top" to "14px")) {
                val off = p.busy || !p.dirty
                h("button", "btn go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.save) { t(if (p.dirty) "Save" else "Saved") }
            }
        }
    }
}

/** PushAsk: every time the app is opened or come back to (after 10 seconds away) until notifications are on for this phone. */
fun E.pushAsk(p: PushState, a: PushActions) {
    if (!p.ask) return
    h("div", "push-ask-wrap", click = { if (!p.busy) a.askLater() }) {
        h("div", "push-ask", attrs = mapOf("role" to "dialog", "aria-modal" to "true"), click = {}) {
            h("span", "pa-ic", attrs = mapOf("aria-hidden" to "true")) { i("bell") }
            h("b") { t("Never miss a meeting") }
            h("span") { t("Get a reminder before your meetings, and know when people you follow go live. You choose what you get.") }
            h("div", "pa-btns") {
                h("button", "btn go", attrs = mapOf("data-focus" to "push-yes") + if (p.busy) mapOf("disabled" to "") else emptyMap(), click = if (p.busy) null else a.askYes) { i("bell"); t(if (p.busy) "Turning on\u2026" else "Turn on notifications") }
                h("button", "btn quiet", attrs = if (p.busy) mapOf("disabled" to "") else emptyMap(), click = if (p.busy) null else a.askLater) { t("Not now") }
            }
        }
    }
}

/** WhyCard.jsx with why.js whyNotifications() for the app: notifications are off in the phone's settings. */
fun E.pushWhy(p: PushState, a: PushActions) {
    if (!p.why) return
    h("div", "mt-why", attrs = mapOf("role" to "dialog", "aria-modal" to "true"), click = a.closeWhy,
        style = mapOf("position" to "fixed", "inset" to "0", "z-index" to "2147482500", "background" to "rgba(5,6,5,.72)", "display" to "grid", "place-items" to "center", "padding" to "16px", "overflow-y" to "auto")) {
        h("div", click = {}, style = mapOf("width" to "100%", "max-width" to "380px", "background" to "#151815", "border" to "1px solid #2a3028", "border-radius" to "18px", "padding" to "20px 20px 12px", "color" to "#eef3ea", "font-family" to "mona, system-ui, -apple-system, \"Segoe UI\", Roboto, sans-serif", "box-shadow" to "0 12px 40px rgba(0,0,0,.5)")) {
            h("b", style = mapOf("font-size" to "18px", "line-height" to "1.3", "display" to "block")) { t("Notifications are off for the Meet app") }
            h("p", style = mapOf("margin" to "8px 0 0", "color" to "#b9c3b4", "font-size" to "15px", "line-height" to "1.45")) { t("Your phone\u2019s settings have notifications turned off for Olexweb Meet.") }
            h("ol", style = mapOf("margin" to "12px 0 0", "padding-left" to "22px", "color" to "#eef3ea", "font-size" to "14.5px", "line-height" to "1.45")) {
                h("li") { t("Open Android Settings \u2192 Apps \u2192 Olexweb Meet \u2192 Permissions \u2192 Notifications \u2192 Allow.") }
                h("li", style = mapOf("margin-top" to "6px")) { t("Then come back to the call.") }
            }
            h("div", style = mapOf("margin-top" to "14px")) {
                h("button", click = { a.closeWhy(); a.openSettings() }, style = mapOf("display" to "block", "width" to "100%", "box-sizing" to "border-box", "text-align" to "center", "background" to "#8fe36a", "color" to "#0a0b0a", "font-weight" to "700", "font-size" to "16px", "padding" to "13px 16px", "border-radius" to "14px", "border" to "0", "margin-top" to "8px")) { t("Open app settings") }
            }
            h("button", click = a.closeWhy, style = mapOf("display" to "block", "width" to "100%", "margin-top" to "4px", "background" to "none", "border" to "0", "color" to "#a9b3a4", "font-size" to "15px", "padding" to "12px")) { t("Not now") }
        }
    }
}
