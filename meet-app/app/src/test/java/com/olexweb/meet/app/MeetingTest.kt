package com.olexweb.meet.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import com.olexweb.meet.app.net.Api
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A meeting opened from Home: the app's own meeting page (the host's lobby) for a real meeting on the (local) website. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class MeetingTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = true
    }
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun opensTheLobby() {
        val app = RuntimeEnvironment.getApplication()
        val tok = System.getProperty("tok")?.let { File(it).readText().trim() } ?: ""
        app.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().putString("token", tok).commit()
        val api = Api(app)
        val m = api.call("/api/meet/mine", JSONObject().put("action", "create").put("mode", "audio").put("kind", "instant").put("title", "Lobby check"))
        val code = m.optString("code")
        try {
            ActivityScenario.launch<Meeting>(Intent(app, Meeting::class.java).putExtra("code", code)).use { sc ->
                var title = ""
                val until = System.currentTimeMillis() + 20000
                while (System.currentTimeMillis() < until) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(50)
                    sc.onActivity { a -> title = a.room.info?.optString("title") ?: "" }
                    if (title.isNotEmpty()) break
                }
                check(title == "Lobby check") { "lobby didn't load: '$title'" }
                sc.onActivity { a -> check(a.room.info!!.optBoolean("host")) { "not the host" }; check(a.room.name.isNotEmpty()) { "no name" } }
                repeat(5) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); compose.waitForIdle() }
                compose.onRoot().captureRoboImage("/tmp/nshots/meeting-lobby.png")
                // the name can't be empty
                sc.onActivity { a -> a.room.name = "" }
                sc.onActivity { a -> a.room.name = "  " }
            }
        } finally { runCatching { api.call("/api/meet/mine", JSONObject().put("action", "delete").put("code", code)) } }
    }
}
