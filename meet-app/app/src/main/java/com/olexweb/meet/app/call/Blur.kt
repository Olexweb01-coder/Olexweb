package com.olexweb.meet.app.call

import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoProcessor
import org.webrtc.VideoSink
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * effects.js setBlur / blurChain: background blur on the phone's camera, with the website's own selfie model
 * (selfie_segmenter, made into assets/seg.bin) run by cpp/seg.c. The model looks at the newest picture whenever it's
 * free; every picture goes out at once with the latest outline of the person, so the camera never slows down.
 */
object Blur {
    init { System.loadLibrary("meetblur") }
    @JvmStatic external fun load(model: ByteArray): Long
    @JvmStatic external fun run(h: Long, rgb: FloatArray, out: FloatArray)
    @JvmStatic external fun free(h: Long)
    @JvmStatic external fun prep(y: ByteBuffer, sy: Int, u: ByteBuffer, su: Int, v: ByteBuffer, sv: Int, w: Int, h: Int, rot: Int, rgb: FloatArray)
    @JvmStatic external fun apply(y: ByteBuffer, sy: Int, u: ByteBuffer, su: Int, v: ByteBuffer, sv: Int, w: Int, h: Int, rot: Int, mask: FloatArray,
                                  oy: ByteBuffer, osy: Int, ou: ByteBuffer, osu: Int, ov: ByteBuffer, osv: Int)

    private var net = 0L
    @Synchronized fun model(): Long { if (net == 0L) net = runCatching { load(Rtc.app.assets.open("seg.bin").use { it.readBytes() }) }.getOrDefault(0L); return net }

    /** sits between the camera and the call: blurs each picture's background while [on] */
    class Processor : VideoProcessor {
        @Volatile var on = false
        private var sink: VideoSink? = null
        private val busy = AtomicBoolean(false)
        private val rgb = FloatArray(256 * 256 * 3); @Volatile private var mask: FloatArray? = null
        private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "meet-blur").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        override fun setSink(s: VideoSink?) { sink = s }
        override fun onCapturerStarted(ok: Boolean) {}
        override fun onCapturerStopped() { mask = null }
        override fun onFrameCaptured(frame: VideoFrame) {
            val out = sink ?: return
            if (!on) { mask = null; out.onFrame(frame); return }
            val i420 = frame.buffer.toI420() ?: run { out.onFrame(frame); return }
            try {
                val w = i420.width; val h = i420.height
                // the model looks at this picture if it's free (it keeps the outline it found for the pictures after)
                if (busy.compareAndSet(false, true)) {
                    prep(i420.dataY, i420.strideY, i420.dataU, i420.strideU, i420.dataV, i420.strideV, w, h, frame.rotation, rgb)
                    val input = rgb.copyOf()
                    worker.execute { try { val n = model(); if (n != 0L) { val m = FloatArray(256 * 256); run(n, input, m); if (on) mask = m } } finally { busy.set(false) } }
                }
                val m = mask ?: run { out.onFrame(frame); return }   // the first outline isn't ready yet: the plain picture for a moment
                val o = JavaI420Buffer.allocate(w, h)
                apply(i420.dataY, i420.strideY, i420.dataU, i420.strideU, i420.dataV, i420.strideV, w, h, frame.rotation, m, o.dataY, o.strideY, o.dataU, o.strideU, o.dataV, o.strideV)
                val f = VideoFrame(o, frame.rotation, frame.timestampNs); out.onFrame(f); f.release()
            } finally { i420.release() }
        }
    }
}
