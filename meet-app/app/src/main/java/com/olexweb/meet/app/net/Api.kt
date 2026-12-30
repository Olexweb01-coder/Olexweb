package com.olexweb.meet.app.net

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Talks to Meet the same way the current app does: the sign-in token as Meet's own cookie, Meet's address as origin. */
class Api(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE)
    init { Saved.init(ctx.applicationContext) }
    var base = site

    companion object {
        var site = com.olexweb.meet.app.BuildConfig.SITE   // the tests point it at the local copy of the website
        /** the app and its version in every request, as the app before this one said it (the website reads it: lib/meet/appVersion.js) */
        val AGENT = "OlexwebMeetApp/" + com.olexweb.meet.app.BuildConfig.VERSION_NAME + if (com.olexweb.meet.app.BuildConfig.UPDATER) " (Android; upd)" else " (Android; store)"
    }
    var token: String?
        get() = prefs.getString("token", null)?.takeIf { it.isNotBlank() }
        set(v) {
            if (v != prefs.getString("token", null)) Saved.forget()   // signed out, or another account: nothing of the last one stays
            prefs.edit().apply { if (v == null) remove("token") else putString("token", v) }.apply()
        }

    class Fail(val status: Int, val body: JSONObject?) : Exception(body?.optString("error")?.takeIf { it.isNotBlank() } ?: "HTTP $status")

    fun call(path: String, body: JSONObject? = null, method: String = if (body == null) "GET" else "POST"): JSONObject {
        val full = if (path.startsWith("http")) path else base + path
        val c = URL(full).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 10000; c.readTimeout = 20000
        c.setRequestProperty("Origin", base)   // Meet only answers its own pages and the app (same origin)
        c.setRequestProperty("x-olexweb-app", "1"); c.setRequestProperty("User-Agent", AGENT)
        c.setRequestProperty("Accept", "application/json")
        // the sign-in goes only to Meet itself, never to another address
        if (full.startsWith("$base/")) token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val code = c.responseCode
        val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() } ?: ""
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (code == 401) token = null
        if (code >= 400) throw Fail(code, json)
        return json ?: JSONObject()
    }

    /** a form with one file (multipart), like the website's FormData posts */
    fun form(path: String, fields: Map<String, String>, fileField: String, file: java.io.File, fileName: String, mime: String): JSONObject {
        val b = "----meet" + System.nanoTime().toString(36)
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 10000; c.readTimeout = 120000; c.doOutput = true; c.setChunkedStreamingMode(64 * 1024)
        c.setRequestProperty("Origin", base); c.setRequestProperty("x-olexweb-app", "1"); c.setRequestProperty("User-Agent", AGENT); c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
        c.outputStream.use { o ->
            fun w(x: String) = o.write(x.toByteArray())
            w("--$b\r\nContent-Disposition: form-data; name=\"$fileField\"; filename=\"$fileName\"\r\nContent-Type: $mime\r\n\r\n"); file.inputStream().use { it.copyTo(o) }; w("\r\n")
            for ((k, v) in fields) w("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
            w("--$b--\r\n")
        }
        val code = c.responseCode
        val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() } ?: ""
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (code == 401) token = null
        if (code >= 400) throw Fail(code, json)
        return json ?: JSONObject()
    }

    fun home() = call("/api/meet/home").also { if (token != null) Saved.put("home", it) }
    fun mine() = call("/api/meet/mine", JSONObject().put("action", "list")).also { if (token != null) Saved.put("mine", it) }
    fun me() = call("/api/meet/me").also { if (token != null) Saved.put("me", it) }
}
