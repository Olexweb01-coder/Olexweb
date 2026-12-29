package com.olexweb.meet.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.olexweb.meet.app.call.Rtc
import com.olexweb.meet.app.call.Seal
import com.olexweb.meet.app.call.Sealer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A call between two ends inside the app, on the phone itself, through the same encryption hook as real calls
 * (call/Seal.kt + cpp/seal.cpp): sound and pictures both ways, sealed on the way out and opened on arrival. It fails
 * if the phone's call library and the hook don't fit (as on 64-bit ARM before the fix: a crash as the link is made),
 * if nothing gets sealed, or if nothing gets through opened.
 */
@RunWith(AndroidJUnit4::class)
class SealedCallTest {
    private class End(val id: String, val f: PeerConnectionFactory, val other: () -> End) {
        val sealer = Sealer().apply { me = id; sendKid = 1L; key(1L, ByteArray(32) { (it * 7).toByte() }) }
        val frames = AtomicInteger(); val seals = ArrayList<Seal>()
        /** the receiving lanes for sound and pictures (the hook notes when something arrives on a lane and opens) */
        var soundLane = 0; var pictureLane = 0
        fun opened(lane: Int) = sealer.arrived[lane] != null
        lateinit var pc: PeerConnection
        val connected = CountDownLatch(1)
        fun make() {
            val cfg = PeerConnection.RTCConfiguration(emptyList()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
            pc = f.createPeerConnection(cfg, object : PeerConnection.Observer {
                override fun onIceCandidate(c: IceCandidate) { other().pc.addIceCandidate(c) }
                override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { if (s == PeerConnection.PeerConnectionState.CONNECTED) connected.countDown() }
                override fun onTrack(t: RtpTransceiver) { (t.receiver.track() as? VideoTrack)?.addSink { frames.incrementAndGet() } }
                override fun onSignalingChange(s: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
                override fun onIceConnectionReceivingChange(b: Boolean) {}
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
                override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
                override fun onAddStream(s: MediaStream) {}
                override fun onRemoveStream(s: MediaStream) {}
                override fun onDataChannel(d: DataChannel) {}
                override fun onRenegotiationNeeded() {}
            })!!
        }
        /** the calling end makes its lanes; the answering end uses the ones the offer brought (as in a real call) */
        fun lanes(audio: AudioTrack, video: VideoTrack, answering: Boolean) {
            val txs = if (answering) pc.transceivers.onEach { it.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
                else listOf(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).map { pc.addTransceiver(it, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)) }
            for (tx in txs) {
                val v = tx.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO
                val lane = seals.size + 1; if (v) pictureLane = lane else soundLane = lane
                val s = Seal(sealer, v, true, ""); val r = Seal(sealer, v, false, other().id, lane)
                tx.sender.setFrameTransformer(s); tx.receiver.setFrameTransformer(r); seals += s; seals += r   // where 1.0.18 crashed on arm64
                tx.sender.setTrack(if (v) video else audio, false)
            }
        }
    }

    private fun sdp(pc: PeerConnection, offer: Boolean): SessionDescription {
        var out: SessionDescription? = null; val l = CountDownLatch(1)
        val o = object : SdpObserver { override fun onCreateSuccess(d: SessionDescription) { out = d; l.countDown() }; override fun onCreateFailure(e: String?) { l.countDown() }; override fun onSetSuccess() {}; override fun onSetFailure(e: String?) {} }
        if (offer) pc.createOffer(o, MediaConstraints()) else pc.createAnswer(o, MediaConstraints())
        l.await(10, TimeUnit.SECONDS); return out!!
    }
    private fun set(pc: PeerConnection, local: Boolean, d: SessionDescription) {
        val l = CountDownLatch(1)
        val o = object : SdpObserver { override fun onCreateSuccess(d: SessionDescription?) {}; override fun onCreateFailure(e: String?) {}; override fun onSetSuccess() { l.countDown() }; override fun onSetFailure(e: String?) { l.countDown() } }
        if (local) pc.setLocalDescription(o, d) else pc.setRemoteDescription(o, d)
        l.await(10, TimeUnit.SECONDS)
    }
    @Test fun encryptedSoundAndPicturesBothWays() {
        Rtc.app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val f = Rtc.factory
        lateinit var a: End; lateinit var b: End
        a = End("a", f) { b }; b = End("b", f) { a }
        a.make(); b.make()
        // a moving test picture (the same for both ends) and the phone's microphone (silence on a test phone still goes as sound)
        val vs = f.createVideoSource(false); val cam = f.createVideoTrack("cam", vs)
        val mic = f.createAudioTrack("mic", f.createAudioSource(MediaConstraints()))
        a.lanes(mic, cam, false)
        val run = java.util.concurrent.atomic.AtomicBoolean(true)
        val feeder = Thread { var t = 0; while (run.get()) { val buf = JavaI420Buffer.allocate(320, 240)
            val y = buf.dataY; for (i in 0 until y.capacity()) y.put(i, ((i + t * 7) and 0xff).toByte())
            vs.capturerObserver.onFrameCaptured(VideoFrame(buf, 0, System.nanoTime())); buf.release(); t++; Thread.sleep(66) } }
        vs.capturerObserver.onCapturerStarted(true); feeder.start()
        val o = sdp(a.pc, true); set(a.pc, true, o); set(b.pc, false, o); b.lanes(mic, cam, true)
        val ans = sdp(b.pc, false); set(b.pc, true, ans); set(a.pc, false, ans)
        assertTrue("the two ends never connected", a.connected.await(60, TimeUnit.SECONDS) && b.connected.await(60, TimeUnit.SECONDS))
        val until = System.currentTimeMillis() + 120_000
        val done = { listOf(a, b).all { it.frames.get() >= 3 && it.opened(it.soundLane) && it.opened(it.pictureLane) } }
        while (System.currentTimeMillis() < until && !done()) Thread.sleep(500)
        Thread.sleep(3000)
        val report = "a: sealed ${a.sealer.stats[0]} opened ${a.sealer.stats[1]} dropped ${a.sealer.stats[2]} pictures shown ${a.frames.get()} sound opened ${a.opened(a.soundLane)} pictures opened ${a.opened(a.pictureLane)}; " +
            "b: sealed ${b.sealer.stats[0]} opened ${b.sealer.stats[1]} dropped ${b.sealer.stats[2]} pictures shown ${b.frames.get()} sound opened ${b.opened(b.soundLane)} pictures opened ${b.opened(b.pictureLane)}"
        android.util.Log.i("SealedCallTest", report)
        run.set(false); feeder.join()
        for (e in listOf(a, b)) { assertTrue("nothing sealed: $report", e.sealer.stats[0] > 20); assertTrue("nothing opened: $report", e.sealer.stats[1] > 20)
            assertTrue("no sound arrived opened: $report", e.opened(e.soundLane)); assertTrue("no pictures arrived opened: $report", e.opened(e.pictureLane))
            assertTrue("no pictures shown: $report", e.frames.get() >= 3) }
        a.pc.close(); b.pc.close()
    }
}
