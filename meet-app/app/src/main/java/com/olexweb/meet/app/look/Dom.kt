package com.olexweb.meet.app.look

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.RectF
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.text
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The website's markup, written in Kotlin with the same tags and classes as Meet's JSX, and laid out the way a browser
 * lays it out (block, flex, grid, absolute boxes, ::after decorations) with every value read from Meet's style sheet.
 *
 *   h("section", "hello") { h("h1") { t("Good evening, $first") } }
 */
class E(val tag: String, val cls: String = "", val attrs: Map<String, String> = emptyMap(), val inline: Map<String, String> = emptyMap()) {
    val kids = mutableListOf<E>()
    var text: String? = null
    var icon: String? = null
    var image: (@Composable (Modifier) -> Unit)? = null
    var onClick: (() -> Unit)? = null
    var custom: (@Composable (Modifier) -> Unit)? = null
    var key: Any? = null
    /** For <input>: what is typed, and where it goes. */
    var field: Field? = null
    var colours: String? = null
    /** For a box that scrolls inside: told when the end has been reached (or everything fits). */
    var onScrollEnd: (() -> Unit)? = null
    /** For a drawn <img> with no set size: its picture's own width and height in px (null while loading). */
    var nat: (() -> Pair<Int, Int>?)? = null
    /** For a drawn part: what it draws (a logo, a photo's address). Two drawings saying the same thing draw the same, so a kept box keeps its own. */
    var same: Any? = null
    /** For a text that moves with the clock (a call's time): worked out again each tick, so only its own words redraw */
    var tick: (() -> String)? = null

    fun h(tag: String, cls: String = "", attrs: Map<String, String> = emptyMap(), style: Map<String, String> = emptyMap(), click: (() -> Unit)? = null, body: E.() -> Unit = {}): E {
        val e = E(tag, cls, attrs, style); e.onClick = click; e.body(); kids += e; return e
    }
    fun t(s: String) { val e = E("#text"); e.text = s; kids += e }
    /** A text that changes with the clock (see Tick): the page around it stays as it is */
    fun tt(f: () -> String) { val e = E("#text"); e.text = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { f() }; e.tick = f; kids += e }
    /** <I n="video" />: one of Meet's line icons. */
    fun i(name: String, cls: String = "i") { val e = E("svg", cls); e.icon = name; kids += e }
    /** An <svg> with its own colours, copied from the website's markup. */
    fun svg(markup: String, size: Int = 20) { val e = E("svg", "", emptyMap(), mapOf("width" to "${size}px", "height" to "${size}px")); e.colours = markup; kids += e }
    /** A drawn part that has no markup equivalent (a photo, a progress ring); it gets the element's box. */
    fun draw(tag: String, cls: String, style: Map<String, String> = emptyMap(), same: Any? = null, paint: @Composable (Modifier) -> Unit) { val e = E(tag, cls, emptyMap(), style); e.custom = paint; e.same = same; kids += e }
}

/** An input box's text and keyboard: kind is "text", "email", "password", "number" or "code". */
class Field(val value: String, val kind: String = "text", val onChange: (String) -> Unit, val onDone: (() -> Unit)? = null, val name: String = "", val autofocus: Boolean = false)

/** The clock that ticking texts (E.tt) follow; reading it redraws only those words */
object Tick { var now by androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }

/** Which input box has the keyboard (by its name), so :focus and :focus-within styles apply like in the browser. */
object Focus { var name by androidx.compose.runtime.mutableStateOf<String?>(null) }

fun h(tag: String, cls: String = "", attrs: Map<String, String> = emptyMap(), style: Map<String, String> = emptyMap(), click: (() -> Unit)? = null, body: E.() -> Unit = {}): E {
    val e = E(tag, cls, attrs, style); e.onClick = click; e.body(); return e
}

/** A styled element, ready to lay out. */
/** How far a box with overflow:auto has been scrolled, and how far it can go. */
class Scroller { var off by androidx.compose.runtime.mutableFloatStateOf(0f); var limit by androidx.compose.runtime.mutableFloatStateOf(0f); var laid by androidx.compose.runtime.mutableStateOf(false)
    /** Sideways (overflow-x: auto), for a wide table. */
    var xoff by androidx.compose.runtime.mutableFloatStateOf(0f); var xlimit by androidx.compose.runtime.mutableFloatStateOf(0f)
    /** where the box itself is on the screen (dp, like Dom.spots) and the screen's density, so a part inside it can be scrolled into sight */
    @Volatile var at: androidx.compose.ui.geometry.Rect? = null; @Volatile var d = 1f }

class S(var e: E, val node: Node, val st: Style, val kids: List<S>, val after: S?, val before: S?, val path: String = "") {
    /** For a box that draws or types (a picture, a field): its newest markup, watched, so a kept box redraws only itself when that changes */
    val live: androidx.compose.runtime.MutableState<E>? = if (e.custom != null || e.field != null || e.image != null || e.nat != null || e.onScrollEnd != null) androidx.compose.runtime.mutableStateOf(e, androidx.compose.runtime.referentialEqualityPolicy()) else null
    /** the newest markup in a kept box */
    fun renew(n: E) { e = n
        live?.let { l -> val o = l.value; if (!(n.same != null && n.same == o.same && n.field == null && n.nat == null && n.onScrollEnd == null)) l.value = n } }
    /** Its background colour is painted by the page under its fixed z-index:-1 boxes (it is their stacking context: isolation) */
    var bgUnder = false
    var scroller: Scroller? = null
    /** Styled again against its own width (a container: cqw lengths inside are known now). */
    var contained = false
    /** A list item whose marker is already drawn around it. */
    var marked = false
    /** Its parent's content width and height in px (NaN when not known), for a picture's max-width: 55% and the like. */
    var cb: FloatArray? = null
    /** Laid out by a parent in ordinary block flow (not a flex or grid item): its children's margins can pass out through it. */
    var inBlock = false
    /** The parent lays us out as a flex item. */
    var parentFlex = false
    /** The parent stretches us across its width (block flow, a stretched grid or column-flex item): we never shrink to our content. */
    var fill = false
    /** a sticky box already given its sticky part */
    var stuck = false
    /** Nothing inside changes size by itself (no photo or drawn part that loads later): its sizes depend only on its markup and values. */
    val still: Boolean by lazy { e.custom == null && e.image == null && e.nat == null && kids.all { it.still } && after?.still != false && before?.still != false }
    /** For a copy made to draw something around the element (a list marker): the element as its parent lays it out. */
    var outer: S? = null
    val display: String get() = st["display"] ?: defaultDisplay(e.tag)
    val absolute: Boolean get() = e.tag != "#text" && st["position"] == "absolute"
    val fixed: Boolean get() = e.tag != "#text" && st["position"] == "fixed"
    val z: Int get() = st["z-index"]?.toIntOrNull() ?: 0
    /** An inline-block with a box of its own (background or border) inside a line of text. */
    val atom: Boolean get() = e.tag != "#text" && (e.icon != null && display == "inline" || display == "inline-block" && (st["animation"].let { it != null && it != "none" } || st["background"] != null || st["background-color"] != null || st["background-image"] != null || (st["border-width"] ?: st["border-top-width"])?.let { it != "0" && it != "0px" } == true))
    val inlineLevel: Boolean get() = e.tag == "#text" || display == "inline" || (display == "inline-block" && kidsAllInline)
    val kidsAllInline: Boolean get() = kids.isNotEmpty() && kids.all { it.e.tag == "#text" || (it.display == "inline" && it.kidsAllInlineOrText) }
    private val kidsAllInlineOrText: Boolean get() = kids.all { it.e.tag == "#text" || it.display == "inline" }

    companion object {
        private val INLINE = setOf("span", "b", "strong", "small", "i", "em", "a", "code", "label", "s", "u", "del", "ins", "strike", "mark", "sub", "sup", "abbr", "kbd", "q", "cite", "time", "#text")
        fun defaultDisplay(tag: String) = when (tag) { in INLINE -> "inline"; "button", "input", "select", "img" -> "inline-block"; "svg" -> "inline"; else -> "block" }
    }
}

object Dom {
    /** Where the page starts scrolled to, in CSS px (the checks compare lower parts of long pages). */
    var startScroll = 0f
    /** Works out every element's values once (parents first), like the browser's style pass. */
    /** Set in checks: every element's box on screen, by its place in the markup (compared with the website's). */
    var probe: MutableMap<String, FloatArray>? = null
    /** a box's name as the website comparison writes it (its place among all its brothers and sisters) */
    fun placeName(n: Node): String { if (n.parent == null || n.tag == "body" || n.tag == "html") return ""
        return placeName(n.parent) + "/" + n.tag + (if (n.classes.isEmpty()) "" else "." + n.classes.joinToString(".")) + ":" + (n.index - 1) }
    /** Selectors whose elements' places on the screen are wanted (in dp), and where they are. */
    @Volatile var watch: List<String> = emptyList()
    /** told when the page scrolls: (scrolled px, most px, screen height px, density) */
    var onScroll: ((Float, Float, Float, Float) -> Unit)? = null
    val spots = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.geometry.Rect>()
    /** the boxes that scroll by themselves (a long menu), while they are on the screen */
    val scrollers: MutableSet<Scroller> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())
    /**
     * Scrolls the box holding a watched element (the guided tour's next part) so the element is fully in sight, like the
     * browser's scrollIntoView({ block: 'nearest' }). True if something moved.
     */
    fun bring(sel: String, screenH: Float): Boolean {
        val r = spots[sel] ?: return false
        val sc = scrollers.filter { val a = it.at; a != null && it.limit > 0f && r.left >= a.left - 1 && r.right <= a.right + 1 }.minByOrNull { it.at!!.width * it.at!!.height } ?: return false
        val a = sc.at!!; val top = maxOf(a.top, 0f) + 14; val bottom = minOf(a.bottom, screenH) - 14   // room for the light around it too
        val dy = if (r.bottom > bottom) r.bottom - bottom else if (r.top < top) r.top - top else 0f
        if (dy == 0f) return false
        val to = (sc.off + dy * sc.d).coerceIn(0f, sc.limit); if (to == sc.off) return false
        sc.off = to; return true
    }
    /** where the page sits on the screen (below the status bar), so the boxes found above are in the page's own places */
    @Volatile var pageAt = androidx.compose.ui.geometry.Offset.Zero
    /** The front page's sections rise in as they scroll into view (.rv, like the website's SiteMotion); off when the phone has animations removed. */
    @Volatile var reveal = false
    /** .rv boxes already shown (by their place in the markup), so they never rise in twice */
    val shown: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())
    var styles: MutableMap<String, String>? = null
    /** the classes that rules with "something:focus-within" name */
    private val focusWithin: Set<String> by lazy { CssData.rules.flatMap { r -> Regex("\\.([\\w-]+)(?:\\[[^\\]]*\\])*:focus-within").findAll(r.selector).map { it.groupValues[1] } }.toSet() }
    /** The whole markup first (so :last-child, :nth-child, + and :has can look at brothers, sisters and children), then the styles. */
    fun style(e: E, parent: Node, parentStyle: Style?, sc: Screen, path: String = ""): S {
        Style.screen = sc
        val map = java.util.IdentityHashMap<E, Node>()
        fun build(x: E, p: Node) {
            if (x.tag == "#text") { if (!(x.text ?: "").isBlank()) p.text = true; return }
            val n = p.child(x.tag, x.cls, x.attrs); map[x] = n; x.kids.forEach { build(it, n) }
            // a box with the keyboard, or a <select> a window put the focus on (data-focus names it)
            val fname = x.field?.name?.takeIf { it.isNotEmpty() } ?: x.attrs["data-focus"]
            if (fname != null && fname == Focus.name) {
                n.states = n.states + "focus" + "focus-visible"
                // only boxes a :focus-within rule can name get it (the join box), so the rest of the page keeps the look it has (nothing to work out again)
                var a: Node? = n; while (a != null) { if (a.classes.any { it in focusWithin }) a.states = a.states + "focus-within"; a = a.parent }
            }
        }
        build(e, parent)
        val t0 = System.nanoTime()
        val memo = if (StyleMemo.off || Reuse.off || styles != null) null else StyleMemo.Pass(e, map, sc)
        val r = styleIn(e, map, parent, parentStyle, sc, path, memo); memo?.done()
        Perf.styleNs += System.nanoTime() - t0; Perf.styles++; return r
    }
    private fun styleIn(e: E, map: java.util.IdentityHashMap<E, Node>, parent: Node, parentStyle: Style?, sc: Screen, path: String, memo: StyleMemo.Pass? = null): S {
        // an unchanged part of the page, in the same place and surroundings, keeps the boxes it had (only its newest click actions move in)
        if (memo != null && e.tag != "#text") memo.reuse(e, path, parentStyle)?.let { return it }
        val mark = memo?.mark() ?: 0
        val r = styleOwn(e, map, parent, parentStyle, sc, path, memo)
        memo?.keep(e, path, parentStyle, r, mark)
        return r
    }
    private fun styleOwn(e: E, map: java.util.IdentityHashMap<E, Node>, parent: Node, parentStyle: Style?, sc: Screen, path: String, memo: StyleMemo.Pass?): S {
        val node = map[e] ?: parent
        val st = if (e.tag == "#text") parentStyle ?: Css.of(node, sc, null) else Css.of(node, sc, parentStyle, e.inline)
        // a box's name in the page: its tag and classes and how many like it came before, so a window put in between leaves the
        // names of the boxes after it as they were (their looks are kept, and what they remember stays with them)
        val seen = HashMap<String, Int>()
        val kids = e.kids.map { k -> if (k.tag == "#text") styleIn(k, map, node, st, sc, path, memo) else {
            val b = "/" + k.tag + (if (k.cls.isBlank()) "" else "." + k.cls.trim().split(Regex("\\s+")).joinToString("."))
            val c = seen[b] ?: 0; seen[b] = c + 1
            styleIn(k, map, node, st, sc, "$path$b:$c", memo) } }.filter { it.st["display"] != "none" }.flatMap { if (it.st["display"] == "contents") it.kids else listOf(it) }
        fun pseudo(p: Node): S? {
            if (!Css.mayHaveContent(p, sc)) return null
            val ps = Css.of(p, sc, st)
            if (!ps.has("content") || ps["content"] == "none" || ps["display"] == "none") return null
            // content:"Meet" (the call page's short name on phones): words, laid out like any other
            val words = ps["content"]?.trim()?.let { c -> Regex("^([\"'])(.*)\\1$").find(c)?.groupValues?.get(2) }?.takeIf { it.isNotEmpty() }
                // a lone symbol (✓, ✦) as text, in the element's colour, never as a coloured emoji
                ?.let { w -> if (w.length == 1 && w[0].code in 0x2600..0x27BF) w + "\uFE0E" else w }
            val inside = if (words != null) listOf(S(E("#text").also { it.text = words }, p, ps, emptyList(), null, null)) else emptyList()
            return S(E("::" + p.pseudo), p, ps, inside, null, null)
        }
        // a block holding both blocks and loose text: each run of text goes in its own line box (an anonymous block)
        val disp = st["display"] ?: S.defaultDisplay(e.tag)
        var kidsOut = kids
        // the children of a flex or grid box are blocks whatever they were (CSS "blockification"): a <span> holding
        // words and a badge is one paragraph, not three pieces
        if (disp == "flex" || disp == "inline-flex" || disp == "grid" || disp == "inline-grid") kidsOut = kids.map { k ->
            val d = k.st["display"] ?: S.defaultDisplay(k.e.tag)
            if (k.e.tag == "#text" || k.e.icon != null || k.e.custom != null || k.e.tag in setOf("input", "select", "textarea", "button", "img") || d != "inline") k
            else S(k.e, k.node, Style(k.st.values + mapOf("display" to "block"), k.st.parent), k.kids, k.after, k.before, k.path).also { c -> memo?.made(c) } }
        // a textarea between blocks sits alone on a line, its bottom edge as its baseline (it scrolls): the line's own room under the baseline shows below it
        if (e.tag != "#text" && disp != "flex" && disp != "inline-flex" && disp != "grid" && disp != "inline-grid" && kids.any { it.e.tag == "textarea" && it.display == "inline-block" && !it.fixed && !it.absolute }) {
            val anonNode = Node("#anon", emptySet(), emptyMap(), node)
            val anonSt = Css.of(anonNode, sc, st)
            kidsOut = kidsOut.map { k -> if (k.e.tag != "textarea" || k.display != "inline-block" || k.fixed || k.absolute) k else {
                val fs = anonSt.fontSize(); val lh = anonSt.lineHeight(); val asc = Math.round(Fonts.ASC * fs).toFloat(); val desc = Math.round(Fonts.DESC * fs).toFloat()
                val under = lh - asc - kotlin.math.floor((lh - asc - desc) / 2)
                S(E("#anon"), anonNode, Style(anonSt.values + mapOf("padding-bottom" to "${under}px"), anonSt.parent), listOf(k), null, null, "") } }
        }
        if (e.tag != "#text" && disp != "flex" && disp != "inline-flex" && disp != "grid" && disp != "inline-grid" && kids.any { it.inlineLevel && !it.fixed && !it.absolute } && kids.any { !it.inlineLevel && !it.fixed && !it.absolute }) {
            val out = mutableListOf<S>(); val run = mutableListOf<S>()
            val anonNode = Node("#anon", emptySet(), emptyMap(), node)
            val anonSt = Css.of(anonNode, sc, st)
            fun flush() { if (run.isNotEmpty()) { if (run.any { it.e.tag != "#text" || !(it.e.text ?: "").isBlank() }) {
                // an inline-block's top and bottom margins make its line taller (the "Delete my account" link under the buttons)
                val blocks = run.filter { it.e.tag != "#text" && it.display == "inline-block" }
                fun mg(side: String) = blocks.maxOfOrNull { k -> k.st["margin-$side"]?.let { v -> Style.len(v, k.st.fontSize(), 0f) } ?: 0f } ?: 0f
                val mt = mg("top"); val mb = mg("bottom")
                val ast = if (mt > 0f || mb > 0f) Style(anonSt.values + mapOf("padding-top" to "${mt}px", "padding-bottom" to "${mb}px"), anonSt.parent) else anonSt
                out += S(E("#anon"), anonNode, ast, run.toList(), null, null, "") }
                run.clear() } }
            for (k in kids) if (k.inlineLevel && !k.fixed && !k.absolute) run += k else { flush(); out += k }
            flush(); kidsOut = out
        }
        styles?.let { if (e.tag != "#text") it[placeName(node)] = listOf("display", "font-size", "line-height", "font-family", "font-weight", "width", "height", "padding", "margin", "flex", "position").mapNotNull { k -> st[k]?.let { v -> "$k:$v" } }.joinToString("; ") }
        return S(e, node, st, kidsOut, if (e.tag == "#text") null else pseudo(node.after()), if (e.tag == "#text") null else pseudo(node.before()), path).also { memo?.made(it) }
    }

    // ---------- text ----------
    fun weight(st: Style) = FontWeight(st.weight().coerceIn(100, 900))
    fun textStyle(st: Style): TextStyle {
        val fs = st.fontSize(); val lh = st.lineHeight()
        return TextStyle(
            color = Color(st.color() ?: 0xff000000.toInt()),
            fontSize = fs.sp, fontWeight = weight(st), fontFamily = Fonts.family(st),
            lineHeight = lh.sp, letterSpacing = (st.letterSpacing() / fs).em,
            textAlign = when (st["text-align"]) { "center" -> TextAlign.Center; "right", "end" -> TextAlign.End; else -> TextAlign.Start },
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            // the element's own underline / line-through is drawn by Txt, Chrome's way (see Deco)
        )
    }
    /** text-decoration: underline / line-through (it reaches the words inside; null leaves the outer one) */
    private fun deco(st: Style): androidx.compose.ui.text.style.TextDecoration? {
        val v = (st["text-decoration-line"] ?: st["text-decoration"] ?: return null)
        val l = listOfNotNull(androidx.compose.ui.text.style.TextDecoration.Underline.takeIf { v.contains("underline") }, androidx.compose.ui.text.style.TextDecoration.LineThrough.takeIf { v.contains("line-through") })
        return if (l.isEmpty()) null else androidx.compose.ui.text.style.TextDecoration.combine(l)
    }
    private fun span(st: Style) = SpanStyle(color = Color(st.color() ?: 0xff000000.toInt()), fontSize = st.fontSize().sp, fontWeight = weight(st), fontFamily = Fonts.family(st), letterSpacing = (st.letterSpacing() / st.fontSize()).em, textDecoration = deco(st))
    fun inlineText(s: S): AnnotatedString {
        val all = buildAnnotatedString {
            fun add(k: S, top: Boolean) {
                if (k.e.tag == "#text") { append(transform(k.e.tick?.let { Tick.now; it() } ?: k.e.text ?: "", k.st)); return }
                if (k.st["display"] == "block" && length > 0) append("\n")
                if (k.atom) { append(ATOM); return }
                withStyle(span(k.st)) { k.kids.forEach { add(it, false) } }
            }
            s.kids.forEach { add(it, true) }
        }
        // spaces at the very start and end of a block's text take no room in the browser
        if (s.st["white-space"]?.startsWith("pre") == true) return all
        var a = 0; var b = all.length
        while (a < b && all[a] == ' ') a++
        while (b > a && all[b - 1] == ' ') b--
        return if (a == 0 && b == all.length) all else all.subSequence(a, b)
    }
    /** The same tree, its insides styled again with a container width (cqw). */
    fun restyle(s: S, cw: Float): S {
        val sc = Style.screen.copy(container = cw)
        fun again(k: S, parent: Style): S {
            if (k.e.tag == "#text") return S(k.e, k.node, parent, emptyList(), null, null, k.path)
            val st = Css.of(k.node, sc, parent, k.e.inline)
            return S(k.e, k.node, st, k.kids.map { again(it, st) }, k.after?.let { again(it, st) }, k.before?.let { again(it, st) }, k.path)
        }
        // lengths are worked out against Style.screen, so it holds the container's width while this runs
        val keep = Style.screen; Style.screen = sc
        try { return S(s.e, s.node, s.st, s.kids.map { again(it, s.st) }, s.after, s.before, s.path).also { it.contained = true } } finally { Style.screen = keep }
    }
    /** Stands in the text for an inline-block, which is drawn as its own box in that place. */
    const val ATOM = '\uFFFC'
    /** The inline-blocks inside a run of text, in the order they appear. */
    fun atoms(s: S): List<S> { val out = mutableListOf<S>(); fun walk(k: S) { k.kids.forEach { if (it.atom) out += it else if (it.e.tag != "#text") walk(it) } }; walk(s); return out }
    // Chrome never starts a new line right after a "/" (Android would, inside links): a zero-width joiner keeps them together
    private val SLASH = Regex("/(?=\\S)")
    internal fun transform(t0: String, st: Style): String {
        val t = if (st["word-break"] == "break-all" || st["overflow-wrap"] == "anywhere") t0 else SLASH.replace(t0, "/\u2060")
        return when (st["text-transform"]) { "uppercase" -> t.uppercase(); "lowercase" -> t.lowercase(); else -> t }
    }
}

