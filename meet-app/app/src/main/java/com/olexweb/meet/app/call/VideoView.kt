package com.olexweb.meet.app.call

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A camera's picture on the call screen. Drawn into a TextureView (not a SurfaceView) so it is cut to the tile's
 * rounded corners like the website's <video>; the picture fills the box and is cropped (object-fit: cover).
 */
class VideoView(ctx: Context) : TextureView(ctx), TextureView.SurfaceTextureListener, VideoSink {
    private val r = EglRenderer("meet-video")
    private var track: VideoTrack? = null
    private var ready = false

    init { surfaceTextureListener = this; r.init(Rtc.egl.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer()) }

    fun show(t: VideoTrack?, mirror: Boolean) {
        r.setMirror(mirror)
        if (t === track) return
        track?.let { old -> runCatching { old.removeSink(this) } }
        track = t
        t?.let { runCatching { it.addSink(this) } }
        if (t == null) r.clearImage()
    }
    override fun onFrame(frame: VideoFrame) { if (ready) r.onFrame(frame) }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { r.createEglSurface(st); aspect(w, h); ready = true }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = aspect(w, h)
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        ready = false
        val done = CountDownLatch(1); r.releaseEglSurface { done.countDown() }; done.await(2, TimeUnit.SECONDS)
        return true
    }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    private fun aspect(w: Int, h: Int) { if (w > 0 && h > 0) r.setLayoutAspectRatio(w.toFloat() / h) }

    fun release() { show(null, false); ready = false; r.release() }
}
