package com.olexweb.meet.app.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * CSS animations (@keyframes from Meet's style sheets): transform and opacity, with the same timing functions, delays,
 * repeats, directions and fill modes as the browser. The element is laid out where it rests; the movement is drawn.
 */
object Anim {
    /** Tests switch movements off, the same way the website's reference pictures are taken. */
    @Volatile var off = false
    /** Tests can stop every movement at the same moment (ms after it started), to compare with the website paused there. */
    @Volatile var frozenAt: Long? = null

    class Spec(val name: String, val dur: Float, val delay: Float, val ease: (Float) -> Float, val count: Float, val dir: String, val fill: String)

    private val EASES = setOf("linear", "ease", "ease-in", "ease-out", "ease-in-out", "step-start", "step-end")
    private val DIRS = setOf("normal", "reverse", "alternate", "alternate-reverse")
    private val FILLS = setOf("none", "forwards", "backwards", "both")

    private fun time(v: String): Float? = when { v.endsWith("ms") -> v.removeSuffix("ms").toFloatOrNull(); v.endsWith("s") -> v.removeSuffix("s").toFloatOrNull()?.times(1000f); else -> null }

    /** The element's animation, or null when it has none (or none we can draw). */
    fun of(st: Style): Spec? {
        val all = st["animation"]
        var name: String? = null; var dur = 0f; var delay = 0f; var ease = "ease"; var count = 1f; var dir = "normal"; var fill = "none"
        if (all != null && all != "none") {
            val first = CssValue.splitTop(all).first()
            var times = 0
            for (w in CssValue.words(first)) {
                val t = time(w)
                when {
                    t != null -> { if (times++ == 0) dur = t else delay = t }
                    w in EASES || w.startsWith("cubic-bezier(") || w.startsWith("steps(") -> ease = w
                    w == "infinite" -> count = Float.POSITIVE_INFINITY
                    w.toFloatOrNull() != null -> count = w.toFloat()
                    w in DIRS -> dir = w
                    w in FILLS -> fill = w
                    w == "running" || w == "paused" -> {}
                    else -> name = w
                }
            }
        }
        st["animation-name"]?.let { name = it.takeIf { n -> n != "none" } }
        st["animation-duration"]?.let { time(it)?.let { t -> dur = t } }
        st["animation-delay"]?.let { time(it)?.let { t -> delay = t } }
        st["animation-timing-function"]?.let { ease = it }
        st["animation-iteration-count"]?.let { count = if (it == "infinite") Float.POSITIVE_INFINITY else it.toFloatOrNull() ?: 1f }
        st["animation-direction"]?.let { dir = it }
        st["animation-fill-mode"]?.let { fill = it }
        val n = name ?: return null
        if (CssData.keyframes[n] == null || dur <= 0f) return null
        return Spec(n, dur, delay, easing(ease), count, dir, fill)
    }

    fun easing(v: String): (Float) -> Float = when {
        v == "linear" -> { t -> t }
        v == "ease" -> bezier(.25f, .1f, .25f, 1f)
        v == "ease-in" -> bezier(.42f, 0f, 1f, 1f)
        v == "ease-out" -> bezier(0f, 0f, .58f, 1f)
        v == "ease-in-out" -> bezier(.42f, 0f, .58f, 1f)
        v.startsWith("cubic-bezier(") -> { val p = v.removePrefix("cubic-bezier(").removeSuffix(")").split(",").map { it.trim().toFloat() }; bezier(p[0], p[1], p[2], p[3]) }
        v.startsWith("steps(") -> { val p = v.removePrefix("steps(").removeSuffix(")").split(","); val n = p[0].trim().toInt(); val start = p.getOrNull(1)?.trim() in setOf("start", "jump-start");
            { t -> (kotlin.math.floor(t * n) + if (start) 1 else 0).coerceAtMost(n.toFloat()) / n } }
        v == "step-start" -> { t -> if (t > 0f) 1f else 0f }
        v == "step-end" -> { t -> if (t >= 1f) 1f else 0f }
        else -> bezier(.25f, .1f, .25f, 1f)
    }

    private fun bezier(x1: Float, y1: Float, x2: Float, y2: Float): (Float) -> Float = { x ->
        fun bx(t: Float) = 3 * (1 - t) * (1 - t) * t * x1 + 3 * (1 - t) * t * t * x2 + t * t * t
        fun by(t: Float) = 3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t
        var lo = 0f; var hi = 1f; var t = x
        repeat(30) { t = (lo + hi) / 2; if (bx(t) < x) lo = t else hi = t }
        by(t)
    }

    /** One transform function: name and its numbers (px, deg, plain, or % of the element's own size). */
    class Fn(val name: String, val a: FloatArray, val pct: BooleanArray, val px: FloatArray = FloatArray(a.size))   // px: the px part of calc(% + px)

    /** calc(-50% + -62px): the % part and the px part */
    private fun calc(v: String): Pair<Float, Float> {
        var p = 0f; var x = 0f
        val body = v.trim().removePrefix("calc(").removeSuffix(")").replace("+ -", "- ").replace("- -", "+ ")
        Regex("([+-]?)\\s*(-?[0-9.]+)(%|px)?").findAll(body).forEach { m -> val n = m.groupValues[2].toFloat() * (if (m.groupValues[1] == "-") -1f else 1f); if (m.groupValues[3] == "%") p += n else x += n }
        return p to x
    }
    /** the function's arguments, split at top-level commas (calc() keeps its own) */
    private fun args(s: String): List<String> { val out = ArrayList<String>(); var d = 0; var b = StringBuilder(); for (c in s) { if (c == '(') d++; if (c == ')') d--; if (c == ',' && d == 0) { out += b.toString().trim(); b = StringBuilder() } else b.append(c) }; out += b.toString().trim(); return out.filter { it.isNotEmpty() } }

    fun parse(t0: String?, vars: Map<String, String> = emptyMap(), em: Float = vars["font-size"]?.removeSuffix("px")?.toFloatOrNull() ?: 16f): List<Fn> {
        if (t0 == null || t0 == "none") return emptyList()
        val t = Regex("var\\(\\s*(--[-a-zA-Z0-9]+)\\s*(?:,([^()]*))?\\)").replace(t0) { m -> vars[m.groupValues[1]] ?: m.groupValues[2].trim() }
        return Regex("([a-zA-Z0-9]+)\\(((?:[^()]|\\([^()]*\\))*)\\)").findAll(t).map { m ->
            val parts = args(m.groupValues[2])
            val cs = parts.map { if (it.startsWith("calc(")) calc(it) else null }
            val pct = BooleanArray(parts.size) { parts[it].endsWith("%") || cs[it] != null }
            val px = FloatArray(parts.size) { cs[it]?.second ?: 0f }
            Fn(m.groupValues[1], FloatArray(parts.size) { i -> val p = parts[i]; cs[i]?.let { return@FloatArray it.first }; when {
                p.endsWith("turn") -> p.removeSuffix("turn").toFloat() * 360f
                p.endsWith("deg") -> p.removeSuffix("deg").toFloat()
                p.endsWith("rad") -> Math.toDegrees(p.removeSuffix("rad").toDouble()).toFloat()
                p.endsWith("%") -> p.removeSuffix("%").toFloat()
                p.endsWith("px") -> p.removeSuffix("px").toFloat()
                p.endsWith("rem") -> (p.removeSuffix("rem").toFloatOrNull() ?: 0f) * 16f
                p.endsWith("em") -> (p.removeSuffix("em").toFloatOrNull() ?: 0f) * em   // the element's own font size
                else -> p.toFloatOrNull() ?: 0f } }, pct, px)
        }.toList()
    }

    private fun identity(f: Fn) = Fn(f.name, FloatArray(f.a.size) { if (f.name.startsWith("scale")) 1f else 0f }, f.pct)

    /** Interpolates two transform lists the way the browser does when they match function by function (or one is none). */
    private fun mix(a: List<Fn>, b: List<Fn>, p: Float): List<Fn> {
        val aa = if (a.isEmpty()) b.map { identity(it) } else a
        val bb = if (b.isEmpty()) aa.map { identity(it) } else b
        if (aa.size != bb.size || aa.indices.any { aa[it].name != bb[it].name }) return if (p < .5f) aa else bb
        return aa.indices.map { i -> val x = aa[i]; val y = bb[i]; Fn(x.name, FloatArray(maxOf(x.a.size, y.a.size)) { k -> val u = x.a.getOrElse(k) { if (x.name.startsWith("scale")) x.a[0] else 0f }; val v = y.a.getOrElse(k) { if (y.name.startsWith("scale")) y.a[0] else 0f }; u + (v - u) * p }, BooleanArray(maxOf(x.a.size, y.a.size)) { k -> x.pct.getOrElse(k) { false } || y.pct.getOrElse(k) { false } },
            FloatArray(maxOf(x.a.size, y.a.size)) { k -> val u = x.px.getOrElse(k) { 0f }; val v = y.px.getOrElse(k) { 0f }; u + (v - u) * p }) }
    }

    /** 2D matrix [a b c d e f] (x' = a x + c y + e, y' = b x + d y + f) of a list, in px, for an element w x h. */
    fun matrix(fns: List<Fn>, w: Float, h: Float, dp: Float): FloatArray {
        var m = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        fun mul(n: FloatArray) { m = floatArrayOf(m[0] * n[0] + m[2] * n[1], m[1] * n[0] + m[3] * n[1], m[0] * n[2] + m[2] * n[3], m[1] * n[2] + m[3] * n[3], m[0] * n[4] + m[2] * n[5] + m[4], m[1] * n[4] + m[3] * n[5] + m[5]) }
        for (f in fns) {
            fun len(i: Int, size: Float) = f.a.getOrElse(i) { 0f }.let { if (f.pct.getOrElse(i) { false }) it / 100f * size + f.px.getOrElse(i) { 0f } * dp else it * dp }
            when (f.name) {
                "translate" -> mul(floatArrayOf(1f, 0f, 0f, 1f, len(0, w), len(1, h)))
                "translateX" -> mul(floatArrayOf(1f, 0f, 0f, 1f, len(0, w), 0f))
                "translateY" -> mul(floatArrayOf(1f, 0f, 0f, 1f, 0f, len(0, h)))
                "scale" -> mul(floatArrayOf(f.a[0], 0f, 0f, f.a.getOrElse(1) { f.a[0] }, 0f, 0f))
                "scaleX" -> mul(floatArrayOf(f.a[0], 0f, 0f, 1f, 0f, 0f))
                "scaleY" -> mul(floatArrayOf(1f, 0f, 0f, f.a[0], 0f, 0f))
                "rotate", "rotateZ" -> { val r = Math.toRadians(f.a[0].toDouble()); val c = cos(r).toFloat(); val s = sin(r).toFloat(); mul(floatArrayOf(c, s, -s, c, 0f, 0f)) }
            }
        }
        return m
    }

    /** What the keyframes say at progress p (0..1 of one run): transform list and opacity (null = the element's own). */
    fun at(name: String, p: Float, ease: (Float) -> Float, baseT: List<Fn>, baseO: Float, vars: Map<String, String> = emptyMap()): Pair<List<Fn>, Float> {
        val frames = CssData.keyframes[name] ?: return baseT to baseO
        // every stop, in order, with its transform and opacity (missing ends are the element's own values)
        data class K(val at: Float, val t: List<Fn>?, val o: Float?)
        val ks = mutableListOf<K>()
        for ((sel, props) in frames) for (one in sel.split(",")) {
            val at = when (val x = one.trim()) { "from" -> 0f; "to" -> 1f; else -> x.removeSuffix("%").toFloatOrNull()?.div(100f) ?: continue }
            ks += K(at, props.firstOrNull { it.first == "transform" }?.let { parse(it.second, vars) }, props.firstOrNull { it.first == "opacity" }?.second?.toFloatOrNull())
        }
        ks.sortBy { it.at }
        fun track(get: (K) -> Any?, base: Any): List<Pair<Float, Any>> {
            val out = ks.mapNotNull { k -> get(k)?.let { k.at to it } }.toMutableList()
            if (out.none { it.first == 0f }) out.add(0, 0f to base)
            if (out.none { it.first == 1f }) out.add(1f to base)
            return out
        }
        fun <V> seg(tr: List<Pair<Float, Any>>, lerp: (V, V, Float) -> V): V {
            @Suppress("UNCHECKED_CAST")
            for (i in 0 until tr.size - 1) { val (a, va) = tr[i]; val (b, vb) = tr[i + 1]; if (p <= b || i == tr.size - 2) { val q = if (b > a) ((p - a) / (b - a)).coerceIn(0f, 1f) else 1f; return lerp(va as V, vb as V, ease(q)) } }
            @Suppress("UNCHECKED_CAST") return tr.last().second as V
        }
        val t: List<Fn> = seg(track({ it.t }, baseT)) { a: List<Fn>, b: List<Fn>, q -> mix(a, b, q) }
        val o: Float = seg(track({ it.o }, baseO)) { a: Float, b: Float, q -> a + (b - a) * q }
        return t to o
    }

    /** Progress of one run at elapsed ms, or null when the animation is not applying (before a delay without fill, after the end without fill). */
    fun progress(s: Spec, ms: Float): Float? {
        val t = ms - s.delay
        if (t < 0f) return if (s.fill == "backwards" || s.fill == "both") dirOf(s, 0, 0f) else null
        val runs = t / s.dur
        if (runs >= s.count) { if (s.fill != "forwards" && s.fill != "both") return null; val last = (s.count - 1).coerceAtLeast(0f).toInt(); val frac = s.count - kotlin.math.floor(s.count); return dirOf(s, if (frac == 0f) last else s.count.toInt(), if (frac == 0f) 1f else frac) }
        val i = runs.toInt(); return dirOf(s, i, runs - i)
    }

    private fun dirOf(s: Spec, i: Int, f: Float) = when (s.dir) { "reverse" -> 1f - f; "alternate" -> if (i % 2 == 1) 1f - f else f; "alternate-reverse" -> if (i % 2 == 0) 1f - f else f; else -> f }

    /** Draws the element's animation: the movement and fading relative to where it rests. */
    @Composable
    fun Modifier.animated(st: Style, dp: Float, ownsOpacity: Boolean = false): Modifier {
        // ownsOpacity: the element's resting opacity is drawn here, not by its own layer (it fades in from nothing)
        val restO = if (ownsOpacity) st["opacity"]?.toFloatOrNull() ?: 1f else 1f
        if (off) return if (ownsOpacity && restO != 1f) this.graphicsLayer { alpha = restO } else this
        val spec = remember(st) { of(st) } ?: return this
        val base = remember(st) { parse(st["transform"], em = st.fontSize()) }
        val baseO = remember(st) { st["opacity"]?.toFloatOrNull() ?: 1f }
        var now by remember { mutableLongStateOf(0L) }
        if (frozenAt == null) LaunchedEffect(spec) {
            val start = withFrameMillis { it }
            val end = spec.delay + spec.dur * spec.count
            while (true) { val t = withFrameMillis { it } - start; now = t; if (t > end) break }
        }
        return this.graphicsLayer {
            val p = progress(spec, (frozenAt ?: now).toFloat()) ?: run { if (ownsOpacity) alpha = restO; return@graphicsLayer }
            val (tr, o) = at(spec.name, p, spec.ease, base, baseO, st.values)
            // the resting transform (translate) is already in the layout; draw only the difference
            val w = size.width; val h = size.height
            val m = matrix(tr, w, h, dp); val b = matrix(base, w, h, dp)
            val bi = invert(b); val dm = mulM(m, bi)
            val sx = hypot(dm[0], dm[1]); val rot = Math.toDegrees(atan2(dm[1], dm[0]).toDouble()).toFloat()
            val sy = if (sx != 0f) (dm[0] * dm[3] - dm[1] * dm[2]) / sx else 0f
            transformOrigin = TransformOrigin.Center
            scaleX = sx; scaleY = sy; rotationZ = rot
            translationX = dm[4]; translationY = dm[5]
            // opacity is already set by the element's own layer; scale it by the animated value
            alpha = if (baseO > 0f) o / baseO else o
        }
    }

    private fun mulM(m: FloatArray, n: FloatArray) = floatArrayOf(m[0] * n[0] + m[2] * n[1], m[1] * n[0] + m[3] * n[1], m[0] * n[2] + m[2] * n[3], m[1] * n[2] + m[3] * n[3], m[0] * n[4] + m[2] * n[5] + m[4], m[1] * n[4] + m[3] * n[5] + m[5])
    private fun invert(m: FloatArray): FloatArray {
        val det = m[0] * m[3] - m[1] * m[2]; if (det == 0f) return floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        val a = m[3] / det; val b = -m[1] / det; val c = -m[2] / det; val d = m[0] / det
        return floatArrayOf(a, b, c, d, -(a * m[4] + c * m[5]), -(b * m[4] + d * m[5]))
    }
}