// ---------- layout data passed from a child to its parent ----------
private class Item(val s: S) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?) = this@Item
    // the same box: an unchanged part of the page is then left as it is (not drawn or measured again)
    override fun equals(other: Any?) = other is Item && other.s === s
    override fun hashCode() = System.identityHashCode(s)
}

/**
 * After a change (a letter typed, a toast), the parts of the page that came out exactly the same are given back as the
 * very boxes drawn last time, so only what really changed is drawn and measured again (a slow phone redrew the whole
 * page for every letter). A box is kept only if its markup, its values and all its insides are the same; parts that
 * draw something of their own (a photo, an input box, a list that loads more) are always made fresh.
 */
/**
 * The style pass for a big page (the front page has about a thousand elements) is the slow part of every change on a
 * cheap phone. A part of the page that is exactly the same as last time (same markup, same place, same surroundings:
 * parents, earlier brothers and sisters, its parent's styles, and what :has() looks for) gets exactly the same styles,
 * so its boxes from last time are kept. Parts holding a typed field or a drawn picture are always styled again.
 */
/** Typed letters waiting to reach the app (sent once typing pauses, a button is pressed, or the box goes away). */
object Typing {
    const val PAUSE_MS = 300L
    private val waiting = LinkedHashMap<Any, () -> Unit>()
    fun later(box: Any, send: () -> Unit) { waiting[box] = send }
    fun flush(box: Any) { waiting.remove(box)?.invoke() }
    fun flush() { if (waiting.isEmpty()) return; val all = waiting.values.toList(); waiting.clear(); all.forEach { it() } }
}

object StyleMemo {
    @Volatile var off = false
    @JvmField var hits = 0
    private class Entry(val fp: Long, val ctx: Long, val sc: Screen, val parentStyle: Style?, val s: S, val made: List<Pair<Int, S>>, val size: Int)
    private val kept = HashMap<String, Entry>()
    /** the classes that rules with ":has(...) something" look for, anywhere on the page */
    /** the classes that "x + y" and "x ~ y" rules name on the left (the only things about earlier brothers and sisters any rule looks at, with their count) */
    /** for each tag, up to which place :nth-child rules can tell boxes apart (every place for a rule like n+27) */
    private val nthCap: Map<String, Int> by lazy {
        val out = HashMap<String, Int>()
        for (r in CssData.rules) for (m in Regex("(?:^|[\\s>+~(])([a-z0-9]*)[^\\s>+~(]*?:nth-(?:last-)?(?:child|of-type)\\(([^)]*)\\)").findAll(r.selector)) {
            val tag = m.groupValues[1].ifEmpty { "*" }; val arg = m.groupValues[2]
            val cap = if (arg.contains('n') || arg.contains("odd") || arg.contains("even")) Int.MAX_VALUE else (arg.trim().toIntOrNull() ?: Int.MAX_VALUE - 1) + 1
            out[tag] = maxOf(out[tag] ?: 0, cap)
        }
        out }
    private val plusClasses: Set<String> by lazy { sibClasses('+') }
    private val tildeClasses: Set<String> by lazy { sibClasses('~') }
    private fun sibClasses(op: Char): Set<String> = CssData.rules.flatMap { r -> Regex("([^\\s>+~]+)\\s*" + Regex.escape(op.toString()) + "(?!=)").findAll(r.selector).flatMap { m -> Regex("\\.([\\w-]+)").findAll(m.groupValues[1]).map { it.groupValues[1] } } }.toSet()
    private val hasClasses: Set<String> by lazy { CssData.rules.flatMap { r -> Regex(":has\\(([^)]*)\\)").findAll(r.selector).flatMap { m -> Regex("\\.([\\w-]+)").findAll(m.groupValues[1]).map { it.groupValues[1] } }.toList() }.toSet() }

    private fun mix(h: Long, x: Long): Long { var z = (h xor x) * -0x61c8864680b583ebL; z = z xor (z ushr 29); return z * -0x4b47d5b1b3b3c0d5L }
    private fun str(h: Long, v: String?): Long { if (v == null) return mix(h, 7L); var z = mix(h, v.length.toLong() + 11); for (c in v) z = z * 1099511628211L xor c.code.toLong(); return mix(z, 13L) }
    private fun map(h: Long, m: Map<String, String>): Long { var z = mix(h, m.size.toLong()); for ((k, v) in m) z = str(str(z, k), v); return z }

    class Pass(root: E, private val nodes: java.util.IdentityHashMap<E, Node>, private val sc: Screen) {
        private val fps = java.util.IdentityHashMap<E, Long>()
        private val order = java.util.IdentityHashMap<E, Int>()
        private val pre = ArrayList<E>()
        private val sizes = java.util.IdentityHashMap<E, Int>()
        private val ctxs = java.util.IdentityHashMap<Node, Long>()
        private val made = ArrayList<Pair<E, S>>()
        private var global = 0L
        init {
            var counts = 0L
            fun walk(x: E): Long? {
                order[x] = pre.size; pre += x
                var h = str(str(str(0L, x.tag), x.cls), x.text)
                h = map(map(h, x.attrs), x.inline); h = str(str(h, x.icon), x.colours); h = str(h, x.key?.toString()); h = mix(h, if (x.onClick != null) 1L else 2L)
                nodes[x]?.let { n -> h = mix(h, n.states.sorted().joinToString(",").let { st -> str(0L, st) }); n.classes.forEach { c -> if (c in hasClasses) counts = str(counts, c) } }
                h = mix(h, Reuse.kind(x).toLong()); x.field?.let { f -> h = str(str(mix(h, if (f.autofocus) 17L else 19L), f.kind), f.name); h = mix(h, if (f.onDone == null) 23L else 29L) }
                var ok = true
                for (k in x.kids) { val f = walk(k); if (f == null) ok = false else h = mix(h, f) }
                sizes[x] = pre.size - order[x]!!
                if (ok) fps[x] = h
                return if (ok) h else null
            }
            walk(root); global = counts
        }
        /** where a node sits: its parents (tags, classes, attributes, states, places) and the brothers and sisters before it */
        private fun ctx(n: Node): Long = ctxs[n] ?: run {
            var h = n.parent?.let { ctx(it) } ?: global
            h = str(h, n.tag); for (c in n.classes.sorted()) h = str(h, c); h = map(h, n.attrs); h = str(h, n.states.sorted().joinToString(","))
            // its place only as far as a rule can tell (first, last, first of its kind, or the number a :nth-child rule names), so a
            // window put in the middle of a page leaves the boxes after it as they were
            h = mix(h, (if (n.index == 1) 1L else 0L) or (if (n.index == n.total) 2L else 0L) or (if (generateSequence(n.prev) { it.prev }.none { it.tag == n.tag }) 4L else 0L))
            h = mix(h, minOf(n.index, maxOf(nthCap[n.tag] ?: 0, nthCap["*"] ?: 0)).toLong()); h = mix(h, if (n.text) 3L else 5L)
            // of the brothers and sisters before it, only what a "+" or "~" rule can look at (a change further up the menu leaves the rest as it was)
            n.prev?.let { p -> for (c in p.classes.sorted()) if (c in plusClasses) h = str(h, c) }
            var p = n.prev; while (p != null) { for (c in p.classes.sorted()) if (c in tildeClasses) h = str(h, "~" + c); p = p.prev }
            ctxs[n] = h; h }
        fun mark() = made.size
        fun made(s: S) { made += s.e to s }
        fun reuse(e: E, path: String, parentStyle: Style?): S? {
            if (path.isEmpty()) return null
            val fp = fps[e] ?: return null; val n = nodes[e] ?: return null
            val k = kept[path] ?: return null
            if (k.fp != fp || k.size != sizes[e] || k.sc != sc || !same(k.parentStyle, parentStyle) || k.ctx != ctx(n)) return null
            // the newest markup (its click actions) in the kept boxes
            val base = order[e]!!
            for ((i, s) in k.made) { val ne = pre[base + i]; s.renew(ne); made += ne to s }
            hits++
            return k.s
        }
        fun keep(e: E, path: String, parentStyle: Style?, s: S, mark: Int) {
            if (path.isEmpty()) return
            val fp = fps[e] ?: return; val n = nodes[e] ?: return
            val base = order[e]!!
            val list = ArrayList<Pair<Int, S>>(made.size - mark)
            for (j in mark until made.size) { val (me, ms) = made[j]; val o = order[me] ?: continue; list += (o - base) to ms }
            kept[path] = Entry(fp, ctx(n), sc, parentStyle, s, list, sizes[e]!!)
        }
        fun done() { if (kept.size > 6000) kept.clear() }
        private fun same(a: Style?, b: Style?): Boolean { var x = a; var y = b
            while (x !== y) { if (x == null || y == null || x.values != y.values) return false; x = x.parent; y = y.parent }
            return true }
    }
}

object Reuse {
    /** for the checks: every change draws everything again (the old way), to compare with */
    @Volatile var off = false
    /** pairs of styles found equal (new to old) in this merge, so each element compares only its own values, not its whole parent chain again */
    private val equal = java.util.IdentityHashMap<Style, Style>()
    private fun sameStyle(a: Style?, b: Style?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return false
        if (equal[a] === b) return true
        if (a.values != b.values || !sameStyle(a.parent, b.parent)) return false
        equal[a] = b; return true }
    fun mergePage(n: S, o: S?): S = try { merge(n, o) } finally { equal.clear() }
    /** what kind of drawn or typed box it is (what it draws or holds reaches a kept box through S.live) */
    internal fun kind(e: E) = (if (e.field != null) 1 else 0) or (if (e.custom != null) 2 else 0) or (if (e.image != null) 4 else 0) or (if (e.nat != null) 8 else 0) or (if (e.onScrollEnd != null) 16 else 0)
    private fun sameField(a: Field?, b: Field?) = a === b || (a != null && b != null && a.kind == b.kind && a.name == b.name && a.autofocus == b.autofocus && (a.onDone == null) == (b.onDone == null))
    private fun sameE(a: E, b: E) = a.tag == b.tag && a.cls == b.cls && a.attrs == b.attrs && a.inline == b.inline && a.text == b.text && a.icon == b.icon &&
        a.colours == b.colours && a.key == b.key && (a.onClick == null) == (b.onClick == null) && kind(a) == kind(b) && sameField(a.field, b.field)
    fun merge(n: S, o: S?): S {
        if (off || o == null || n.path != o.path) return n
        if (n === o) return o   // kept whole by the style pass
        val kids = if (n.kids.size == o.kids.size) n.kids.mapIndexed { i, k -> merge(k, o.kids[i]) } else {
            // a box came or went (a toast, a window): the others are found again by their place in the markup
            val byPath = o.kids.groupBy { it.path }.filter { (p, l) -> p.isNotEmpty() && l.size == 1 }
            n.kids.map { k -> merge(k, byPath[k.path]?.first()) } }
        val after = n.after?.let { merge(it, o.after) }; val before = n.before?.let { merge(it, o.before) }
        val same = sameE(n.e, o.e) && n.node.states == o.node.states && sameStyle(n.st, o.st) && after === o.after && before === o.before &&
            kids.size == o.kids.size && kids.indices.all { kids[it] === o.kids[it] }
        if (same) { o.renew(n.e); return o }   // the newest markup (its click actions), in the box already on screen
        val changed = kids.indices.any { kids[it] !== n.kids[it] } || after !== n.after || before !== n.before
        return if (!changed) n else S(n.e, n.node, n.st, kids, after, before, n.path)
    }
}

/** The element's own box (a text run has none: its style is its parent's, for the letters). */
internal fun S?.box(): S? = this?.takeIf { it.e.tag != "#text" }

/**
 * Margins that meet through a parent, the browser's way: a block with no padding or border on top gives its first child's
 * top margin to the outside (and the same at the bottom), so a heading's margin sits above the section, not inside it.
 */
internal object Collapse {
    private fun mg(s: S, i: Int, key: String) = s.st[key]?.let { Style.len(it, s.st.fontSize(), 0f) } ?: s.st.box("margin")[i]
    private fun blockish(k: S?) = k != null && k.e.tag != "#text" && !k.absolute && !k.fixed && k.display in setOf("block", "list-item", "flex", "grid", "table")
    private fun plain(s: S) = s.e.tag != "#text" && (s.display == "block" || s.display == "list-item") && !s.absolute && !s.fixed &&
        (s.st["overflow"] ?: "visible") == "visible" && s.st["overflow-x"].let { it == null || it == "visible" } && s.st["overflow-y"].let { it == null || it == "visible" } && s.st["container-type"] == null
    private fun inflow(s: S) = (listOfNotNull(s.before) + s.kids + listOfNotNull(s.after)).filter { it.e.tag == "#text" || (!it.absolute && !it.fixed) }
    fun top(s: S, inBlock: Boolean = (s.outer ?: s).inBlock): Boolean = inBlock && plain(s) && (s.st.padding()[0] == 0f) && BoxPaint.spec(s.st, 1f).borderWidth[0] == 0f && blockish(inflow(s).firstOrNull())
    fun bottom(s: S, inBlock: Boolean = (s.outer ?: s).inBlock): Boolean = inBlock && plain(s) && (s.st.padding()[2] == 0f) && BoxPaint.spec(s.st, 1f).borderWidth[2] == 0f &&
        s.st["height"].let { it == null || it == "auto" } && s.st["min-height"].let { it == null || it == "0" || it == "0px" || it == "auto" } && blockish(inflow(s).lastOrNull())
    private fun all(k: S, first: Boolean): List<Float> {
        val own = mg(k, if (first) 0 else 2, if (first) "margin-top" else "margin-bottom")
        val pass = if (first) top(k, true) else bottom(k, true)
        val next = if (pass) inflow(k).let { if (first) it.first() else it.last() } else null
        return listOf(own) + (next?.let { all(it, first) } ?: emptyList())
    }
    /** The margin that shows outside k (css px): the largest positive one plus the most negative one. */
    fun outTop(k: S) = all(k, true).let { m -> (m.filter { it > 0f }.maxOrNull() ?: 0f) + (m.filter { it < 0f }.minOrNull() ?: 0f) }
    fun outBottom(k: S) = all(k, false).let { m -> (m.filter { it > 0f }.maxOrNull() ?: 0f) + (m.filter { it < 0f }.minOrNull() ?: 0f) }
}

/** Sticky boxes (the top bar): drawn over the page, where the page would put them but never above their "top" line. */
/** counts for the speed test (PerfTest): how often boxes are composed and pages laid out */
object Perf { @JvmField var trace: MutableList<String>? = null; @JvmField var flows = 0; @JvmField var lays = 0; @JvmField var renders = 0; @JvmField var layouts = 0; @JvmField var styleNs = 0L; @JvmField var styles = 0 }
class Stickies(val scroll: androidx.compose.foundation.ScrollState) {
    val at = androidx.compose.runtime.mutableStateMapOf<S, FloatArray>()   // the box -> x, y in the page (unscrolled), width
    var box: androidx.compose.ui.layout.LayoutCoordinates? = null           // the scrolling page
}
val LocalStickies = androidx.compose.runtime.staticCompositionLocalOf<Stickies?> { null }

