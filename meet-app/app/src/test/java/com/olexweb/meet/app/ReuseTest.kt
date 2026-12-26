package com.olexweb.meet.app

import android.content.Context
import android.graphics.Bitmap
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.olexweb.meet.app.look.Reuse
import com.olexweb.meet.app.net.Api
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Keeping the unchanged parts of a page between changes (Reuse) must never show anything different from drawing the
 * whole page again: after a run of changes, the screen is compared with the same state drawn from scratch.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class ReuseTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = true
        Reuse.off = false
    }
    @get:Rule(order = 0) val setup = object : org.junit.rules.TestWatcher() {
        override fun starting(d: org.junit.runner.Description) {
            val tok = if (d.methodName.startsWith("signedOut")) "" else System.getProperty("tok")?.let { File(it).readText().trim() } ?: ""
            val p = RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().clear()
            if (tok.isNotEmpty()) p.putString("token", tok)
            p.putString("meet-announce-" + com.olexweb.meet.app.screens.Releases.latest.optString("id"), "{\"off\":true}").commit()
        }
        override fun finished(d: org.junit.runner.Description) { Reuse.off = false }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<Main>()

    private var n = 0; private var name = ""
    private fun shot(): Bitmap { rule.waitForIdle(); val f = "/tmp/reuse-tmp/${javaClass.simpleName}-${name}-${n++}.png"; File("/tmp/reuse-tmp").mkdirs(); rule.onRoot().captureRoboImage(f); return android.graphics.BitmapFactory.decodeFile(f) }
    private fun change(f: () -> Unit) { rule.runOnUiThread(f); rule.waitForIdle() }
    /** the screen now, against the same state drawn again with nothing kept */
    private fun sameAsFresh(name: String) {
        this.name = name
        val kept = shot()
        val was = rule.activity.state.toast
        Reuse.off = true; change { rule.activity.state.toast = "redraw" }; change { rule.activity.state.toast = was }
        val fresh = shot(); Reuse.off = false
        var differ = 0
        for (y in 0 until kept.height) for (x in 0 until kept.width) if (kept.getPixel(x, y) != fresh.getPixel(x, y)) differ++
        if (differ > 0) File("/tmp/reuse").mkdirs().also { File("/tmp/reuse/$name-kept.png").outputStream().use { kept.compress(Bitmap.CompressFormat.PNG, 100, it) }; File("/tmp/reuse/$name-fresh.png").outputStream().use { fresh.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertEquals("$name: pixels that differ from a fresh drawing", 0, differ)
    }

    @Test fun signedOutTyping() {
        val s = rule.activity.signState
        rule.waitUntil(20000) { s.providers.isNotEmpty() }
        val v = rule.activity.visitor
        sameAsFresh("front")
        for (t in listOf("a", "ab", "abc-defg-hij")) change { v.code = t }
        change { v.find = "yoga" }; change { v.price = "12000" }; change { v.tab = "church" }; change { v.drawer = true }
        sameAsFresh("front-changed")
        change { v.drawer = false }; change { v.sheet = true }
        for (t in listOf("a", "ad", "ade", "ade@x.co")) change { s.email = t }
        change { s.password = "secret12" }; change { s.showPw = true }
        sameAsFresh("signin-typed")
        change { s.mode = "signup" }; change { s.name = "Ade" }
        sameAsFresh("signup")
        change { s.err = "Something went wrong" }; change { s.mode = "signin" }
        sameAsFresh("signin-error")
    }

    @Test fun signedInChanges() {
        rule.waitUntil(30000) { rule.activity.loaded }
        val st = rule.activity.state
        sameAsFresh("home-pop")
        change { st.pops.queue = emptyList(); st.pops.news = null; st.tour.i = -1 }
        sameAsFresh("home")
        change { st.toast = "Hello" }; change { st.drawer = true }; change { st.drawer = false }
        sameAsFresh("home-toast")
        change { st.toast = "" }; change { st.newMenu = true }
        sameAsFresh("home-menu")
        change { st.newMenu = false }; change { st.page = "meetings" }
        sameAsFresh("meetings")
        change { st.page = "settings" }; change { st.page = "home" }
        sameAsFresh("home-again")
        change { st.theme = if (st.theme == "light") "dark" else "light" }
        sameAsFresh("home-theme")
        change { st.theme = if (st.theme == "light") "dark" else "light" }
    }
}
