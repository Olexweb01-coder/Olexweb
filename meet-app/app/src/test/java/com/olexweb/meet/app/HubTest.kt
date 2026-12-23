package com.olexweb.meet.app

import com.olexweb.meet.app.call.Hub
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The phone works out the same hubs and routes as the browser (Meet's hub.js in Node) for many made-up calls. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class HubTest {
    @Test fun sameAsTheBrowser() {
        val rnd = Random(7); val lists = JSONArray(); val cards = ArrayList<List<Hub.Card>>()
        for (n in listOf(3, 8, 9, 12, 20, 33, 50, 51, 64, 120, 300)) repeat(3) {
            val l = (0 until n).map { k -> Hub.Card("p" + rnd.nextInt(100000).toString(36) + "_$k", (1000 + rnd.nextInt(50)).toDouble(), k == 2, if (rnd.nextInt(10) < (if (it == 2) 1 else 4)) "h" else "s") }
            cards += l; lists.put(JSONArray(l.map { JSONObject().put("i", it.i).put("j", it.j).put("h", if (it.h) 1 else 0).put("m", JSONObject().put("c", it.c)) }))
        }
        val f = File.createTempFile("hub", ".json"); f.writeText(lists.toString())
        val p = ProcessBuilder("node", File("../tools/check/hub-peer.mjs").absolutePath, f.readText()).redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        val web = JSONArray(p.inputStream.bufferedReader().readText()); p.waitFor()
        for ((x, l) in cards.withIndex()) {
            val w = web.getJSONObject(x); val R = Hub.roles(l)
            assertEquals("on $x", w.getBoolean("on"), R.on); assertEquals(w.getBoolean("tree"), R.tree); assertEquals(w.getBoolean("stuck"), R.stuck)
            assertEquals("core $x", (0 until w.getJSONArray("core").length()).map { w.getJSONArray("core").getString(it) }, R.core.sorted())
            val par = w.getJSONObject("parent"); assertEquals("parent $x", par.keys().asSequence().associateWith { par.getString(it) }, R.parent.toMap())
            val hop = w.getJSONArray("hop"); for ((k, c) in l.withIndex()) assertEquals("hop $x $k", if (hop.isNull(k)) null else hop.getString(k), Hub.nextHop(R, l[0].i, c.i))
            assertEquals(w.optString("bridge"), Hub.electBridge(l))
        }
    }
}
