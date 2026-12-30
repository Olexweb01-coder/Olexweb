package com.olexweb.meet.app.call

import android.content.Context
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnectionFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoEncoder
import org.webrtc.VideoEncoderFactory
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.math.abs

/** The call library, set up once for the app: its picture context, the phone's sound in and out, my voice level. */
object Rtc {
    lateinit var app: Context
    val egl: EglBase by lazy { EglBase.create() }
    @Volatile var myLevel = 0.0           // my microphone's loudness, 0..1, as heard right now
    private var lastLevelAt = 0L
    val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val adm = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true).setUseHardwareNoiseSuppressor(true)
            .setSamplesReadyCallback { s ->                                  // the loudest moment in each slice of sound
                Tap.mic(s.data, s.sampleRate, s.channelCount)              // my own voice, for recordings
                val b = s.data; var peak = 0
                var i = 0; while (i + 1 < b.size) { val v = abs(((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toShort().toInt()); if (v > peak) peak = v; i += 2 }
                val t = System.currentTimeMillis(); val lvl = peak / 32768.0
                if (lvl > myLevel || t - lastLevelAt > 250) { myLevel = lvl; lastLevelAt = t }
            }
            .setAudioBufferCallback { buf, fmt, ch, rate, bytes, ts -> Music.mixInto(buf, fmt, ch, rate, bytes); ts }   // background music under my voice
            .setPlaybackSamplesReadyCallback { s -> Tap.play(s.data, s.sampleRate, s.channelCount) }   // everyone else's voices, mixed, for recordings
            .createAudioDeviceModule()
        PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(Encoders(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
    }

    /**
     * VP8 and VP9 pictures are always made by the call library's own encoder, as Chrome does. On Android 10 and newer the
     * library would otherwise use any built-in hardware encoder, and many phones' ones (MediaTek's, for example) send far
     * fewer bytes than allowed, blocky, and never sharpen a still shared screen. Same codecs offered, so nothing else changes.
     */
    private class Encoders(private val all: VideoEncoderFactory) : VideoEncoderFactory {
        private val own = SoftwareVideoEncoderFactory()
        override fun createEncoder(info: VideoCodecInfo): VideoEncoder? =
            if (info.name.equals("VP8", true) || info.name.equals("VP9", true)) own.createEncoder(info) ?: all.createEncoder(info) else all.createEncoder(info)
        override fun getSupportedCodecs(): Array<VideoCodecInfo> = all.supportedCodecs
    }

    /** the microphone, with the phone's own echo and noise handling (noise: the "Noise cancellation" choice) */
    class Mic(noise: Boolean) {
        private val source: AudioSource = factory.createAudioSource(MediaConstraints().apply {
            for ((k, v) in listOf("googEchoCancellation" to "true", "googAutoGainControl" to "true", "googHighpassFilter" to "true", "googNoiseSuppression" to noise.toString()))
                mandatory.add(MediaConstraints.KeyValuePair(k, v))
        })
        val track: AudioTrack = factory.createAudioTrack("mic", source)
        fun stop() { runCatching { track.dispose() }; runCatching { source.dispose() }; myLevel = 0.0 }
    }

    /** the front camera, 640x360 at 24 frames a second (as the website asks for) */
    class Cam(front: Boolean = true) {
        private val names = Camera2Enumerator(app).let { e -> e.deviceNames.sortedBy { if (e.isFrontFacing(it) == front) 0 else 1 } }
        private val capturer: CameraVideoCapturer = Camera2Enumerator(app).createCapturer(names.first(), null)
        private val helper = SurfaceTextureHelper.create("meet-cam", egl.eglBaseContext)
        private val source: VideoSource = factory.createVideoSource(false)
        val track: VideoTrack
        /** background blur (effects.js), between the camera and the call */
        val blur = Blur.Processor()
        init {
            source.setVideoProcessor(blur)
            capturer.initialize(helper, app, source.capturerObserver)
            capturer.startCapture(640, 360, 24)
            track = factory.createVideoTrack("cam", source)
        }
        fun flip() = runCatching { capturer.switchCamera(null) }
        fun stop() { runCatching { capturer.stopCapture() }; runCatching { capturer.dispose() }; runCatching { track.dispose() }; runCatching { source.dispose() }; runCatching { helper.dispose() } }
    }

    /**
     * The phone's whole screen (Android's own screen sharing, after the person says yes). Sized to fit 1920x1080 like the
     * website's shared screens, at up to 30 frames a second; made for detail (text stays sharp).
     */
    class Screen(data: android.content.Intent, onEnd: () -> Unit) {
        private val capturer = org.webrtc.ScreenCapturerAndroid(data, object : android.media.projection.MediaProjection.Callback() { override fun onStop() { onEnd() } })
        private val helper = SurfaceTextureHelper.create("meet-screen", egl.eglBaseContext)
        private val source: VideoSource = factory.createVideoSource(true)
        val track: VideoTrack
        init {
            val m = app.resources.displayMetrics
            val k = minOf(1f, 1920f / maxOf(m.widthPixels, m.heightPixels).toFloat(), 1080f / minOf(m.widthPixels, m.heightPixels).toFloat())
            capturer.initialize(helper, app, source.capturerObserver)
            capturer.startCapture(((m.widthPixels * k).toInt() / 2) * 2, ((m.heightPixels * k).toInt() / 2) * 2, 30)
            track = factory.createVideoTrack("screen", source)
        }
        fun stop() { runCatching { capturer.stopCapture() }; runCatching { capturer.dispose() }; runCatching { track.dispose() }; runCatching { source.dispose() }; runCatching { helper.dispose() } }
    }

    /** Pictures drawn by the app itself (slides): each page is sent as frames, a few a second, like the website's canvas. */
    class Frames(val w: Int, val h: Int) {
        private val source: VideoSource = factory.createVideoSource(true)
        val track: VideoTrack = factory.createVideoTrack("slides", source)
        private val helper = SurfaceTextureHelper.create("meet-slides", egl.eglBaseContext)
        @Volatile private var frame: org.webrtc.VideoFrame? = null
        private val timer = java.util.Timer("meet-slides", true)
        init {
            source.capturerObserver.onCapturerStarted(true)
            timer.scheduleAtFixedRate(object : java.util.TimerTask() { override fun run() { frame?.let { f -> f.retain(); source.capturerObserver.onFrameCaptured(org.webrtc.VideoFrame(f.buffer, 0, System.nanoTime())); f.release() } } }, 0, 200)
        }
        /** shows this picture until the next one (letterboxed on black to the slides' size) */
        fun show(b: android.graphics.Bitmap) {
            val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.BLACK)
            val k = minOf(w.toFloat() / b.width, h.toFloat() / b.height); val dw = b.width * k; val dh = b.height * k
            c.drawBitmap(b, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            val i420 = toI420(out); out.recycle()
            val old = frame; frame = org.webrtc.VideoFrame(i420, 0, System.nanoTime()); old?.release()
        }
        fun stop() { timer.cancel(); frame?.release(); frame = null; runCatching { source.capturerObserver.onCapturerStopped() }; runCatching { track.dispose() }; runCatching { source.dispose() }; runCatching { helper.dispose() } }
    }

    /** a picture as the call library's own frame format (I420), worked out on the phone (BT.601, like the encoders expect) */
    fun toI420(b: android.graphics.Bitmap): org.webrtc.VideoFrame.Buffer {
        val w = b.width and 1.inv(); val h = b.height and 1.inv()
        val px = IntArray(w * h); b.getPixels(px, 0, b.width, 0, 0, w, h)
        val buf = org.webrtc.JavaI420Buffer.allocate(w, h)
        val y = buf.dataY; val u = buf.dataU; val v = buf.dataV; val sy = buf.strideY; val su = buf.strideU; val sv = buf.strideV
        for (j in 0 until h) for (i in 0 until w) {
            val c = px[j * w + i]; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val bl = c and 255
            y.put(j * sy + i, (((66 * r + 129 * g + 25 * bl + 128) shr 8) + 16).toByte())
            if (j % 2 == 0 && i % 2 == 0) {
                u.put((j / 2) * su + i / 2, (((-38 * r - 74 * g + 112 * bl + 128) shr 8) + 128).toByte())
                v.put((j / 2) * sv + i / 2, (((112 * r - 94 * g - 18 * bl + 128) shr 8) + 128).toByte())
            }
        }
        return buf
    }
}
