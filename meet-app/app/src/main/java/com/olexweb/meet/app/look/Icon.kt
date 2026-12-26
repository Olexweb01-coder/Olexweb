package com.olexweb.meet.app.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** <I n="..."/>: Meet's line icon, drawn on its 24 grid with the element's size, stroke and colour (svg.i). */
@Composable
fun Icon(name: String, st: Style, modifier: Modifier = Modifier) {
    val w = st.px("width") ?: 20f; val h = st.px("height") ?: w
    val stroke = st["stroke-width"]?.toFloatOrNull() ?: 1.9f
    val col = Color(st.color("stroke")?.takeIf { st["stroke"] != "currentColor" } ?: st.color() ?: 0xff000000.toInt())
    val fill = st["fill"]?.takeIf { it != "none" }?.let { if (it == "currentColor") col else CssValue.color(it)?.let { c -> Color(c) } }
    val paths = remember(name) { SvgShapes.parse(IconData.svg[name] ?: name.takeIf { it.startsWith("<") } ?: "") }
    val off = dashOffset(st)
    val dash = st["stroke-dasharray"]?.removeSuffix("px")?.toFloatOrNull()?.let { d -> androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(d, d), off()) }
    Canvas(modifier.size(w.dp, h.dp)) {
        val k = size.width / 24f
        scale(k, k, Offset.Zero) {
            for (p in paths) {
                if (p.cls.isNotEmpty()) { val (cf, cs) = SvgShapes.classPaint(p.cls)
                    fun c(v: String?) = when (v) { null -> null; "none" -> null; "currentColor" -> col; else -> CssValue.color(v)?.let { Color(it) } }
                    if (cf != null || cs != null) {
                        c(cf ?: "none")?.let { drawPath(p.path, it) }
                        (if (cs == null) col else c(cs))?.let { drawPath(p.path, it, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                        continue } }
                if (fill != null || p.filled) drawPath(p.path, fill ?: col)
                drawPath(p.path, col, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
            }
        }
    }
}

/** stroke-dashoffset, moved by the element's keyframes (the tick on the thank-you page draws itself) */
@Composable
private fun dashOffset(st: Style): () -> Float {
    val base = st["stroke-dashoffset"]?.removeSuffix("px")?.toFloatOrNull() ?: 0f
    if (st["stroke-dasharray"] == null || Anim.off) return { base }
    val spec = remember(st) { Anim.of(st) } ?: return { base }
    val to = CssData.keyframes[spec.name]?.lastOrNull { it.second.any { p -> p.first == "stroke-dashoffset" } }?.second?.first { it.first == "stroke-dashoffset" }?.second?.removeSuffix("px")?.toFloatOrNull() ?: return { base }
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    if (Anim.frozenAt == null) androidx.compose.runtime.LaunchedEffect(spec) {
        val start = androidx.compose.runtime.withFrameMillis { it }; val end = spec.delay + spec.dur * spec.count
        while (true) { val t = androidx.compose.runtime.withFrameMillis { it } - start; now = t; if (t > end) break }
    }
    val p = Anim.progress(spec, (Anim.frozenAt ?: now).toFloat()) ?: return { base }
    val e = spec.ease(p); return { base + (to - base) * e }
}

/** The few SVG shapes Meet's icons use: path, rect (rounded), circle, line, polyline. */
object SvgShapes {
    /** cls: the shape's own classes (Meet styles them: .mt svg .mt-fill, .mt svg .mt-gold). */
    class Shape(val path: Path, val filled: Boolean, val fill: String? = null, val cls: List<String> = emptyList())
    /** fill and stroke a shape's classes give it, from Meet's style sheet (later rules win). */
    private val memo = java.util.concurrent.ConcurrentHashMap<List<String>, Pair<String?, String?>>()
    fun classPaint(cls: List<String>): Pair<String?, String?> = memo.getOrPut(cls) { classPaint0(cls) }
    private fun classPaint0(cls: List<String>): Pair<String?, String?> {
        var f: String? = null; var s: String? = null
        if (cls.isEmpty()) return f to s
        for (r in CssData.rules) { if (r.media.isNotEmpty()) continue
            val c = Regex("^\\.mt svg \\.([a-z0-9-]+)$").find(r.selector)?.groupValues?.get(1) ?: continue
            if (c in cls) r.props.forEach { (k, v) -> if (k == "fill") f = v; if (k == "stroke") s = v } }
        return f to s
    }
    fun parse(svg: String): List<Shape> {
        val out = mutableListOf<Shape>()
        Regex("<(path|rect|circle|line|polyline|ellipse)([^>]*)/?>").findAll(svg).forEach { m ->
            val a = Regex("([a-z-]+)=\"([^\"]*)\"").findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
            fun f(k: String) = a[k]?.toFloatOrNull() ?: 0f
            val filled = a["fill"]?.let { it != "none" } == true
            val p = when (m.groupValues[1]) {
                "path" -> PathParser().parsePathString(a["d"] ?: "").toPath()
                "rect" -> { val rx = a["rx"]?.toFloatOrNull() ?: 0f; Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(f("x"), f("y"), f("x") + f("width"), f("y") + f("height"), androidx.compose.ui.geometry.CornerRadius(rx, a["ry"]?.toFloatOrNull() ?: rx))) } }
                "circle" -> Path().apply { addOval(androidx.compose.ui.geometry.Rect(f("cx") - f("r"), f("cy") - f("r"), f("cx") + f("r"), f("cy") + f("r"))) }
                "ellipse" -> Path().apply { addOval(androidx.compose.ui.geometry.Rect(f("cx") - f("rx"), f("cy") - f("ry"), f("cx") + f("rx"), f("cy") + f("ry"))) }
                "line" -> Path().apply { moveTo(f("x1"), f("y1")); lineTo(f("x2"), f("y2")) }
                else -> Path().apply { val n = (a["points"] ?: "").trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }; if (n.size >= 2) { moveTo(n[0], n[1]); var i = 2; while (i + 1 < n.size) { lineTo(n[i], n[i + 1]); i += 2 } } }
            }
            out += Shape(p, filled, a["fill"], a["class"]?.split(" ")?.filter { it.isNotBlank() } ?: emptyList())
        }
        return out
    }
}

/** A picture drawn in its own colours (the Google, Microsoft, LinkedIn, GitHub and Facebook marks on the sign-in buttons). */
@Composable
fun ColourIcon(svg: String, st: Style, modifier: Modifier = Modifier) {
    val w = st.px("width") ?: 20f; val h = st.px("height") ?: w
    val col = Color(st.color() ?: 0xff000000.toInt())
    val paths = remember(svg) { SvgShapes.parse(svg) }
    Canvas(modifier.size(w.dp, h.dp)) {
        val k = size.width / 24f
        scale(k, k, Offset.Zero) {
            for (p in paths) {
                val c = when (val f = p.fill) { null, "currentColor" -> col; "none" -> null; else -> CssValue.color(f)?.let { Color(it) } }
                if (c != null) drawPath(p.path, c)
            }
        }
    }
}
