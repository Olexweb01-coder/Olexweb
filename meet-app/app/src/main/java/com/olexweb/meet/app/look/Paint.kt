package com.olexweb.meet.app.look

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient

/** Draws an element's CSS box the way the browser does: shadows, background layers, then the border. Sizes in px. */
object BoxPaint {
    data class Spec(
        val radii: FloatArray,            // top-left, top-right, bottom-right, bottom-left (px)
        val oval: Boolean,
        val layers: List<String>,         // background layers, top first (CSS order)
        val bgColor: Int,
        val borderWidth: FloatArray,      // top, right, bottom, left
        val borderColor: IntArray,
        val shadows: List<CssValue.Shadow>,
        val density: Float,
        val fontSize: Float,
        val sizes: List<String> = emptyList(),
        val dashed: Boolean = false,   // background-size of each layer ("auto": the whole box)
    )

    fun spec(st: Style, density: Float): Spec {
        val fs = st.fontSize()
        val r = radii(st)
        val oval = st["border-radius"]?.trim() == "50%"
        // background: layers (gradients) and a final colour
        val layers = mutableListOf<String>(); val sizes = mutableListOf<String>(); var bg = 0
        val allSizes = CssValue.splitTop(st["background-size"] ?: "auto").map { it.trim() }
        st["background-image"]?.let { v -> if (v != "none") CssValue.splitTop(v).forEachIndexed { i, it -> if (it.contains("gradient(") || it.trim().startsWith("url(\"data:image/svg") || it.trim().startsWith("url(data:image/svg")) { layers += it; sizes += allSizes[i % allSizes.size] } } }
        st["background-color"]?.let { v -> (if (v == "currentcolor") st.color() else CssValue.color(v) ?: mixColor(v))?.let { bg = it } }
        val bw = FloatArray(4); val bc = IntArray(4)
        listOf("top", "right", "bottom", "left").forEachIndexed { i, sd ->
            val style = st["border-$sd-style"] ?: "none"
            bw[i] = if (style == "none" || style == "hidden") 0f else when (val w = st["border-$sd-width"] ?: "medium") { "thin" -> 1f; "medium" -> 3f; "thick" -> 5f; else -> Style.len(w, fs, 0f) ?: 0f }
            val c = st["border-$sd-color"] ?: "currentcolor"
            bc[i] = (if (c == "currentcolor") st.color() else CssValue.color(c) ?: mixColor(c)) ?: 0
        }
        return Spec(r, oval, layers, bg, bw, bc, CssValue.shadows(st["box-shadow"]), density, fs, sizes, st["border-top-style"] == "dashed")
    }

    fun radii(st: Style): FloatArray {
        val v = st["border-radius"] ?: return FloatArray(4)
        if (v.trim() == "50%") return floatArrayOf(9999f, 9999f, 9999f, 9999f)
        val p = v.split("/")[0].trim().split(Regex("\\s+")).map { Style.len(it, st.fontSize(), 0f) ?: 0f }
        return when (p.size) { 1 -> floatArrayOf(p[0], p[0], p[0], p[0]); 2 -> floatArrayOf(p[0], p[1], p[0], p[1]); 3 -> floatArrayOf(p[0], p[1], p[2], p[1]); else -> floatArrayOf(p[0], p[1], p[2], p[3]) }
    }

