package com.olexweb.meet.app.call

/**
 * The call's sound for recordings (recorder.js: "every voice, including the host's, mixed into one track"): what the
 * phone plays (everyone else, already mixed by the call library) and my microphone, put together 48,000 times a
 * second as one mono track. Fed from the call library's own threads; read by the recorder's clock.
 */
object Tap {
    const val RATE = 48_000
    @Volatile var on = false
    /** my microphone counts only while it's on in the call */
    @Volatile var micOn = false
    internal class Fifo(n: Int) {
        val b = ShortArray(n); var r = 0; var w = 0; var size = 0
        @Synchronized fun put(x: ShortArray, n: Int) { for (k in 0 until n) { b[w] = x[k]; w = (w + 1) % b.size; if (size < b.size) size++ else r = (r + 1) % b.size } }
        @Synchronized fun take(out: IntArray, n: Int, add: Boolean) { val m = minOf(n, size); for (k in 0 until m) { val v = b[r].toInt(); out[k] = if (add) out[k] + v else v; r = (r + 1) % b.size }; size -= m; if (!add) for (k in m until n) out[k] = 0 }
        @Synchronized fun clear() { r = 0; w = 0; size = 0 }
    }
    /** one recording's own copy of the sound (a recording and AI notes can run at once) */
    class Reader internal constructor() {
        internal val micQ = Fifo(RATE / 2); internal val playQ = Fifo(RATE / 2)
        /** the next n samples of the mix (silence where nothing came) */
        fun read(n: Int): ShortArray {
            val a = IntArray(n); playQ.take(a, n, false); micQ.take(a, n, true)
            return ShortArray(n) { a[it].coerceIn(-32768, 32767).toShort() }
        }
        fun close() { synchronized(readers) { readers.remove(this); on = readers.isNotEmpty() } }
    }
    private val readers = ArrayList<Reader>()
    fun open(): Reader = Reader().also { synchronized(readers) { readers += it; on = true } }
    /** 16-bit sound in → mono at 48 kHz (simple, enough for speech) */
    private fun mono(data: ByteArray, rate: Int, ch: Int): Pair<ShortArray, Int> {
        val frames = data.size / 2 / maxOf(1, ch)
        val m = ShortArray(frames)
        for (f in 0 until frames) { var sum = 0; for (c in 0 until ch) { val i = (f * ch + c) * 2; sum += ((data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xff)).toShort().toInt() }; m[f] = (sum / maxOf(1, ch)).toShort() }
        if (rate == RATE || rate <= 0) return m to frames
        val n = (frames.toLong() * RATE / rate).toInt(); val o = ShortArray(n)
        for (k in 0 until n) { val x = k.toDouble() * rate / RATE; val i = x.toInt(); val f = x - i; val a = m[minOf(i, frames - 1)].toInt(); val b = m[minOf(i + 1, frames - 1)].toInt(); o[k] = (a + (b - a) * f).toInt().toShort() }
        return o to n
    }
    fun mic(data: ByteArray, rate: Int, ch: Int) { if (!on || !micOn) return; val (m, n) = mono(data, rate, ch); synchronized(readers) { for (r in readers) r.micQ.put(m, n) } }
    fun play(data: ByteArray, rate: Int, ch: Int) { if (!on) return; val (m, n) = mono(data, rate, ch); synchronized(readers) { for (r in readers) r.playQ.put(m, n) } }
}