/** Draws a whole tree. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Render(s: S, modifier: Modifier = Modifier) {
    Perf.renders++; Perf.trace?.add("R " + s.e.tag + s.path)
    val d = LocalDensity.current.density
    // background-clip: text (the website's gradient words): the letters are drawn solid, then the background fills only them
    val clipText = s.e.tag != "#text" && (s.st["background-clip"] ?: s.st["-webkit-background-clip"]) == "text" && s.st["background-image"]?.contains("gradient(") == true
    val st = if (clipText) remember(s) { Style(s.st.values + mapOf("color" to "#000000"), s.st.parent) } else s.st
    if (s.e.tag == "#text") { Txt(AnnotatedString(Dom.transform(s.e.tick?.let { Tick.now; it() } ?: s.e.text ?: "", st)), st, modifier, softWrap = st["white-space"].let { it != "nowrap" && it != "pre" }); return }
    val sticks = LocalStickies.current
    if (st["position"] == "sticky" && sticks != null && !s.stuck) {
        // in the page it keeps its place but draws nothing; the page draws it over everything (see PageRender)
        val inner = remember(s) { S(s.e, s.node, s.st, s.kids, s.after, s.before, s.path).also { it.stuck = true; it.contained = s.contained; it.inBlock = s.inBlock; it.fill = s.fill; it.cb = s.cb } }
        androidx.compose.runtime.DisposableEffect(s) { onDispose { sticks.at.remove(s) } }
        Render(inner, modifier.drawWithContent { }.onGloballyPositioned { c -> val box = sticks.box ?: return@onGloballyPositioned
            if (!box.isAttached || !c.isAttached) return@onGloballyPositioned
            val o = box.localPositionOf(c, androidx.compose.ui.geometry.Offset.Zero)
            val v = floatArrayOf(o.x, o.y + sticks.scroll.value, c.size.width.toFloat())
            if (!(sticks.at[s]?.contentEquals(v) ?: false)) sticks.at[s] = v })
        return
    }
    // a list item: its marker ("• ", "1. ") hangs outside, just left of the item, on its first line
    val ls = st["list-style-type"] ?: st["list-style"]?.split(" ")?.firstOrNull { it in setOf("disc", "circle", "square", "decimal", "none") }
    if (s.display == "list-item" && !s.marked && ls != null && ls != "none" && (st["list-style-position"] ?: "outside") == "outside") {
        val item = remember(s) { S(s.e, s.node, s.st, s.kids, s.after, s.before, s.path).also { it.marked = true; it.contained = s.contained; it.outer = s } }
        val top = (st.padding()[0] + BoxPaint.spec(st, 1f).borderWidth[0])
        if (ls == "decimal") {
            val mark = "${(s.node.parent?.kids?.filter { it.tag == "li" }?.indexOf(s.node) ?: 0) + 1}. "
            Layout({ Render(item, Modifier); Txt(AnnotatedString(mark), st, Modifier, softWrap = false, maxLines = 1) }, modifier) { ms, c ->
                val p = ms[0].measure(c); val mk = ms[1].measure(Constraints())
                layout(p.width, p.height) { p.place(0, 0); mk.place(-mk.width, (top * d).roundToInt()) }
            }
        } else {
            // Chrome draws disc, circle and square itself, sized by the font (list_marker.cc): measured on the notes window
            val fs = st.fontSize(); val asc = Math.round(Fonts.ASC * fs); val desc = Math.round(Fonts.DESC * fs)
            val off = asc * 2 / 3; val bw = (off + 1) / 2
            val lineTop = kotlin.math.floor((st.lineHeight() - asc - desc) / 2f)
            val x0 = -(off + 7).toFloat(); val y0 = top + lineTop + 3 * (asc - off) / 2
            val col = st["color"]?.let { CssValue.color(it) }?.let { Color(it) } ?: Color.Black
            Render(item, modifier.drawBehind {
                val r = bw * d / 2f; val c = androidx.compose.ui.geometry.Offset(x0 * d + r, y0 * d + r)
                when (ls) {
                    "circle" -> drawCircle(col, r - 0.5f * d, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1f * d))
                    "square" -> drawRect(col, androidx.compose.ui.geometry.Offset(x0 * d, y0 * d), androidx.compose.ui.geometry.Size(bw * d, bw * d))
                    else -> drawCircle(col, r, c)
                }
            })
        }
        return
    }
    // container-type: its children's cqw lengths are its own width, known once it's measured: style them again then
    if (!s.contained && (st["container-type"] == "size" || st["container-type"] == "inline-size")) {
        // its own width is known after it is laid out once; until then the screen's width stands in
        val pad0 = st.padding(); val bw0 = BoxPaint.spec(st, 1f).borderWidth
        val guess = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
        var outer by remember(s) { androidx.compose.runtime.mutableFloatStateOf(guess) }
        val cw = outer - pad0[1] - pad0[3] - bw0[1] - bw0[3]
        val s2 = remember(s, cw) { Dom.restyle(s, cw) }
        Render(s2, modifier.onSizeChanged { outer = it.width / d })
        return
    }
    val box0 = remember(s) { BoxPaint.spec(st, d).let { if (s.bgUnder) it.copy(bgColor = 0) else it } }
    val box = if (clipText) remember(s) { box0.copy(layers = emptyList(), bgColor = 0) } else box0
    // filter: blur() on a round box of one colour (the website's soft glows): drawn as the blurred disc it becomes
    val soft = st["filter"]?.let { f -> Regex("^blur\\(([\\d.]+)px\\)$").find(f.trim())?.groupValues?.get(1)?.toFloatOrNull() }?.takeIf { box.oval && box.bgColor != 0 && box.layers.isEmpty() && s.kids.isEmpty() }
    val pad = st.padding()
    val bw = box.borderWidth
    var m = modifier
    // where the elements a selector asks about are on the screen (the guided tour lights them up)
    val watched = Dom.watch.let { w -> remember(s, w) { w.filter { Css.select(it, s.node) } } }
    if (watched.isNotEmpty()) androidx.compose.runtime.DisposableEffect(watched) { onDispose { watched.forEach { Dom.spots.remove(it) } } }
    if (watched.isNotEmpty()) m = m.onGloballyPositioned { c -> val o = c.positionInRoot() - Dom.pageAt; val r = androidx.compose.ui.geometry.Rect(o.x / d, o.y / d, (o.x + c.size.width) / d, (o.y + c.size.height) / d); watched.forEach { k -> if (Dom.spots[k] != r) Dom.spots[k] = r } }
    // visibility:hidden keeps its place but draws nothing; a "visibility 0s <delay>" transition waits that long first (a panel sliding away)
    val hide = st["visibility"] == "hidden"
    val hideAfter = if (hide) st["transition"]?.let { t -> Regex("visibility\\s+[\\d.]+m?s\\s+(?:[a-z-]+\\s+)?([\\d.]+)(m?s)").find(t)?.let { val v = it.groupValues[1].toFloat(); if (it.groupValues[2] == "ms") v.toLong() else (v * 1000).toLong() } } ?: 0L else 0L
    var hidden by remember { androidx.compose.runtime.mutableStateOf(hide) }
    androidx.compose.runtime.LaunchedEffect(hide) { if (hide && hideAfter > 0 && !Anim.off && Anim.frozenAt == null) kotlinx.coroutines.delay(hideAfter); hidden = hide }
    if (hidden) m = m.drawWithContent { }
    // .rv: hidden 26px low until 12% of it is on screen (40px above the bottom), then rises in over .8s, like the website
    if (Dom.reveal && !Anim.off && Anim.frozenAt == null && s.path !in Dom.shown && " rv " in " ${s.e.cls} ") {
        val rise = remember(s.path) { androidx.compose.animation.core.Animatable(0f) }
        val delayMs = st["transition-delay"]?.let { v -> v.removeSuffix("s").toFloatOrNull()?.let { (it * 1000).toLong() } } ?: 0L
        var seen by remember(s.path) { androidx.compose.runtime.mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(seen) { if (seen) { kotlinx.coroutines.delay(delayMs); rise.animateTo(1f, androidx.compose.animation.core.tween(800, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .8f, .2f, 1f))); Dom.shown += s.path } }
        m = m.onGloballyPositioned { c -> if (!seen) { val y = c.positionInRoot().y; val hgt = c.size.height.toFloat(); val bottom = c.findRootCoordinates().size.height - 40f * d
            val inView = kotlin.math.min(bottom, y + hgt) - kotlin.math.max(0f, y); if (hgt <= 0f || inView >= 0.12f * hgt || inView >= 0.12f * bottom) seen = true } }
            .graphicsLayer { val p = rise.value; alpha = p; translationY = (1f - p) * 26f * d }
    }
    // :active press (the website's buttons shrink a little)
    val src = remember { MutableInteractionSource() }
    if (s.e.onClick != null && !hidden) {
        val pressed by src.collectIsPressedAsState()
        val act = remember(s) { Css.of(s.node.variant(states = s.node.states + "active"), Screen(0f, 0f), null) }
        val scale = act["transform"]?.let { Regex("scale\\(([\\d.]+)\\)").find(it)?.groupValues?.get(1)?.toFloatOrNull() } ?: 1f
        m = m.graphicsLayer { if (pressed) { scaleX = scale; scaleY = scale } }
    }
    // (a soft glow takes its opacity in its colour: a see-through layer would cut it off at its box)
    // (a box hidden until its animation shows it, like the website's rising words, is shown by the animation alone)
    val fadesIn = remember(s) { st["opacity"]?.toFloatOrNull() == 0f && Anim.of(st) != null }
    if (soft == null && !fadesIn) st["opacity"]?.toFloatOrNull()?.let { o -> m = m.graphicsLayer { alpha = o } }
    (st["mask-image"] ?: st["-webkit-mask-image"])?.takeIf { it.contains("gradient(") }?.let { mk ->
        m = m.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent { drawContent(); drawIntoCanvas { c -> BoxPaint.mask(c.nativeCanvas, RectF(0f, 0f, size.width, size.height), mk, box) } } }
    m = with(Anim) { m.animated(st, d, ownsOpacity = fadesIn) }
    st["transform"]?.let { tr -> Move.of(tr, st.fontSize())?.let { mv -> m = m.layout { me, c -> val p = me.measure(c); layout(p.width, p.height) { p.place(mv.dx(p.width.toFloat(), d).roundToInt(), mv.dy(p.height.toFloat(), d).roundToInt()) } } } }
    // measured where it ends up, after any translate (like the browser's getBoundingClientRect)
    Dom.probe?.let { pr -> if (s.path.isNotEmpty()) m = m.onGloballyPositioned { c -> val o = c.positionInRoot(); pr[Dom.placeName(s.node)] = floatArrayOf(o.x / d, o.y / d, c.size.width / d, c.size.height / d) } }
    outline(st)?.let { (w, off, col) ->
        // outline: drawn outside the box, over everything, without moving anything (the green ring round a focused box)
        val rr = remember(s) { BoxPaint.radii(st) }
        m = m.drawWithContent {
            drawContent()
            val k = density; val o = (off + w / 2f) * k
            val path = androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(-o, -o, size.width + o, size.height + o,
                androidx.compose.ui.geometry.CornerRadius((rr[0] + off + w / 2f).coerceAtLeast(0f) * k), androidx.compose.ui.geometry.CornerRadius((rr[1] + off + w / 2f).coerceAtLeast(0f) * k),
                androidx.compose.ui.geometry.CornerRadius((rr[2] + off + w / 2f).coerceAtLeast(0f) * k), androidx.compose.ui.geometry.CornerRadius((rr[3] + off + w / 2f).coerceAtLeast(0f) * k))) }
            drawPath(path, Color(col), style = androidx.compose.ui.graphics.drawscope.Stroke(w * k))
        }
    }
    // background-image: url(...) of a picture (a banner): loaded like a photo, drawn over the colour, cover or contain, centred
    val bgUrl = remember(st) { st["background-image"]?.let { Regex("url\\(\"?([^\")]+)\"?\\)").find(it)?.groupValues?.get(1) }?.takeIf { !it.startsWith("data:") } }
    var bgPic by remember(bgUrl) { androidx.compose.runtime.mutableStateOf(bgUrl?.let { com.olexweb.meet.app.screens.Photos.cache.get(it) }) }
    if (bgUrl != null && bgPic == null) androidx.compose.runtime.LaunchedEffect(bgUrl) { bgPic = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.olexweb.meet.app.screens.Photos.load(bgUrl) } }
    m = m.drawBehind {
        drawIntoCanvas { c ->
            val r = RectF(0f, 0f, size.width, size.height)
            if (soft != null) { BoxPaint.softDisc(c.nativeCanvas, r, box.bgColor, soft * density, st["opacity"]?.toFloatOrNull() ?: 1f); return@drawIntoCanvas }
            BoxPaint.drawShadows(c.nativeCanvas, r, box)
            BoxPaint.drawBox(c.nativeCanvas, r, box)
            bgPic?.let { b ->
                val fit = st["background-size"] ?: "auto"
                val k = when (fit) { "cover" -> max(r.width() / b.width, r.height() / b.height); "contain" -> min(r.width() / b.width, r.height() / b.height); else -> density }
                val w = b.width * k; val h = b.height * k
                val dst = RectF((r.width() - w) / 2f, (r.height() - h) / 2f, (r.width() + w) / 2f, (r.height() + h) / 2f)
                c.nativeCanvas.save(); c.nativeCanvas.clipPath(BoxPaint.path(r, box))
                c.nativeCanvas.drawBitmap(b, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
                c.nativeCanvas.restore()
            }
        }
    }
    if (clipText) box0.layers.firstOrNull()?.let { l -> m = m.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent { drawContent(); drawIntoCanvas { c -> BoxPaint.textFill(c.nativeCanvas, RectF(0f, 0f, size.width, size.height), l, box0) } } }
    if (st["overflow"] == "hidden" || st["overflow"] == "auto" || st["overflow-y"] == "auto" || st["overflow-x"] == "auto") m = m.clip(RadiiShape(box, inside = true))
    // overflow-x: clip (Meet's page): nothing shows past the left and right sides (a card's shadow stops there), up and down are free
    if (st["overflow-x"] == "clip" && (st["overflow-y"] ?: "visible") == "visible") m = m.clip(androidx.compose.foundation.shape.GenericShape { sz, _ -> addRect(androidx.compose.ui.geometry.Rect(0f, -1e5f, sz.width, sz.height + 1e5f)) })
    if (st["overflow-x"] == "auto" || st["overflow-x"] == "scroll") {
        // a box that scrolls sideways by itself (a wide table)
        val sc = s.scroller ?: remember(s.path) { Scroller() }.also { s.scroller = it }
        m = m.scrollable(androidx.compose.foundation.gestures.rememberScrollableState { dd -> val old = sc.xoff; sc.xoff = (old - dd).coerceIn(0f, sc.xlimit); old - sc.xoff }, androidx.compose.foundation.gestures.Orientation.Horizontal)
    }
    (st["overflow-y"] ?: st["overflow"]).let { oy -> if (oy == "auto" || oy == "scroll") {
        // a box that scrolls by itself inside the page (max-height + overflow:auto)
        val sc = remember(s.path) { Scroller() }; s.scroller = sc
        androidx.compose.runtime.DisposableEffect(sc) { Dom.scrollers += sc; onDispose { Dom.scrollers -= sc; sc.at = null } }
        m = m.onGloballyPositioned { c -> val o = c.positionInRoot() - Dom.pageAt; sc.d = d; sc.at = androidx.compose.ui.geometry.Rect(o.x / d, o.y / d, (o.x + c.size.width) / d, (o.y + c.size.height) / d) }
        m = m.scrollable(androidx.compose.foundation.gestures.rememberScrollableState { dd -> val old = sc.off; sc.off = (old - dd).coerceIn(0f, sc.limit); old - sc.off }, androidx.compose.foundation.gestures.Orientation.Vertical)
        s.e.onScrollEnd?.let { _ -> val k = 8f * d; androidx.compose.runtime.LaunchedEffect(sc) { androidx.compose.runtime.snapshotFlow { sc.laid && sc.limit - sc.off <= k }.collect { if (it) (s.live?.value ?: s.e).onScrollEnd?.invoke() } } }
    } }
    // pointer-events: none (a see-through cover such as the menu's dimmer while the menu is shut) lets taps through to what is under it
    if (s.e.onClick != null && !hidden && st["pointer-events"] != "none") m = m.clickable(interactionSource = src, indication = null) { Typing.flush(); s.e.onClick?.invoke() }
    // the content box
    val inset = floatArrayOf(pad[0] + bw[0], pad[1] + bw[1], pad[2] + bw[2], pad[3] + bw[3])

    when {
        s.e.custom != null -> {
            // a picture (photo, logo): it fills its own box and is cut to the box's rounded corners, like <img>
            val shape = remember(s) { RadiiShape(box) }
            // what it draws is never asked its size (a video with its own zoom box can't answer); the box's size comes from the styles
            Layout({ NoAsk { (s.live?.value ?: s.e).custom?.invoke(Modifier) } }, m.clip(shape)) { ms, c ->
                val nat = (s.live?.value ?: s.e).nat
                var w: Int; var h: Int
                if (nat != null && st["width"] == null && st["height"] == null) {
                    // the picture's own size, made smaller (never stretched) to fit max-width and max-height
                    val n = nat()
                    if (n == null) { w = 0; h = 0 } else {
                        val cw = s.cb?.get(0)?.takeIf { it.isFinite() }?.let { it / density } ?: if (c.hasBoundedWidth) c.maxWidth / density else Float.MAX_VALUE
                        val ch = s.cb?.get(1)?.takeIf { it.isFinite() }?.let { it / density } ?: if (c.hasBoundedHeight) c.maxHeight / density else Float.MAX_VALUE
                        val mw = st["max-width"]?.let { if (it.endsWith("%")) it.dropLast(1).toFloatOrNull()?.let { p -> cw * p / 100 } else st.px("max-width") } ?: Float.MAX_VALUE
                        val mh = st["max-height"]?.let { if (it.endsWith("%")) (if (ch < Float.MAX_VALUE) it.dropLast(1).toFloatOrNull()?.let { p -> ch * p / 100 } else null) else st.px("max-height") } ?: Float.MAX_VALUE
                        val k = minOf(1f, mw / n.first, mh / n.second)
                        w = (n.first * k * density).roundToInt(); h = (n.second * k * density).roundToInt()
                    }
                } else {
                    val pct = st["width"]?.takeIf { it.endsWith("%") }?.dropLast(1)?.toFloatOrNull()
                    w = if (pct != null && c.hasBoundedWidth) (c.maxWidth * pct / 100f).roundToInt().coerceIn(c.minWidth, c.maxWidth)
                        else st.px("width")?.let { (it * density).roundToInt() }?.coerceIn(c.minWidth, c.maxWidth) ?: if (c.hasBoundedWidth) c.maxWidth else c.minWidth
                    // width: 100% with a max-width (a <canvas> that fills its column up to its own size)
                    st["max-width"]?.takeIf { !it.endsWith("%") }?.let { st.px("max-width") }?.let { w = min(w.toFloat(), it * density).roundToInt().coerceAtLeast(c.minWidth) }
                    val ar = st["aspect-ratio"]?.takeIf { it != "auto" && (st["height"] == null || st["height"] == "auto") }?.split("/")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.isNotEmpty() && it[0] > 0f }
                    val natAuto = if (ar == null && (st["height"] == null || st["height"] == "auto")) nat?.invoke()?.takeIf { it.first > 0 } else null
                    h = if (ar != null) (w * ar.getOrElse(1) { 1f } / ar[0]).roundToInt()
                    else if (natAuto != null) (w.toFloat() * natAuto.second / natAuto.first).roundToInt()
                    else st.px("height")?.let { (it * density).roundToInt() }?.coerceIn(c.minHeight, if (c.hasBoundedHeight) c.maxHeight else Int.MAX_VALUE) ?: if (c.hasBoundedHeight) c.maxHeight else w
                }
                val ps = ms.map { it.measure(Constraints.fixed(w, h)) }
                layout(w, h) { ps.forEach { it.place(0, 0) } }
            }
        }
        s.display == "table" -> Table(s, inset, m)
        s.e.tag == "input" && s.e.attrs["type"] == "range" -> {
            // Chrome's slider: a thin rounded track, filled up to the round thumb, in the accent colour
            val f = (s.live?.value ?: s.e).field
            val min = s.e.attrs["min"]?.toFloatOrNull() ?: 0f; val max = s.e.attrs["max"]?.toFloatOrNull() ?: 100f; val step = s.e.attrs["step"]?.toFloatOrNull() ?: 1f
            val v = (f?.value ?: s.e.attrs["value"])?.toFloatOrNull() ?: ((min + max) / 2)
            val frac = if (max > min) ((v - min) / (max - min)).coerceIn(0f, 1f) else 0f
            fun pick(x: Float, w: Float) { val t = 7.5f * d; val q = ((x - t) / (w - 2 * t)).coerceIn(0f, 1f)
                val nv = (min + Math.round(q * (max - min) / step) * step).coerceIn(min, max); f?.onChange?.invoke(if (nv == Math.floor(nv.toDouble()).toFloat()) nv.toInt().toString() else nv.toString()) }
            val drag = if (f != null) Modifier.pointerInput(f.name) { detectTapGestures { pick(it.x, size.width.toFloat()) } }.pointerInput(f.name + "d") { detectHorizontalDragGestures { ch, _ -> pick(ch.position.x, size.width.toFloat()) } } else Modifier
            Flow(s, inset, m.then(drag).drawBehind { Slider.draw(this, frac, st) }) { }
        }
        s.e.tag == "input" && s.e.attrs["type"] == "file" -> {
            // Chrome's file box: a grey "Choose File" button, then the file's name or "No file chosen"
            val dark = st["color-scheme"]?.contains("dark") == true
            val btn = remember(st) { Style(mapOf("color" to if (dark) "#ffffff" else "#000000", "font-size" to "${st.fontSize()}px", "font-family" to (st["font-family"] ?: "system-ui"), "font-weight" to (st["font-weight"] ?: "400"), "line-height" to "${st.fontSize() * 1.1667f}px"), null) }   // measured: 23.5 px tall with 16 px text
            Flow(s, inset, m) {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.background(Color(if (dark) 0xff6b6b6b.toInt() else 0xffefefef.toInt())).padding(horizontal = 8.dp, vertical = 3.dp)) { Txt(AnnotatedString("Choose File"), btn, Modifier, maxLines = 1, softWrap = false) }
                    Box(Modifier.padding(start = 4.dp)) { Txt(AnnotatedString((s.live?.value ?: s.e).field?.value?.takeIf { it.isNotEmpty() } ?: "No file chosen"), st, Modifier, maxLines = 1, softWrap = false) }
                }
            }
        }
        s.e.tag == "input" && s.e.attrs["type"] == "radio" -> Flow(s, inset, m.drawBehind { Checkbox.radio(this, s.e.attrs.containsKey("checked"), st) }) { }
        s.e.tag == "input" && s.e.attrs["type"] == "checkbox" -> Flow(s, inset, m.drawBehind { Checkbox.draw(this, s.e.attrs.containsKey("checked"), st) }) { }
        s.e.tag == "input" || s.e.tag == "textarea" || s.e.tag == "select" -> {
            val ph = remember(s) { Css.of(s.node.variant(pseudo = "placeholder"), Style.screen, st) }
            val f = (s.live?.value ?: s.e).field
            val value = f?.value ?: s.e.attrs["value"] ?: ""
            // what is in the box right now: the letters as typed (drawn at once), while the app hears of them a moment later
            // (the caret came at once but the letters were drawn from the app's value, so every letter and delete showed late)
            val box = if (f != null) remember(f.name) { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))) } else null
            // what this box has told the app so far: the app's value catches up a little later, and a value it
            // already had (an echo from before the latest letters) must never undo letters typed since
            val sent = if (f != null) remember(f.name) { ArrayDeque<String>() } else null
            if (box != null && sent != null) {
                // read without watching: a letter typed redraws only the letters (Typed below), not this whole box
                val tv = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { box.value }
                if (tv.text != value) {
                    val echo = sent.indexOf(value)
                    if (echo >= 0) repeat(echo) { sent.removeFirst() }   // the app is catching up: keep what is typed (older values can't come back)
                    else { sent.clear(); box.value = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(minOf(tv.selection.end, value.length).let { if (it == tv.text.length) value.length else it })) }
                } else sent.clear()
            }
            val shown = if (f?.kind == "password") "\u2022".repeat(value.length) else value
            val arrow = s.e.tag == "select" && st["appearance"] != "none"
            // Chrome's date, time and drop-down boxes are a little taller inside than a text box (measured at 15 px: +1.5 and +0.5)
            val extra = when { s.e.tag == "select" -> 0.5f; s.e.attrs["type"] == "date" || s.e.attrs["type"] == "time" || s.e.attrs["type"] == "button" -> 1.5f; else -> 0f } * st.fontSize() / 15f
            // Chrome's grabber in a <textarea>'s corner (two short slanted lines) when it can be resized
            val grab = s.e.tag == "textarea" && st["resize"] != "none"
            val m2 = if (grab) m.drawWithContent { drawContent(); val k = density; val x = size.width - (bw[1] + 2.5f) * k; val y = size.height - (bw[2] + 2.5f) * k
                val c = Color(if (st["color-scheme"]?.contains("dark") == true) 0xff9a9a9a.toInt() else 0xff767676.toInt())
                drawLine(c, androidx.compose.ui.geometry.Offset(x - 7f * k, y), androidx.compose.ui.geometry.Offset(x, y - 7f * k), 1f * k)
                drawLine(c, androidx.compose.ui.geometry.Offset(x - 3f * k, y), androidx.compose.ui.geometry.Offset(x, y - 3f * k), 1f * k) } else m
            val picker = s.e.attrs["type"].let { it == "date" || it == "time" }
            // a tap anywhere on the box (its padding too) puts the keyboard there, as in the browser
            val req = remember { androidx.compose.ui.focus.FocusRequester() }
            val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            val typed = f != null && s.e.tag != "select"
            // the box with the keyboard is scrolled fully into sight, with room around it, also once the keyboard is up
            val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            var boxSize by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
            val imeBottom = androidx.compose.foundation.layout.WindowInsets.Companion.ime.getBottom(LocalDensity.current)
            if (typed) androidx.compose.runtime.LaunchedEffect(focused, imeBottom, boxSize) {
                if (focused) { kotlinx.coroutines.delay(120); val room = 24f * d
                    runCatching { seen.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -room, boxSize.width.toFloat(), boxSize.height + room)) } }
            }
            val m3 = if (picker) m2.drawWithContent { drawContent(); Checkbox.picker(this, st, inset, s.e.attrs["type"] == "time") } else m2
            val m4 = if (typed) m3.bringIntoViewRequester(seen).onSizeChanged { boxSize = it }.pointerInput(Unit) { detectTapGestures { runCatching { req.requestFocus() }; kb?.show() } } else m3
            Flow(s, inset, if (arrow) m4.drawBehind { Checkbox.arrow(this, st, inset) } else m4) {
                // Chrome starts a drop-down list's words a little further in (3 px)
                // a <textarea> is "rows" lines tall (2 by default) and its words wrap
                val area = s.e.tag == "textarea"
                val rowsH = if (area) (s.e.attrs["rows"]?.toIntOrNull() ?: 2) * st.lineHeight() else 0f
                Fence(f != null, s) {
                Box((if (extra > 0f) Modifier.padding(vertical = (extra / 2f).dp) else Modifier).then(if (s.e.tag == "select") Modifier.padding(start = 3.dp, end = if (arrow) 16.dp else 0.dp) else Modifier)
                    .then(if (area) Modifier.heightIn(min = rowsH.dp).fillMaxWidth() else if (typed) Modifier.fillMaxWidth() else Modifier)) {
                    Typed(box, value, f?.kind == "password", s.e.attrs["placeholder"] ?: "", ph, st, area)
                    // a drop-down list is as wide as its longest choice (each one measured, none of them drawn)
                    s.e.attrs["options"]?.takeIf { s.e.tag == "select" }?.split("\n")?.forEach { o -> if (o != shown) Txt(AnnotatedString(o), st, Modifier.alpha(0f), maxLines = 1, softWrap = false) }
                    if (f != null) {
                        // the typing itself: Android's own text box, see-through, over the drawn text (so the letters stay where the website puts them)
                        val ts = remember(s) { Dom.textStyle(st).copy(color = Color.Transparent) }
                        if (f.autofocus) androidx.compose.runtime.LaunchedEffect(f.name) { runCatching { req.requestFocus() } }
                        // the caret starts after the words, like the browser's focus()
                        var tfv by box!!
                        val sent = sent!!
                        androidx.compose.runtime.LaunchedEffect(tfv.text) { kotlinx.coroutines.delay(Typing.PAUSE_MS); Typing.flush(req) }
                        androidx.compose.runtime.DisposableEffect(f.name) { onDispose { Typing.flush(req) } }
                        androidx.compose.foundation.text.BasicTextField(
                            tfv, { nv -> val old = tfv.text; tfv = nv
                                // the app hears about the letters once typing pauses (or a button is pressed): every letter on its own
                                // would redraw the page under the keyboard, and a slow phone's keyboard then drops letters
                                if (nv.text != old) { if (sent.isEmpty()) sent.addLast(value); sent.addLast(nv.text); while (sent.size > 64) sent.removeFirst()
                                    val live = s.live; Typing.later(req) { ((live?.value ?: s.e).field ?: f).onChange(nv.text) } } },
                            Modifier.matchParentSize().focusRequester(req).onFocusChanged { focused = it.isFocused; if (it.isFocused) Focus.name = f.name else if (Focus.name == f.name) Focus.name = null },
                            textStyle = ts, singleLine = !area,
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(st.color() ?: 0xff000000.toInt())),
                            visualTransformation = if (f.kind == "password") androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                capitalization = if (f.kind == "caps") androidx.compose.ui.text.input.KeyboardCapitalization.Characters else androidx.compose.ui.text.input.KeyboardCapitalization.None,
                                autoCorrectEnabled = f.kind != "caps",
                                keyboardType = when (f.kind) { "email" -> androidx.compose.ui.text.input.KeyboardType.Email; "password" -> androidx.compose.ui.text.input.KeyboardType.Password; "number", "code" -> androidx.compose.ui.text.input.KeyboardType.Number; "tel" -> androidx.compose.ui.text.input.KeyboardType.Phone; else -> androidx.compose.ui.text.input.KeyboardType.Text },
                                imeAction = if (area) androidx.compose.ui.text.input.ImeAction.Default else if (f.onDone != null) androidx.compose.ui.text.input.ImeAction.Go else androidx.compose.ui.text.input.ImeAction.Next),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { Typing.flush(); ((s.live?.value ?: s.e).field ?: f).onDone?.invoke() }),
                        )
                    }
                }
                }
            }
        }
        s.e.icon != null -> Icon(s.e.icon!!, st, m)
        s.e.colours != null -> ColourIcon(s.e.colours!!, st, m)
        s.kids.isNotEmpty() && s.kids.all { it.e.tag == "#text" || it.inlineLevel } && s.kids.any { it.e.tag == "#text" || (!it.absolute && !it.fixed) } && s.display != "flex" && s.display != "inline-flex" && s.display != "grid" -> {
            val text = Dom.inlineText(s)
            val clamp = st["-webkit-line-clamp"]?.toIntOrNull()
            val nowrap = st["white-space"] == "nowrap"
            val ellipsis = st["text-overflow"] == "ellipsis"
            val spans = remember(s) { val out = mutableListOf<Style>(); fun walk(k: S) { k.kids.forEach { if (it.e.tag == "#text") { if (k !== s) out += k.st } else walk(it) } }; walk(s); out }
            val atoms = remember(s) { Dom.atoms(s) }
            // a clock's words keep their room as the seconds go by, so the boxes around them aren't measured again each second
            val ticking = remember(s) { s.kids.any { it.e.tick != null } }
            Flow(s, inset, m) { if (ticking) Steady(text.length) { Txt(text, st, Modifier, spans = spans, atoms = atoms, softWrap = !nowrap, maxLines = clamp ?: if (nowrap && ellipsis) 1 else Int.MAX_VALUE, overflow = if (ellipsis || clamp != null) TextOverflow.Ellipsis else TextOverflow.Clip) } else Txt(text, st, Modifier, spans = spans, atoms = atoms, softWrap = !nowrap, maxLines = clamp ?: if (nowrap && ellipsis) 1 else Int.MAX_VALUE, overflow = if (ellipsis || clamp != null) TextOverflow.Ellipsis else TextOverflow.Clip) }
        }
        else -> Flow(s, inset, m) {
            s.before?.let { Render(it, Modifier.then(Item(it))) }
            // each box by its name, so a box added in between (a window) leaves the drawn boxes after it in place instead of redrawing them all
            for (k in s.kids) if (!k.fixed) androidx.compose.runtime.key(k.path, k.e.tag) { Render(k, Modifier.then(Item(k))) }
            s.after?.let { Render(it, Modifier.then(Item(it))) }
        }
    }
}

/** The words in an input box: what is typed, the moment it is typed (only this redraws for a letter), or the placeholder. */
@Composable
private fun Typed(box: androidx.compose.runtime.MutableState<androidx.compose.ui.text.input.TextFieldValue>?, value: String, password: Boolean, placeholder: String, ph: Style, st: Style, area: Boolean) {
    val now = box?.value?.text ?: value
    val shown = if (password) "\u2022".repeat(now.length) else now
    Txt(AnnotatedString(shown.ifEmpty { placeholder }), if (now.isEmpty()) ph else st, Modifier, maxLines = if (area) Int.MAX_VALUE else 1, softWrap = area)
}

