package com.olexweb.meet.app

import com.olexweb.meet.app.call.Engine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The phone's call engine treats offers, squeezed offers, key fingerprints and the safety code exactly as the browser does. */
@RunWith(RobolectricTestRunner::class)
class EngineTest {
    private val small = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111 63\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=0;stereo=1\r\na=rtpmap:63 red/48000/2\r\n"
    private val bare = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 109\r\na=rtpmap:109 opus/48000/2\r\na=sendrecv\r\n"
    private val big = (1..120).joinToString("") { "a=candidate:$it 1 udp 2122260223 192.168.1.$it 5${it}0 typ host generation 0 network-id 1\r\n" } + small

    @Test fun sameAsTheBrowser() {
        val packedHere = Engine.packSdp(big).getString("z")
        val keys = listOf("BFx" + "a".repeat(84), "BGq" + "Q_-".repeat(28))
        val people = listOf("p_me" to keys[0], "p_two" to keys[1], "p_none" to null)
        val job = JSONObject()
            .put("opus", JSONArray(listOf(JSONArray(listOf(small, 28)), JSONArray(listOf(small, 16)), JSONArray(listOf(bare, 20)))))
            .put("pack", JSONArray(listOf(small, big))).put("unpack", JSONArray(listOf(packedHere))).put("fp", JSONArray(keys))
            .put("safety", JSONObject().put("room", "abc-room").put("keys", JSONArray(people.map { JSONArray(listOf(it.first, it.second ?: JSONObject.NULL)) })))
        val f = File.createTempFile("eng", ".json"); f.writeText(job.toString())
        val p = ProcessBuilder("node", File("../tools/check/engine-peer.mjs").absolutePath, f.absolutePath).redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        val web = JSONObject(p.inputStream.bufferedReader().readText()); p.waitFor()

        val opus = web.getJSONArray("opus")
        assertEquals(opus.getString(0), Engine.tuneOpus(small, 28))
        assertEquals(opus.getString(1), Engine.tuneOpus(small, 16))
        assertEquals(opus.getString(2), Engine.tuneOpus(bare, 20))
        val packed = web.getJSONArray("packed")
        assertEquals(small, packed.getJSONObject(0).getString("sdp")); assertEquals(small, Engine.packSdp(small).getString("sdp"))
        assertEquals(big, Engine.unpackSdp(packed.getJSONObject(1)))           // the browser's squeezed offer opens here
        assertEquals(big, web.getJSONArray("unpacked").getString(0))           // and the phone's opens in the browser
        assertEquals(web.getJSONArray("fp").getString(0), Engine.fpOf(keys[0])); assertEquals(web.getJSONArray("fp").getString(1), Engine.fpOf(keys[1]))
        assertEquals(web.getString("safety"), Engine.safetyCode("abc-room", people).first)
    }
}
