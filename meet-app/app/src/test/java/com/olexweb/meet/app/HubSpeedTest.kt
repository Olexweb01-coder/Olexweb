package com.olexweb.meet.app

import com.olexweb.meet.app.call.Hub
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Who carries whom by measured speed (rules 2): the same answers as Meet's hub.js for its 99 worked cases. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class HubSpeedTest {
    private fun card(o: JSONObject): Hub.Card {
        val m = o.optJSONObject("m")
        return Hub.Card(o.getString("i"), o.getDouble("j"), o.optInt("h") == 1, m?.optString("c")?.ifEmpty { null },
            m?.optDouble("v", 0.0) ?: 0.0, m?.opt("u")?.let { if (it is Int) it else null }, m?.optInt("r") ?: 0,
            m?.optJSONArray("x")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList(), m != null)
    }
    private fun strs(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    @Test fun sameAsTheBrowser() {
        val cases = JSONArray(File("../tools/check/hub-vectors.json").readText())
        for (n in 0 until cases.length()) {
            val w = cases.getJSONObject(n); val name = w.getString("name")
            val l = (0 until w.getJSONArray("cards").length()).map { card(w.getJSONArray("cards").getJSONObject(it)) }
            val R = Hub.roles(l)
            assertEquals("on $name", w.getBoolean("on"), R.on); assertEquals("tree $name", w.getBoolean("tree"), R.tree)
            assertEquals("v $name", w.optInt("v", 1), R.v)
            assertEquals("core $name", strs(w.getJSONArray("core")).sorted(), R.core.sorted())
            val par = w.getJSONObject("parent"); assertEquals("parent $name", par.keys().asSequence().associateWith { par.getString(it) }, R.parent.toMap())
            val room = w.optJSONObject("room") ?: JSONObject(); if (R.v == 2 && w.optJSONObject("room") != null) assertEquals("room $name", room.keys().asSequence().associateWith { room.getInt(it) }, R.room.toMap())
            assertEquals("bridge $name", w.opt("bridge")?.takeIf { it != JSONObject.NULL }, Hub.electBridge(l))
            val bk = w.optJSONObject("backups") ?: JSONObject(); for (x in bk.keys()) assertEquals("backups $name $x", strs(bk.getJSONArray(x)), Hub.backups(R, x))
        }
    }
}