/**
 * Text in line boxes the browser's way: every line is exactly line-height tall, the letters centred in it, even when
 * line-height is smaller than the font's own height (Android would make such lines taller).
 */
@Composable
fun Txt(text: AnnotatedString, st: Style, modifier: Modifier, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, spans: List<Style> = emptyList(), atoms: List<S> = emptyList()) {
    val tm = androidx.compose.ui.text.rememberTextMeasurer(8)
    val dens = LocalDensity.current
    // the line box: the block's own "strut" and every inline piece, lined up on one baseline (CSS 2 §10.8)
    val (above, below) = remember(st, spans) {
        var a = 0f; var b = 0f
        // Chrome rounds the font's ascent and descent to whole pixels and the top half-leading down (measured: rig/fm.mjs)
        for (x in listOf(st) + spans) { val fs = x.fontSize(); val lh = x.lineHeight(); val asc = Math.round(Fonts.ASC * fs).toFloat(); val desc = Math.round(Fonts.DESC * fs).toFloat()
            val top = asc + kotlin.math.floor((lh - asc - desc) / 2)
            // an inline-block (a link-button inside a sentence) makes the line as tall as its padding and border too
            val ib = x !== st && x["display"] == "inline-block"
            val padT = if (ib) (x.px("padding-top") ?: 0f) + (x.px("border-top-width") ?: 0f) else 0f
            val padB = if (ib) (x.px("padding-bottom") ?: 0f) + (x.px("border-bottom-width") ?: 0f) else 0f
            a = max(a, top + padT); b = max(b, lh - top + padB) }
        a to b
    }
    val box = above + below
    val ts = remember(st, box) { Dom.textStyle(st).copy(lineHeight = box.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None)) }
    val last = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    val dy = remember { floatArrayOf(0f) }
    // where each inline-block sits in the text, and how wide it is (the browser keeps it whole on one line)
    val at = remember(text) { text.indices.filter { text[it] == Dom.ATOM } }
    val widths = remember(text) { IntArray(at.size) }
    fun holes(): List<AnnotatedString.Range<androidx.compose.ui.text.Placeholder>> = at.mapIndexed { i, ix ->
        AnnotatedString.Range(androidx.compose.ui.text.Placeholder((widths[i] / (dens.density * dens.fontScale)).sp, (st.fontSize() * 0.8f).sp, androidx.compose.ui.text.PlaceholderVerticalAlign.AboveBaseline), ix, ix + 1) }
    fun lay(maxW: Int) = Perf.lays++.let { tm.measure(text, style = ts, overflow = overflow, softWrap = softWrap, maxLines = maxLines, constraints = Constraints(maxWidth = maxW), placeholders = holes()) }
    // an icon (<svg>) sits with its bottom on the baseline: a tall one makes the first line taller above it
    fun lift(d: Float): Float = atoms.filter { it.e.icon != null }.maxOfOrNull { (it.st.px("height") ?: 0f) + (it.st["vertical-align"]?.let { v -> Style.len(v, it.st.fontSize(), 0f) } ?: 0f) }?.let { max(0f, it - above) * d } ?: 0f
    val policy = remember(text, ts, box, softWrap, maxLines, overflow) {
        object : androidx.compose.ui.layout.MeasurePolicy {
            /** asked for its size before it is measured: the inline-blocks' widths from their own sizes */
            fun prime(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, d: Float) { ms.forEachIndexed { i, m -> if (i < widths.size && widths[i] == 0) widths[i] = m.maxIntrinsicWidth(Constraints.Infinity) + ((atoms.getOrNull(i)?.st?.box("margin")?.let { it[1] + it[3] } ?: 0f) * d).roundToInt() } }
            override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<Measurable>, c: Constraints): androidx.compose.ui.layout.MeasureResult {
                // an inline-block is as wide as its content (never the whole line): a button's centred words stay inside it ("New here? Create an account")
                val ps = ms.map { it.measure(Constraints(maxWidth = it.maxIntrinsicWidth(Constraints.Infinity).coerceIn(0, c.maxWidth))) }
                ps.forEachIndexed { i, p -> if (i < widths.size) widths[i] = p.width + ((atoms.getOrNull(i)?.st?.box("margin")?.let { it[1] + it[3] } ?: 0f) * density).roundToInt() }
                val r = lay(c.maxWidth); last[0] = r
                val up = lift(density)
                val want = (box * density * r.lineCount + up).roundToInt().coerceIn(c.minHeight, if (c.hasBoundedHeight) c.maxHeight else Int.MAX_VALUE)
                dy[0] = above * density - r.firstBaseline + up
                return layout(r.size.width.coerceIn(c.minWidth, c.maxWidth), want) {
                    // each inline-block on its line, its own text on the line's baseline (raised by vertical-align)
                    ps.forEachIndexed { i, p -> val ix = at.getOrNull(i) ?: return@forEachIndexed; val k = atoms.getOrNull(i) ?: return@forEachIndexed
                        val line = r.getLineForOffset(ix); val x = r.getHorizontalPosition(ix, true)
                        val base = (above + line * box) * density + up   // the line's baseline where its words are drawn (each line is exactly line-height tall)
                        val ks = k.st; val fs = ks.fontSize(); val lh = ks.lineHeight()
                        val asc = Math.round(Fonts.ASC * fs).toFloat(); val desc = Math.round(Fonts.DESC * fs).toFloat()
                        val own = (ks.px("padding-top") ?: 0f) + (ks.px("border-top-width") ?: 0f) + asc + kotlin.math.floor((lh - asc - desc) / 2)
                        val va = ks["vertical-align"]?.let { Style.len(it, fs, 0f) } ?: 0f
                        if (k.e.icon == null && ks["vertical-align"] == "middle") p.place((x + ks.box("margin")[3] * density).roundToInt(), (base - (Fonts.XH / 2f * st.fontSize()) * density - p.height / 2f).roundToInt())   // its middle on the baseline plus half an x
                        else if (k.e.icon != null) p.place((x + ks.box("margin")[3] * density).roundToInt(), (base - p.height - va * density).roundToInt())
                        else p.place((x + ks.box("margin")[3] * density).roundToInt(), (base - (own + va) * density).roundToInt()) }
                }
            }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = run { prime(ms, density); (box * density * lay(width).lineCount + lift(density)).roundToInt() }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = run { prime(ms, density); (box * density * lay(width).lineCount + lift(density)).roundToInt() }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = run { prime(ms, density); lay(Constraints.Infinity).size.width }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = run { prime(ms, density); if (!softWrap) lay(Constraints.Infinity).size.width else lay(Constraints.Infinity).let { r ->
                // the widest word (a word never breaks inside, like the browser's min-content)
                val tx = r.layoutInput.text.text
                Regex("\\S+").findAll(tx).maxOfOrNull { w -> val a = r.getHorizontalPosition(w.range.first, true); val b = r.getHorizontalPosition(w.range.last + 1, true)
                    if (r.getLineForOffset(w.range.first) == r.getLineForOffset(w.range.last)) kotlin.math.ceil(kotlin.math.abs(b - a)).toInt() else 0 }.let { words -> max(words ?: 0, ms.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0) } } }
        }
    }
    val deco = remember(st) { Deco.of(st) }
    // the words are read out by TalkBack (and found by the checks), as a browser exposes a page's text
    val said = if (text.isNotBlank()) Modifier.semantics { this.text = text } else Modifier
    Layout({ atoms.forEach { Render(it) } }, modifier.then(said).drawBehind { last[0]?.let { r -> drawText(r, topLeft = androidx.compose.ui.geometry.Offset(0f, dy[0])); deco?.let { dc -> with(dc) { lines(r, dy[0]) } } } }, policy)
}

