package com.olexweb.meet.app

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.olexweb.meet.app.net.Api
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** How much work the app does on the main thread as a phone runs it: movements on, signed out (the start screen) and signed in (Home). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class PerfTest {
    init {
        System.setProperty("http.nonProxyHosts", "localhost|127.0.0.1")
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
        Api.site = System.getProperty("site", "http://localhost:3100")
        com.olexweb.meet.app.look.Anim.off = System.getProperty("animoff") == "1"
    }
    @get:Rule(order = 0) val setup = object : org.junit.rules.TestWatcher() {
        override fun starting(d: org.junit.runner.Description) {
            com.olexweb.meet.app.look.Perf.renders = 0; com.olexweb.meet.app.look.Perf.styleNs = 0; com.olexweb.meet.app.look.Perf.styles = 0
            val tok = if (d.methodName == "signedOut") "" else System.getProperty("tok")?.let { File(it).readText().trim() } ?: ""
            val p = RuntimeEnvironment.getApplication().getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE).edit().clear()
            if (tok.isNotEmpty()) p.putString("token", tok)
            p.putString("meet-announce-" + com.olexweb.meet.app.screens.Releases.latest.optString("id"), "{\"off\":true}").commit()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<Main>()

    private fun frames(n: Int): String {
        val P = com.olexweb.meet.app.look.Perf; P.renders = 0; P.layouts = 0; P.flows = 0; P.lays = 0; P.styleNs = 0; P.styles = 0
        val t = System.nanoTime(); repeat(n) { rule.mainClock.advanceTimeByFrame(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        return "${n} frames: ${((System.nanoTime() - t) / 1e6).toInt()} ms, ${P.renders} boxes composed, ${P.layouts} page layouts, ${P.flows} box measures, ${P.lays} text layouts, style pass ${P.styles}x ${P.styleNs / 1000000} ms"
    }
    private fun run(name: String) {
        val P0 = com.olexweb.meet.app.look.Perf
        println("PERF $name opening (activity start + first screen): style pass ${P0.styles}x ${P0.styleNs / 1000000} ms, ${P0.renders} boxes composed")
        rule.mainClock.autoAdvance = false
        val t0 = System.nanoTime(); var n = 0
        while (n < 600 && !(name == "signed-out" || rule.activity.loaded)) { rule.mainClock.advanceTimeByFrame(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(10); n++ }
        println("PERF $name ready after ${n} frames, ${((System.nanoTime() - t0) / 1e6).toInt()} ms")
        println("PERF $name settle " + frames(60))
        println("PERF $name still " + frames(60))
        if (name == "signed-out") {
            for (k in listOf("a", "ab", "abc")) { rule.runOnUiThread { rule.activity.visitor.code = k }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); println("PERF $name front typed " + frames(2)) }
            rule.runOnUiThread { rule.activity.visitor.code = ""; rule.activity.visitor.sheet = true }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); println("PERF $name sheet opens " + frames(30))
            rule.runOnUiThread { com.olexweb.meet.app.look.Focus.name = "email" }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); println("PERF $name focused " + frames(30))
            com.olexweb.meet.app.look.Perf.trace = mutableListOf(); rule.runOnUiThread { rule.activity.signState.email = "z" }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); frames(2)
            com.olexweb.meet.app.look.Perf.trace!!.groupingBy { it }.eachCount().entries.sortedBy { it.key }.forEach { println("TRACE ${it.value} ${it.key}") }; com.olexweb.meet.app.look.Perf.trace = null
            for (k in listOf("a", "ad", "ade")) { rule.runOnUiThread { rule.activity.signState.email = k }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); println("PERF $name typed " + frames(2)) }
        }
        val main = Thread.currentThread(); val hits = HashMap<String, Int>(); var on = true
        val sampler = Thread { while (on) { val st = main.stackTrace; val seen = HashSet<String>()
            for (f in st) { val k = f.className.substringAfterLast('.') + "." + f.methodName; if (f.className.startsWith("com.olexweb") && seen.add(k)) hits[k] = (hits[k] ?: 0) + 1 }
            st.firstOrNull()?.let { f -> val k = "LEAF " + f.className.substringAfterLast('.') + "." + f.methodName; hits[k] = (hits[k] ?: 0) + 1 }
            st.firstOrNull { it.className.startsWith("com.olexweb") }?.let { f -> val k = "OWN " + f.className.substringAfterLast('.') + "." + f.methodName + ":" + f.lineNumber; hits[k] = (hits[k] ?: 0) + 1 }
            hits["__total"] = (hits["__total"] ?: 0) + 1; Thread.sleep(2) } }.apply { start() }
        repeat(3) { i -> rule.runOnUiThread { rule.activity.state.toast = "x$i" }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); println("PERF $name one change " + frames(2)) }
        on = false; sampler.join()
        hits.entries.sortedByDescending { it.value }.take(70).forEach { println("PROF ${it.value} ${it.key}") }
    }
    @Test fun signedOut() = run("signed-out")
    @Test fun signedIn() = run("signed-in")
}
