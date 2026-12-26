package com.olexweb.meet.app.call

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Recording a meeting on the host's own phone (recorder.js, part for part; no server, no storage cost).
 *  - Audio only: an MP3 that plays everywhere, 64 kbps mono (96 for High), written to the phone as it goes, so a crash
 *    loses nothing: an unfinished one is saved the next time.
 *  - Video and audio: the stage drawn into a 1280×720 picture 15 times a second (cameras, or initials and names, the
 *    speaker's green edge, a shared screen large with people below), with every voice: an MP4.
 *  - For AI notes, a small audio-only recording (32 kbps) runs alongside, kept as complete 5-minute pieces.
 * Pausing records nothing until it resumes; the length doesn't include the pause.
 */
class Recorder(private val ctx: Context, val title: String, val audioOnly: Boolean, val code: String?, kbps: Int = 64,
               val notesOnly: Boolean = false, @Volatile var stage: (() -> Stage)? = null) {
    class Tile(val name: String, val host: Boolean, val initials: String, val tone: Int, val speaking: Boolean, val video: VideoTrack?)
    class Stage(val tiles: List<Tile>, val share: VideoTrack?)

    companion object {
        const val W = 1280; const val H = 720; const val PAD = 16f; const val GAP = 12f; const val FOOT = 34f
        val NOTES_MS = 5 * 60_000L
        fun fileName(title: String, at: Long, audioOnly: Boolean, ext: String): String {
            val t = title.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "").replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { "Meeting" }
            return t + " " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.UK).format(Date(at)) + (if (audioOnly) " (audio)" else "") + "." + ext
        }
        fun dir(ctx: Context) = File(ctx.filesDir, "rec").apply { mkdirs() }
        fun notesDir(ctx: Context, code: String) = File(ctx.filesDir, "notes/" + code.filter { it.isLetter() || it == '-' }).apply { mkdirs() }
        /** recordings left unsaved (the app closed mid-way): saved to Downloads now; returns their names */
        fun rescue(ctx: Context): List<String> = (dir(ctx).listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") && it.nameWithoutExtension != RecHold.held?.r?.id && it.nameWithoutExtension !in Recorder.live }.mapNotNull { m ->
            runCatching {
                val j = JSONObject(m.readText()); val f = File(dir(ctx), j.getString("file"))
                val ok = f.exists() && f.length() > 0 && (f.extension != "mp4" || runCatching { android.media.MediaExtractor().apply { setDataSource(f.path) }.let { x -> val n = x.trackCount; x.release(); n > 0 } }.getOrDefault(false))
                if (ok) { val name = fileName(j.optString("title"), j.optLong("startedAt"), j.optBoolean("audioOnly"), f.extension); save(ctx, f, name, j.optString("mime")); f.delete(); m.delete(); name }
                else { f.delete(); m.delete(); null }
            }.getOrNull()
        }
        /** into the phone's Downloads */
        fun save(ctx: Context, f: File, name: String, mime: String) {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime); put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS) }
                val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no place")
                ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            } else {
                @Suppress("DEPRECATION") val d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                f.copyTo(File(d, name), overwrite = true)
            }
        }
        /** the AI notes pieces kept for a meeting, in order */
        fun notesParts(ctx: Context, code: String): List<Pair<File, JSONObject>> = (notesDir(ctx, code).listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") }
            .mapNotNull { m -> runCatching { val j = JSONObject(m.readText()); File(m.parentFile, j.getString("file")).takeIf { it.exists() }?.let { it to j } }.getOrNull() }
            .sortedWith(compareBy({ it.second.optLong("startedAt") }, { it.second.optInt("part") }))
        /** recordings running in this app now (never rescued) */
        val live = java.util.Collections.synchronizedSet(HashSet<String>())
        fun dropNotes(ctx: Context, code: String) { notesDir(ctx, code).deleteRecursively() }
    }

    private val kbps = if (kbps == 96) 96 else 64
    val id = "r" + System.currentTimeMillis().toString(36) + (1..4).map { "abcdefghijklmnopqrstuvwxyz0123456789"[(Math.random() * 36).toInt()] }.joinToString("")
    var startedAt = 0L; private set
    @Volatile var paused = 0L; private set
    @Volatile private var pausedMs = 0L
    @Volatile private var running = false
    private var clock: Thread? = null
    private var file: File? = null; private var meta: File? = null; private var mime = ""
    // audio-only: MP3
    private var mp3 = 0L; private var mp3Out: FileOutputStream? = null
    // video: the stage, drawn and encoded
    private var muxer: MediaMuxer? = null; private var venc: MediaCodec? = null; private var aenc: MediaCodec? = null
    private var vTrack = -1; private var aTrack = -1; private var muxing = false; private val muxLock = Object()
    private var surface: android.view.Surface? = null; private var samplesOut = 0L
    private val sinks = HashMap<VideoTrack, Grab>()
    // AI notes pieces
    private var part = 0; private var notes: Piece? = null
    private var tap: Tap.Reader? = null; private var vBase = -1L

    /** the latest picture of one camera or screen, at most the size it's drawn */
    private class Grab : VideoSink {
        @Volatile var frame: VideoFrame? = null
        override fun onFrame(f: VideoFrame) { f.retain(); val old = frame; frame = f; old?.release() }
        fun drop() { frame?.release(); frame = null }
    }
    /** one 5-minute AAC piece for AI notes */
    private inner class Piece(val n: Int) {
        val at = System.currentTimeMillis()
        val f = File(notesDir(ctx, code!!), "$id-$n.m4a")
        val enc: MediaCodec = aac(32_000)
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var track = -1; var samples = 0L
        fun feed(pcm: ShortArray) { samples = feedAac(enc, pcm, samples) { buf, info, fmt -> if (fmt != null) { track = mux.addTrack(fmt); mux.start() } else if (track >= 0) mux.writeSampleData(track, buf!!, info!!) } }
        fun finish() {
            runCatching { endAac(enc, samples) { buf, info, fmt -> if (fmt != null) { track = mux.addTrack(fmt); mux.start() } else if (track >= 0) mux.writeSampleData(track, buf!!, info!!) } }
            runCatching { enc.stop() }; runCatching { enc.release() }
            val ok = track >= 0
            runCatching { if (ok) mux.stop() }; runCatching { mux.release() }
            if (ok && f.length() > 0) File(f.parentFile, "$id-$n.json").writeText(JSONObject().put("file", f.name).put("code", code).put("rec", id).put("part", n).put("mime", "audio/mp4").put("title", title).put("startedAt", at).put("at", System.currentTimeMillis()).toString())
            else f.delete()
        }
    }

    private fun aac(bps: Int): MediaCodec {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Tap.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, bps); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384) }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply { configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
    }
    /** pushes sound into an AAC encoder and hands on what comes out; returns the samples fed so far */
    private fun feedAac(enc: MediaCodec, pcm: ShortArray, fed0: Long, out: (java.nio.ByteBuffer?, MediaCodec.BufferInfo?, MediaFormat?) -> Unit): Long {
        var fed = fed0; var off = 0
        while (off < pcm.size) {
            val i = enc.dequeueInputBuffer(10_000); if (i < 0) break
            val b = enc.getInputBuffer(i)!!; b.clear()
            val n = minOf(pcm.size - off, b.remaining() / 2)
            for (k in 0 until n) b.putShort(pcm[off + k])
            enc.queueInputBuffer(i, 0, n * 2, fed * 1_000_000L / Tap.RATE, 0); fed += n; off += n
            drain(enc, out)
        }
        return fed
    }
    private fun endAac(enc: MediaCodec, fed: Long, out: (java.nio.ByteBuffer?, MediaCodec.BufferInfo?, MediaFormat?) -> Unit) {
        val i = enc.dequeueInputBuffer(50_000); if (i >= 0) enc.queueInputBuffer(i, 0, 0, fed * 1_000_000L / Tap.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < 1500) { if (drain(enc, out, 20_000)) break }
    }
    /** true at the end of the stream */
    private fun drain(enc: MediaCodec, out: (java.nio.ByteBuffer?, MediaCodec.BufferInfo?, MediaFormat?) -> Unit, wait: Long = 0): Boolean {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val o = enc.dequeueOutputBuffer(info, wait)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { out(null, null, enc.outputFormat); continue }
            if (o < 0) return false
            val b = enc.getOutputBuffer(o)!!
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
            if (info.size > 0) { b.position(info.offset); b.limit(info.offset + info.size); out(b, info, null) }
            enc.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    fun start() {
        startedAt = System.currentTimeMillis(); tap = Tap.open()
        if (!notesOnly) {
            if (audioOnly) {
                mime = "audio/mpeg"; file = File(dir(ctx), "$id.mp3")
                mp3 = Mp3.open(Tap.RATE, kbps); if (mp3 == 0L) error("This phone can\u2019t record MP3.")
                mp3Out = FileOutputStream(file!!)
            } else {
                mime = "video/mp4"; file = File(dir(ctx), "$id.mp4")
                muxer = MediaMuxer(file!!.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, 900_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, 15); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2) }
                venc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply { configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); surface = createInputSurface(); start() }
                aenc = aac(64_000)
            }
            meta = File(dir(ctx), "$id.json").apply { writeText(JSONObject().put("file", file!!.name).put("title", title).put("audioOnly", audioOnly).put("mime", mime).put("startedAt", startedAt).put("code", code ?: JSONObject.NULL).toString()) }
        }
        if (code != null) notes = Piece(part++)
        running = true; live += id
        clock = thread(name = "meet-rec") { loop() }
    }
    private fun loop() {
        val t0 = System.nanoTime(); var made = 0L; var lastFrame = 0L
        while (running) {
            Thread.sleep(20)
            val due = (System.nanoTime() - t0) / 1_000L * Tap.RATE / 1_000_000L
            val n = (due - made).toInt().coerceAtMost(Tap.RATE); if (n <= 0) continue
            made += n
            val pcm = tap!!.read(n)
            if (paused != 0L) continue
            runCatching { sound(pcm) }
            if (!audioOnly && !notesOnly && System.currentTimeMillis() - lastFrame >= 66) { lastFrame = System.currentTimeMillis(); runCatching { draw() } }
            val p = notes
            if (p != null && System.currentTimeMillis() - p.at - pausedNotes >= NOTES_MS) { pausedNotes = 0; notes = Piece(part++); thread { p.finish() } }
        }
    }
    private var pausedNotes = 0L
    private val mp3Buf = ByteArray(Tap.RATE * 2)
    private fun sound(pcm: ShortArray) {
        if (!notesOnly) {
            if (audioOnly) { val k = Mp3.encode(mp3, pcm, pcm.size, mp3Buf); if (k > 0) mp3Out?.write(mp3Buf, 0, k) }
            else aenc?.let { e -> samplesOut = feedAac(e, pcm, samplesOut) { b, i, f -> mux(false, b, i, f) } }
        }
        notes?.feed(pcm)
    }
    private fun mux(video: Boolean, b: java.nio.ByteBuffer?, info: MediaCodec.BufferInfo?, fmt: MediaFormat?) = synchronized(muxLock) {
        val m = muxer ?: return@synchronized
        if (fmt != null) { if (video) vTrack = m.addTrack(fmt) else aTrack = m.addTrack(fmt); if (vTrack >= 0 && aTrack >= 0 && !muxing) { m.start(); muxing = true }; return@synchronized }
        if (!muxing) return@synchronized
        if (video) {   // the picture's clock leaves out the time spent paused, like the sound's
            if (vBase < 0) vBase = info!!.presentationTimeUs
            info!!.presentationTimeUs = maxOf(0L, info.presentationTimeUs - vBase - pausedMs * 1000)
        }
        m.writeSampleData(if (video) vTrack else aTrack, b!!, info!!)
    }

    // ---------- one picture of the stage, laid out like the host's screen ----------
    /** the website draws with Hubot Sans at its normal width (the canvas has no font-stretch) */
    private val faces = HashMap<Int, Typeface>()
    private fun face(w: Int) = faces.getOrPut(w) { if (android.os.Build.VERSION.SDK_INT < 26) return@getOrPut Typeface.DEFAULT_BOLD; runCatching { Typeface.Builder(ctx.assets, "fonts/hubot.ttf").setFontVariationSettings("'wght' $w").build() }.getOrNull() ?: Typeface.DEFAULT_BOLD }
    private fun paint(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
    private fun draw() {
        val s = surface ?: return; val st = stage?.invoke()
        if (st != null) {
            val wanted = (st.tiles.mapNotNull { it.video } + listOfNotNull(st.share)).toSet()
            for ((t, g) in sinks.toList()) if (t !in wanted) { runCatching { t.removeSink(g) }; g.drop(); sinks.remove(t) }
            for (t in wanted) if (t !in sinks) { val g = Grab(); sinks[t] = g; runCatching { t.addSink(g) } }
        }
        val c: Canvas = if (Build.VERSION.SDK_INT >= 23) s.lockHardwareCanvas() else s.lockCanvas(null)
        try { drawStage(c, st, { t -> sinks[t]?.frame }) } finally { s.unlockCanvasAndPost(c) }
        venc?.let { e -> drain(e, { b, i, f -> mux(true, b, i, f) }) }
    }
    /** one frame, as recorder.js draw(): frames come from [pic] (null = initials) */
    internal fun drawStage(c: Canvas, st: Stage?, pic: (VideoTrack) -> VideoFrame?) {
            c.drawColor(Color.parseColor("#0a0b0a"))
            if (st != null) {
                val ax = PAD; val ay = PAD; val aw = W - PAD * 2; val ah = H - PAD * 2 - FOOT
                val share = st.share?.let { pic(it) }
                if (share != null) {
                    val stripH = if (st.tiles.isNotEmpty()) Math.round(ah * 0.2f).toFloat() else 0f
                    video(c, share, ax, ay, aw, ah - if (stripH > 0) stripH + GAP else 0f, false)
                    val n = minOf(st.tiles.size, 5); val tw = minOf(stripH * 16 / 9, (aw - GAP * (n - 1)) / maxOf(1, n))
                    st.tiles.take(n).forEachIndexed { i, el -> tile(c, el, pic, ax + i * (tw + GAP), ay + ah - stripH, tw, stripH) }
                } else if (st.tiles.isNotEmpty()) {
                    val n = st.tiles.size; val cols = if (n == 1) 1 else if (n <= 4) 2 else if (n <= 9) 3 else if (n <= 16) 4 else 5; val rows = (n + cols - 1) / cols
                    var tw = (aw - GAP * (cols - 1)) / cols; var th = tw * 9 / 16
                    if (th * rows + GAP * (rows - 1) > ah) { th = (ah - GAP * (rows - 1)) / rows; tw = th * 16 / 9 }
                    val gx = ax + (aw - (tw * cols + GAP * (cols - 1))) / 2; val gy = ay + (ah - (th * rows + GAP * (rows - 1))) / 2
                    st.tiles.forEachIndexed { i, el ->
                        val row = i / cols; val inRow = minOf(cols, n - row * cols); val off = (cols - inRow) * (tw + GAP) / 2
                        tile(c, el, pic, gx + off + (i % cols) * (tw + GAP), gy + row * (th + GAP), tw, th)
                    }
                }
            }
            val p = paint(Color.argb(140, 242, 239, 233)).apply { typeface = face(600); textSize = 15f }
            val y = H - FOOT / 2 - 2 - (p.ascent() + p.descent()) / 2
            c.drawText(title.ifEmpty { "Meeting" }, PAD + 4, y, p)
            p.textAlign = Paint.Align.RIGHT; c.drawText("olexweb.com", W - PAD - 4, y, p)
    }
    private fun round(x: Float, y: Float, w: Float, h: Float, r: Float) = Path().apply { addRoundRect(RectF(x, y, x + w, y + h), r, r, Path.Direction.CW) }
    private fun video(c: Canvas, f: VideoFrame, x: Float, y: Float, w: Float, h: Float, cover: Boolean) {
        c.save(); val clip = round(x, y, w, h, 18f); c.drawPath(clip, paint(Color.BLACK)); c.clipPath(clip)
        val rot = f.rotation; val vw = if (rot % 180 == 0) f.rotatedWidth else f.rotatedWidth; val vh = f.rotatedHeight
        val s = if (cover) maxOf(w / vw, h / vh) else minOf(w / vw, h / vh); val dw = vw * s; val dh = vh * s
        bitmap(f, Math.round(dw).coerceAtMost(W), Math.round(dh).coerceAtMost(H))?.let { b -> c.drawBitmap(b, null, RectF(x + (w - dw) / 2, y + (h - dh) / 2, x + (w + dw) / 2, y + (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG)); b.recycle() }
        c.restore()
    }
    /** a camera picture as a bitmap at about the size it's drawn (worked out on the phone, BT.601) */
    private fun bitmap(f: VideoFrame, w0: Int, h0: Int): Bitmap? = runCatching {
        val rot = f.rotation; val sw = if (rot % 180 == 0) w0 else h0; val sh = if (rot % 180 == 0) h0 else w0
        val bw = maxOf(2, minOf(sw, f.buffer.width)) and 1.inv(); val bh = maxOf(2, minOf(sh, f.buffer.height)) and 1.inv()
        val sc = f.buffer.cropAndScale(0, 0, f.buffer.width, f.buffer.height, bw, bh); val y = sc.toI420(); sc.release()
        try {
            val w = y!!.width; val h = y.height; val px = IntArray(w * h)
            val Y = y.dataY; val U = y.dataU; val V = y.dataV; val sy = y.strideY; val su = y.strideU; val sv = y.strideV
            for (j in 0 until h) for (i in 0 until w) {
                val yy = (Y.get(j * sy + i).toInt() and 0xff) - 16; val u = (U.get((j shr 1) * su + (i shr 1)).toInt() and 0xff) - 128; val v = (V.get((j shr 1) * sv + (i shr 1)).toInt() and 0xff) - 128
                val r = (1.164f * yy + 1.596f * v).toInt().coerceIn(0, 255); val g = (1.164f * yy - 0.392f * u - 0.813f * v).toInt().coerceIn(0, 255); val b = (1.164f * yy + 2.017f * u).toInt().coerceIn(0, 255)
                px[j * w + i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            }
            val b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            if (rot == 0) b else Bitmap.createBitmap(b, 0, 0, w, h, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true).also { b.recycle() }
        } finally { y?.release() }
    }.getOrNull()
    private fun tile(c: Canvas, el: Tile, pic: (VideoTrack) -> VideoFrame?, x: Float, y: Float, w: Float, h: Float) {
        val f = el.video?.let { pic(it) }
        if (f != null) video(c, f, x, y, w, h, true)
        else {
            c.drawPath(round(x, y, w, h, 18f), paint(Color.parseColor("#151815")))
            val r = minOf(w, h) * 0.2f
            c.drawCircle(x + w / 2, y + h / 2, r, paint(el.tone))
            val p = paint(Color.parseColor("#0a0b0a")).apply { typeface = face(750); textSize = Math.round(r * 0.8f).toFloat(); textAlign = Paint.Align.CENTER }
            c.drawText(el.initials.ifEmpty { "?" }, x + w / 2, y + h / 2 + 1 - (p.ascent() + p.descent()) / 2, p)
        }
        if (el.speaking) c.drawPath(round(x + 1.5f, y + 1.5f, w - 3, h - 3, 17f), paint(Color.argb(230, 143, 227, 106)).apply { style = Paint.Style.STROKE; strokeWidth = 3f })
        val label = el.name.ifEmpty { "Guest" } + if (el.host) "  Host" else ""; val fs = if (h < 160) 12f else 14f
        val p = paint(Color.parseColor("#f2efe9")).apply { typeface = face(600); textSize = fs }
        val lw = minOf(p.measureText(label) + 20, w - 16); val lh = fs + 12
        c.save(); val pill = round(x + 8, y + h - lh - 8, lw, lh, lh / 2); c.drawPath(pill, paint(Color.argb(173, 10, 11, 10))); c.clipPath(pill)
        c.drawText(label, x + 18, y + h - 8 - lh / 2 + 1 - (p.ascent() + p.descent()) / 2, p); c.restore()
    }

    fun pause() { if (paused == 0L) paused = System.currentTimeMillis() }
    fun resume() { val p = paused; if (p == 0L) return; val gap = System.currentTimeMillis() - p; pausedMs += gap; pausedNotes += gap; paused = 0 }
    /** stops and saves to Downloads; returns the file's name (null when nothing was recorded) and the notes pieces made */
    fun stop(): Pair<String?, Int> {
        if (paused != 0L) resume()
        running = false; runCatching { clock?.join(2000) }; live -= id
        tap?.close(); tap = null
        notes?.let { runCatching { it.finish() } }; notes = null
        for ((t, g) in sinks) { runCatching { t.removeSink(g) }; g.drop() }; sinks.clear()
        if (notesOnly) return null to part
        var name: String? = null
        runCatching {
            if (audioOnly) { val k = Mp3.flush(mp3, mp3Buf); if (k > 0) mp3Out?.write(mp3Buf, 0, k); mp3Out?.close(); Mp3.close(mp3); mp3 = 0 }
            else {
                aenc?.let { e -> runCatching { endAac(e, samplesOut) { b, i, f -> mux(false, b, i, f) } }; runCatching { e.stop() }; e.release() }
                venc?.let { e -> runCatching { e.signalEndOfInputStream(); val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < 1500) { if (drain(e, { b, i, f -> mux(true, b, i, f) }, 20_000)) break } }; runCatching { e.stop() }; e.release() }
                surface?.release()
                synchronized(muxLock) { runCatching { if (muxing) muxer?.stop() }; runCatching { muxer?.release() } }
            }
            val f = file!!
            if (f.length() > 0 && (audioOnly || muxing)) { name = fileName(title, startedAt, audioOnly, f.extension); save(ctx, f, name!!, mime) }
            f.delete(); meta?.delete()
        }
        return name to part
    }
}

/**
 * recHold.js: the host's recording while they're out of the meeting (Leave by mistake, the call screen closed, or the
 * call dropped): it pauses instead of stopping and waits for up to 10 minutes. Joining the same meeting again within
 * that time carries on in the same file; after 10 minutes it stops and saves, as it always did.
 */
object RecHold {
    class Held(val code: String, val r: Recorder, val at: Long, val pausedAt: Long, val pausedTotal: Long, val until: Long)
    @Volatile var held: Held? = null; private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val timer = Runnable { finish(null) {} }
    /** what the call screen saved, for the toast */
    var saved: (String?) -> Unit = {}
    fun hold(code: String, r: Recorder, at: Long, pausedAt: Long, pausedTotal: Long): Long {
        held?.let { finish(null) {} }
        r.pause(); r.stage = null
        val h = Held(code, r, at, if (pausedAt != 0L) pausedAt else System.currentTimeMillis(), pausedTotal, System.currentTimeMillis() + Engine.HOST_HOLD_MS)
        held = h; main.postDelayed(timer, Engine.HOST_HOLD_MS)
        return h.until
    }
    fun heldFor(code: String): Held? = held?.takeIf { it.code == code && System.currentTimeMillis() < it.until }
    fun take(code: String): Held? { val h = heldFor(code) ?: return null; held = null; main.removeCallbacks(timer); return h }
    /** stops and saves the held recording now (10 minutes passed, or the host chose to save it); done gets the file name */
    fun finish(code: String?, done: (Pair<String?, Int>?) -> Unit) {
        val h = held; if (h == null || (code != null && h.code != code)) { done(null); return }
        held = null; main.removeCallbacks(timer)
        kotlin.concurrent.thread { val f = runCatching { h.r.stop() }.getOrNull(); main.post { done(f); if (code == null) saved(f?.first) } }
    }
}
