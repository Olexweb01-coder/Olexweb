package com.olexweb.meet.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.olexweb.meet.app.Main
import com.olexweb.meet.app.R
import com.olexweb.meet.app.net.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Phone notifications without a push service: the phone asks Meet every 15 minutes what's new (the same notices as the
 * bell) and sets its own reminders before the person's meetings. The person's choices in Settings (types, quiet hours,
 * how many a day) are Meet's own, kept on the server like the website's, and followed here the same way.
 */
object Phone {
    private const val CHECK = "meet-check"
    private const val REMIND = "meet-reminder"
    // lib/meet/push.js KINDS: the names shown in Android's own notification settings
    val KINDS = listOf("reminder" to "Meeting reminders", "live" to "People you follow", "social" to "Follows, sign-ups and reviews",
        "updates" to "Badges, rewards and updates", "streak" to "Streak alerts", "comeback" to "We miss you", "motivation" to "Daily creator motivation")

    fun prefs(c: Context) = c.getSharedPreferences("olexweb-meet-notify", Context.MODE_PRIVATE)
    fun allowed(c: Context) = NotificationManagerCompat.from(c).areNotificationsEnabled()
    /** On for this phone: turned on in Settings and still allowed by Android. */
    fun isOn(c: Context) = prefs(c).getBoolean("on", false) && allowed(c)

    fun turnOn(c: Context) { prefs(c).edit().putBoolean("on", true).apply(); channels(c); start(c) }
    fun turnOff(c: Context) {
        prefs(c).edit().putBoolean("on", false).apply()
        WorkManager.getInstance(c).apply { cancelUniqueWork(CHECK); cancelAllWorkByTag(REMIND) }
    }
    /** Signed out: nothing more for this account on this phone. */
    fun forget(c: Context) { turnOff(c); prefs(c).edit().clear().apply() }

    /** The check every 15 minutes (Android's shortest), and one now. Kept going after a restart by Android itself. */
    fun start(c: Context) {
        if (!prefs(c).getBoolean("on", false)) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork(CHECK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Check>(15, TimeUnit.MINUTES).setConstraints(net).build())
        wm.enqueueUniqueWork("$CHECK-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Check>().setConstraints(net).build())
    }

    private fun channels(c: Context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return   // Android 7 has no channels: every notification simply shows
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        for ((id, name) in KINDS) nm.createNotificationChannel(NotificationChannel(id, name, if (id == "reminder") NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** Settings → Phone notifications, as last read from Meet (GET /api/meet/push). */
    private fun choices(c: Context) = runCatching { JSONObject(prefs(c).getString("choices", null) ?: "{}") }.getOrElse { JSONObject() }
    private fun muted(o: JSONObject, kind: String): Boolean { val a = o.optJSONArray("kinds") ?: return false; for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("id") == kind) return !it.optBoolean("on", true) }; return false }
    private fun inQuiet(h: Int, from: Int, to: Int) = if (from == to) false else if (from < to) h in from until to else h >= from || h < to
    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** lib/meet/push.js blocked(): muted, quiet hours (not for reminders), and the daily cap (reminders don't count). */
    fun blocked(c: Context, kind: String): Boolean {
        if (!isOn(c)) return true
        val o = choices(c)
        if (muted(o, kind)) return true
        if (kind == "reminder") return false
        if (inQuiet(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), o.optInt("quietFrom", 22), o.optInt("quietTo", 7))) return true
        val p = prefs(c); val n = if (p.getString("day", "") == today()) p.getInt("count", 0) else 0
        return n >= o.optInt("cap", 2)
    }

    fun show(c: Context, kind: String, tag: String, title: String, body: String, link: String) {
        if (blocked(c, kind)) return
        channels(c)
        val open = Intent(c, Main::class.java).setData(Uri.parse("olexwebmeet://open?u=" + Uri.encode(link))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(c, tag.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, kind).setSmallIcon(R.drawable.ic_note).setContentTitle(title.take(80)).setContentText(body.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(200))).setContentIntent(pi).setAutoCancel(true)
            .setPriority(if (kind == "reminder") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT).build()
        runCatching { NotificationManagerCompat.from(c).notify(tag, 1, n) }.onFailure { return }
        if (kind != "reminder") prefs(c).edit().apply { val d = today(); val k = if (prefs(c).getString("day", "") == d) prefs(c).getInt("count", 0) else 0; putString("day", d); putInt("count", k + 1) }.apply()
    }

    private fun iso(s: String?): Long? = s?.takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(it.take(19))!!.time }.getOrNull() }

