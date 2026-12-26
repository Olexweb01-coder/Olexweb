package com.olexweb.meet.app

import android.content.Context
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.olexweb.meet.app.look.Dom
import com.olexweb.meet.app.net.Api
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The front page's sections rise in once, as they come into view (like the website), and stay shown. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class RevealTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = false
        com.olexweb.meet.app.look.Anim.frozenAt = null
        Dom.startScroll = 0f
    }
    @get:Rule(order = 0) val setup = object : org.junit.rules.TestWatcher() {
        override fun starting(d: org.junit.runner.Description) {
            RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().clear()
                .putString("meet-announce-" + com.olexweb.meet.app.screens.Releases.latest.optString("id"), "{\"off\":true}").commit()
        }
        override fun finished(d: org.junit.runner.Description) { com.olexweb.meet.app.look.Anim.off = true }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<Main>()

    @Test fun risesInOnScroll() {
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(3000)
        assertTrue("reveal on", Dom.reveal)
        rule.onRoot().captureRoboImage("/tmp/rv/top.png")
        val first = Dom.shown.toSet()
        assertTrue("nothing below shows yet: $first", first.none { "footer" in it || "sec:6" in it })
        repeat(4) { rule.onRoot().performTouchInput { swipeUp() }; rule.mainClock.advanceTimeBy(100) }
        rule.mainClock.advanceTimeBy(80); rule.onRoot().captureRoboImage("/tmp/rv/mid-rising.png")
        rule.mainClock.advanceTimeBy(3000); rule.onRoot().captureRoboImage("/tmp/rv/mid.png")
        val later = Dom.shown.toSet()
        assertTrue("more sections show after scrolling (${first.size} -> ${later.size})", later.size > first.size && later.containsAll(first) && later.none { "footer" in it })
    }
}