private class RadiiShape(val b: BoxPaint.Spec, val inside: Boolean = false) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: Density): androidx.compose.ui.graphics.Outline {
        // overflow clips to the padding box: inside the border, as the browser does
        val p = BoxPaint.path(RectF(0f, 0f, size.width, size.height), b, if (inside) b.borderWidth[0] * b.density else 0f)
        return androidx.compose.ui.graphics.Outline.Generic(p.asComposePath())
    }
}

/** Lays out an element's children like the browser: block, flex (row/column, wrap, gap, grow, align) or grid. */
@Composable
private fun Flow(s: S, inset: FloatArray, modifier: Modifier, content: @Composable () -> Unit) {
    val st = s.st
    val policy = object : androidx.compose.ui.layout.MeasurePolicy {
    // the sizes a parent asks about before measuring (each one measures everything inside), worked out once per box that
    // can't change by itself (see S.still); what the parent gives it (its width and the like) is part of the question
    private val self = this
    /** Compose's own way of answering (measuring everything inside as if for real) */
    private val defaults = object : androidx.compose.ui.layout.MeasurePolicy {
        override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<androidx.compose.ui.layout.Measurable>, c: Constraints) = with(self) { measure(ms, c) } }
    private val asked = if (s.still && !Reuse.off) HashMap<List<Any?>, Int>() else null
    private inline fun ask(kind: Int, arg: Int, work: () -> Int): Int { val m = asked ?: return work()
        val k = listOf(kind, arg, s.cb?.getOrNull(0), s.cb?.getOrNull(1), s.fill, s.inBlock, s.parentFlex); return m[k] ?: work().also { m[k] = it } }
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int): Int = ask(1, height) { with(defaults) { maxIntrinsicWidth(ms, height) } }
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int): Int = ask(2, width) { with(defaults) { minIntrinsicHeight(ms, width) } }
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int): Int = ask(3, width) { with(defaults) { maxIntrinsicHeight(ms, width) } }
    override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int): Int = ask(0, height) { minW(ms) }
    /** min-content width (a flex item's smallest size): the widest child's, or all of a nowrap row's, plus our padding and border */
    private fun androidx.compose.ui.layout.IntrinsicMeasureScope.minW(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>): Int {
        st["width"]?.takeIf { it.endsWith("px") }?.let { w -> Style.len(w, st.fontSize(), 0f)?.let { return (it * density).roundToInt() } }
        val kids = ms.filter { (it.parentData as? Item)?.s?.let { k -> k.absolute || k.fixed } != true }.map { it.minIntrinsicWidth(Constraints.Infinity) }
        val row = (s.display == "flex" || s.display == "inline-flex") && (st["flex-direction"] ?: "row").startsWith("row") && st["flex-wrap"] != "wrap"
        val inner = if (row) kids.sum() + ((st.px("column-gap") ?: 0f) * density * (kids.size - 1).coerceAtLeast(0)).roundToInt() else kids.maxOrNull() ?: 0
        val bw = BoxPaint.spec(st, density).borderWidth
        return inner + ((inset[1] + inset[3] + bw[1] + bw[3]) * density).roundToInt()
    }
    override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<androidx.compose.ui.layout.Measurable>, cons: Constraints): androidx.compose.ui.layout.MeasureResult = run {
        Perf.flows++; Perf.trace?.add("M " + s.e.tag + s.path)
        val dp = density
        val fs = st.fontSize()
        fun px(v: Float) = (v * dp)
        fun len(k: String, base: Float): Float? = st.px(k, base / dp)?.let { it * dp }
        val padL = px(inset[3]); val padR = px(inset[1]); val padT = px(inset[0]); val padB = px(inset[2])
        // our own width: what the parent allows, or the CSS width
        val maxW = if (cons.hasBoundedWidth) cons.maxWidth.toFloat() else Float.POSITIVE_INFINITY
        val fixedW = cons.hasFixedWidth
        // when the parent has already sized us (a flex or grid item), that is our width: percentages were the parent's to resolve
        var ownW: Float? = if (fixedW) maxW else len("width", maxW)?.takeIf { st["width"] != "auto" }
        // an absolute box with no width is as wide as its content: max-width only caps that
        var capW: Float? = null
        if (!fixedW) len("max-width", maxW)?.let { mw -> if (ownW == null && (s.absolute || !s.fill) && cons.minWidth == 0) capW = min(mw, maxW) else ownW = min(ownW ?: maxW, mw) }
        if (ownW?.isFinite() != true) ownW = null
        // width: max-content (the website's moving strip of words): its children lay out as if there were no edge
        val innerMax = if (st["width"] == "max-content" && !fixedW) Float.POSITIVE_INFINITY else ((ownW ?: capW?.takeIf { it.isFinite() } ?: maxW) - padL - padR).coerceAtLeast(0f)
        // our definite content height, for children with height:100% and the like
        val defH: Float? = (s.box()?.st?.get("height")?.takeIf { it != "auto" && !it.endsWith("%") }?.let { Style.len(it, fs, 0f)?.times(dp) } ?: if (cons.hasFixedHeight) cons.maxHeight.toFloat() else null)?.let { it - padT - padB }
        val items = ms.map { it to ((it.parentData as? Item)?.s) }
        val sideways = st["overflow-x"] == "auto" || st["overflow-x"] == "scroll"
        items.forEach { (_, k) -> k?.cb = floatArrayOf(innerMax, defH ?: Float.NaN); k?.inBlock = s.display.let { it == "block" || it == "list-item" }; k?.parentFlex = s.display.let { it == "flex" || it == "inline-flex" }
            k?.fill = when (s.display) { "block", "list-item" -> true
                "grid", "inline-grid" -> (k?.box()?.st?.get("justify-self") ?: st["justify-items"] ?: st["place-items"]?.split(" ")?.last() ?: "stretch").let { it == "stretch" || it == "normal" }
                "flex", "inline-flex" -> !(st["flex-direction"] ?: "row").startsWith("row") && (k?.box()?.st?.get("align-self") ?: st["align-items"] ?: "stretch").let { it == "stretch" || it == "normal" }
                else -> false } }
        val flow = items.filter { it.second?.absolute != true }
        val abs = items.filter { it.second?.absolute == true }
        val display = s.display
        val gapCol = (st.px("column-gap") ?: st["gap"]?.split(" ")?.let { g -> Style.len(g.last(), fs, 0f) } ?: 0f) * dp
        val gapRow = (st.px("row-gap") ?: st["gap"]?.split(" ")?.let { g -> Style.len(g.first(), fs, 0f) } ?: 0f) * dp
        fun margins(k0: S?): FloatArray {
            val k = k0.box() ?: return FloatArray(4)
            val b = k.st.box("margin")
            k.st["margin-top"]?.let { b[0] = Style.len(it, k.st.fontSize(), 0f) ?: b[0] }; k.st["margin-right"]?.let { b[1] = Style.len(it, k.st.fontSize(), 0f) ?: b[1] }
            k.st["margin-bottom"]?.let { b[2] = Style.len(it, k.st.fontSize(), 0f) ?: b[2] }; k.st["margin-left"]?.let { b[3] = Style.len(it, k.st.fontSize(), 0f) ?: b[3] }
            return floatArrayOf(b[0] * dp, b[1] * dp, b[2] * dp, b[3] * dp)
        }
        fun autoLeft(k: S?) = k.box()?.st?.let { (it["margin-left"] ?: it["margin"]?.split(" ")?.let { p -> if (p.size >= 4) p[3] else if (p.size >= 2) p[1] else p[0] }) == "auto" } == true
        fun childW(k: S?, avail: Float): Float? = k.box()?.st?.let { cs ->
            val w = cs["width"]?.let { if (it == "auto") null else Style.len(it, cs.fontSize(), avail / dp)?.times(dp) }
            val mw = cs["max-width"]?.let { Style.len(it, cs.fontSize(), avail / dp)?.times(dp) }
            (if (w != null && mw != null) min(w, mw) else w)?.takeIf { it.isFinite() && it < 1e7f }
        }
        fun childH(k: S?, availH: Float?): Float? = k.box()?.st?.let { cs -> cs["height"]?.let { if (it == "auto") null else if (it.endsWith("%") && availH == null) null else Style.len(it, cs.fontSize(), (availH ?: 0f) / dp)?.times(dp) } }
        fun minH(k: S?): Float = k.box()?.st?.get("min-height")?.let { Style.len(it, k!!.st.fontSize(), 0f)?.times(dp) } ?: 0f
        fun blockLevel(k: S?): Boolean = k != null && k.e.nat == null && (k.display == "block" || k.display == "flex" || k.display == "grid" || k.display == "list-item")
        fun measure(m: Measurable, k: S?, minW: Float, maxW0: Float, minH0: Float = 0f, maxH0: Float = Float.POSITIVE_INFINITY, exactW: Boolean = false): Placeable {
            val w = if (exactW) minW else childW(k, maxW0)?.takeIf { it.isFinite() }
            val h = childH(k, defH)?.takeIf { it.isFinite() }
            val mh = max(minH(k), minH0)
            val maxW = max(0f, maxW0)
            val c = Constraints(
                minWidth = (w ?: minW).let { if (it.isNaN() || it > 1e7f) 0f else it }.coerceIn(0f, maxW).roundToInt(), maxWidth = (w ?: maxW).coerceAtMost(maxW).let { if (it.isInfinite() || it.isNaN()) Constraints.Infinity else max(it.roundToInt(), (w ?: minW).let { m -> if (m.isFinite() && m < 1e7f) m.roundToInt() else 0 }) },
                minHeight = (h ?: mh).roundToInt().coerceAtLeast(0), maxHeight = h?.roundToInt() ?: if (maxH0.isInfinite()) Constraints.Infinity else max(maxH0, mh).roundToInt())
            return m.measure(c)
        }
        val placed = mutableListOf<Triple<Placeable, Int, Int>>()
        var contentW = 0f; var contentH = 0f

        when (display) {
            "flex", "inline-flex" -> {
                val row = (st["flex-direction"] ?: "row").startsWith("row")
                val wrap = st["flex-wrap"] == "wrap"
                val align = st["align-items"] ?: "stretch"
                val justify = st["justify-content"] ?: "flex-start"
                if (row) {
                    // natural sizes first, then grow / shrink
                    data class F(val m: Measurable, val k: S?, val mg: FloatArray, var p: Placeable? = null, var w: Float = 0f)
                    val fl = flow.map { F(it.first, it.second, margins(it.second)) }
                    fun grow(k: S?) = k.box()?.st?.let { cs -> cs["flex-grow"]?.toFloatOrNull() ?: cs["flex"]?.let { f -> if (f == "none") 0f else if (f == "auto") 1f else f.split(" ")[0].toFloatOrNull() } } ?: 0f
                    fun shrink(k: S?) = k.box()?.st?.let { cs -> cs["flex-shrink"]?.toFloatOrNull() ?: cs["flex"]?.let { f -> if (f == "none") 0f else f.split(" ").getOrNull(1)?.toFloatOrNull() ?: 1f } } ?: 1f
                    /** flex-basis in px, or null for auto/content (the item's own width). */
                    fun basis(k: S?): Float? = k.box()?.st?.get("flex-basis")?.trim()?.let { b -> when { b == "auto" || b == "content" -> null; b.toFloatOrNull() == 0f || b == "0%" || b == "0px" -> 0f; b.endsWith("%") -> if (innerMax.isInfinite()) null else (b.removeSuffix("%").toFloatOrNull() ?: 0f) / 100f * innerMax; else -> Style.len(b, k.box()!!.st.fontSize(), 0f)?.times(dp) } }
                    /** min-width:auto: a flex item can't shrink below its longest word (unless it clips its overflow, or is set smaller) */
                    fun autoMin(f: F): Float { val cs = f.k.box()?.st ?: return 0f
                        if ((cs["overflow"] ?: cs["overflow-x"] ?: "visible") != "visible") return 0f
                        val mc = f.m.minIntrinsicWidth(Constraints.Infinity).toFloat()
                        return childW(f.k, innerMax)?.let { min(it, mc) } ?: mc }
                    val lines = mutableListOf<MutableList<F>>(mutableListOf())
                    var used = 0f
                    for (f in fl) {
                        val mw = innerMax - f.mg[1] - f.mg[3]
                        val nat = basis(f.k)?.let { b -> if (wrap) min(b, mw) else b } ?: (childW(f.k, innerMax) ?: f.m.maxIntrinsicWidth(Constraints.Infinity).toFloat()).let { w -> min(w, if (wrap) mw else Float.MAX_VALUE) }
                        f.w = nat
                        val need = nat + f.mg[1] + f.mg[3] + if (lines.last().isEmpty()) 0f else gapCol
                        if (wrap && lines.last().isNotEmpty() && used + need > innerMax + 0.5f) { lines += mutableListOf<F>(); used = 0f }
                        used += nat + f.mg[1] + f.mg[3] + if (lines.last().isEmpty()) 0f else gapCol
                        lines.last() += f
                    }
                    var y = 0f; var maxLine = 0f
                    for ((li, line) in lines.withIndex()) {
                        if (line.isEmpty()) continue
                        val total = line.sumOf { (it.w + it.mg[1] + it.mg[3]).toDouble() }.toFloat() + gapCol * (line.size - 1)
                        var free = innerMax - total
                        if (!innerMax.isInfinite()) {
                            if (free > 0) {
                                // grow; an item that reaches its max-width stops there and the rest share what is left
                                fun capOf(f: F) = f.k.box()?.st?.let { cs -> cs["max-width"]?.takeIf { it != "none" }?.let { Style.len(it, cs.fontSize(), innerMax / dp)?.times(dp) } } ?: Float.POSITIVE_INFINITY
                                val done = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<F, Boolean>())
                                repeat(line.size + 1) {
                                    if (free <= 0.01f) return@repeat
                                    val open = line.filter { it !in done && grow(it.k) > 0f }; val g = open.sumOf { grow(it.k).toDouble() }.toFloat()
                                    if (g <= 0f) return@repeat
                                    var left = 0f
                                    open.forEach { val want = it.w + free * grow(it.k) / g; val cap = capOf(it); if (want > cap) { left += want - max(cap, it.w); it.w = max(cap, it.w); done += it } else it.w = want }
                                    free = left
                                }
                                free = 0f }
                            else if (free < 0) {
                                // shrink by each item's share (flex-shrink × size); an item that reaches its smallest size stops there and the rest share what is left
                                val done = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<F, Boolean>())
                                repeat(line.size + 1) {
                                    if (free >= -0.01f) return@repeat
                                    val open = line.filter { it !in done }; val sh = open.sumOf { (shrink(it.k) * it.w).toDouble() }.toFloat()
                                    if (sh <= 0f) return@repeat
                                    var left = 0f
                                    open.forEach { val minW = it.k.box()?.st?.get("min-width")?.takeIf { v -> v != "auto" }?.let { v -> Style.len(v, 16f, 0f)?.times(dp) } ?: autoMin(it)
                                        val want = it.w + free * shrink(it.k) * it.w / sh
                                        if (want < minW) { left += want - min(minW, it.w); it.w = min(minW, it.w).let { w -> max(w, minW).coerceAtMost(it.w) }; done += it } else it.w = want }
                                    free = left
                                }
                                free = 0f }
                        }
                        // stretch needs the line height first: worked out from each item's height at its width
                        val stretchAny = line.any { (it.k.box()?.st?.get("align-self") ?: align) == "stretch" }
                        val single = !wrap || lines.size == 1
                        val crossMin = if (single) (defH ?: (minH(s) - padT - padB)).coerceAtLeast(0f) else 0f
                        val lineH0 = if (stretchAny) max(crossMin, line.maxOf { f -> (childH(f.k, defH) ?: max(minH(f.k), f.m.minIntrinsicHeight(f.w.roundToInt().coerceAtLeast(0)).toFloat())) + f.mg[0] + f.mg[2] }) else 0f
                        line.forEach { f ->
                            val st2 = (f.k.box()?.st?.get("align-self") ?: align) == "stretch" && childH(f.k, defH) == null
                            f.p = if (st2) f.m.measure(Constraints.fixed(f.w.roundToInt().coerceAtLeast(0), (lineH0 - f.mg[0] - f.mg[2]).roundToInt().coerceAtLeast(0))) else measure(f.m, f.k, f.w, f.w, exactW = true)
                        }
                        val lineH = max(crossMin, line.maxOf { it.p!!.height + it.mg[0] + it.mg[2] }.toFloat())
                        val sum = line.sumOf { (it.p!!.width + it.mg[1] + it.mg[3]).toDouble() }.toFloat() + gapCol * (line.size - 1)
                        val left = if (innerMax.isInfinite()) 0f else max(0f, innerMax - sum)
                        var x = if (line.any { autoLeft(it.k) }) 0f else when (justify) { "center" -> left / 2; "flex-end", "end", "right" -> left; else -> 0f }
                        val between = if (justify == "space-between" && line.size > 1) left / (line.size - 1) else if (justify == "space-around") left / line.size else 0f
                        if (justify == "space-around") x += between / 2
                        val autoIdx = line.indexOfFirst { autoLeft(it.k) }
                        for ((i, f) in line.withIndex()) {
                            if (i == autoIdx) x += left
                            x += f.mg[3]
                            val a = f.k.box()?.st?.get("align-self") ?: align
                            val yy = y + f.mg[0] + when (a) { "center" -> (lineH - f.mg[0] - f.mg[2] - f.p!!.height) / 2; "flex-end", "end" -> lineH - f.mg[0] - f.mg[2] - f.p!!.height; else -> 0f }
                            placed += Triple(f.p!!, (padL + x).roundToInt(), (padT + yy).roundToInt())
                            x += f.p!!.width + f.mg[1] + gapCol + between
                        }
                        maxLine = max(maxLine, x - gapCol - between)
                        y += lineH + if (li < lines.size - 1) gapRow else 0f
                    }
                    contentW = maxLine; contentH = y
                } else {
                    var y = 0f; var maxW2 = 0f
                    val fixedH = (childH(s, null) ?: if (cons.hasFixedHeight) cons.maxHeight.toFloat() else null)
                    // flex-grow down a column of known height (the call screen: top bar, the people, the controls):
                    // the others take their own height, the growing ones share what is left (each measured once)
                    fun cgrow(k: S?) = k.box()?.st?.let { cs -> cs["flex-grow"]?.toFloatOrNull() ?: cs["flex"]?.let { f -> if (f == "none") 0f else if (f == "auto") 1f else f.split(" ")[0].toFloatOrNull() } } ?: 0f
                    val growing = fixedH != null && flow.any { cgrow(it.second) > 0f }
                    fun one(i: Int, t: Float?): Triple<Placeable, S?, FloatArray> { val (m, k) = flow[i]
                        val mg = margins(k)
                        val a = k.box()?.st?.get("align-self") ?: align
                        val stretch = a == "stretch" && childW(k, innerMax) == null && !innerMax.isInfinite()
                        val p = if (t != null) measure(m, k, if (stretch) innerMax - mg[1] - mg[3] else 0f, innerMax - mg[1] - mg[3], t, t) else measure(m, k, if (stretch) innerMax - mg[1] - mg[3] else 0f, innerMax - mg[1] - mg[3])
                        return Triple(p, k, mg) }
                    val got = arrayOfNulls<Triple<Placeable, S?, FloatArray>>(flow.size)
                    if (growing) {
                        val availC = fixedH!! - padT - padB
                        flow.indices.filter { cgrow(flow[it].second) <= 0f }.forEach { got[it] = one(it, null) }
                        val grows = flow.indices.filter { cgrow(flow[it].second) > 0f }
                        val bases = grows.map { i -> val (m, k) = flow[i]; val mg = margins(k)
                            k.box()?.st?.get("flex-basis")?.trim()?.let { b -> when { b == "auto" || b == "content" -> null; b.toFloatOrNull() == 0f || b == "0%" || b == "0px" -> 0f; b.endsWith("%") -> (b.removeSuffix("%").toFloatOrNull() ?: 0f) / 100f * availC; else -> Style.len(b, k.box()!!.st.fontSize(), 0f)?.times(dp) } }
                                ?: childH(k, availC) ?: m.maxIntrinsicHeight((innerMax - mg[1] - mg[3]).let { if (it.isFinite()) it.roundToInt().coerceAtLeast(0) else Constraints.Infinity }).toFloat() }
                        val fixedUsed = got.filterNotNull().sumOf { (it.first.height + it.third[0] + it.third[2]).toDouble() }.toFloat() + grows.sumOf { margins(flow[it].second).let { m -> (m[0] + m[2]).toDouble() } }.toFloat() + gapRow * max(0, flow.size - 1)
                        val free0 = max(0f, availC - fixedUsed - bases.sum())
                        val g = grows.sumOf { cgrow(flow[it].second).toDouble() }.toFloat()
                        grows.forEachIndexed { j, i -> got[i] = one(i, max(minH(flow[i].second), bases[j] + free0 * cgrow(flow[i].second) / g)) }
                    }
                    val ps = flow.indices.map { got[it] ?: one(it, null) }
                    var natural = ps.sumOf { (it.first.height + it.third[0] + it.third[2]).toDouble() }.toFloat() + gapRow * max(0, ps.size - 1)
                    val minHere = minH(s)
                    val avail = (fixedH ?: max(minHere, natural)) - padT - padB
                    val free = max(0f, avail - natural)
                    var yStart = when (justify) { "center" -> free / 2; "flex-end", "end" -> free; else -> 0f }
                    val between = if (justify == "space-between" && ps.size > 1) free / (ps.size - 1) else 0f
                    y = yStart
                    for ((p, k, mg) in ps) {
                        y += mg[0]
                        val a = k.box()?.st?.get("align-self") ?: align
                        val x = mg[3] + when (a) { "center" -> (innerMax - p.width - mg[1] - mg[3]) / 2; "flex-end", "end" -> innerMax - p.width - mg[1]; else -> 0f }.let { if (it.isNaN() || it.isInfinite()) 0f else it }
                        placed += Triple(p, (padL + x).roundToInt(), (padT + y).roundToInt())
                        y += p.height + mg[2] + gapRow + between
                        maxW2 = max(maxW2, p.width + mg[1] + mg[3])
                    }
                    contentW = maxW2; contentH = max(natural, y - gapRow - between)
                }
            }
            "grid", "inline-grid" -> if (!innerMax.isInfinite() && flow.any { (_, k) -> k.box()?.st?.get("grid-row").let { it != null && it != "auto" } }) {
                // items that take more than one row (grid-row: span 2, or 1/3): placed the browser's way, cell by cell
                val tr = Grid.tracks(st["grid-template-columns"] ?: "none", innerMax, gapCol, fs, dp, flow.size)
                val n = max(1, tr.size)
                val fixedSum = tr.sumOf { (if (it is Grid.T.Px) it.v else 0f).toDouble() }.toFloat()
                val frSum = tr.sumOf { (when (it) { is Grid.T.Fr -> it.f; is Grid.T.Auto -> 1f; else -> 0f }).toDouble() }.toFloat()
                val free = max(0f, innerMax - fixedSum - gapCol * (n - 1))
                val colW = tr.map { when (it) { is Grid.T.Px -> it.v; is Grid.T.Fr -> if (frSum > 0f) free * it.f / frSum else 0f; else -> if (frSum > 0f) free / frSum else 0f } }.ifEmpty { listOf(innerMax) }
                fun spanOf(v: String?, all: Int): Pair<Int?, Int> { val t = v?.trim() ?: return null to 1
                    if (t.startsWith("span")) return null to (t.removePrefix("span").trim().toIntOrNull() ?: 1)
                    val parts = t.split("/").map { it.trim().toIntOrNull() }
                    val a0 = parts.getOrNull(0) ?: return null to 1; val b0 = parts.getOrNull(1)
                    val end = when { b0 == null -> a0 + 1; b0 < 0 -> all + 2 + b0; else -> b0 }
                    return (a0 - 1) to max(1, end - a0) }
                val taken = HashSet<Long>(); fun key(r: Int, c: Int) = r.toLong() * 1000 + c
                data class G(val m: Measurable, val k: S?, val r: Int, val c: Int, val rs: Int, val cs: Int)
                var cr = 0; var cc = 0
                val cells = flow.map { (m, k) ->
                    val (r0, rs) = spanOf(k.box()?.st?.get("grid-row"), 100); val (_, cs0) = spanOf(k.box()?.st?.get("grid-column"), n); val cs = min(cs0, n)
                    fun fits(r: Int, c: Int) = c + cs <= n && (0 until rs).all { dr -> (0 until cs).all { dc -> key(r + dr, c + dc) !in taken } }
                    var r = r0 ?: cr; var c = if (r0 != null) 0 else cc
                    while (!fits(r, c)) { c++; if (c + cs > n) { c = 0; r++ } }
                    for (dr in 0 until rs) for (dc in 0 until cs) taken += key(r + dr, dc + c)
                    if (r0 == null) { cr = r; cc = c + cs }
                    G(m, k, r, c, rs, cs) }
                val rows = cells.maxOf { it.r + it.rs }
                val arH = st["aspect-ratio"]?.takeIf { it != "auto" }?.split("/")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.isNotEmpty() && it[0] > 0f }?.let { p -> (innerMax + padL + padR) * p.getOrElse(1) { 1f } / p[0] }
                val boxH = (childH(s, null) ?: if (cons.hasFixedHeight) cons.maxHeight.toFloat() else arH)?.let { it - padT - padB }
                val tRows = (st["grid-template-rows"] ?: "").split(Regex("\\s+")).filter { it.endsWith("fr") }.map { it.removeSuffix("fr").toFloatOrNull() ?: 1f }
                val rowH = FloatArray(rows)
                if (boxH != null) { val fr = List(rows) { tRows.getOrElse(it) { 1f } }; val room = max(0f, boxH - gapRow * (rows - 1)); for (j in 0 until rows) rowH[j] = room * fr[j] / fr.sum() }
                else for (g in cells) if (g.rs == 1) { val w = (g.c until g.c + g.cs).sumOf { colW[it].toDouble() }.toFloat() + gapCol * (g.cs - 1); rowH[g.r] = max(rowH[g.r], g.m.minIntrinsicHeight(w.roundToInt()).toFloat()) }
                fun xAt(c: Int) = (0 until c).sumOf { colW[it].toDouble() }.toFloat() + gapCol * c
                fun yAt(r: Int) = (0 until r).sumOf { rowH[it].toDouble() }.toFloat() + gapRow * r
                for (g in cells) {
                    val w = xAt(g.c + g.cs) - gapCol - xAt(g.c); val h = yAt(g.r + g.rs) - gapRow - yAt(g.r)
                    val p = g.m.measure(Constraints.fixed(w.roundToInt().coerceAtLeast(0), h.roundToInt().coerceAtLeast(0)))
                    placed += Triple(p, (padL + xAt(g.c)).roundToInt(), (padT + yAt(g.r)).roundToInt())
                }
                contentW = innerMax; contentH = yAt(rows) - gapRow
            } else {
                // grid-auto-flow: column with no columns set (the people row under a shared screen): one row, a column for each
                val colsCss = if ((st["grid-auto-flow"] ?: "row").startsWith("column") && (st["grid-template-columns"] ?: "none") == "none" && flow.isNotEmpty())
                    "repeat(${flow.size}, ${st["grid-auto-columns"]?.takeIf { it != "auto" } ?: "minmax(0,1fr)"})" else st["grid-template-columns"] ?: "none"
                var tracks = Grid.tracks(colsCss, innerMax, gapCol, fs, dp, flow.size)
                val n = max(1, tracks.size)
                // shrink-to-fit (a badge, a floating box): as wide as its content, like the browser
                var innerMax = innerMax
                if (ownW == null && !fixedW && cons.minWidth < cons.maxWidth && flow.isNotEmpty() && (st["aspect-ratio"] == null || innerMax.isInfinite()) && !(s.fill && display == "grid" && !s.absolute && !s.fixed)) {
                    val cols = FloatArray(n)
                    flow.forEachIndexed { idx, (m, k) -> val mg = margins(k); cols[idx % n] = max(cols[idx % n], (childW(k, innerMax) ?: m.maxIntrinsicWidth(Constraints.Infinity).toFloat()) + mg[1] + mg[3]) }
                    val natural = max(cols.sum() + gapCol * (n - 1), (len("min-width", maxW)?.takeIf { it.isFinite() } ?: 0f) - padL - padR)
                    if (natural < innerMax) { innerMax = natural; tracks = Grid.tracks(colsCss, innerMax, gapCol, fs, dp, flow.size) }
                }
                // a fixed height: the rows share it (one row takes it all, like align-content: normal)
                val arH = st["aspect-ratio"]?.takeIf { it != "auto" && !innerMax.isInfinite() }?.split("/")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.isNotEmpty() && it[0] > 0f }?.let { p -> (innerMax + padL + padR) * p.getOrElse(1) { 1f } / p[0] }
                val boxH = (childH(s, null) ?: if (cons.hasFixedHeight) cons.maxHeight.toFloat() else arH ?: minH(s).takeIf { it > 0f })?.let { it - padT - padB }
                val rowsN = (flow.size + n - 1) / n
                // with a set height, auto rows grow by the same amount to fill it (align-content: normal)
                var grow = 0f
                if (boxH != null && rowsN > 1) {
                    var sum = 0f; var j0 = 0
                    while (j0 < flow.size) { val row = flow.subList(j0, min(flow.size, j0 + n))
                        val widths = Grid.resolve(tracks, row.map { (m, k) -> m to k }, innerMax, gapCol, dp) { m, k -> childW(k, innerMax) ?: m.maxIntrinsicWidth(Constraints.Infinity).toFloat() }
                        sum += row.mapIndexed { j, (m, k) -> val mg = margins(k); (childH(k, defH) ?: max(minH(k), m.minIntrinsicHeight((widths.getOrElse(j) { innerMax } - mg[1] - mg[3]).roundToInt().coerceAtLeast(0)).toFloat())) + mg[0] + mg[2] }.maxOrNull() ?: 0f
                        j0 += n }
                    grow = max(0f, (boxH - sum - gapRow * (rowsN - 1)) / rowsN)
                }
                var y = 0f; var i = 0; var gridW = 0f
                val align = st["align-items"] ?: st["place-items"]?.split(" ")?.first() ?: "stretch"
                val justifyI = st["justify-items"] ?: st["place-items"]?.split(" ")?.last() ?: "stretch"
                while (i < flow.size) {
                    val row = flow.subList(i, min(flow.size, i + n))
                    // auto tracks take their content's width
                    val widths = Grid.resolve(tracks, row.map { (m, k) -> m to k }, innerMax, gapCol, dp) { m, k -> childW(k, innerMax) ?: m.maxIntrinsicWidth(Constraints.Infinity).toFloat() }
                    val cellW = row.mapIndexed { j, (m, k) -> val mg = margins(k); val w = widths.getOrElse(j) { innerMax } - mg[1] - mg[3]
                        val stretch = (k.box()?.st?.get("justify-self") ?: justifyI).let { it == "stretch" || it == "normal" } && childW(k, w) == null
                        if (stretch) w else min(w, childW(k, w) ?: m.maxIntrinsicWidth(Constraints.Infinity).toFloat()) }
                    // an item with aspect-ratio (and no height) is as tall as its width says
                    fun arOf(k: S?, w: Float) = k.box()?.st?.get("aspect-ratio")?.takeIf { it != "auto" }?.split("/")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.isNotEmpty() && it[0] > 0f }?.let { p -> w * p.getOrElse(1) { 1f } / p[0] } ?: 0f
                    var rowH = row.mapIndexed { j, (m, k) -> val mg = margins(k); (childH(k, defH) ?: max(max(minH(k), arOf(k, cellW[j])), m.minIntrinsicHeight(cellW[j].roundToInt().coerceAtLeast(0)).toFloat())) + mg[0] + mg[2] }.maxOrNull() ?: 0f
                    if (boxH != null && rowsN == 1) rowH = max(rowH, boxH) else rowH += grow
                    val fin = row.mapIndexed { j, (m, k) -> val mg = margins(k)
                        val a = k.box()?.st?.get("align-self") ?: align
                        val p = if (a == "stretch" && childH(k, defH) == null) m.measure(Constraints.fixed(cellW[j].roundToInt().coerceAtLeast(0), (rowH - mg[0] - mg[2]).roundToInt().coerceAtLeast(0))) else measure(m, k, cellW[j], cellW[j], exactW = true)
                        Triple(p, k, mg) }
                    var x = 0f
                    for ((j, t) in fin.withIndex()) {
                        val (p, k, mg) = t
                        val w = widths.getOrElse(j) { innerMax }
                        val a = k.box()?.st?.get("align-self") ?: align
                        val ji = k.box()?.st?.get("justify-self") ?: justifyI
                        val dx = when (ji) { "center" -> (w - p.width - mg[1] - mg[3]) / 2; "end" -> w - p.width - mg[1] - mg[3]; else -> 0f }
                        val dy = when (a) { "center" -> (rowH - p.height - mg[0] - mg[2]) / 2; "end", "flex-end" -> rowH - p.height - mg[0] - mg[2]; else -> 0f }
                        placed += Triple(p, (padL + x + mg[3] + dx).roundToInt(), (padT + y + mg[0] + dy).roundToInt())
                        x += w + gapCol
                    }
                    gridW = max(gridW, fin.withIndex().sumOf { (j, t) -> (if (widths.getOrElse(j) { 0f }.isInfinite()) (t.first.width + t.third[1] + t.third[3]).toFloat() else widths[j]).toDouble() }.toFloat() + gapCol * (fin.size - 1))
                    y += rowH + gapRow; i += n
                }
                contentW = if (innerMax.isInfinite()) gridW else innerMax; contentH = max(0f, y - gapRow)
            }
            else -> {   // block: one under the other; margins between siblings collapse
                var y = 0f; var prevBottom = 0f; var maxW2 = 0f
                val passTop = Collapse.top(s); val passBottom = Collapse.bottom(s)
                // shrink-to-fit (a flex item that doesn't stretch, with no width): the blocks inside are as wide as the widest content, not the room
                val fit = if (!s.fill && ownW == null && !fixedW && cons.minWidth == 0 && !innerMax.isInfinite() && flow.isNotEmpty() && s.parentFlex)
                    min(innerMax, flow.maxOf { (m, k) -> m.maxIntrinsicWidth(Constraints.Infinity).toFloat() + margins(k).let { g -> g[1] + g[3] } }) else innerMax
                for ((idx, it) in flow.withIndex()) {
                    val (m, k) = it
                    val mg = margins(k).also { m0 -> if (k != null && blockLevel(k) && !k.absolute) { m0[0] = Collapse.outTop(k) * dp; m0[2] = Collapse.outBottom(k) * dp } }
                    val block = blockLevel(k) && childW(k, innerMax) == null
                    val p = measure(m, k, if (block && !fit.isInfinite()) fit - mg[1] - mg[3] else 0f, if (sideways) Float.POSITIVE_INFINITY else fit - mg[1] - mg[3])
                    y += if (idx == 0) (if (passTop) 0f else mg[0]) else max(prevBottom, mg[0]) - prevBottom
                    val center = k.box()?.st?.let { cs -> cs["margin"]?.contains("auto") == true || (cs["margin-left"] == "auto" && cs["margin-right"] == "auto") } == true
                    val x = if (center && !innerMax.isInfinite()) (innerMax - p.width) / 2 else if (st["text-align"] == "center" && !block && !innerMax.isInfinite()) (innerMax - p.width) / 2 else mg[3]
                    placed += Triple(p, (padL + x).roundToInt(), (padT + y).roundToInt())
                    y += p.height + mg[2]; prevBottom = mg[2]
                    maxW2 = max(maxW2, p.width + mg[1] + mg[3])
                }
                contentW = maxW2; contentH = if (passBottom && flow.isNotEmpty()) y - prevBottom else y
            }
        }
        // our size
        val wantW = ownW ?: if (fixedW || (cons.minWidth == cons.maxWidth)) cons.maxWidth.toFloat() else (contentW + padL + padR)
        val ownMinW = len("min-width", maxW)?.takeIf { it.isFinite() } ?: 0f
        val w = max(ownMinW, if (wantW.isFinite()) wantW else contentW + padL + padR).coerceIn(cons.minWidth.toFloat(), if (cons.hasBoundedWidth) cons.maxWidth.toFloat() else Float.MAX_VALUE)
        var hh = (childH(s, if (cons.hasBoundedHeight) cons.maxHeight.toFloat() else null) ?: (contentH + padT + padB))
        // aspect-ratio: "16 / 9" makes the height follow the width (when no height is set)
        if (childH(s, null) == null) st["aspect-ratio"]?.takeIf { it != "auto" }?.let { ar -> val p = ar.split("/").mapNotNull { it.trim().toFloatOrNull() }
            if (p.isNotEmpty() && p[0] > 0f) hh = max(contentH + padT + padB, w * (p.getOrElse(1) { 1f }) / p[0]) }
        hh = max(hh, minH(s))
        // max-height: a percentage is of the parent's height, and means nothing when that height isn't set
        st["max-height"]?.let { mh -> if (mh.trim().endsWith("%")) s.cb?.getOrNull(1)?.takeIf { !it.isNaN() }?.let { ph -> Style.len(mh, fs, ph / dp)?.times(dp) } else Style.len(mh, fs, 0f)?.times(dp) }?.let { hh = min(hh, it) }
        val h = hh.coerceIn(cons.minHeight.toFloat(), if (cons.hasBoundedHeight) cons.maxHeight.toFloat() else Float.MAX_VALUE)
        // absolute boxes (and ::after decorations) are placed against our padding box
        // against our padding box: inside the border
        val bwv = BoxPaint.spec(st, dp).borderWidth.let { b -> FloatArray(4) { b[it] * dp } }
        val flexStatic: ((Int, Int) -> Pair<Float, Float>)? = if (display != "flex" && display != "inline-flex") null else { pw, ph ->
            val row = (st["flex-direction"] ?: "row").startsWith("row")
            val iw = w - padL - padR; val ih = h - padT - padB
            fun off(v: String, free: Float) = when (v) { "center" -> free / 2; "flex-end", "end" -> free; else -> 0f }
            val main = off(st["justify-content"] ?: "flex-start", (if (row) iw - pw else ih - ph)); val cross = off(st["align-items"] ?: "stretch", (if (row) ih - ph else iw - pw))
            (padL - bwv[3] + if (row) main else cross) to (padT - bwv[0] + if (row) cross else main) }
        val absPlaced = abs.map { (m, k) -> Abs.place(m, k!!, w - bwv[1] - bwv[3], h - bwv[0] - bwv[2], padL - bwv[3], padT - bwv[0], dp, flexStatic).let { (p, x, y) -> Triple(p, x + bwv[3].roundToInt(), y + bwv[0].roundToInt()) } }
        // a <button> taller than its words keeps them in the middle (the browser centres a button's content)
        // a button's and a drop-down list's words sit in the middle when the box is taller (min-height)
        val mid = if ((s.e.tag == "button" || s.e.tag == "select") && s.display.let { it != "flex" && it != "inline-flex" && it != "grid" && it != "inline-grid" }) ((h - padT - padB - contentH) / 2f).coerceAtLeast(0f).roundToInt() else 0
        val sc = s.scroller; if (sc != null) { sc.limit = max(0f, contentH + padT + padB - h); sc.laid = true; if (sideways) sc.xlimit = max(0f, contentW - (w - padL - padR)) }
        layout(w.roundToInt(), h.roundToInt()) {
            val scrolled = sc?.let { it.off.coerceAtMost(it.limit).roundToInt() } ?: 0
            // the browser's painting order: below (z-index < 0), then the ordinary boxes, then positioned ones in markup order
            val dom = java.util.IdentityHashMap<S, Int>().also { m -> items.forEachIndexed { i, (_, k) -> if (k != null) m[k] = i } }
            fun layer(k: S?): Int { val z = k?.st?.get("z-index")?.toIntOrNull() ?: 0; val pos = k?.st?.get("position")?.let { it != "static" } == true
                return if (z < 0 && pos) -1 else if (pos) (if (z > 0) 2 else 1) else 0 }
            val xs = if (sideways) sc?.let { it.xoff.coerceAtMost(it.xlimit).roundToInt() } ?: 0 else 0
            val all = placed.map { (p, x, y) -> Triple(p, x - xs, y + mid - scrolled) } + absPlaced
            all.sortedWith(compareBy({ layer((it.first.parentData as? Item)?.s) }, { dom[(it.first.parentData as? Item)?.s] ?: 0 })).forEach { (p, x, y) -> p.place(x, y) }
        }
    }
    }
    Layout(content, modifier, policy)
}

