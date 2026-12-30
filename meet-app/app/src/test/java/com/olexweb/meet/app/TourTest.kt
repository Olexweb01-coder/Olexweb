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

/** The guided tour on a small phone (360 x 640): every step lights up a part that is fully on the screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xhdpi", sdk = [34])
class TourTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = true
    }
    @get:Rule(order = 0) val setup = object : org.junit.rules.TestWatcher() {
        override fun starting(d: org.junit.runner.Description) {
            val tok = System.getProperty("tok")?.let { File(it).readText().trim() }
            val key = "meet-announce-" + com.olexweb.meet.app.screens.Releases.latest.optString("id")
            RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().putString("token", tok ?: "").putString(key, "{\"off\":true}").commit()
            if (d.methodName == "bigText") RuntimeEnvironment.setFontScale(1.3f)
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<Main>()
    private fun settle() = repeat(8) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(80) }

    private fun walk(name: String) {
        rule.waitUntil(20000) { rule.activity.loaded }
        val a = rule.activity.actions; val t = rule.activity.state.tour
        settle(); rule.runOnUiThread { a.startTour() }; settle(); settle()
        val n = t.steps.size; val bad = mutableListOf<String>()
        for (k in 0 until n) {
            settle(); settle()
            val b = t.box
            if (b == null || b.top < 0f || b.bottom > t.vh || b.left < 0f || b.right > t.vw + 0.5f) bad += "${k + 1} ${t.steps[t.i].t}: $b (screen ${t.vw}x${t.vh})"
            rule.onRoot().captureRoboImage("/tmp/nshots/$name-${k + 1}.png")
            if (k < n - 1) rule.runOnUiThread { a.tourNext(1) }
        }
        System.err.println("TOUR $name steps=$n")
        rule.runOnUiThread { a.tourEnd() }; settle()
        check(bad.isEmpty()) { "steps not on the screen:\n" + bad.joinToString("\n") }
    }
    @Test fun small() = walk("tour-small")
    @Test fun bigText() = walk("tour-big")
}
