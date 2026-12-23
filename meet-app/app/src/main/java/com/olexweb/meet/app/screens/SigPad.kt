package com.olexweb.meet.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.olexweb.meet.app.look.E

/** EarnPage.jsx SignaturePad: a 460 × 130 drawing surface (its own pixels), lines 2.6 wide, round, in #1b3a8a. */
class SigPad {
    val lines = mutableStateListOf<List<Offset>>()
    var has by mutableStateOf(false)
    fun clear() { lines.clear(); has = false }
    /** canvas.toDataURL('image/png'): the drawing on a clear 460 × 130 picture */
    fun png(): String {
        val bm = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bm)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.6f; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; color = INK }
        for (l in lines) if (l.size > 1) c.drawPath(android.graphics.Path().apply { moveTo(l[0].x, l[0].y); for (o in l.drop(1)) lineTo(o.x, o.y) }, p)
        val out = java.io.ByteArrayOutputStream(); bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return "data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }
    companion object { const val W = 460; const val H = 130; const val INK = 0xff1b3a8a.toInt() }
}

internal fun E.sigPad(pad: SigPad, onDone: (String) -> Unit) = h("div", "sigpad") {
    draw("canvas", "", mapOf()) { m ->
        Canvas(m.pointerInput(pad) {
            fun at(o: Offset) = Offset(o.x / size.width * SigPad.W, o.y / size.height * SigPad.H)
            detectDragGestures(onDragStart = { o -> pad.lines.add(listOf(at(o))) }) { ch, _ ->
                val i = pad.lines.lastIndex; if (i >= 0) { pad.lines[i] = pad.lines[i] + at(ch.position); pad.has = true }
            }
        }) {
            val k = size.width / SigPad.W
            for (l in pad.lines) if (l.size > 1) drawPath(Path().apply { moveTo(l[0].x * k, l[0].y * k); for (o in l.drop(1)) lineTo(o.x * k, o.y * k) }, Color(SigPad.INK), style = Stroke(2.6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
    h("div", "row-btns") {
        h("button", "btn sm", attrs = mapOf("type" to "button"), click = { pad.clear() }) { t("Clear") }
        h("button", "btn sm go", attrs = mapOf("type" to "button") + if (!pad.has) mapOf("disabled" to "") else emptyMap(), click = { if (pad.has) onDone(pad.png()) }) { t("Use this signature") }
    }
}
