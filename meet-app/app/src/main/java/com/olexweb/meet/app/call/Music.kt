package com.olexweb.meet.app.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp

/**
 * Music.jsx MusicMix: background music (Pro) from songs on the host's own phone, mixed with their voice on the phone and
 * sent in their voice lane, so it adds no extra data for anyone. It gets quieter by itself while they talk (on by
 * default: down to 30% within 50 ms of speech, back up over 600 ms), and they set the volume (35% to start). "Let me
 * hear it too" plays it on this phone at 80%.
 */
object Music {
    /** my own voice goes out too (false while my microphone is off: the music goes alone) */
    @Volatile var voice = false
    @Volatile var on = false; private set
    @Volatile var vol = 0.35f
    @Volatile var duck = true
    @Volatile var listen = false
    @Volatile private var paused = true
    private var onEnded: () -> Unit = {}; private var onFail: () -> Unit = {}

    // the song, decoded to mono at the microphone's rate, a little ahead of time
    private var rate = 48_000
    private val ring = ShortArray(48_000 * 2); private var r = 0; private var w = 0; private var size = 0
    private val lock = Object()
    private var player: Thread? = null; @Volatile private var gen = 0
    private var gVol = 0.35f; private var gDuck = 1f; private var peakAt = -1_000_000L; private var clock = 0L
    private var out: AudioTrack? = null

    fun start(ended: () -> Unit, failed: () -> Unit) { onEnded = ended; onFail = failed; on = true }
    fun stop() { on = false; paused = true; gen++; synchronized(lock) { size = 0; r = 0; w = 0; lock.notifyAll() }; out?.let { runCatching { it.stop(); it.release() } }; out = null }
    fun pause() { paused = true }
    fun resume() { paused = false }
    val playing get() = on && !paused

    /** plays one song from the start (the list moves on by itself through onEnded) */
    fun play(ctx: Context, uri: Uri) {
        val g = ++gen; synchronized(lock) { size = 0; r = 0; w = 0; lock.notifyAll() }
        paused = false
        player = Thread({ decode(ctx, uri, g) }, "meet-music").apply { isDaemon = true; start() }
    }
    private fun decode(ctx: Context, uri: Uri, g: Int) {
        val ex = MediaExtractor(); var dec: MediaCodec? = null; var ok = false
        try {
            ex.setDataSource(ctx, uri, null)
            val t = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: error("no sound")
            ex.selectTrack(t); val f = ex.getTrackFormat(t)
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).apply { configure(f, null, null, 0); start() }
            var srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo(); var inDone = false; var pos = 0.0
            var last = 0
            while (gen == g) {
                if (!inDone) { val i = dec.dequeueInputBuffer(10_000); if (i >= 0) { val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0); if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
                val o = dec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val of = dec.outputFormat; srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT); continue }
                if (o < 0) continue
                val b = dec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN); b.position(info.offset); b.limit(info.offset + info.size)
                val frames = info.size / 2 / maxOf(1, ch); val sb = b.asShortBuffer()
                // mono, then the microphone's rate (linear steps; plenty for music under speech)
                val step = srcRate.toDouble() / rate
                val mono = ShortArray(frames) { k -> var s = 0; for (c in 0 until ch) s += sb.get(k * ch + c).toInt(); (s / maxOf(1, ch)).toShort() }
                dec.releaseOutputBuffer(o, false); ok = true
                val res = ArrayList<Short>((frames / step).toInt() + 2)
                while (pos < frames) { val i = pos.toInt(); val fr = pos - i; val a = if (i == 0) last else mono[i - 1].toInt(); val bb = mono[i].toInt(); res += (a + (bb - a) * fr).toInt().toShort(); pos += step }
                pos -= frames; if (frames > 0) last = mono[frames - 1].toInt()
                push(res, g)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            // let what's left play out, then the next song
            while (gen == g && synchronized(lock) { size } > 0) Thread.sleep(40)
            if (gen == g) onEnded()
        } catch (_: Throwable) { if (gen == g) { if (ok) onEnded() else onFail() } }
        finally { runCatching { dec?.stop() }; runCatching { dec?.release() }; runCatching { ex.release() } }
    }
    /** sound handed straight in (tests) */
    internal fun load(s: ShortArray) { paused = false; push(s.toList(), gen) }
    private fun push(s: List<Short>, g: Int) {
        var k = 0
        while (k < s.size && gen == g) synchronized(lock) {
            while (size == ring.size && gen == g) lock.wait(50)
            while (k < s.size && size < ring.size) { ring[w] = s[k++]; w = (w + 1) % ring.size; size++ }
        }
    }

    /** the call library's microphone buffer, before it's sent: my voice plus the music */
    fun mixInto(buf: ByteBuffer, format: Int, channels: Int, sampleRate: Int, bytes: Int) {
        if (!on || format != AudioFormat.ENCODING_PCM_16BIT) return
        if (sampleRate != rate && sampleRate > 0) rate = sampleRate
        val b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN); val ch = maxOf(1, channels); val frames = bytes / 2 / ch
        // lower the music while I talk (the website looks every 120 ms; a voice above about 11% counts)
        var peak = 0; for (k in 0 until frames * ch) { val v = abs(b.getShort(k * 2).toInt()); if (v > peak) peak = v }
        clock += frames                                     // sound time, counted in samples
        if (voice && duck && peak > 14 * 256) peakAt = clock
        val target = if (voice && duck && clock - peakAt < rate * 12L / 100) 0.3f else 1f
        val dt = frames.toFloat() / maxOf(1, rate)
        gDuck += (target - gDuck) * (1 - exp(-dt / if (target < 1f) 0.05f else 0.6f))
        gVol += (vol - gVol) * (1 - exp(-dt / 0.05f))
        val music = ShortArray(frames)
        if (!paused) synchronized(lock) { val n = minOf(frames, size); for (k in 0 until n) { music[k] = ring[r]; r = (r + 1) % ring.size }; size -= n; lock.notifyAll() }
        val g = gVol * gDuck
        for (f in 0 until frames) {
            val m = (music[f] * g).toInt()
            for (c in 0 until ch) { val i = (f * ch + c) * 2; val v = if (voice) b.getShort(i).toInt() else 0; b.putShort(i, (v + m).coerceIn(-32768, 32767).toShort()) }
        }
        if (listen) here(music, gVol) else out?.let { if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.pause() }
    }
    /** "Let me hear it too": the music on this phone, at 80% */
    private fun here(m: ShortArray, g: Float) {
        val o = out ?: runCatching {
            AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(rate / 5 * 2).setTransferMode(AudioTrack.MODE_STREAM).build().also { out = it }
        }.getOrNull() ?: return
        if (o.playState != AudioTrack.PLAYSTATE_PLAYING) o.play()
        val s = ShortArray(m.size) { (m[it] * g * 0.8f).toInt().toShort() }
        o.write(s, 0, s.size, AudioTrack.WRITE_NON_BLOCKING)
    }
}
