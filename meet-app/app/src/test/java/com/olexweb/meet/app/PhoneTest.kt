package com.olexweb.meet.app

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.olexweb.meet.app.net.Api
import com.olexweb.meet.app.notify.Check
import com.olexweb.meet.app.notify.Phone
import com.olexweb.meet.app.notify.Remind
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The phone's own notifications: reminders planned at the right times, Meet's choices followed, the check against the rig. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhoneTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()
    private val nm get() = Shadows.shadowOf(c.getSystemService(NotificationManager::class.java))
    private fun iso(ms: Long) = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(c)
        Shadows.shadowOf(c.applicationContext as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Phone.prefs(c).edit().clear().putBoolean("on", true).apply()
    }

    private fun planned() = WorkManager.getInstance(c).getWorkInfosByTag("meet-reminder").get().filter { it.state == WorkInfo.State.ENQUEUED }

    @Test fun remindersAtTheirTimes() {
        val now = System.currentTimeMillis()
        val ahead = JSONObject().put("code", "abc-defg-hij").put("title", "Planning").put("startsAt", iso(now + 2 * 86_400_000L)).put("createdAt", iso(now - 86_400_000L))
        val soon = JSONObject().put("code", "xyz-abcd-efg").put("title", "Quick one").put("startsAt", iso(now + 30 * 60_000L)).put("createdAt", iso(now - 60_000L))
        val done = JSONObject().put("code", "old-abcd-efg").put("title", "Done").put("startsAt", iso(now + 3_600_000L)).put("createdAt", iso(now - 86_400_000L)).put("startedAt", iso(now))
        Phone.plan(c, listOf(ahead, soon, done), "https://meet.olexweb.com")
        // ahead: day, hour, ten; soon (made 1 minute ago, 30 minutes away): only ten; started: none
        assertEquals(4, planned().size)
        Phone.plan(c, listOf(soon), "https://meet.olexweb.com")          // the far one was deleted: its reminders go
        assertEquals(1, planned().size)
    }

    @Test fun reminderWordsAndChoices() = runBlocking {
        val at = System.currentTimeMillis() + 3_600_000L
        val w = TestListenableWorkerBuilder<Remind>(c).setInputData(workDataOf("slot" to "hour", "title" to "Planning", "at" to at, "link" to "https://meet.olexweb.com/abc-defg-hij", "name" to "r:hour:abc-defg-hij")).build()
        assertTrue(w.doWork() is ListenableWorker.Result.Success)
        val n = nm.allNotifications.single()
        assertEquals("\u23f0 \u201cPlanning\u201d is in 1 hour", n.extras.getString("android.title"))
        assertEquals("Your room is ready when you are. Tap to open it.", n.extras.getCharSequence("android.text").toString())
        // muted in Settings: nothing
        val kinds = JSONArray().put(JSONObject().put("id", "reminder").put("on", false))
        Phone.prefs(c).edit().putString("choices", JSONObject().put("kinds", kinds).toString()).apply()
        c.getSystemService(NotificationManager::class.java).cancelAll()
        TestListenableWorkerBuilder<Remind>(c).setInputData(workDataOf("slot" to "ten", "title" to "Planning", "at" to at, "link" to "", "name" to "r:ten:x")).build().doWork()
        assertEquals(0, nm.allNotifications.size)
    }

    @Test fun dailyCapAndQuietHours() {
        Phone.prefs(c).edit().putString("choices", JSONObject().put("cap", 1).put("quietFrom", 0).put("quietTo", 0).toString()).apply()
        Phone.show(c, "updates", "notice:1", "New badge", "You earned it.", "https://meet.olexweb.com/#home")
        Phone.show(c, "updates", "notice:2", "Another", "One too many today.", "https://meet.olexweb.com/#home")
        assertEquals(1, nm.allNotifications.size)
        Phone.show(c, "reminder", "r:ten:a", "Soon", "Reminders don't count.", "")
        assertEquals(2, nm.allNotifications.size)
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        Phone.prefs(c).edit().putString("choices", JSONObject().put("cap", 3).put("quietFrom", h).put("quietTo", (h + 1) % 24).toString()).putInt("count", 0).apply()
        Phone.show(c, "live", "notice:3", "Quiet", "Not now.", "")
        assertEquals(2, nm.allNotifications.size)
    }

    /** Against the local copy of the website: the first check starts from now (no old notices) and plans the reminders. */
    @Test fun checkAgainstTheSite() = runBlocking {
        Api.site = System.getProperty("site", "http://localhost:3100")
        val tok = System.getProperty("tok")?.let { File(it).readText().trim() } ?: return@runBlocking
        c.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().putString("token", tok).apply()
        assertTrue(TestListenableWorkerBuilder<Check>(c).build().doWork() is ListenableWorker.Result.Success)
        assertTrue(Phone.prefs(c).getLong("notice", -1L) >= 0)
        assertEquals(0, nm.allNotifications.size)
        assertTrue(Phone.prefs(c).getString("choices", null)!!.contains("kinds"))
    }
}