/**
 * A <table> the browser's way (automatic layout): each column as wide as its widest cell, the rest of width:100%
 * shared out in proportion to those widths, each row as tall as its tallest cell.
 */
@Composable
private fun Table(s: S, inset: FloatArray, modifier: Modifier) {
    val rows = remember(s) { s.kids.flatMap { g -> when { g.display == "table-row" -> listOf(g); g.display.startsWith("table-") && g.display.endsWith("-group") -> g.kids.filter { it.display == "table-row" }; else -> emptyList() } } }
    val cells = remember(rows) { rows.map { r -> r.kids.filter { it.e.tag != "#text" && it.display == "table-cell" } } }
    val d = LocalDensity.current.density
    val st = s.st
    val spacing = if (st["border-collapse"] == "collapse") 0f else (st.px("border-spacing") ?: 2f)
    val rowTop = remember(s) { FloatArray(rows.size + 1) }
    var m = modifier
    // the rows' and groups' places, for the comparison with the website (they draw nothing here)
    Dom.probe?.let { pr -> m = m.onGloballyPositioned { c -> val o = c.positionInRoot(); val w = c.size.width / d
        rows.forEachIndexed { i, r -> if (r.path.isNotEmpty()) pr[Dom.placeName(r.node)] = floatArrayOf(o.x / d + inset[3], o.y / d + rowTop[i] / d, w - inset[1] - inset[3], (rowTop[i + 1] - rowTop[i]) / d - spacing) }
        s.kids.filter { it.display.endsWith("-group") && it.path.isNotEmpty() }.forEach { g -> val rs = rows.indices.filter { rows[it] in g.kids }
            if (rs.isNotEmpty()) pr[Dom.placeName(g.node)] = floatArrayOf(o.x / d + inset[3], o.y / d + rowTop[rs.first()] / d, w - inset[1] - inset[3], (rowTop[rs.last() + 1] - rowTop[rs.first()]) / d - spacing) } } }
    Layout({ cells.forEach { row -> row.forEach { c -> Render(c, Modifier) } } }, m) { ms, cons ->
        val sp = spacing * d
        val padH = (inset[1] + inset[3]) * d; val padV = (inset[0] + inset[2]) * d
        val nCols = cells.maxOfOrNull { it.size } ?: 0
        var idx = 0
        val grid = cells.map { row -> row.map { ms[idx++] } }
        val natural = FloatArray(nCols)
        grid.forEach { row -> row.forEachIndexed { j, c -> natural[j] = max(natural[j], c.maxIntrinsicWidth(Constraints.Infinity).toFloat()) } }
        val avail = s.cb?.get(0)?.takeIf { it.isFinite() } ?: if (cons.hasBoundedWidth) cons.maxWidth.toFloat() else Float.POSITIVE_INFINITY
        val want = st["width"]?.takeIf { it != "auto" }?.let { if (it.endsWith("%")) it.dropLast(1).toFloatOrNull()?.let { p -> avail * p / 100f } else st.px("width")?.times(d) }
        val inner = natural.sum() + sp * (nCols + 1)
        val tableW = max(inner + padH, (want ?: 0f).takeIf { it.isFinite() } ?: 0f).coerceAtLeast(cons.minWidth.toFloat())
        val extra = tableW - padH - inner; val tot = natural.sum()
        val colW = FloatArray(nCols) { j -> natural[j] + if (extra > 0f) (if (tot > 0f) extra * natural[j] / tot else extra / nCols) else 0f }
        var y = inset[0] * d + sp
        val placed = mutableListOf<Triple<Placeable, Int, Int>>()
        grid.forEachIndexed { i, row ->
            rowTop[i] = y
            val rh = row.mapIndexed { j, c -> c.minIntrinsicHeight(colW[j].roundToInt()) }.maxOrNull() ?: 0
            var x = inset[3] * d + sp
            row.forEachIndexed { j, c -> placed += Triple(c.measure(Constraints.fixed(colW[j].roundToInt(), rh)), x.roundToInt(), y.roundToInt()); x += colW[j] + sp }
            y += rh + sp
        }
        rowTop[grid.size] = y
        val h = y + inset[2] * d
        layout(tableW.roundToInt(), h.roundToInt()) { placed.forEach { (p, x, yy) -> p.place(x, yy) } }
    }
}

