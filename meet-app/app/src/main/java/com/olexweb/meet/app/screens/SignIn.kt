package com.olexweb.meet.app.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import com.olexweb.meet.app.look.h
import org.json.JSONObject

/** Landing.jsx: the colour marks on the sign-in buttons, as the website draws them. */
val PROVIDER_ICON = mapOf(
    "google" to "<path fill=\"#4285F4\" d=\"M21.6 12.2c0-.7-.1-1.4-.2-2H12v3.8h5.4a4.6 4.6 0 0 1-2 3v2.5h3.2c1.9-1.7 3-4.3 3-7.3z\"/><path fill=\"#34A853\" d=\"M12 22c2.7 0 5-.9 6.6-2.4l-3.2-2.5c-.9.6-2 1-3.4 1-2.6 0-4.8-1.8-5.6-4.1H3.1v2.6A10 10 0 0 0 12 22z\"/><path fill=\"#FBBC05\" d=\"M6.4 14a6 6 0 0 1 0-3.9V7.5H3.1a10 10 0 0 0 0 9z\"/><path fill=\"#EA4335\" d=\"M12 5.9c1.5 0 2.8.5 3.8 1.5l2.9-2.9A10 10 0 0 0 3.1 7.5L6.4 10C7.2 7.7 9.4 5.9 12 5.9z\"/>",
    "microsoft" to "<path fill=\"#F25022\" d=\"M3 3h8.5v8.5H3z\"/><path fill=\"#7FBA00\" d=\"M12.5 3H21v8.5h-8.5z\"/><path fill=\"#00A4EF\" d=\"M3 12.5h8.5V21H3z\"/><path fill=\"#FFB900\" d=\"M12.5 12.5H21V21h-8.5z\"/>",
    "linkedin" to "<rect x=\"2\" y=\"2\" width=\"20\" height=\"20\" rx=\"4\" fill=\"#0A66C2\"/><path fill=\"#fff\" d=\"M7.4 10H5v7.6h2.4V10zM6.2 6.4a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 0 0 0-2.8zM18.9 13.3c0-2.3-1.2-3.5-3-3.5-1.2 0-2 .6-2.4 1.2V10h-2.3v7.6h2.4v-4.2c0-1.1.5-1.8 1.4-1.8s1.2.7 1.2 1.7v4.3h2.7v-4.3z\"/>",
    "github" to "<path fill=\"currentColor\" d=\"M12 2.5a9.5 9.5 0 0 0-3 18.5c.5.1.7-.2.7-.5v-1.8c-2.6.6-3.2-1.2-3.2-1.2-.4-1.1-1-1.4-1-1.4-.9-.6 0-.6 0-.6 1 .1 1.5 1 1.5 1 .8 1.5 2.3 1 2.8.8.1-.6.3-1 .6-1.3-2.1-.2-4.3-1-4.3-4.7 0-1 .4-1.9 1-2.6-.1-.2-.4-1.2.1-2.5 0 0 .8-.3 2.6 1a9 9 0 0 1 4.8 0c1.8-1.3 2.6-1 2.6-1 .5 1.3.2 2.3.1 2.5.6.7 1 1.6 1 2.6 0 3.7-2.3 4.5-4.4 4.7.4.3.7.9.7 1.8v2.7c0 .3.2.6.7.5A9.5 9.5 0 0 0 12 2.5z\"/>",
    "facebook" to "<circle cx=\"12\" cy=\"12\" r=\"10\" fill=\"#1877F2\"/><path fill=\"#fff\" d=\"M13.4 21.9v-7h2.3l.4-2.7h-2.7v-1.7c0-.8.2-1.3 1.3-1.3h1.4V6.8a19 19 0 0 0-2.1-.1c-2.1 0-3.5 1.3-3.5 3.6v2h-2.3v2.7h2.3v7a10 10 0 0 0 2.9 0z\"/>",
)

/** EmailSignIn.jsx's state: which form, what is typed, busy, the message. */
class SignIn {
    var mode by mutableStateOf("signin")
    var purpose by mutableStateOf("signin")
    var name by mutableStateOf(""); var email by mutableStateOf(""); var password by mutableStateOf(""); var code by mutableStateOf(""); var newPw by mutableStateOf("")
    var busy by mutableStateOf(false); var err by mutableStateOf(""); var note by mutableStateOf(""); var wait by mutableIntStateOf(0)
    var showPw by mutableStateOf(false)
    var providers by mutableStateOf<List<JSONObject>>(emptyList())
    var emailOn by mutableStateOf(true)
}

