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
import org.webrtc.SurfaceTextureHelper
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
                val b = s.data; var peak = 0
                var i = 0; while (i + 1 < b.size) { val v = abs(((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toShort().toInt()); if (v > peak) peak = v; i += 2 }
                val t = System.currentTimeMillis(); val lvl = peak / 32768.0
                if (lvl > myLevel || t - lastLevelAt > 250) { myLevel = lvl; lastLevelAt = t }
            }
            .createAudioDeviceModule()
        PeerConnectionFactory.builder().setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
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
        init {
            capturer.initialize(helper, app, source.capturerObserver)
            capturer.startCapture(640, 360, 24)
            track = factory.createVideoTrack("cam", source)
        }
        fun flip() = runCatching { capturer.switchCamera(null) }
        fun stop() { runCatching { capturer.stopCapture() }; runCatching { capturer.dispose() }; runCatching { track.dispose() }; runCatching { source.dispose() }; runCatching { helper.dispose() } }
    }
}
