package com.olexweb.meet.app

import com.olexweb.meet.app.call.Keys
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A host's signed command for other cells of a big event: what Olexweb signs, the phone accepts; anything changed, it refuses. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class SignedCmdTest {
    @Test fun checksOlexwebsSignature() {
        val p = ProcessBuilder("node", File("../tools/check/sigcmd.mjs").absolutePath).start()
        val j = JSONObject(p.inputStream.bufferedReader().readText()); p.waitFor()
        val pub = j.getString("pub"); val out = j.getJSONArray("out")
        for (k in 0 until out.length()) {
            val o = out.getJSONObject(k); val s = o.getString("s"); val sig = o.getString("sig")
            assertTrue(Keys.verifyCmd(pub, s, sig))
            assertFalse(Keys.verifyCmd(pub, s.replace("mute", "drop"), sig))
        }
    }
}
