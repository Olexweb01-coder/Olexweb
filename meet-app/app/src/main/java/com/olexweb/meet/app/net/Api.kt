package com.olexweb.meet.app.net

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Talks to Meet the same way the current app does: the sign-in token as Meet's own cookie, Meet's address as origin. */
class Api(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE)
    var base = site

    companion object { var site = "https://meet.olexweb.com" }   // the tests point it at the local copy of the website
    var token: String?
        get() = prefs.getString("token", null)?.takeIf { it.isNotBlank() }
        set(v) { prefs.edit().apply { if (v == null) remove("token") else putString("token", v) }.apply() }

    class Fail(val status: Int, val body: JSONObject?) : Exception(body?.optString("error")?.takeIf { it.isNotBlank() } ?: "HTTP $status")

    fun call(path: String, body: JSONObject? = null, method: String = if (body == null) "GET" else "POST"): JSONObject {
        val c = URL(if (path.startsWith("http")) path else base + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 10000; c.readTimeout = 20000
        c.setRequestProperty("Origin", base)   // Meet only answers its own pages and the app (same origin)
        c.setRequestProperty("x-olexweb-app", "1")
        c.setRequestProperty("Accept", "application/json")
        token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val code = c.responseCode
        val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() } ?: ""
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (code == 401) token = null
        if (code >= 400) throw Fail(code, json)
        return json ?: JSONObject()
    }

    fun home() = call("/api/meet/home")
    fun mine() = call("/api/meet/mine", JSONObject().put("action", "list"))
    fun me() = call("/api/meet/me")
}
