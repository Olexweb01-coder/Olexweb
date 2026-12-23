package com.olexweb.meet.app

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.olexweb.meet.app.net.Api
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The whole app as it starts on a phone: signed in with the test account, it loads the account's Home from the (local) website. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class MainTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")   // the desktop Java used for tests drops Origin otherwise (Android sends it)
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = true   // like the website's pictures (and so the test can wait for the app to settle)
    }
    /** Before the app starts: signed in, and the big-update pop-up stays away unless the test wants it (the website's pictures are taken the same way). */
    @get:Rule(order = 0) val setup = object : org.junit.rules.TestWatcher() {
        override fun starting(d: org.junit.runner.Description) {
            val tok = System.getProperty("tok")?.let { File(it).readText().trim() }
            val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().putString("token", tok ?: "")
            val key = "meet-announce-" + com.olexweb.meet.app.screens.Releases.latest.optString("id")
            if (d.methodName == "showsTheUpdate") prefs.remove(key) else prefs.putString(key, "{\"off\":true}")
            prefs.commit()
        }
    }
    private fun idle() { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(50) }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<Main>()

    @Test fun startsOnHome() {
        rule.waitUntil(20000) { rule.activity.loaded }
        repeat(10) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage("/tmp/nshots/main.png")
    }

    /** The first opening of the day shows the big update over Home, the way the website does; Let's go closes it. */
    @Test fun switchesTheLook() {
        rule.waitUntil(20000) { rule.activity.loaded }
        val st = rule.activity.state
        check(st.theme == "dark") { "starts " + st.theme }
        // the sun button in the top bar, pressed like a person would
        rule.runOnUiThread { rule.activity.actions.toggleTheme() }
        rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        check(st.theme == "light") { "not light" }
        rule.onRoot().captureRoboImage("/tmp/nshots/main-light.png")
        check(rule.activity.getSharedPreferences("olexweb-meet", 0).getString("meet-theme", null) == "light") { "not kept" }
        rule.runOnUiThread { rule.activity.actions.toggleTheme() }
        rule.waitForIdle()
        check(st.theme == "dark")
    }

    @Test fun showsTheUpdate() {
        rule.waitUntil(20000) { rule.activity.loaded }
        val st = rule.activity.state
        check(st.pops.ann == "one") { "update not shown: " + st.pops.ann }
        repeat(5) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage("/tmp/nshots/main-update.png")
        rule.runOnUiThread { rule.activity.actions.pops.closeAnn(false) }
        rule.waitForIdle()
        check(st.pops.ann == "") { "update still open" }
        // shown once in these 24 hours: the next opening won't show it again
        check(!rule.activity.actions.announceDue()) { "would show again" }
    }

    /** The guided tour, from the update's "Take the tour": steps 1, 2, 12 and the last, pictured like the website's. */
    @Test fun takesTheTour() {
        rule.waitUntil(20000) { rule.activity.loaded }
        val a = rule.activity.actions; val t = rule.activity.state.tour
        fun settle() = repeat(8) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(100) }
        fun shot(n: Int) {
            com.olexweb.meet.app.look.Dom.probe = java.util.concurrent.ConcurrentHashMap(); settle()
            rule.onRoot().captureRoboImage("/tmp/nshots/tour-$n.png")
            File("/tmp/nshots/tour-$n.boxes").writeText(com.olexweb.meet.app.look.Dom.probe!!.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> k + " " + v.joinToString(" ") { "%.1f".format(it) } })
            com.olexweb.meet.app.look.Dom.probe = null
        }
        settle()
        rule.runOnUiThread { a.startTour() }; shot(0)
        check(t.i == 0 && t.box != null) { "tour didn't start: " + t.i + " " + t.box }
        rule.runOnUiThread { a.tourNext(1) }; shot(1)
        repeat(10) { rule.runOnUiThread { a.tourNext(1) }; settle() }; shot(11)
        rule.runOnUiThread { a.tourNext(1) }; shot(12)
        System.err.println("TOUR steps=" + t.steps.size + " i=" + t.i)
        rule.runOnUiThread { a.tourEnd() }; settle()
        check(t.i == -1) { "tour still open" }
    }

    /** Schedule a meeting the way a person would: open the window, type a name, press Schedule; then delete it again. */
    @Test fun schedulesAMeeting() {
        rule.waitUntil(20000) { rule.activity.loaded }
        val st = rule.activity.state; val before = st.list.size
        rule.runOnUiThread { rule.activity.actions.schedule(null) }
        rule.waitForIdle()
        val sc = st.sched!!
        rule.runOnUiThread { sc.title = "App schedule test"; rule.activity.actions.save() }
        runCatching { rule.waitUntil(20000) { idle(); sc.done != null } }.onFailure { error("not saved: toast=" + st.toast + " busy=" + sc.busy) }
        rule.waitUntil(20000) { idle(); st.list.size == before + 1 }
        repeat(5) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage("/tmp/nshots/scheduled.png")
        val code = sc.done!!.optString("code")
        val api = Api(RuntimeEnvironment.getApplication())
        api.call("/api/meet/mine", org.json.JSONObject().put("action", "delete").put("code", code))
    }
}
