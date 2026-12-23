package com.olexweb.meet.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olexweb.meet.app.look.E
import com.olexweb.meet.app.look.Field
import org.json.JSONObject

/** Mark.jsx: a meeting's watermark (Pro), the host's editor with a live preview. */
class MarkState(val meeting: JSONObject) {
    var loaded by mutableStateOf(false)
    var kind by mutableStateOf("off"); var style by mutableStateOf("bg"); var fade by mutableStateOf(15); var text by mutableStateOf("")
    /** The picture: the saved one's address, or a newly picked one as a data: address. */
    var src by mutableStateOf<String?>(null); var data by mutableStateOf<String?>(null)
    var fileName by mutableStateOf("")
    var busy by mutableStateOf(false); var err by mutableStateOf("")
    fun from(x: JSONObject?) {
        if (x == null) { kind = "off"; style = "bg"; fade = 15; text = "" }
        else { kind = x.optString("kind", "off"); style = x.optString("style", "bg"); fade = x.optInt("fade", 15); text = x.optString("text", ""); src = x.str("src") }
        data = null; loaded = true
    }
}

class MarkActions(val close: () -> Unit = {}, val save: () -> Unit = {}, val pick: () -> Unit = {})

private fun E.seg(label: String, value: String, options: List<Pair<String, String>>, onChange: (String) -> Unit) = h("div", "seg", attrs = mapOf("role" to "group", "aria-label" to label)) {
    for ((k, l) in options) h("button", attrs = mapOf("type" to "button", "aria-pressed" to (value == k).toString()), click = { onChange(k) }) { t(l) }
}

/** MarkLayer: what everyone in the room sees (faint over everyone, or small in the top corner). */
fun E.markLayer(kind: String, style: String, fade: Int, text: String, src: String?) {
    if (kind == "off" || kind.isEmpty()) return
    val bg = style != "corner"; val op = minOf(1.0, maxOf(0.05, (if (fade > 0) fade else if (bg) 15 else 80) / 100.0))
    val box = if (bg) mapOf("position" to "absolute", "inset" to "0", "display" to "flex", "align-items" to "center", "justify-content" to "center", "pointer-events" to "none", "z-index" to "4", "opacity" to op.toString(), "padding" to "16px")
        else mapOf("position" to "absolute", "top" to "10px", "right" to "10px", "pointer-events" to "none", "z-index" to "4", "opacity" to op.toString(), "max-width" to "40%")
    h("div", "mt-mark", attrs = mapOf("data-style" to if (bg) "bg" else "corner", "data-kind" to kind, "aria-hidden" to "true"), style = box) {
        if (kind == "image") {
            val st = if (bg) mapOf("max-width" to "55%", "max-height" to "55%", "object-fit" to "contain") else mapOf("display" to "block", "max-width" to "120px", "max-height" to "56px", "object-fit" to "contain")
            if (src != null) { draw("img", "", st) { m -> MarkPicture(src, m) }; kids.last().nat = { MarkPics.got[src]?.let { it.width to it.height } } }
        } else h("span", style = if (bg) mapOf("font-size" to "clamp(18px, 8cqw, 110px)", "font-weight" to "800", "color" to "#fff", "text-align" to "center", "line-height" to "1.1", "word-break" to "break-word")
            else mapOf("display" to "block", "font-size" to "15px", "font-weight" to "700", "color" to "#fff", "background" to "rgba(0,0,0,.4)", "padding" to "4px 10px", "border-radius" to "8px", "white-space" to "nowrap", "overflow" to "hidden", "text-overflow" to "ellipsis")) { t(text) }
    }
}

