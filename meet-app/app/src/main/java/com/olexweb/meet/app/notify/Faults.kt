package com.olexweb.meet.app.notify

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.olexweb.meet.app.net.Api
import org.json.JSONObject
import java.io.File

/**
 * When the app stops by a fault of its own, the details go to Olexweb the next time it opens, the way the website's
 * "Lodge a complaint" does (lib/meet/faults.js: a notice in Meet and an email to the owner). Nothing is shown to the
 * person using the app, and nothing personal is sent: only where it happened and the technical lines.
 */
object Faults {
    private const val FILE = "last-fault.txt"

    /** keeps the details of a crash in the app's own code, to send on the next opening */
    fun watch(c: Context) {
        val app = c.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before is Keeper) return
        Thread.setDefaultUncaughtExceptionHandler(Keeper(app, before))
    }
    private class Keeper(val app: Context, val before: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching { File(app.filesDir, FILE).writeText("${e.javaClass.name}: ${e.message}\n" + e.stackTrace.take(12).joinToString("\n") { "  at $it" } + "\n(thread ${t.name})") }
            before?.uncaughtException(t, e)
        }
    }

    /** sends what happened since the last opening (one report each), on a background thread */
    fun sendWaiting(c: Context, api: Api, area: String) {
        val app = c.applicationContext
        Thread {
            val prefs = app.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE)
            val out = mutableListOf<String>()
            File(app.filesDir, FILE).takeIf { it.exists() }?.let { f -> runCatching { out += f.readText() }; f.delete() }
            if (Build.VERSION.SDK_INT >= 30) runCatching {
                val seen = prefs.getLong("fault-seen", 0L)
                val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val list = am.getHistoricalProcessExitReasons(null, 0, 5).filter { it.timestamp > seen && it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }
                for (x in list) {
                    val trace = if (Build.VERSION.SDK_INT >= 31) runCatching { x.traceInputStream?.use { s -> String(s.readBytes().take(20000).toByteArray()) } }.getOrNull() else null
                    val lines = trace?.lines()?.filter { it.contains("pc ") || it.startsWith("signal") || it.startsWith("Abort") }?.take(8)?.joinToString("\n") ?: ""
                    out += "Native crash: ${x.description ?: ""}\n$lines"
                }
                // "isn't responding": where the app's main thread was busy at that moment (the lines from the app's own code first)
                for (x in am.getHistoricalProcessExitReasons(null, 0, 5).filter { it.timestamp > seen && it.reason == ApplicationExitInfo.REASON_ANR }) {
                    val trace = runCatching { x.traceInputStream?.use { s -> String(s.readBytes().take(400000).toByteArray()) } }.getOrNull() ?: ""
                    val main = trace.substringAfter("\"main\"", "").lines().drop(1).takeWhile { it.isNotBlank() }.filter { it.trimStart().startsWith("at ") }.map { it.trim().removePrefix("at ") }
                    val ours = main.filter { it.startsWith("com.olexweb") }.take(8)
                    out += "Not responding: ${x.description ?: ""}\n" + (ours.ifEmpty { main.take(8) }).joinToString("\n") { it.replace("com.olexweb.meet.app.", "") }
                }
                am.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()?.let { prefs.edit().putLong("fault-seen", maxOf(seen, it.timestamp)).apply() }
            }
            val agent = "Meet app ${runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: ""} (Android ${Build.VERSION.RELEASE}; ${Build.MANUFACTURER} ${Build.MODEL})"
            for (d in out.take(3)) runCatching { api.call("/api/meet/complaint", JSONObject().put("area", area).put("detail", d.take(600)).put("agent", agent.take(200)).put("page", "app")) }
        }.start()
    }
}
