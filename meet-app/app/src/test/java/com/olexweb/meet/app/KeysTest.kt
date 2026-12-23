package com.olexweb.meet.app

import com.olexweb.meet.app.call.Keys
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The phone and a browser (Meet's keys.js in Node) hand each other the meeting key. */
@RunWith(RobolectricTestRunner::class)
class KeysTest {
    private fun node(vararg a: String): String {
        val p = ProcessBuilder(listOf("node", File("../tools/check/keys-peer.mjs").absolutePath) + a).redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        return p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
    }
    @Test fun withTheBrowser() {
        val me = Keys.deviceKey()
        assertEquals(87, me.pub.length)
        val b = JSONObject(node("seal", me.pub))
        // the browser sealed for the phone: the phone opens it
        val got = Keys.openFrom(me, b.getString("pub"), "abc-defg-hij", "g_2", "h_1", b.getString("sealed"))!!
        assertEquals("secret-key", got.getString("key")); assertEquals(65537, got.getInt("kid"))
        // the phone seals for the browser: the browser opens it
        val sealed = Keys.sealFor(me, b.getString("pub"), "abc-defg-hij", "h_1", "g_2", JSONObject().put("kid", 9).put("key", "k2"))
        assertEquals("k2", JSONObject(node("open", b.getJSONObject("jwk").toString(), me.pub, sealed)).getString("key"))
        // same key numbers and keeper as the browser
        assertEquals(b.getLong("kid"), Keys.kidFor(3, "h_1-x"))
        assertEquals(b.getString("keeper"), Keys.keeper(listOf(JSONObject("{i:'b',j:5,k:'x'}"), JSONObject("{i:'a',j:5,k:'y'}"), JSONObject("{i:'c',j:1}")))!!.getString("i"))
    }
}
