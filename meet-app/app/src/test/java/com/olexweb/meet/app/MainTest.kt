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
        val tok = System.getProperty("tok")?.let { File(it).readText().trim() }
        RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().putString("token", tok ?: "").commit()
    }
    private fun idle() { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(50) }
    @get:Rule val rule = createAndroidComposeRule<Main>()

    @Test fun startsOnHome() {
        rule.waitUntil(20000) { rule.activity.loaded }
        repeat(10) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage("/tmp/nshots/main.png")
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
