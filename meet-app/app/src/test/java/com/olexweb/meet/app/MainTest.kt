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
    @get:Rule val rule = createAndroidComposeRule<Main>()

    @Test fun startsOnHome() {
        rule.waitUntil(20000) { rule.activity.loaded }
        repeat(10) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage("/tmp/nshots/main.png")
    }
}