    /** color-mix(in srgb, A x%, B) */
    fun mixColor(v: String): Int? {
        val m = Regex("color-mix\\(in srgb,\\s*([^,]+?)\\s+([\\d.]+)%\\s*,\\s*([^)]+?)\\)").find(v) ?: return null
        val a = CssValue.color(m.groupValues[1]) ?: return null; val b = CssValue.color(m.groupValues[3]) ?: return null
        val t = m.groupValues[2].toFloat() / 100f
        fun ch(c: Int, s: Int) = (c ushr s) and 255
        // premultiplied mix, like the browser
        val aa = ch(a, 24) / 255f * t; val ba = ch(b, 24) / 255f * (1 - t); val al = aa + ba
        if (al <= 0f) return 0
        fun mix(s: Int) = Math.round((ch(a, s) * aa + ch(b, s) * ba) / al)
        return (Math.round(al * 255) shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun path(rect: RectF, s: Spec, inset: Float = 0f): Path {
        val r = RectF(rect); r.inset(inset, inset)
        val p = Path()
        if (s.oval) { p.addOval(r, Path.Direction.CW); return p }
        val max = minOf(r.width(), r.height()) / 2
        val rr = FloatArray(8) { i -> if (s.radii[i / 2] <= 0f) 0f else maxOf(0f, minOf(s.radii[i / 2] * s.density - inset, max)) }
        p.addRoundRect(r, rr, Path.Direction.CW); return p
    }

    /** A blurred shape. Before Android 9 the phone's fast drawing ignores blur (it would draw a hard-edged shape), so there
     *  the blur is made once in memory, kept for the next frames, and laid down as a picture. */
    fun blurred(c: Canvas, path: Path, p: android.graphics.Paint, radius: Float, hole: Path? = null) {
        if (old(c) == false) { if (radius > 0f) p.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL); c.drawPath(path, p); return }
        val b = RectF(); path.computeBounds(b, true)
        val pad = radius * 2f + (if (p.style == android.graphics.Paint.Style.STROKE) p.strokeWidth else 0f)
        val w = Math.ceil((b.width() + pad * 2).toDouble()).toInt(); val h = Math.ceil((b.height() + pad * 2).toDouble()).toInt()
        if (w <= 0 || h <= 0 || w.toLong() * h > 4_000_000L) { if (radius > 0f) p.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL); c.drawPath(path, p); return }
        val local = Path(path); local.offset(pad - b.left, pad - b.top)
        val gap = hole?.let { Path(it).apply { offset(pad - b.left, pad - b.top) } }
        val key = "$w:$h:$radius:${p.style}:${p.strokeWidth}:" + shapeKey(local) + (gap?.let { ":" + shapeKey(it) } ?: "")
        val bm = blurs.getOrPut(key) {
            val m = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ALPHA_8)
            val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = p.style; strokeWidth = p.strokeWidth; color = -0x1000000; if (radius > 0f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }
            val mc = Canvas(m); mc.drawPath(local, q)
            gap?.let { mc.drawPath(it, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }) }
            m
        }
        val dp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply { color = p.color }
        c.drawBitmap(bm, b.left - pad, b.top - pad, dp)
    }
    /** before Android 9 the fast drawing has no blur and cuts "everything but this shape" down to the box: those are done in memory */
    private fun old(c: Canvas) = android.os.Build.VERSION.SDK_INT < 28 && c.isHardwareAccelerated
    private val blurs = object : java.util.LinkedHashMap<String, android.graphics.Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, android.graphics.Bitmap>?) = size > 48 }
    /** what tells two shapes apart: a few points along their outline */
    private fun shapeKey(p: Path): String {
        val pm = android.graphics.PathMeasure(p, true); val len = pm.length; val xy = FloatArray(2); val sb = StringBuilder().append(Math.round(len))
        for (i in 0 until 16) { pm.getPosTan(len * i / 16f, xy, null); sb.append(',').append(Math.round(xy[0])).append(',').append(Math.round(xy[1])) }
        return sb.toString()
    }

    fun drawShadows(c: Canvas, rect: RectF, s: Spec) {
        if (s.shadows.none { !it.inset && it.color ushr 24 != 0 }) return
        // the browser never draws an outer shadow under the box itself (a see-through box shows what's behind, not its shadow)
        val under = path(rect, s); val old = old(c)
        c.save(); if (!old) { if (android.os.Build.VERSION.SDK_INT >= 26) c.clipOutPath(under) else @Suppress("DEPRECATION") c.clipPath(under, android.graphics.Region.Op.DIFFERENCE) }
        for (sh in s.shadows.reversed()) {
            if (sh.inset || sh.color ushr 24 == 0) continue
            val r = RectF(rect); r.offset(sh.x * s.density, sh.y * s.density)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.color = sh.color
            // spread grows the box and its corners alike
            val sp = path(r, s, -sh.spread * s.density)
            if (old) blurred(c, sp, p, if (sh.blur > 0) Shadow.radius(sh.blur * s.density / 2) else 0f, hole = under)
            else if (sh.blur > 0) blurred(c, sp, p, Shadow.radius(sh.blur * s.density / 2)) else c.drawPath(sp, p)
        }
        c.restore()
    }

    fun drawBox(c: Canvas, rect: RectF, s: Spec) {
        val clip = path(rect, s)
        // under a solid border the background stops halfway into it, so its colour never shows round the outer edge
        // (Chrome's background bleed avoidance)
        val bw0 = s.borderWidth
        val solid = !s.dashed && bw0.all { it > 0 && it == bw0[0] } && s.borderColor.all { it == s.borderColor[0] && it ushr 24 == 0xff }
        c.save(); c.clipPath(if (solid) path(rect, s, bw0[0] * s.density / 2) else clip)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        if (s.bgColor != 0) { p.color = s.bgColor; c.drawRect(rect, p) }
        for ((i, l) in s.layers.withIndex().reversed()) {
            val sz = s.sizes.getOrNull(i)?.split(" ")?.mapNotNull { Style.len(it, s.fontSize, 0f) }
            if (sz.isNullOrEmpty() || l.trim().startsWith("url(")) { drawLayer(c, rect, l, s); continue }
            // a sized layer ("0 0/16px 16px"): drawn once into a tile, repeated from the top-left corner
            val tw = sz[0] * s.density; val th = sz.getOrElse(1) { sz[0] } * s.density
            val bm = android.graphics.Bitmap.createBitmap(maxOf(1, Math.round(tw)), maxOf(1, Math.round(th)), android.graphics.Bitmap.Config.ARGB_8888)
            drawLayer(Canvas(bm), RectF(0f, 0f, tw, th), l, s)
            val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            tp.shader = android.graphics.BitmapShader(bm, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setScale(tw / bm.width, th / bm.height); postTranslate(rect.left, rect.top) }) }
            c.drawRect(rect, tp)
        }
        // inset shadows (the website's "inner rings")
        for (sh in s.shadows) if (sh.inset && sh.color ushr 24 != 0) {
            val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); q.style = android.graphics.Paint.Style.STROKE
            q.strokeWidth = maxOf(1f, (sh.spread + sh.blur / 2) * s.density) * 2; q.color = sh.color
            if (sh.blur > 0) blurred(c, clip, q, Shadow.radius(sh.blur * s.density / 2)) else c.drawPath(clip, q)
        }
        c.restore()
        val w = s.borderWidth
        if (w.any { it > 0 }) {
            if (w.all { it == w[0] } && s.borderColor.all { it == s.borderColor[0] }) {
                if (s.borderColor[0] ushr 24 != 0) {
                    val bw = w[0] * s.density
                    val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); q.style = android.graphics.Paint.Style.STROKE; q.strokeWidth = bw; q.color = s.borderColor[0]
                    // Chrome's dashes: three widths long, two widths apart
                    if (s.dashed) q.pathEffect = android.graphics.DashPathEffect(floatArrayOf(bw * 3, bw * 2), 0f)
                    c.drawPath(path(rect, s, bw / 2), q)
                }
            } else {
                val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                c.save(); c.clipPath(clip)
                if (w[0] > 0) { q.color = s.borderColor[0]; c.drawRect(rect.left, rect.top, rect.right, rect.top + w[0] * s.density, q) }
                if (w[1] > 0) { q.color = s.borderColor[1]; c.drawRect(rect.right - w[1] * s.density, rect.top, rect.right, rect.bottom, q) }
                if (w[2] > 0) { q.color = s.borderColor[2]; c.drawRect(rect.left, rect.bottom - w[2] * s.density, rect.right, rect.bottom, q) }
                if (w[3] > 0) { q.color = s.borderColor[3]; c.drawRect(rect.left, rect.top, rect.left + w[3] * s.density, rect.bottom, q) }
                c.restore()
            }
        }
    }

    /** A small SVG drawn as a repeating background (the website's dotted patterns, written as data: URLs). */
    class Tile(val w: Float, val h: Float, val draw: (Canvas, Float) -> Unit) {
        private val cache = HashMap<Float, android.graphics.Bitmap>()
        fun scaled(d: Float) = cache.getOrPut(d) { android.graphics.Bitmap.createBitmap(maxOf(1, Math.round(w * d)), maxOf(1, Math.round(h * d)), android.graphics.Bitmap.Config.ARGB_8888).also { draw(Canvas(it), d) } }
    }
    private val tiles = HashMap<String, Tile?>()
    fun svgTile(l: String): Tile? = tiles.getOrPut(l) {
        val inner = l.trim().removePrefix("url(").trim()
        val raw = (if (inner.startsWith("\"") || inner.startsWith("'")) inner.drop(1).substringBefore(inner[0]) else inner.substringBefore(")")).takeIf { it.startsWith("data:image/svg+xml") } ?: return@getOrPut null
        val svg = java.net.URLDecoder.decode(raw.substringAfter(",").replace("+", "%2B"), "UTF-8")
        fun attrs(t: String) = Regex("([a-z-]+)=[\"']([^\"']*)[\"']").findAll(t).associate { it.groupValues[1] to it.groupValues[2] }
        val root = attrs(Regex("<svg([^>]*)>").find(svg)?.groupValues?.get(1) ?: return@getOrPut null)
        val w = root["width"]?.toFloatOrNull() ?: return@getOrPut null; val h = root["height"]?.toFloatOrNull() ?: w
        val shapes = Regex("<(circle|rect|ellipse)([^>]*)/?>").findAll(svg).map { it.groupValues[1] to attrs(it.groupValues[2]) }.toList()
        Tile(w, h) { c, d ->
            val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            for ((tag, a) in shapes) {
                fun f(k: String) = (a[k]?.toFloatOrNull() ?: 0f) * d
                val col = CssValue.color(a["fill"] ?: "black") ?: continue
                val op = (a["fill-opacity"]?.toFloatOrNull() ?: 1f) * (a["opacity"]?.toFloatOrNull() ?: 1f)
                q.color = (Math.round((col ushr 24) * op) shl 24) or (col and 0xffffff)
                when (tag) { "circle" -> c.drawCircle(f("cx"), f("cy"), f("r"), q); "ellipse" -> c.drawOval(f("cx") - f("rx"), f("cy") - f("ry"), f("cx") + f("rx"), f("cy") + f("ry"), q); else -> c.drawRect(f("x"), f("y"), f("x") + f("width"), f("y") + f("height"), q) }
            }
        }
    }

    private class Stop(val color: Int, val pos: Float?)
    private fun stops(args: List<String>, s: Spec, len: Float): Pair<IntArray, FloatArray> {
        // a stop with two positions ("red 0 10deg") is two stops of the same colour
        val two = args.flatMap { a -> val col = Regex("^(rgba?\\([^)]*\\)|#[0-9a-fA-F]{3,8}|transparent|white|black)").find(a.trim())
            val ps = col?.let { CssValue.words(a.trim().substring(it.value.length).trim()) } ?: emptyList()
            if (col != null && ps.size == 2) listOf(col.value + " " + ps[0], col.value + " " + ps[1]) else listOf(a) }
        val st = two.mapNotNull { a ->
            val col = Regex("^(rgba?\\([^)]*\\)|#[0-9a-fA-F]{3,8}|transparent|white|black)").find(a.trim()) ?: return@mapNotNull null
            val rest = a.trim().substring(col.value.length).trim()
            val css = len / s.density
            val pos = if (rest.isEmpty()) null else if (rest.contains("%") && !rest.startsWith("calc")) Style.len(rest, s.fontSize, 100f)?.let { it / 100f } else Style.len(rest, s.fontSize, css)?.let { it / css }
            Stop(CssValue.color(col.value) ?: 0, pos)
        }
        if (st.isEmpty()) return IntArray(0) to FloatArray(0)
        val pos = FloatArray(st.size) { st[it].pos ?: Float.NaN }
        if (pos[0].isNaN()) pos[0] = 0f
        if (pos[pos.size - 1].isNaN()) pos[pos.size - 1] = 1f
        var i = 0
        while (i < pos.size) { if (pos[i].isNaN()) { var j = i; while (pos[j].isNaN()) j++; val a = pos[i - 1]; val b = pos[j]; for (k in i until j) pos[k] = a + (b - a) * (k - i + 1) / (j - i + 1); i = j } ; i++ }
        for (k in 1 until pos.size) if (pos[k] < pos[k - 1]) pos[k] = pos[k - 1]
        // transparent stops take the neighbour's colour at zero alpha (CSS interpolates premultiplied)
        val cols = IntArray(st.size) { st[it].color }
        for (k in cols.indices) if (cols[k] == 0) { val n = cols.getOrNull(k - 1)?.takeIf { it != 0 } ?: cols.getOrNull(k + 1) ?: 0; cols[k] = n and 0xffffff }
        return cols to pos
    }

    /** mask-image: a gradient whose see-through parts hide the box (the fade at the end of a row of tabs) */
    /** the background drawn only where something is already drawn (background-clip: text) */
    fun textFill(c: Canvas, r: RectF, l: String, s: Spec) {
        val p = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN) }
        c.saveLayer(r, p); drawLayer(c, r, l, s); c.restore()
    }
    /** a round box of one colour under filter: blur(sigma): its edge fades as a Gaussian does (drawn as a radial gradient, which every phone can) */
    fun softDisc(c: Canvas, r: RectF, color: Int, sigma: Float, opacity: Float = 1f) {
        val big = kotlin.math.min(r.width(), r.height()) / 2f; val out = big + 3f * sigma
        fun phi(x: Double): Double { val t = 1.0 / (1.0 + 0.2316419 * kotlin.math.abs(x)); val d = 0.3989423 * kotlin.math.exp(-x * x / 2)
            val q = d * t * (0.3193815 + t * (-0.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274)))); return if (x >= 0) 1 - q else q }
        val n = 24; val pos = FloatArray(n + 1); val cols = IntArray(n + 1); val a0 = (color ushr 24) * opacity
        for (i in 0..n) { val dist = out * i / n; pos[i] = i.toFloat() / n; val k = if (sigma > 0f) phi(((big - dist) / sigma).toDouble()) else if (dist <= big) 1.0 else 0.0
            cols[i] = (Math.round(a0 * k).toInt().coerceIn(0, 255) shl 24) or (color and 0xffffff) }
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.RadialGradient(r.centerX(), r.centerY(), out, cols, pos, Shader.TileMode.CLAMP)
        c.drawCircle(r.centerX(), r.centerY(), out, p)
    }
    fun mask(c: Canvas, r: RectF, l: String, s: Spec) {
        val p = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
        c.saveLayer(r, p); drawLayer(c, r, l, s); c.restore()
    }
    private fun drawLayer(c: Canvas, r: RectF, l: String, s: Spec) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val name = l.substringBefore("(").trim()
        val args = CssValue.splitTop(l.substringAfter("(").removeSuffix(")"))
        when (name) {
            "url" -> svgTile(l)?.let { tile -> p.shader = android.graphics.BitmapShader(tile.scaled(s.density), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setTranslate(r.left, r.top) }) }; c.drawRect(r, p) }
            "linear-gradient", "repeating-linear-gradient" -> {
                var angle = 180.0; var a = args
                val first = args[0].trim()
                if (first.endsWith("deg")) { angle = first.removeSuffix("deg").toDouble(); a = args.drop(1) }
                else if (first.startsWith("to ")) { angle = when (first) { "to right" -> 90.0; "to left" -> 270.0; "to top" -> 0.0; "to bottom" -> 180.0
                    "to bottom right", "to right bottom" -> 135.0; "to top right", "to right top" -> 45.0; "to bottom left", "to left bottom" -> 225.0; else -> 315.0 }; a = args.drop(1) }
                val rad = Math.toRadians(angle); val dx = Math.sin(rad).toFloat(); val dy = (-Math.cos(rad)).toFloat()
                val half = (Math.abs(r.width() * dx) + Math.abs(r.height() * dy)) / 2
                var (cols, pos) = stops(a, s, half * 2)
                if (cols.size < 2) return
                var x0 = r.centerX() - dx * half; var y0 = r.centerY() - dy * half; var x1 = r.centerX() + dx * half; var y1 = r.centerY() + dy * half
                if (name.startsWith("repeating") && pos.last() > pos.first()) {
                    // one period from the first stop to the last, repeated along the line
                    val p0 = pos.first(); val p1 = pos.last()
                    val sx = x0; val sy = y0
                    x0 = sx + (x1 - sx) * p0; y0 = sy + (y1 - sy) * p0; val ex = sx + (x1 - sx) * p1; val ey = sy + (y1 - sy) * p1; x1 = ex; y1 = ey
                    pos = FloatArray(pos.size) { (pos[it] - p0) / (p1 - p0) }
                    p.shader = LinearGradient(x0, y0, x1, y1, cols, pos, Shader.TileMode.REPEAT)
                } else p.shader = LinearGradient(x0, y0, x1, y1, cols, pos, Shader.TileMode.CLAMP)
                c.drawRect(r, p)
            }
            "radial-gradient" -> {
                var a = args; var rx = r.width() / 2; var ry = r.height() / 2; var cx = r.centerX(); var cy = r.centerY(); var farthest = true
                val first = args[0].trim()
                if (!Regex("^(rgba?|#|transparent)").containsMatchIn(first)) {
                    a = args.drop(1)
                    val shape = first.substringBefore(" at ").trim(); val at = if (first.contains(" at ")) first.substringAfter(" at ").trim() else "center"
                    val ap = at.split(Regex("\\s+"))
                    fun posOf(v: String, size: Float, start: Float): Float = when (v) { "center" -> start + size / 2; "left", "top" -> start; "right", "bottom" -> start + size
                        else -> if (v.endsWith("%")) start + v.removeSuffix("%").toFloat() / 100f * size else start + (Style.len(v, s.fontSize, 0f) ?: 0f) * s.density }
                    cx = posOf(ap.getOrElse(0) { "center" }, r.width(), r.left); cy = posOf(ap.getOrElse(1) { "center" }, r.height(), r.top)
                    val sz = shape.split(Regex("\\s+")).mapNotNull { v -> if (v.endsWith("%")) null else Style.len(v, s.fontSize, 0f) }
                    if (sz.size >= 2) { rx = sz[0] * s.density; ry = sz[1] * s.density; farthest = false }
                    else if (sz.size == 1) { rx = sz[0] * s.density; ry = rx; farthest = false }
                    else if (shape.contains("circle")) { val d = maxOf(maxOf(cx - r.left, r.right - cx), maxOf(cy - r.top, r.bottom - cy)); rx = d; ry = d; farthest = shape.contains("farthest-corner") || !shape.contains("closest") }
                }
                if (farthest && rx == r.width() / 2) {   // default: ellipse to the farthest corner
                    val fx = maxOf(cx - r.left, r.right - cx); val fy = maxOf(cy - r.top, r.bottom - cy)
                    rx = (fx * Math.sqrt(2.0)).toFloat(); ry = (fy * Math.sqrt(2.0)).toFloat()
                }
                val (cols, pos) = stops(a, s, rx)
                if (cols.size < 2 || rx <= 0 || ry <= 0) return
                val g = RadialGradient(0f, 0f, rx, cols, pos, Shader.TileMode.CLAMP)
                val m = Matrix(); m.setScale(1f, ry / rx); m.postTranslate(cx, cy); g.setLocalMatrix(m)
                p.shader = g; c.drawRect(r, p)
            }
            "conic-gradient", "repeating-conic-gradient" -> {
                var a = args; var from = 0f; var cx = r.centerX(); var cy = r.centerY()
                val first = args[0].trim()
                if (first.startsWith("from") || first.startsWith("at ")) {
                    if (first.startsWith("from")) from = first.removePrefix("from").trim().substringBefore("deg").substringBefore(" ").toFloatOrNull() ?: 0f
                    if (first.contains("at ")) { val ap = first.substringAfter("at ").trim().split(Regex("\\s+"))
                        fun posOf(v: String, size: Float, start: Float): Float = when (v) { "center" -> start + size / 2; "left", "top" -> start; "right", "bottom" -> start + size
                            else -> if (v.endsWith("%")) start + v.removeSuffix("%").toFloat() / 100f * size else start + (Style.len(v, s.fontSize, 0f) ?: 0f) * s.density }
                        cx = posOf(ap.getOrElse(0) { "center" }, r.width(), r.left); cy = posOf(ap.getOrElse(1) { "center" }, r.height(), r.top) }
                    a = args.drop(1) }
                var (cols, pos) = stops(a.map { it.replace(Regex("(-?[\\d.]+)deg")) { m -> (m.groupValues[1].toFloat() / 360f * 100f).toString() + "%" } }, s, 1f)
                if (cols.size < 2) return
                if (name.startsWith("repeating") && pos.last() > 0f && pos.last() < 1f) {
                    // the pattern again and again round the circle
                    val period = pos.last(); val n = kotlin.math.ceil(1f / period).toInt()
                    val c2 = mutableListOf<Int>(); val p2 = mutableListOf<Float>()
                    for (k in 0 until n) for (i in cols.indices) { c2 += cols[i]; p2 += (pos[i] + k * period).coerceAtMost(1f) }
                    cols = c2.toIntArray(); pos = p2.toFloatArray()
                }
                val g = SweepGradient(cx, cy, cols, pos)
                val m = Matrix(); m.setRotate(-90f + from, cx, cy); g.setLocalMatrix(m)
                p.shader = g; c.drawRect(r, p)
            }
        }
    }
}

/** CSS blurs a shadow with a Gaussian whose deviation is half the blur length; Android's blur takes a radius that it turns into 0.577 × radius + 0.5. */
internal object Shadow {
    fun radius(sigma: Float) = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
}
