package com.olexweb.meet.app

import com.olexweb.meet.app.call.SFrame
import com.olexweb.meet.app.call.Sealer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The phone seals and opens exactly as Meet's browsers do (frames sealed by p2p/sframe.js in Node: tools/check/pops-fx/sframe-browser.json). */
@RunWith(RobolectricTestRunner::class)
class SFrameTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test fun sameAsTheBrowser() {
        val j = JSONObject(File("../tools/check/pops-fx/sframe-browser.json").readText())
        val s = Sealer(); s.key(3, hex(j.getString("raw")))
        val k = s.personKey(3, "alice")!!
        val fr = j.getJSONArray("frames")
        for (i in 0 until fr.length()) {
            val f = fr.getJSONObject(i); val meta = hex(f.getString("meta")); val sealed = hex(f.getString("sealed"))
            // the phone makes the very same bytes
            assertArrayEquals(sealed, SFrame.seal(k, 3, f.getLong("ctr"), f.getString("plain").toByteArray(), meta))
            // and opens the browser's
            assertEquals(f.getString("plain"), String(SFrame.open({ kid -> s.personKey(kid, "alice") }, sealed, meta)!!))
        }
    }

    @Test fun framesBothWays() {
        val raw = ByteArray(32) { it.toByte() }
        val a = Sealer().apply { me = "h_1"; key(1, raw); sendKid = 1 }
        val b = Sealer().apply { me = "g_2"; key(1, raw); sendKid = 1 }
        val voice = "opus frame".toByteArray()
        assertArrayEquals(voice, b.open(a.seal(voice, false, false, false)!!, "h_1", false, false, false))
        val pic = ByteArray(40) { (it * 3).toByte() }
        val sealed = a.seal(pic, true, true, true)!!
        assertArrayEquals(pic.copyOfRange(0, 10), sealed.copyOfRange(0, 10))       // VP8's first 10 bytes stay readable
        assertArrayEquals(pic, b.open(sealed, "h_1", true, true, true))
        assertArrayEquals(pic, b.open(sealed, "h_1", true, false, true))           // format not told: still opens
        assertNull(b.open(sealed, "someone-else", true, true, true))               // the wrong person's key: dropped
        assertNull(Sealer().apply { me = "x" }.seal(voice, false, false, false))    // no key yet: nothing is sent
    }

    @Test fun headers() {
        for ((kid, ctr) in listOf(0L to 0L, 7L to 7L, 8L to 8L, 300L to 70000L, 1L shl 40 to (1L shl 50))) {
            val h = SFrame.decodeHeader(SFrame.encodeHeader(kid, ctr))!!
            assertEquals(kid, h.kid); assertEquals(ctr, h.ctr)
        }
    }
}