fun E.markSheet(s: MarkState, locked: Boolean, a: MarkActions) {
    if (!s.loaded) { sheet("Watermark", a.close) { if (s.err.isNotEmpty()) h("p", attrs = mapOf("role" to "alert"), style = mapOf("color" to "#ff8f8f", "margin" to "0")) { t(s.err) } else h("p", "dim") { t("Loading\u2026") } }; return }
    sheet("Watermark: " + s.meeting.optString("title"), a.close, wide = true) {
        h("div", "stack") {
            if (locked) h("p", "dim") { t("Watermarks are part of Pro. Go Pro to put your logo on your meetings.") }
            seg("What to show", s.kind, listOf("off" to "Nothing", "image" to "Logo or photo", "text" to "Text")) { s.kind = it }
            if (s.kind == "image") fld("Logo or photo", "PNG with a see-through background looks best for logos.") {
                h("input", "in", attrs = mapOf("type" to "file", "accept" to "image/png,image/jpeg,image/webp"), click = a.pick).field = Field(s.fileName, "file", {}, null, "markfile")
            }
            if (s.kind == "text") fld("Text") { h("input", "in", attrs = mapOf("maxlength" to "60", "placeholder" to "Grace Academy")).field = Field(s.text, "text", { s.text = it.take(60) }, null, "marktext") }
            if (s.kind != "off") {
                seg("Where", s.style, listOf("bg" to "Faint, over everyone", "corner" to "Small, in the top corner")) { s.style = it; s.fade = if (it == "bg") 15 else 80 }
                fld("How strong: ${s.fade}%") { h("input", attrs = mapOf("type" to "range", "min" to "5", "max" to "100", "step" to "5", "value" to s.fade.toString())).field = Field(s.fade.toString(), "range", { v -> v.toIntOrNull()?.let { s.fade = it } }, null, "markfade") }
            }
            h("div", attrs = mapOf("aria-label" to "Preview"), style = mapOf("position" to "relative", "aspect-ratio" to "16 / 9", "border-radius" to "14px", "overflow" to "hidden", "background" to "#0a0b0a", "container-type" to "size", "display" to "grid", "grid-template-columns" to "1fr 1fr", "gap" to "6px", "padding" to "6px")) {
                listOf("#8fe36a", "#6cc4ff", "#ff9b7a", "#b9a3ff").forEachIndexed { i, c ->
                    h("div", style = mapOf("background" to "#1d211c", "border-radius" to "10px", "display" to "flex", "align-items" to "center", "justify-content" to "center")) {
                        h("span", style = mapOf("width" to "44px", "height" to "44px", "border-radius" to "22px", "background" to c, "color" to "#0a0b0a", "font-weight" to "800", "display" to "flex", "align-items" to "center", "justify-content" to "center")) { t("ABCD"[i].toString()) }
                    }
                }
                markLayer(s.kind, s.style, s.fade, s.text.ifEmpty { if (s.kind == "text") "Your text" else "" }, s.data ?: s.src)
            }
            h("small", "dim") { t("Preview. Everyone in the meeting sees it, and it\u2019s in your video recording. People already in the call see a change when they rejoin.") }
            if (s.err.isNotEmpty()) h("p", attrs = mapOf("role" to "alert"), style = mapOf("color" to "#ff8f8f", "margin" to "0")) { t(s.err) }
            val off = s.busy || (locked && s.kind != "off")
            h("div", "row-btns") {
                h("button", "btn go", attrs = if (off) mapOf("disabled" to "") else emptyMap(), click = if (off) null else a.save) { t(if (s.busy) "Saving\u2026" else "Save") }
                h("button", "btn quiet", attrs = mapOf("type" to "button"), click = a.close) { t("Cancel") }
            }
        }
    }
}

/** The watermark's picture: a saved one from the server, or a newly picked one (a data: address). */
internal object MarkPics {
    val got = mutableStateMapOf<String, Bitmap>()
    fun load(src: String): Bitmap? = if (src.startsWith("data:")) runCatching { val b = android.util.Base64.decode(src.substringAfter(","), android.util.Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size) }.getOrNull() else Photos.load(src)
}

@Composable
private fun MarkPicture(src: String, m: Modifier) {
    val bmp = MarkPics.got[src]
    if (bmp == null) LaunchedEffect(src) { withContext(Dispatchers.IO) { MarkPics.load(src) }?.let { MarkPics.got[src] = it } }
    else Image(bmp.asImageBitmap(), null, m.fillMaxSize(), contentScale = ContentScale.Fit)
}
