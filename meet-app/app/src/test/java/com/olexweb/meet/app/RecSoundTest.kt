package com.olexweb.meet.app

import com.olexweb.meet.app.call.Mp3
import com.olexweb.meet.app.call.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The recording's sound: two voices mixed by Tap, and LAME's MP3 (built for this computer with -PnativeLibs). */
class RecSoundTest {
    private fun tone(hz: Double, rate: Int, ch: Int, ms: Int, amp: Int): ByteArray {
        val n = rate * ms / 1000; val b = ByteArray(n * ch * 2)
        for (i in 0 until n) { val v = (sin(2 * PI * hz * i / rate) * amp).toInt(); for (c in 0 until ch) { val k = (i * ch + c) * 2; b[k] = v.toByte(); b[k + 1] = (v shr 8).toByte() } }
        return b
    }

    @Test fun mixesMicAndPlayback() {
        val r = Tap.open(); Tap.micOn = true
        Tap.play(tone(440.0, 48000, 2, 10, 8000), 48000, 2)        // the call library plays stereo at 48 kHz
        Tap.mic(tone(440.0, 16000, 1, 10, 8000), 16000, 1)         // a phone mic at 16 kHz, mono: made 48 kHz
        val out = r.read(480)
        // both arrive in step, so the peak is about twice one voice
        val peak = out.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak in 14000..16100)
        val silence = r.read(480); assertTrue(silence.all { it.toInt() == 0 })     // nothing more came: silence, not old sound
        Tap.micOn = false; Tap.mic(tone(440.0, 48000, 1, 10, 8000), 48000, 1); assertTrue(r.read(480).all { it.toInt() == 0 })   // muted mic isn't recorded
        val r2 = Tap.open(); Tap.play(tone(440.0, 48000, 1, 10, 8000), 48000, 1)
        assertEquals(r.read(480).toList(), r2.read(480).toList())   // a recording and AI notes each get the whole sound
        r.close(); r2.close(); assertTrue(!Tap.on)
    }

    @Test fun mp3PlaysBack() {
        assumeTrue("needs -PnativeLibs", System.getProperty("java.library.path").orEmpty().contains("mp3host"))
        for (kbps in listOf(64, 96)) {
            val h = Mp3.open(48000, kbps); assertTrue(h != 0L)
            val f = File.createTempFile("rec", ".mp3"); val buf = ByteArray(96000)
            f.outputStream().use { o ->
                repeat(50) { k ->   // 10 s in 200 ms blocks, like the recorder's clock
                    val pcm = ShortArray(9600) { i -> (sin(2 * PI * 300 * (k * 9600 + i) / 48000) * 9000).toInt().toShort() }
                    val n = Mp3.encode(h, pcm, pcm.size, buf); assertTrue(n >= 0); o.write(buf, 0, n)
                }
                val n = Mp3.flush(h, buf); o.write(buf, 0, n)
            }
            Mp3.close(h)
            val p = ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "stream=codec_name,sample_rate,channels,bit_rate:format=duration", "-of", "default=nw=1", f.path).redirectErrorStream(true).start()
            val info = p.inputStream.bufferedReader().readText(); p.waitFor()
            println("$kbps kbps: ${f.length()} bytes\n$info")
            assertTrue(info, info.contains("codec_name=mp3") && info.contains("sample_rate=48000") && info.contains("channels=1") && info.contains("bit_rate=${kbps}000"))
            val d = Regex("duration=([0-9.]+)").find(info)!!.groupValues[1].toDouble(); assertTrue("duration $d", abs(d - 10.0) < 0.1)
            // size matches the dialog's promise: 64 kbps ≈ 29 MB an hour, 96 ≈ 43 MB
            val perHour = f.length() * 360.0 / 1e6; assertTrue("$perHour MB/h", abs(perHour - kbps * 0.45) < 1.5)
            f.delete()
        }
    }
}