/** transform: translate…() (other transforms are drawn as they move: scale on press, animations). */
class Move(val x: String?, val y: String?, val em: Float = 16f) {
    private fun v(t: String?, size: Float, d: Float) = t?.let { if (it.endsWith("%")) it.removeSuffix("%").toFloat() / 100f * size else (Style.len(it, em, 0f) ?: 0f) * d } ?: 0f
    fun dx(w: Float, d: Float) = v(x, w, d)
    fun dy(h: Float, d: Float) = v(y, h, d)
    companion object {
        fun of(t: String, em: Float = 16f): Move? {
            Regex("translate\\(([^,)]+),?\\s*([^)]*)\\)").find(t)?.let { return Move(it.groupValues[1].trim(), it.groupValues[2].trim().ifEmpty { null }, em) }
            val x = Regex("translateX\\(([^)]+)\\)").find(t)?.groupValues?.get(1); val y = Regex("translateY\\(([^)]+)\\)").find(t)?.groupValues?.get(1)
            return if (x != null || y != null) Move(x, y, em) else null
        }
    }
}

/** position:absolute against the parent's box (and position:fixed against the screen). */
object Abs {
    fun place(m: Measurable, k: S, w: Float, h: Float, padL: Float, padT: Float, dp: Float, static: ((Int, Int) -> Pair<Float, Float>)? = null): Triple<Placeable, Int, Int> {
        val cs = k.st
        fun v(key: String, base: Float) = cs[key]?.let { if (it == "auto") null else Style.len(it, cs.fontSize(), base / dp)?.times(dp) }
        val ins = cs["inset"]?.let { CssValue.words(it).map { p -> Style.len(p, cs.fontSize(), 0f)?.times(dp) } }
        fun side(i: Int) = ins?.let { when (it.size) { 1 -> it[0]; 2 -> it[i % 2]; 3 -> if (i == 3) it[1] else it[i]; else -> it.getOrNull(i) } }
        val l = v("left", w) ?: side(3); val r = v("right", w) ?: side(1); val t = v("top", h) ?: side(0); val b = v("bottom", h) ?: side(2)
        val mg = cs.box("margin").map { it * dp }
        val ww = v("width", w) ?: if (l != null && r != null) w - l - r - mg[1] - mg[3] else null
        val hh2 = v("height", h) ?: if (t != null && b != null) h - t - b - mg[0] - mg[2] else null
        // min-width wins over the room the parent has (a menu wider than the button it hangs from)
        val mnw = v("min-width", w)?.takeIf { it.isFinite() } ?: 0f
        // no width: shrink to fit the room left of "left" (or right of "right"), never below the content's narrowest
        val room = if (ww == null && (l != null || r != null)) (w - (l ?: 0f) - (r ?: 0f) - mg[1] - mg[3]).let { raw -> if (raw >= w) null else max(raw, m.minIntrinsicWidth(Constraints.Infinity).toFloat()).coerceAtMost(w) } else null
        val p = m.measure(Constraints(minWidth = (ww ?: 0f).roundToInt().coerceAtLeast(0), maxWidth = max(ww ?: room ?: w, mnw).roundToInt().coerceAtLeast(0), minHeight = (hh2 ?: 0f).roundToInt().coerceAtLeast(0), maxHeight = (hh2 ?: h).roundToInt().coerceAtLeast(0).let { if (hh2 == null) Constraints.Infinity else it }))
        // margins push an absolute box from where left/top put it (Meet centres the rays with left:50% and a negative margin)
        // no left/top: where it would sit (inside a flex box, as if it were the only item there)
        val sp = if ((l == null && r == null) || (t == null && b == null)) static?.invoke(p.width, p.height) else null
        val x = l?.let { it + mg[3] } ?: r?.let { w - it - p.width - mg[1] } ?: sp?.first ?: (padL + mg[3])
        val y = t?.let { it + mg[0] } ?: b?.let { h - it - p.height - mg[2] } ?: sp?.second ?: (padT + mg[0])
        return Triple(p, x.roundToInt(), y.roundToInt())
    }
}

/** A sticky box drawn over the page: at its place in the page, but never above its "top"; with the page blurred behind it if it asks. */
@Composable
private fun StickyOver(k: S, v: FloatArray, sticks: Stickies, blurred: androidx.compose.ui.graphics.layer.GraphicsLayer, extra: Modifier) {
    val d = LocalDensity.current.density; val st = k.st
    val topPx = (st["top"]?.let { Style.len(it, st.fontSize(), 0f) } ?: 0f) * d
    val inner = remember(k) { S(k.e, k.node, k.st, k.kids, k.after, k.before, k.path).also { it.stuck = true; it.contained = k.contained; it.cb = k.cb } }
    val blur = st["backdrop-filter"]?.let { Regex("blur\\(([\\d.]+)px\\)").find(it)?.groupValues?.get(1)?.toFloatOrNull() }
    fun y() = max(topPx, v[1] - sticks.scroll.value)
    val back = if (blur == null) Modifier else Modifier.drawWithContent {
        // CSS blur(n) is a Gaussian of deviation n; Android's blur radius r gives a deviation of 0.577 r + 0.5
        val r = Shadow.radius(blur * d)
        blurred.renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Clamp)
        clipRect(0f, 0f, size.width, size.height) { translate(-v[0], -y()) { drawLayer(blurred) } }
        drawContent()
    }
    Render(inner, extra.layout { m, c -> val p = m.measure(Constraints.fixedWidth(v[2].roundToInt()).copy(maxHeight = c.maxHeight)); layout(c.maxWidth, c.maxHeight) { p.place(v[0].roundToInt(), y().roundToInt()) } }.then(back))
}

/** A whole page: the body scrolls, position:fixed boxes stay on the screen (below or above by z-index); sticky boxes are drawn over it. */
@Composable
fun PageRender(body: S, modifier: Modifier = Modifier) {
    // a fixed box inside another one stays in that one's layer (z-index makes a stacking context): the tour's card over the menu
    val fixed = remember(body) { val out = mutableListOf<Pair<S, Int>>(); fun walk(s: S, outer: Int?) { s.kids.forEach { var o = outer; if (it.fixed) { out += it to (outer ?: it.z); if (outer == null) o = it.z }; walk(it, o) } }; walk(body, null); out.sortedBy { it.second }.map { it.first } }
    val scroll = androidx.compose.foundation.rememberScrollState((Dom.startScroll * androidx.compose.ui.platform.LocalDensity.current.density).toInt())
    // backdrop-filter: blur() on a window that covers the screen (a sheet, a celebration) blurs everything behind it
    val (veil, blurPx) = remember(fixed) { val v = fixed.lastOrNull { it.st["backdrop-filter"]?.contains("blur(") == true && (it.st["inset"] == "0" || listOf("top", "right", "bottom", "left").all { k -> it.st[k] == "0" || it.st[k] == "0px" }) }
        v to (v?.st?.get("backdrop-filter")?.let { Regex("blur\\(([\\d.]+)px\\)").find(it)?.groupValues?.get(1)?.toFloatOrNull() } ?: 0f) }
    val under = veil?.let { fixed.indexOf(it) } ?: -1
    val sticks = remember(scroll) { Stickies(scroll) }
    // told how far the page is scrolled (the website's sign-up button that appears after the first screen): px, the most, the screen's height, density
    val viewH = remember { floatArrayOf(0f) }; val dens = androidx.compose.ui.platform.LocalDensity.current.density
    androidx.compose.runtime.LaunchedEffect(scroll) { androidx.compose.runtime.snapshotFlow { scroll.value to scroll.maxValue }.collect { (y, mx) -> Dom.onScroll?.invoke(y.toFloat(), mx.toFloat(), viewH[0], dens) } }
    val blurred = androidx.compose.ui.graphics.rememberGraphicsLayer()
    // Chrome's blur radius is the Gaussian's standard deviation; Compose's is about twice that
    val behind = if (blurPx > 0f) Modifier.blur((blurPx * 2f).dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle) else Modifier
    // a box that makes a stacking context (isolation) paints its background before its z-index:-1 fixed boxes (Meet's
    // page glow): that colour fills the screen first, and the box itself then draws no background over the glow
    val ground = remember(body) { var g: Int? = null
        fun walk(s: S, ctx: S?) { val c = if (s.st["isolation"] == "isolate") s else ctx
            s.kids.forEach { k -> if (k.fixed && k.z < 0 && c != null && !c.fixed) { c.bgUnder = true; g = BoxPaint.spec(c.st, 1f).bgColor }; walk(k, c) } }
        walk(body, null); g }
    Layout({
        if (ground != null && ground != 0) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color(ground)))
        fixed.forEachIndexed { i, it -> if (it.z < 0) androidx.compose.runtime.key(it.path) { Render(it, Modifier.then(Item(it)).then(if (i < under) behind else Modifier)) } }
        val mg = body.st.box("margin")
        Box(androidx.compose.ui.Modifier.then(if (under >= 0) behind else Modifier)
            .onGloballyPositioned { sticks.box = it }
            // a blurred copy of the page for a sticky bar's backdrop-filter (Android 12 and up)
            .drawWithContent { if (sticks.at.isNotEmpty()) blurred.record { this@drawWithContent.drawContent() }; drawContent() }
            .verticalScroll(scroll)) { androidx.compose.runtime.CompositionLocalProvider(LocalStickies provides sticks) { Render(body, Modifier.padding(start = mg[3].dp, top = mg[0].dp, end = mg[1].dp, bottom = mg[2].dp)) } }
        sticks.at.forEach { (k, v) -> StickyOver(k, v, sticks, blurred, if (under >= 0) behind else Modifier) }
        fixed.forEachIndexed { i, it -> if (it.z >= 0) androidx.compose.runtime.key(it.path) { Render(it, Modifier.then(Item(it)).then(if (i < under) behind else Modifier)) } }
    }, modifier.onPlaced { c -> Dom.pageAt = c.positionInRoot() }) { ms, c ->
        Perf.layouts++
        val w = c.maxWidth.toFloat(); val h = c.maxHeight.toFloat(); viewH[0] = h
        val ps = ms.map { m -> val k = m.parentData as? Item; if (k == null) Triple(m.measure(c), 0, 0) else Abs.place(m, k.s, w, h, 0f, 0f, density) }
        layout(c.maxWidth, c.maxHeight) { ps.forEach { (p, x, y) -> p.place(x, y) } }
    }
}