/** What the sign-in screen asks the app to do. */
class SignActions(
    val provider: (String) -> Unit,
    val email: (JSONObject, (JSONObject) -> Unit) -> Unit,   // POST /api/meet/email; the callback gets the answer
    val link: (String) -> Unit,
    val close: () -> Unit = {},     // the window's ✕: there is no page behind it in the app, so the app goes to the background
)

/** components/PasswordInput.jsx */
private fun E.password(s: SignIn, value: String, name: String, set: (String) -> Unit, done: (() -> Unit)?) {
    h("span", style = mapOf("position" to "relative", "display" to "block", "font-size" to "inherit", "font-weight" to "inherit", "color" to "inherit")) {
        h("input", attrs = mapOf("type" to if (s.showPw) "text" else "password"), style = mapOf("padding-right" to "46px")).field = Field(value, if (s.showPw) "text" else "password", set, done, name)
        h("button", attrs = mapOf("type" to "button", "aria-pressed" to s.showPw.toString()), style = mapOf("position" to "absolute", "top" to "0", "bottom" to "0", "right" to "4px", "width" to "40px", "display" to "grid", "place-items" to "center",
            "padding" to "0", "margin" to "0", "border" to "0", "background" to "none", "color" to "inherit", "opacity" to "0.75"), click = { s.showPw = !s.showPw }) {
            h("svg", style = mapOf("width" to "20px", "height" to "20px", "fill" to "none", "stroke" to "currentColor", "stroke-width" to "1.8")).icon = "<path d=\"M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z\"/><circle cx=\"12\" cy=\"12\" r=\"3\"/>" + if (s.showPw) "<path d=\"M3 3l18 18\"/>" else ""
        }
    }
}

private fun E.fieldBox(label: String, body: E.() -> Unit) = h("label", "mh-f") { h("span") { t(label) }; body() }
private fun E.input(value: String, kind: String = "text", cls: String = "", name: String, first: Boolean = false, set: (String) -> Unit, done: (() -> Unit)? = null) {
    h("input", cls, attrs = mapOf("type" to kind)).field = Field(value, kind, set, done, name, first)
}

/** EmailSignIn.jsx, element by element. */
fun E.emailSignIn(s: SignIn, a: SignActions) = h("div", "es") {
    fun run(body: JSONObject, ok: (JSONObject) -> Unit) { if (s.busy) return; s.busy = true; s.err = ""; a.email(body) { r -> s.busy = false; val e = r.optString("error"); if (e.isNotEmpty()) s.err = e else ok(r) } }
    fun toCode(p: String, msg: String) { s.purpose = p; s.mode = "code"; s.note = msg; s.wait = 60; s.code = "" }
    fun askCode(p: String) { if (s.email.isEmpty()) { s.err = "Type your email first."; return }; run(JSONObject().put("action", "code").put("email", s.email).put("purpose", p)) { toCode(p, it.optString("message")) } }
    val signIn = { run(JSONObject().put("action", "password").put("email", s.email).put("password", s.password)) {} }
    val signUp = { run(JSONObject().put("action", "signup").put("name", s.name).put("email", s.email).put("password", s.password)) { toCode("signup", it.optString("message")) } }
    val verify = { if (s.code.length == 6) run(JSONObject().put("action", "verify").put("email", s.email).put("code", s.code).apply { if (s.purpose == "reset") put("password", s.newPw) }) {} }
    val resend = {
        val body = if (s.purpose == "signup") JSONObject().put("action", "signup").put("name", s.name).put("email", s.email).put("password", s.password) else JSONObject().put("action", "code").put("email", s.email).put("purpose", s.purpose)
        run(body) { s.note = it.optString("message"); s.wait = 60 }
    }
    when (s.mode) {
        "signin" -> h("form") {
            fieldBox("Email") { input(s.email, "email", name = "email", first = true, set = { s.email = it }) }
            fieldBox("Password") { password(s, s.password, "password", { s.password = it }, signIn) }
            h("button", "mh-btn mh-go es-wide", attrs = if (s.busy) mapOf("disabled" to "") else emptyMap(), click = signIn) { t(if (s.busy) "Signing in\u2026" else "Sign in") }
            h("div", "es-links") {
                h("button", attrs = mapOf("type" to "button") + (if (s.busy) mapOf("disabled" to "") else emptyMap()), click = { askCode("signin") }) { t("Email me a code instead") }
                h("button", attrs = mapOf("type" to "button") + (if (s.busy) mapOf("disabled" to "") else emptyMap()), click = { askCode("reset") }) { t("Forgot password?") }
            }
            h("p", "es-switch") { t("New here? "); h("button", attrs = mapOf("type" to "button"), click = { s.mode = "signup"; s.err = "" }) { t("Create an account") } }
        }
        "signup" -> h("form") {
            fieldBox("Your name") { input(s.name, name = "name", first = true, set = { s.name = it.take(80) }) }
            fieldBox("Email") { input(s.email, "email", name = "email2", set = { s.email = it }) }
            fieldBox("Password (at least 8 characters)") { password(s, s.password, "password2", { s.password = it }, signUp) }
            h("button", "mh-btn mh-go es-wide", attrs = if (s.busy) mapOf("disabled" to "") else emptyMap(), click = signUp) { t(if (s.busy) "Sending a code\u2026" else "Create account") }
            h("p", "es-switch") { t("Have an account? "); h("button", attrs = mapOf("type" to "button"), click = { s.mode = "signin"; s.err = "" }) { t("Sign in") } }
        }
        else -> h("form") {
            h("p", "es-note") { t((s.note.ifEmpty { "Check your inbox for a 6-digit code." }) + " The code is for "); h("b") { t(s.email) }; t(".") }
            fieldBox("6-digit code") { input(s.code, "code", "es-code", name = "code", first = true, set = { s.code = it.filter { c -> c.isDigit() }.take(6) }, done = verify) }
            if (s.purpose == "reset") fieldBox("New password (at least 8 characters)") { password(s, s.newPw, "newpw", { s.newPw = it }, verify) }
            val off = s.busy || s.code.length != 6
            h("button", "mh-btn mh-go es-wide", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = verify) {
                t(if (s.busy) "Checking\u2026" else if (s.purpose == "reset") "Save and sign in" else if (s.purpose == "signup") "Confirm and create account" else "Sign in")
            }
            h("div", "es-links") {
                h("button", attrs = mapOf("type" to "button") + (if (s.busy || s.wait > 0) mapOf("disabled" to "") else emptyMap()), click = { if (!s.busy && s.wait == 0) resend() }) { t(if (s.wait > 0) "Send again in ${s.wait}s" else "Send the code again") }
                h("button", attrs = mapOf("type" to "button"), click = { s.mode = "signin"; s.err = "" }) { t("Use another email") }
            }
        }
    }
    if (s.err.isNotEmpty()) h("p", "es-err") { t(s.err) }
}

