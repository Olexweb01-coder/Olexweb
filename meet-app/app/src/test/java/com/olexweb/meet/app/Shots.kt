package com.olexweb.meet.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.Photos
import com.olexweb.meet.app.screens.objs
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures of the app's screens with real account content, to put beside Meet's own (tools/compare). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class Shots {
    @get:Rule val rule = createComposeRule()
    private fun json(p: String) = JSONObject(File(p).readText())
    private fun ctx(): Ctx {
        Fonts.init(org.robolectric.RuntimeEnvironment.getApplication().assets)
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1"); Photos.base = System.getProperty("site", "http://localhost:3100")
        Photos.cookie = { System.getProperty("tok")?.let { File(it).readText().trim() } }
        val h = json(System.getProperty("homefx", "/tmp/fx/home-now.json"))
        val mine = json(System.getProperty("minefx", "/tmp/fx/mine-now.json"))
        return Ctx(h, mine.optJSONArray("meetings").objs(), System.getProperty("theme", "dark"), morePast = mine.optInt("morePast"))
    }
    private fun shot(name: String, page: String, tall: Int = 844) = shotOf(name) { meetApp(ctx(), page) }
    private fun shotOf(name: String, tree: () -> com.olexweb.meet.app.look.E) {
        ctx()
        com.olexweb.meet.app.look.Dom.probe = java.util.concurrent.ConcurrentHashMap()
        com.olexweb.meet.app.look.Dom.styles = java.util.concurrent.ConcurrentHashMap()
        rule.setContent { Box(Modifier.fillMaxSize()) { Page(tree(), Screen(390f, 844f), Modifier) } }
        rule.waitForIdle(); Thread.sleep(1500); rule.waitForIdle()
        rule.onRoot().captureRoboImage("/tmp/nshots/$name.png")
        File("/tmp/nshots/$name.styles").writeText(com.olexweb.meet.app.look.Dom.styles!!.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> "${k.removePrefix("/div.ms:0")}  $v" })
        File("/tmp/nshots/$name.boxes").writeText(com.olexweb.meet.app.look.Dom.probe!!.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> k.removePrefix("/div.ms:0") + " " + v.joinToString(" ") { "%.1f".format(it) } })
    }
    @Test fun home() = shot("home", "home")
    @Test fun meetings() = shot("meetings", "meetings")
    @Test fun notes() = shot("notes", "notes")
    @Test fun bell() = shotOf("bell") { val c = ctx(); meetApp(Ctx(c.h, c.list, c.theme, bell = true), "home") }
    @Test fun schedule() = shotOf("schedule") {
        val c = ctx(); val sc = com.olexweb.meet.app.screens.Sched(null)
        val a = com.olexweb.meet.app.screens.SchedActions({}, {}, {}, {}, { _, _, _, _ -> }, {}, {}, {}, {}, { "" }, "localhost:3100/meet/r")
        meetApp(Ctx(c.h, c.list, c.theme, morePast = c.morePast, sched = sc, schedA = a), "meetings")
    }
    @Test fun signin() {
        val s = com.olexweb.meet.app.screens.SignIn()
        s.providers = listOf("google" to "Google", "linkedin" to "LinkedIn", "github" to "GitHub").map { JSONObject().put("id", it.first).put("name", it.second) }
        shotOf("signin") { com.olexweb.meet.app.screens.signInScreen(s, com.olexweb.meet.app.screens.SignActions({}, { _, _ -> }, {})) }
    }
}
