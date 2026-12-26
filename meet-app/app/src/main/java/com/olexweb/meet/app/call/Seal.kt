package com.olexweb.meet.app.call

import org.webrtc.FrameTransformer

/**
 * One sender's or receiver's hook in the call library: every frame passes through [run] (from the small native part,
 * src/main/cpp/seal.cpp), sealed on the way out and opened on the way in, the same bytes as the browsers. Cameras go
 * as VP8, so a picture's first byte says whether it is a key frame.
 */
class Seal(private val sealer: Sealer, private val video: Boolean, private val send: Boolean, private val peer: String, val lane: Int = 0) : FrameTransformer {
    private var ptr = make()
    override fun getNativeFrameTransformer(): Long = ptr

    @Suppress("unused")   // called from seal.cpp
    fun run(data: ByteArray): ByteArray? {
        val key = video && data.isNotEmpty() && (data[0].toInt() and 1) == 0
        return runCatching { if (send) sealer.seal(data, video, true, key) else sealer.open(data, peer, video, true, key)?.also { if (lane != 0) sealer.arrived[lane] = System.currentTimeMillis() } }.getOrNull()
    }
    /** the library keeps its own hold while it still uses the hook */
    fun dispose() { if (ptr != 0L) { free(ptr); ptr = 0L } }

    private external fun make(): Long
    private external fun free(p: Long)
    companion object { init { System.loadLibrary("meetseal") } }
}
