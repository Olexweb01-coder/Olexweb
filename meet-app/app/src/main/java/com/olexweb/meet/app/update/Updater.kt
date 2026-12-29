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
 * Updates for the app downloaded from meet.olexweb.com (the "direct" build only; store builds have no updater). Each time
 * Meet opens it asks whether there is a newer version and offers it ("Update now"), never during a call. The update is
 * downloaded and installed inside the app (Android's own installer, no browser or file screen). It only installs a file
 * that comes from meet.olexweb.com, is this same app, is newer, and is signed with the same key, so people stay signed in.
 * Once the newest version is installed nothing is offered any more.
 */
object Updater {
    private val CHECK = BuildConfig.UPD + "/api/meet/android?check=1"
    private val APK = BuildConfig.UPD + "/app.apk"
    /** asked again at most this often while the app stays open or is switched to and back quickly */
    private const val AGAIN = 60L * 1000
    const val DONE = "com.olexweb.meet.UPDATE_DONE"
    /** the pop-up shows once each time Meet is opened (reset when Meet goes to the background) */
    @Volatile var asked = false
    /** only the released app from meet.olexweb.com updates itself (not store builds, not builds for checks) */
    private val on get() = BuildConfig.UPDATER && !BuildConfig.DEBUG
    const val FILE = "meet.apk"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    fun file(c: Context) = File(File(c.cacheDir, "update"), FILE)
    private val agent get() = "OlexwebMeetApp/" + BuildConfig.VERSION_NAME + " (Android; upd)"

    /** "1.0.57" → 57 */
    fun code(version: String?): Int = version?.trim()?.split(".")?.lastOrNull()?.toIntOrNull() ?: 0

    /** a newer version is known and can be offered now: the words for the card on Home, or null */
    fun offer(c: Context): String? {
        if (!on || CallService.inCall) return null
        val p = prefs(c); val n = p.getInt("code", 0); if (n <= BuildConfig.VERSION_CODE) return null
        val mb = p.getString("mb", "") ?: ""
        return "Version 1.0.$n" + (if (mb.isEmpty()) "" else " · $mb MB") + ". You stay signed in."
    }

    /** asks meet.olexweb.com as Meet opens (not again within a minute); [found] runs on the main thread when a newer version turns up */
    fun check(a: Activity, found: () -> Unit) {
        if (!on) return
        val p = prefs(a)
        if (System.currentTimeMillis() - p.getLong("at", 0) < AGAIN) return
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

    /** the "Update now" pop-up, once each time Meet is opened, only when a newer version is known and no call is on */
    fun ask(a: Activity) {
        val p = prefs(a); val al = p.getLong("allowing", 0)
        if (al > 0) { p.edit().remove("allowing").apply()   // back from Android's "Allow from this source" screen: carry on with the update
            if (System.currentTimeMillis() - al < 10L * 60 * 1000 && Build.VERSION.SDK_INT >= 26 && a.packageManager.canRequestPackageInstalls() && offer(a) != null) { asked = true; start(a); return } }
        if (asked || a.isFinishing) return
        val words = offer(a) ?: return
        asked = true
        AlertDialog.Builder(a)
            .setTitle("A new version of Meet is ready")
            .setMessage("$words It installs right here in Meet.")
            .setPositiveButton("Update now") { _, _ -> start(a) }
            .setNegativeButton("Later", null).show()
    }

    fun start(a: Activity) {
        if (CallService.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return }
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a)
                .setTitle("Allow Meet to update itself")
                .setMessage("Android asks once. On the next screen, turn on \"Allow from this source\" for Olexweb Meet, then come back. The update carries on by itself.")
                .setPositiveButton("Continue") { _, _ ->
                    prefs(a).edit().putLong("allowing", System.currentTimeMillis()).apply()   // Android restarts Meet when it's allowed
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
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val dlg = AlertDialog.Builder(a).setView(box).setCancelable(false).setNegativeButton("Cancel") { _, _ -> stop.set(true) }.show()
        Thread {
            val f = file(a)
            val err = try { download(f, stop) { pct -> a.runOnUiThread { bar.progress = pct } }; verify(a, f) }
                catch (e: Exception) { if (stop.get()) "" else "The download didn’t finish. Check your connection and try again." }
            a.runOnUiThread {
                runCatching { dlg.dismiss() }
                if (err != null) { f.delete(); if (err.isNotEmpty()) AlertDialog.Builder(a).setMessage(err).setPositiveButton("OK", null).show(); return@runOnUiThread }
                if (CallService.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val ok = runCatching { install(a, f) }.isSuccess
                if (!ok) { f.delete(); AlertDialog.Builder(a).setMessage("The update couldn’t be installed. Try again later.").setPositiveButton("OK", null).show() }
            }
        }.start()
    }

    /** hands the checked file to Android's installer inside Meet. Android 12 and up install it straight away (Meet closes
     *  for a moment and a notice brings it back); older phones show Android's own "Install" window over Meet first. */
    private fun install(a: Activity, f: File) {
        val pi = a.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(a.packageName); params.setSize(f.length())
        if (Build.VERSION.SDK_INT >= 26) params.setInstallReason(PackageManager.INSTALL_REASON_USER)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("meet.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 65536) }; s.fsync(out) }
                prefs(a).edit().putInt("from", BuildConfig.VERSION_CODE).putLong("since", System.currentTimeMillis()).apply()
                val i = Intent(a, UpdateDone::class.java).setAction(DONE)
                val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
                s.commit(android.app.PendingIntent.getBroadcast(a, id, i, flags).intentSender)
            }
        } catch (e: Exception) { runCatching { pi.abandonSession(id) }; throw e }
    }

    /** after an update: the stored file is no longer needed, and the "updated" notice is cleared once Meet is open */
    fun opened(c: Context) {
        if (!on || busy(c)) return
        prefs(c).edit().remove("from").remove("since").apply()
        runCatching { file(c).delete() }
        runCatching { (c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(Updated.ID) }
    }
    /** an update was handed to Android in the last 15 minutes and this is still the old version (its window may be open) */
    private fun busy(c: Context): Boolean { val p = prefs(c)
        return p.getInt("from", 0) == BuildConfig.VERSION_CODE && System.currentTimeMillis() - p.getLong("since", 0) < 15L * 60 * 1000 }
    /** this version was just installed by Meet's own update */
    fun justUpdated(c: Context): Boolean { val f = prefs(c).getInt("from", 0); return f in 1 until BuildConfig.VERSION_CODE }
    fun failed(c: Context) { prefs(c).edit().remove("from").remove("since").apply(); runCatching { file(c).delete() } }

    /** only from meet.olexweb.com itself: no redirects to anywhere else */
    private fun download(f: File, stop: java.util.concurrent.atomic.AtomicBoolean, progress: (Int) -> Unit) {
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
                    if (stop.get()) throw Exception("cancelled")
                    val n = inp.read(buf); if (n <= 0) break
                    out.write(buf, 0, n); got += n
                    if (got > 300L * 1024 * 1024) throw Exception("too big")
                    val pct = if (total > 0) (got * 100 / total).toInt() else 0
                    if (pct != last) { last = pct; progress(pct) }
                }
            } }
        } finally { h.disconnect() }
        if (stop.get() || (total > 0 && got != total)) { part.delete(); throw Exception("short") }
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