/** ui.jsx Sheet: the window, its heading and (when it can be closed) the close button. */
fun E.sheet(title: String, onClose: (() -> Unit)?, wide: Boolean = false, body: E.() -> Unit) = h("div", "sheet on") {
    h("div", if (wide) "wide" else "") {
        h("div", "sh-h") { h("h3") { t(title) }; if (onClose != null) h("button", "ib sm", attrs = mapOf("type" to "button"), click = onClose) { t("\u2715") } }
        body()
    }
}

/** Landing.jsx's sign-in window, which is the app's first screen when nobody is signed in. On the website it opens
 *  inside the public site (Site.jsx's div.ms), whose styles reach into it, so it sits in the same place here. */
fun signInScreen(s: SignIn, a: SignActions): E = h("div", "ms") { h("div", "ma", attrs = mapOf("data-theme" to "dark", "id" to "meet-app"), style = mapOf("display" to "contents")) {
    signInSheet(s, a)
    h("div", "mesh")
}
}

/** Landing.jsx: the sign-in window (Sheet) */
fun E.signInSheet(s: SignIn, a: SignActions) {
    sheet("Sign in to Olexweb Meet", a.close) {
        h("p", "dim", style = mapOf("margin" to "0")) { t("New here? The same buttons create your free account. You need one to host; people joining your meetings never do.") }
        if (s.providers.isNotEmpty()) h("div", "providers") {
            for (p in s.providers) h("a", "opt", click = { a.provider(p.optString("id")) }) {
                PROVIDER_ICON[p.optString("id")]?.let { svg(it) }
                h("span") { t("Continue with " + p.optString("name")) }
            }
        } else if (!s.emailOn) h("p", "dim") { t("Sign-in isn\u2019t available yet. Check back soon.") }
        if (s.emailOn) { if (s.providers.isNotEmpty()) h("p", "es-or") { h("span") { t("or with email") } }; emailSignIn(s, a) }
        h("p", "dim sm") {
            t("By continuing you agree to Olexweb\u2019s "); h("a", click = { a.link("https://olexweb.com/terms") }) { t("terms") }
            t(" and "); h("a", click = { a.link("https://olexweb.com/privacy") }) { t("privacy policy") }; t(".")
        }
    }
}
