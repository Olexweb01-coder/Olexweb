package com.olexweb.meet.app.update

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.olexweb.meet.app.BuildConfig
import com.olexweb.meet.app.call.CallService
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates for the app downloaded from meet.olexweb.com (the "direct" build only; store builds have no updater), as the
 * app before this one did. Checks at most once a day, never offers or installs during a call, and only installs a file
 * that comes from meet.olexweb.com, is this same app, is newer, and is signed with the same key. Android then installs it
 * over this one, so people stay signed in.
 */
object Updater {
    private const val CHECK = "https://meet.olexweb.com/api/meet/android?check=1"
    private const val APK = "https://meet.olexweb.com/app.apk"
    private const val DAY = 24L * 60 * 60 * 1000
    const val FILE = "meet.apk"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    fun file(c: Context) = File(File(c.cacheDir, "update"), FILE)
    private val agent get() = "OlexwebMeetApp/" + BuildConfig.VERSION_NAME + " (Android; upd)"

    /** "1.0.57" → 57 */
    fun code(version: String?): Int = version?.trim()?.split(".")?.lastOrNull()?.toIntOrNull() ?: 0

    /** a newer version is known and can be offered now: the words for the card on Home, or null */
    fun offer(c: Context): String? {
        if (!BuildConfig.UPDATER || CallService.inCall) return null
        val p = prefs(c); val n = p.getInt("code", 0); if (n <= BuildConfig.VERSION_CODE) return null
        val mb = p.getString("mb", "") ?: ""
        return "Version 1.0.$n" + (if (mb.isEmpty()) "" else " · $mb MB") + ". You stay signed in."
    }

    /** asks meet.olexweb.com once a day; [found] runs on the main thread when a newer version turns up */
    fun check(a: Activity, found: () -> Unit) {
        if (!BuildConfig.UPDATER) return
        val p = prefs(a)
        if (System.currentTimeMillis() - p.getLong("at", 0) < DAY) return
        p.edit().putLong("at", System.currentTimeMillis()).apply()
        Thread {
            runCatching {
                val h = URL(CHECK).openConnection() as HttpURLConnection
                h.connectTimeout = 10000; h.readTimeout = 10000; h.instanceFollowRedirects = false
                h.setRequestProperty("User-Agent", agent)
                if (h.responseCode != 200) { h.disconnect(); return@Thread }
                val out = ByteArrayOutputStream()
                h.inputStream.use { inp -> val buf = ByteArray(4096); while (true) { val n = inp.read(buf); if (n <= 0 || out.size() >= 10000) break; out.write(buf, 0, n) } }
                h.disconnect()
                val r = JSONObject(out.toString("UTF-8"))
                val newest = if (r.optBoolean("ok")) code(r.optString("version")) else 0
                p.edit().putInt("code", newest).putString("mb", r.optString("mb", "")).apply()
                if (newest > BuildConfig.VERSION_CODE) a.runOnUiThread { if (!a.isFinishing) found() }
            }
        }.start()
    }

    private fun dp(a: Activity, v: Int) = (v * a.resources.displayMetrics.density).toInt()

    fun start(a: Activity) {
        if (CallService.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return }
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a)
                .setTitle("Allow Meet to update itself")
                .setMessage("Android asks once. On the next screen, turn on \"Allow from this source\" for Olexweb Meet, then come back and tap Update again.")
                .setPositiveButton("Continue") { _, _ ->
                    runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) }
                        .onFailure { Toast.makeText(a, "Open Settings › Apps › Olexweb Meet › Install unknown apps, and allow it.", Toast.LENGTH_LONG).show() }
                }
                .setNegativeButton("Not now", null).show()
            return
        }
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(a, 24), dp(a, 20), dp(a, 24), dp(a, 8)) }
        val note = TextView(a).apply { text = "Downloading the new version…"; textSize = 15f }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        box.addView(note); box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(a, 12) })
        val dlg = AlertDialog.Builder(a).setView(box).setCancelable(false).show()
        Thread {
            val f = file(a)
            val err = try { download(f) { pct -> a.runOnUiThread { bar.progress = pct } }; verify(a, f) } catch (e: Exception) { "The download didn’t finish. Check your connection and try again." }
            a.runOnUiThread {
                runCatching { dlg.dismiss() }
                if (err != null) { f.delete(); AlertDialog.Builder(a).setMessage(err).setPositiveButton("OK", null).show(); return@runOnUiThread }
                if (CallService.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val i = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://" + a.packageName + ".apk/" + FILE), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { a.startActivity(i) }.onFailure { runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK))) } }
            }
        }.start()
    }

    /** only from meet.olexweb.com itself: no redirects to anywhere else */
    private fun download(f: File, progress: (Int) -> Unit) {
        f.parentFile?.let { d -> d.mkdirs(); d.listFiles()?.forEach { it.delete() } }
        val h = URL(APK).openConnection() as HttpURLConnection
        h.connectTimeout = 15000; h.readTimeout = 30000; h.instanceFollowRedirects = false
        h.setRequestProperty("User-Agent", agent)
        if (h.responseCode != 200) { h.disconnect(); throw Exception("status " + h.responseCode) }
        val total = if (Build.VERSION.SDK_INT >= 24) h.contentLengthLong else h.contentLength.toLong()
        var got = 0L
        val part = File(f.path + ".part")
        try {
            h.inputStream.use { inp -> FileOutputStream(part).use { out ->
                val buf = ByteArray(65536); var last = -1
                while (true) {
                    val n = inp.read(buf); if (n <= 0) break
                    out.write(buf, 0, n); got += n
                    if (got > 300L * 1024 * 1024) throw Exception("too big")
                    val pct = if (total > 0) (got * 100 / total).toInt() else 0
                    if (pct != last) { last = pct; progress(pct) }
                }
            } }
        } finally { h.disconnect() }
        if (total > 0 && got != total) { part.delete(); throw Exception("short") }
        if (!part.renameTo(f)) throw Exception("rename")
    }

    /** null when the file is this app, newer, and signed with the same key; otherwise what to tell the person */
    @Suppress("DEPRECATION")
    fun verify(c: Context, f: File): String? {
        val pm = c.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        var got = pm.getPackageArchiveInfo(f.path, flag)
        if (got == null && flag != PackageManager.GET_SIGNATURES) got = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES)
        if (got == null || c.packageName != got.packageName) return "That file isn’t the Meet app, so it wasn’t installed."
        val v = if (Build.VERSION.SDK_INT >= 28) got.longVersionCode else got.versionCode.toLong()
        if (v <= BuildConfig.VERSION_CODE) return "You already have the newest version."
        try {
            val mine = pm.getPackageInfo(c.packageName, flag)
            if (!same(sigs(mine), sigs(got))) {
                val a = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES)
                val b = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES)
                if (b == null || !same(sort(a.signatures), sort(b.signatures))) return "That file isn’t signed like this app, so it wasn’t installed."
            }
        } catch (e: Exception) { return "That file couldn’t be checked, so it wasn’t installed." }
        return null
    }

    private fun same(a: Array<Signature>?, b: Array<Signature>?) = a != null && b != null && a.contentEquals(b)

    @Suppress("DEPRECATION")
    private fun sigs(p: PackageInfo?): Array<Signature>? {
        if (p == null) return null
        if (Build.VERSION.SDK_INT >= 28 && p.signingInfo != null) { val s = p.signingInfo!!; return sort(if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory) }
        return sort(p.signatures)
    }

    private fun sort(s: Array<Signature>?): Array<Signature>? = if (s == null || s.isEmpty()) null else s.sortedBy { it.toCharsString() }.toTypedArray()
}