/** grid-template-columns: fr, px, auto, minmax(), repeat(). */
object Grid {
    sealed class T { data class Fr(val f: Float) : T(); data class Px(val v: Float) : T(); object Auto : T() }
    fun tracks(v: String, innerMax: Float, gap: Float, fs: Float, dp: Float, items: Int = 1): List<T> {
        if (v == "none") return listOf(T.Fr(1f))
        // min(100%, 230px) / max(...): worked out first, percentages of the grid's width
        var s = Regex("(?<![a-z-])(min|max)\\(([^(),]+),([^(),]+)\\)").replace(v) { m ->
            fun px(x: String) = x.trim().let { if (it.endsWith("%")) (if (innerMax.isFinite()) innerMax / dp else 1e6f) * (it.removeSuffix("%").toFloatOrNull() ?: 0f) / 100f else Style.len(it, fs, 0f) ?: 0f }
            val a = px(m.groupValues[2]); val b = px(m.groupValues[3]); "${if (m.groupValues[1] == "min") minOf(a, b) else maxOf(a, b)}px" }
        Regex("repeat\\((\\d+),\\s*([^()]*(?:\\([^()]*\\))?)\\)").findAll(v).forEach { m -> s = s.replace(m.value, List(m.groupValues[1].toInt()) { m.groupValues[2] }.joinToString(" ")) }
        Regex("repeat\\(auto-(fill|fit),\\s*minmax\\(([^,]+),([^)]+)\\)\\)").find(s)?.let { m ->
            val minW = (Style.len(m.groupValues[2].trim(), fs, 0f) ?: 100f) * dp
            // as many as fit; auto-fit folds away the empty ones, so never more than there are items
            val fit = if (minW + gap <= 0f || innerMax.isInfinite() || innerMax > 1e7f) items else ((innerMax + gap) / (minW + gap)).toInt()
            val n = max(1, if (m.groupValues[1] == "fit") minOf(fit, max(1, items)) else minOf(fit, 1000)); return List(n) { T.Fr(1f) }
        }
        val parts = mutableListOf<String>(); var depth = 0; var cur = StringBuilder()
        for (ch in s) { if (ch == '(') depth++; if (ch == ')') depth--; if (ch == ' ' && depth == 0) { if (cur.isNotBlank()) parts += cur.toString(); cur = StringBuilder() } else cur.append(ch) }
        if (cur.isNotBlank()) parts += cur.toString()
        return parts.map { p ->
            val q = if (p.startsWith("minmax(")) p.removePrefix("minmax(").removeSuffix(")").split(",")[1].trim() else p
            when { q.endsWith("fr") -> T.Fr(q.removeSuffix("fr").toFloat()); q == "auto" || q == "max-content" || q == "min-content" -> T.Auto; else -> T.Px((Style.len(q, fs, innerMax / dp) ?: 0f) * dp) }
        }
    }
    fun resolve(t: List<T>, row: List<Pair<Measurable, S?>>, innerMax: Float, gap: Float, dp: Float, natural: (Measurable, S?) -> Float): List<Float> {
        val out = FloatArray(t.size)
        var used = gap * (t.size - 1)
        t.forEachIndexed { i, tr -> when (tr) { is T.Px -> { out[i] = tr.v; used += tr.v }; is T.Auto -> { val w = row.getOrNull(i)?.let { natural(it.first, it.second) } ?: 0f; out[i] = w; used += w }; else -> {} } }
        val fr = t.filterIsInstance<T.Fr>().sumOf { it.f.toDouble() }.toFloat()
        val left = max(0f, innerMax - used)
        t.forEachIndexed { i, tr -> if (tr is T.Fr) out[i] = if (fr > 0) left * tr.f / fr else 0f }
        return out.toList()
    }
}

/** outline / outline-width / -style / -color / -offset: width, offset and colour, or null when there is none. */
internal fun outline(st: Style): Triple<Float, Float, Int>? {
    var w: Float? = null; var style: String? = null; var col: Int? = null
    st["outline"]?.let { v -> if (v == "none" || v == "0") return null
        for (x in CssValue.words(v)) { when { x in setOf("solid", "dashed", "dotted", "double", "auto", "none") -> style = x; CssValue.color(x) != null -> col = CssValue.color(x); else -> Style.len(x, st.fontSize(), 0f)?.let { w = it } } } }
    st["outline-style"]?.let { style = it }; st["outline-width"]?.let { Style.len(it, st.fontSize(), 0f)?.let { x -> w = x } }; st["outline-color"]?.let { CssValue.color(it)?.let { c -> col = c } }
    if (style == null || style == "none") return null
    val width = w ?: 3f; if (width <= 0f) return null
    return Triple(width, st["outline-offset"]?.let { Style.len(it, st.fontSize(), 0f) } ?: 0f, col ?: st.color() ?: 0xff000000.toInt())
}

/** Chrome's slider (input type=range), measured: track 7 px tall inset 1 px, thumb 15 px round. */
internal object Slider {
    fun draw(d: androidx.compose.ui.graphics.drawscope.DrawScope, frac: Float, st: Style) = with(d) {
        val k = density; val dark = st["color-scheme"]?.contains("dark") == true
        val accent = st["accent-color"]?.let { CssValue.color(it) }?.let { Color(it) } ?: Color(if (dark) 0xff99c8ff.toInt() else 0xff0075ff.toInt())
        val cy = size.height / 2; val r = 7.5f * k; val cx = r + (size.width - 2 * r) * frac
        val top = cy - 3.5f * k; val h = 7f * k; val left = 1f * k; val right = size.width - 1f * k
        val cr = androidx.compose.ui.geometry.CornerRadius(3.5f * k)
        drawRoundRect(Color(if (dark) 0xff3b3b3b.toInt() else 0xffefefef.toInt()), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(right - left, h), cr)
        drawRoundRect(accent, androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(cx - left, h), cr)
        drawRoundRect(Color(if (dark) 0xff858585.toInt() else 0xffb2b2b2.toInt()), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(right - left, h), cr, style = androidx.compose.ui.graphics.drawscope.Stroke(0.5f * k))
        drawCircle(accent, r, androidx.compose.ui.geometry.Offset(cx, cy))
    }
}

/** The browser's own checkbox and the arrow of a drop-down list (Chrome's drawing, in Meet's accent colour). */
internal object Checkbox {
    /** Chrome's calendar and clock buttons at the end of a date or time box (measured: 12 by 12, and 14 round, 1.5 px in from the end). */
    fun picker(d: androidx.compose.ui.graphics.drawscope.DrawScope, st: Style, inset: FloatArray, clock: Boolean) = with(d) {
        val k = density; val c = Color(if (st["color-scheme"]?.contains("dark") == true) 0xffffffff.toInt() else 0xff000000.toInt())
        val right = size.width - inset[1] * k; val cy = (inset[0] + (size.height / k - inset[0] - inset[2]) / 2f) * k
        if (clock) {
            val cx = right - 9f * k; val st1 = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * k, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(c, 6.25f * k, androidx.compose.ui.geometry.Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * k))
            drawLine(c, androidx.compose.ui.geometry.Offset(cx, cy - 3.75f * k), androidx.compose.ui.geometry.Offset(cx, cy), 1.5f * k, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(c, androidx.compose.ui.geometry.Offset(cx, cy), androidx.compose.ui.geometry.Offset(cx + 2.75f * k, cy + 2.25f * k), 1.5f * k, androidx.compose.ui.graphics.StrokeCap.Round)
        } else {
            val l = right - 13.5f * k; val t = cy - 5.75f * k; val w = 12f * k; val h = 12f * k
            drawRoundRect(c, androidx.compose.ui.geometry.Offset(l + 0.5f * k, t + 0.5f * k), androidx.compose.ui.geometry.Size(w - k, h - k), androidx.compose.ui.geometry.CornerRadius(1f * k), style = androidx.compose.ui.graphics.drawscope.Stroke(1f * k))
            drawRect(c, androidx.compose.ui.geometry.Offset(l, t), androidx.compose.ui.geometry.Size(w, 3f * k))
            drawRect(c, androidx.compose.ui.geometry.Offset(l + 1.5f * k, t - 1.5f * k), androidx.compose.ui.geometry.Size(1.5f * k, 1.5f * k))
            drawRect(c, androidx.compose.ui.geometry.Offset(l + 8.5f * k, t - 1.5f * k), androidx.compose.ui.geometry.Size(1.5f * k, 1.5f * k))
        }
    }

    fun draw(d: androidx.compose.ui.graphics.drawscope.DrawScope, on: Boolean, st: Style) = with(d) {
        val k = density; val r = 2f * k
        val accent = st["accent-color"]?.let { CssValue.color(it) }?.let { Color(it) } ?: Color(0xff1a73e8)
        if (on) {
            drawRoundRect(accent, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
            val w = size.width; val h = size.height
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.22f, h * 0.52f); lineTo(w * 0.42f, h * 0.72f); lineTo(w * 0.78f, h * 0.30f) }
            // Chrome picks a dark tick on a light accent and a white one on a dark accent
            val light = accent.red * 0.299f + accent.green * 0.587f + accent.blue * 0.114f > 0.6f
            drawPath(p, if (light) Color(0xff000000) else Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * k, cap = androidx.compose.ui.graphics.StrokeCap.Square))
        } else {
            val dark = st["color-scheme"]?.contains("dark") == true
            drawRoundRect(if (dark) Color(0xff3b3b3b) else Color.White, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
            drawRoundRect(if (dark) Color(0xff858585) else Color(0xff767676), topLeft = androidx.compose.ui.geometry.Offset(0.5f * k, 0.5f * k), size = androidx.compose.ui.geometry.Size(size.width - k, size.height - k),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(k))
        }
    }
    /** Chrome's round choice: a 1 px grey ring; chosen, a 1 px accent ring around a gap and an accent dot (half the size). */
    fun radio(d: androidx.compose.ui.graphics.drawscope.DrawScope, on: Boolean, st: Style) = with(d) {
        val k = density; val r = minOf(size.width, size.height) / 2f; val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
        val dark = st["color-scheme"]?.contains("dark") == true
        val accent = st["accent-color"]?.let { CssValue.color(it) }?.let { Color(it) } ?: Color(0xff1a73e8)
        drawCircle(if (dark) Color(0xff3b3b3b) else Color.White, r, c)
        if (on) { drawCircle(accent, r - 0.5f * k, c, style = androidx.compose.ui.graphics.drawscope.Stroke(k)); drawCircle(accent, r * 0.5f, c) }
        else drawCircle(if (dark) Color(0xff858585) else Color(0xff767676), r - 0.5f * k, c, style = androidx.compose.ui.graphics.drawscope.Stroke(k))
    }
    // measured on Chrome: centre 9.25 px from the right edge, 6.5 px wide, 3.2 px tall, 2.2 px thick
    fun arrow(d: androidx.compose.ui.graphics.drawscope.DrawScope, st: Style, inset: FloatArray) = with(d) {
        val k = density; val cx = size.width - 9.25f * k; val cy = size.height / 2f
        val p = androidx.compose.ui.graphics.Path().apply { moveTo(cx - 3.25f * k, cy - 1.6f * k); lineTo(cx, cy + 1.6f * k); lineTo(cx + 3.25f * k, cy - 1.6f * k) }
        drawPath(p, Color(st.color() ?: 0xff000000.toInt()), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f * k, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** text-decoration drawn like Chrome: as thick as the CSS says (auto: a tenth of the font size, at least 1 px), in its own colour;
 *  the underline sits below the baseline by the font's underline position, the line-through at its strikeout position (Meet's fonts: 0.14 em and 0.28 em). */
internal class Deco(val under: Boolean, val through: Boolean, val color: Int, val thick: Float, val fs: Float) {
    fun androidx.compose.ui.graphics.drawscope.DrawScope.lines(r: androidx.compose.ui.text.TextLayoutResult, dy: Float) {
        val d = density; val t = max(1f, Math.round(thick * d).toFloat())
        for (i in 0 until r.lineCount) {
            val l = r.getLineLeft(i); val rt = r.getLineRight(i); if (rt <= l) continue
            val base = r.getLineBaseline(i) + dy
            if (under) drawRect(Color(color), androidx.compose.ui.geometry.Offset(l, Math.round(base + 0.14f * fs * d - t / 2).toFloat()), androidx.compose.ui.geometry.Size(rt - l, t))
            if (through) drawRect(Color(color), androidx.compose.ui.geometry.Offset(l, Math.round(base - 0.28f * fs * d - t / 2).toFloat()), androidx.compose.ui.geometry.Size(rt - l, t))
        }
    }
    companion object {
        fun of(st: Style): Deco? {
            val v = st["text-decoration-line"] ?: st["text-decoration"] ?: return null
            val u = v.contains("underline"); val lt = v.contains("line-through"); if (!u && !lt) return null
            val fs = st.fontSize()
            val col = st["text-decoration-color"]?.let { CssValue.color(it) } ?: st.color() ?: 0xff000000.toInt()
            val th = st["text-decoration-thickness"]?.takeIf { it != "auto" }?.let { Style.len(it, fs, 0f) } ?: (fs / 10f)
            return Deco(u, lt, col, th, fs)
        }
    }
}

/**
 * A typed box's insides, measured on their own: what is typed changes only them, so each letter re-measures the box
 * itself and not the whole page around it (the size the page asked about first stays, as a browser's input keeps its size)
 */
@Composable
fun Fence(on: Boolean, s: Any, content: @Composable () -> Unit) {
    if (!on) { content(); return }
    val known = remember(s) { HashMap<Long, Int>() }
    val policy = remember(known) { object : androidx.compose.ui.layout.MeasurePolicy {
        override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<androidx.compose.ui.layout.Measurable>, c: Constraints): androidx.compose.ui.layout.MeasureResult {
            val p = ms.map { it.measure(c) }
            return layout(p.maxOfOrNull { it.width } ?: c.minWidth, p.maxOfOrNull { it.height } ?: c.minHeight) { p.forEach { it.place(0, 0) } }
        }
        private fun once(kind: Int, h: Int, ask: () -> Int): Int = known.getOrPut(kind.toLong() shl 32 or (h.toLong() and 0xffffffffL)) { ask() }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = once(0, height) { ms.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = once(1, height) { ms.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = once(2, width) { ms.maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = once(3, width) { ms.maxOfOrNull { it.maxIntrinsicHeight(width) } ?: 0 }
    } }
    Layout(content, Modifier, policy)
}

/**
 * Words that change by themselves (a clock): as wide as the widest they have been with as many letters, and asked about
 * without measuring them again, so one second's new digits never make the page around them measure itself again
 */
@Composable
fun Steady(letters: Int, content: @Composable () -> Unit) {
    val widest = remember { HashMap<Int, Int>() }
    val now = remember { intArrayOf(0) }; now[0] = letters
    val asked = remember { HashMap<Long, Int>() }
    val policy = remember { object : androidx.compose.ui.layout.MeasurePolicy {
        override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<androidx.compose.ui.layout.Measurable>, c: Constraints): androidx.compose.ui.layout.MeasureResult {
            val p = ms.map { it.measure(c) }
            val w0 = p.maxOfOrNull { it.width } ?: 0; val h = p.maxOfOrNull { it.height } ?: 0
            // the width it was given: by length, the most it needed (a 1 is narrower than an 8)
            val key = now[0]
            val w = maxOf(w0, widest[key] ?: 0).also { widest[key] = it }.coerceIn(c.minWidth, c.maxWidth)
            return layout(w, h.coerceIn(c.minHeight, c.maxHeight)) { p.forEach { it.place(0, 0) } }
        }
        // asked once for each number of letters (a clock going from 9:59 to 10:00 is asked again)
        private fun once(kind: Int, x: Int, ask: () -> Int): Int { val v = asked.getOrPut((kind.toLong() * 64 + now[0]) shl 32 or (x.toLong() and 0xffffffffL)) { ask() }; return if (kind < 2) maxOf(v, widest[now[0]] ?: 0) else v }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = once(0, height) { ms.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = once(1, height) { ms.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = once(2, width) { ms.maxOfOrNull { it.minIntrinsicHeight(width) } ?: 0 }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = once(3, width) { ms.maxOfOrNull { it.maxIntrinsicHeight(width) } ?: 0 }
    } }
    Layout(content, Modifier, policy)
}

/** Its insides are measured only for real, never asked their size beforehand (the box around them knows its own size) */
@Composable
fun NoAsk(content: @Composable () -> Unit) {
    val policy = remember { object : androidx.compose.ui.layout.MeasurePolicy {
        override fun androidx.compose.ui.layout.MeasureScope.measure(ms: List<androidx.compose.ui.layout.Measurable>, c: Constraints): androidx.compose.ui.layout.MeasureResult {
            val p = ms.map { it.measure(c) }
            return layout(maxOf(c.minWidth, p.maxOfOrNull { it.width } ?: 0), maxOf(c.minHeight, p.maxOfOrNull { it.height } ?: 0)) { p.forEach { it.place(0, 0) } }
        }
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = 0
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, height: Int) = 0
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = 0
        override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(ms: List<androidx.compose.ui.layout.IntrinsicMeasurable>, width: Int) = 0
    } }
    Layout(content, Modifier, policy)
}