    /** nudges.js reminders(): the day before (only for meetings made more than a day ahead), 1 hour and 10 minutes before. */
    fun plan(c: Context, meetings: List<JSONObject>, origin: String) {
        val wm = WorkManager.getInstance(c); val now = System.currentTimeMillis()
        val keep = prefs(c).getStringSet("planned", emptySet())!!.toMutableSet(); val seen = mutableSetOf<String>()
        for (m in meetings) {
            if (m.optString("kind", "meeting") == "room") continue
            val at = iso(m.optString("startsAt")) ?: continue
            if (iso(m.optString("startedAt")) != null || iso(m.optString("endedAt")) != null) continue
            val made = iso(m.optString("createdAt")) ?: 0L
            val code = m.optString("code")
            for ((slot, before) in listOf("day" to 24 * 3600_000L, "hour" to 3600_000L, "ten" to 600_000L)) {
                if (slot == "day" && made >= at - 25 * 3600_000L) continue
                val due = at - before
                val name = "r:$slot:$code"
                if (due < now - 5 * 60_000L) continue
                seen += name
                val data = workDataOf("slot" to slot, "title" to m.optString("title"), "at" to at, "link" to "$origin/$code", "name" to name)
                wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Remind>().setInitialDelay((due - now).coerceAtLeast(0), TimeUnit.MILLISECONDS).addTag(REMIND).setInputData(data).build())
            }
        }
        for (gone in keep - seen) wm.cancelUniqueWork(gone)   // moved, started or deleted since
        prefs(c).edit().putStringSet("planned", seen).apply()
    }
}

/** The check every 15 minutes: Meet's choices, new notices (badges, rewards, "X scheduled …"), and the meeting reminders. */
class Check(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        if (!Phone.prefs(c).getBoolean("on", false)) return@withContext Result.success()
        val api = Api(c)
        if (api.token == null) return@withContext Result.success()
        runCatching { api.call("/api/meet/push") }.onSuccess { Phone.prefs(c).edit().putString("choices", it.toString()).apply() }
        runCatching { api.home() }.onSuccess { h ->
            val list = h.optJSONObject("dash")?.optJSONArray("notices")
            val ids = (0 until (list?.length() ?: 0)).mapNotNull { list!!.optJSONObject(it) }
            val p = Phone.prefs(c); val last = p.getLong("notice", -1L); val top = ids.maxOfOrNull { it.optLong("id") } ?: 0L
            if (last >= 0) for (n in ids.sortedBy { it.optLong("id") }) {
                if (n.optLong("id") <= last || n.optBoolean("read")) continue
                val title = n.optString("title")
                val kind = if (Regex(" scheduled \u201c").containsMatchIn(title)) "live" else "updates"
                Phone.show(c, kind, "notice:" + n.optLong("id"), title, n.optString("body").takeIf { it != "null" } ?: "", n.optString("link").takeIf { it.isNotEmpty() && it != "null" }.let { l -> when { l == null -> api.base + "/"; l.startsWith("#") -> api.base + "/" + l; l.startsWith("/") -> api.base + l; else -> l } })
            }
            p.edit().putLong("notice", maxOf(last, top)).apply()   // the first check starts from now: no old notices
        }
        runCatching { api.mine() }.onSuccess { r -> val a = r.optJSONArray("meetings"); Phone.plan(c, (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }, api.base) }
        Result.success()
    }
}

/** One meeting reminder, at its time. The words are Meet's own first reminder (nudgeAgent.js). */
class Remind(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext; val d = inputData
        val at = d.getLong("at", 0L)
        val title = d.getString("title") ?: ""
        val wh = when (d.getString("slot")) {
            "hour" -> "in 1 hour"; "ten" -> "in 10 minutes"
            else -> "tomorrow at " + SimpleDateFormat("h:mm a", Locale.US).format(Date(at))
        }
        if (System.currentTimeMillis() < at) Phone.show(c, "reminder", d.getString("name") ?: "reminder", "\u23f0 \u201c$title\u201d is $wh", "Your room is ready when you are. Tap to open it.", d.getString("link") ?: "")
        return Result.success()
    }
}
