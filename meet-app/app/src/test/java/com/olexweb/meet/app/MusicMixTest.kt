package com.olexweb.meet.app

import android.media.AudioFormat
import com.olexweb.meet.app.call.Music
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Music.kt: the music under my voice, at the website's volume, lower while I talk, alone while my mic is off. */
class MusicMixTest {
    private fun buf(v: Int, n: Int) = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> repeat(n) { b.putShort(v.toShort()) }; b.rewind() }
    private fun avg(b: ByteBuffer, n: Int) = (0 until n).map { b.getShort(it * 2).toInt() }.average()
    /** 10 ms buffers like the phone's microphone, for ms milliseconds; the last one's average */
    private fun run(ms: Int, voice: Int): Double { var last = 0.0; repeat(ms / 10) { val b = buf(voice, 480); Music.mixInto(b, AudioFormat.ENCODING_PCM_16BIT, 1, 48000, 960); last = avg(b, 480) }; return last }

    @Test fun mixes() {
        Music.stop(); Music.start({}, {}); Music.vol = 0.35f; Music.duck = true; Music.listen = false
        Music.load(ShortArray(96000) { 10000 })                       // 2 s of steady music
        Music.voice = false
        val alone = run(500, 3000)                                   // mic off: what the mic hears is not sent, only the music
        assertTrue("alone $alone", abs(alone - 3500) < 60)            // 35% of 10000
        Music.voice = true
        val quiet = run(200, 0)                                     // mic on, not talking: voice (silence) + music at 35%
        assertTrue("quiet $quiet", abs(quiet - 3500) < 60)
        val talk = run(300, 8000)                                    // talking loudly: the music drops to 30% of its volume
        assertTrue("talk $talk", abs(talk - (8000 + 3500 * 0.3)) < 80)
        val back = run(900, 0)                                       // quiet again: it comes back up gently (0.6 s, like the website)
        assertTrue("back $back", back in 2600.0..3500.0)
        Music.stop()
        val off = run(100, 3000); assertTrue("off $off", off == 3000.0)   // no music: the microphone is untouched
    }
}
