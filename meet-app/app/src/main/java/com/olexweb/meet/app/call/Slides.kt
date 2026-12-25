package com.olexweb.meet.app.call

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * Presentation mode (Slides.jsx): a PDF (or pictures) as slides. The phone turns each page into a picture itself
 * (Android's own PDF reader; nothing is uploaded) and shows it in the call's screen lane as a near-still picture, so a
 * slide costs almost no data and looks sharp on weak connections. Everyone sees it the way they see a shared screen.
 */
class Slides private constructor(private val count0: Int, private val draw: (Int) -> Bitmap?, private val shut: () -> Unit) {
    companion object {
        const val W = 1280; const val H = 720
        /** opens the chosen files; null when there's nothing to show */
        fun open(ctx: Context, uris: List<Uri>): Slides? {
            val first = uris.firstOrNull() ?: return null
            val type = ctx.contentResolver.getType(first) ?: ""
            if (type == "application/pdf" || first.toString().lowercase().endsWith(".pdf")) {
                val fd = ctx.contentResolver.openFileDescriptor(first, "r") ?: return null
                val pdf = PdfRenderer(fd)
                if (pdf.pageCount == 0) { pdf.close(); fd.close(); return null }
                return Slides(pdf.pageCount, { n -> synchronized(pdf) { pdf.openPage(n - 1).use { pg ->
                    val s = minOf(W.toFloat() / pg.width, H.toFloat() / pg.height)
                    val b = Bitmap.createBitmap(maxOf(1, Math.round(pg.width * s)), maxOf(1, Math.round(pg.height * s)), Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    pg.render(b, null, Matrix().apply { setScale(s, s) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
                } } }, { runCatching { pdf.close() }; runCatching { fd.close() } })
            }
            val pics = uris.filter { (ctx.contentResolver.getType(it) ?: "").startsWith("image/") }.take(300)
            if (pics.isEmpty()) return null
            return Slides(pics.size, { n -> picture(ctx, pics[n - 1]) }, {})
        }
        private fun picture(ctx: Context, u: Uri): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
            var k = 1; while (o.outWidth / (k * 2) >= W && o.outHeight / (k * 2) >= H) k *= 2
            return ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = k }) }
        }
    }
    val count get() = count0
    var page = 0; private set
    val frames = Rtc.Frames(W, H)
    /** shows page n (1 to count); returns the page now shown */
    fun show(n0: Int): Int {
        val n = n0.coerceIn(1, count0); if (n == page) return page
        val b = runCatching { draw(n) }.getOrNull() ?: return page
        frames.show(b); b.recycle(); page = n; return page
    }
    fun stop() { frames.stop(); shut() }
}
