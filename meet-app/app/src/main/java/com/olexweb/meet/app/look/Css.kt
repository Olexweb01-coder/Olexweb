package com.olexweb.meet.app.look

/**
 * Meet's own style sheet (app/meet/app.css, copied into CssData by tools/look.mjs), applied the way a browser does:
 * an element is described like the website's markup (tag, classes, attributes, its parents), every rule whose
 * selector matches it and whose screen size fits is taken, the more specific and later rules winning, and
 * var(--x) values come from the parents. Screens ask for an element's values instead of having numbers of their own,
 * so a change to Meet's look reaches the app by running the tool again.
 */
data class CssRule(val selector: String, val media: String, val props: List<Pair<String, String>>)

/** One element in the website's markup: tag, classes, attributes (data-theme, aria-pressed...), state (:active...)
 *  and where it sits among its brothers and sisters (for :first-child, :nth-child, +, ~ and :has). */
class Node(
    val tag: String = "div",
    val classes: Set<String> = emptySet(),
    val attrs: Map<String, String> = emptyMap(),
    val parent: Node? = null,
    val pseudo: String = "",          // "after" / "before" / "placeholder"
    var states: Set<String> = emptySet(),
) {
    val kids: MutableList<Node> = mutableListOf()
    var prev: Node? = null; private set
    var index = 1; private set
    var text = false                  // holds text of its own (for :empty)
    private var origin: Node = this   // a ::after or :active copy reads its place from the element itself
    val total: Int get() = origin.parent?.kids?.size ?: 1
    val place: Node get() = origin

    fun child(tag: String = "div", cls: String = "", attrs: Map<String, String> = emptyMap(), states: Set<String> = emptySet()): Node {
        val n = Node(tag, cls.split(' ').filter { it.isNotBlank() }.toSet(), attrs, this, "", states)
        n.prev = kids.lastOrNull(); n.index = kids.size + 1; kids += n; return n
    }
    fun variant(pseudo: String = this.pseudo, states: Set<String> = this.states): Node {
        val n = Node(tag, classes, attrs, parent, pseudo, states); n.origin = origin; n.prev = prev; n.index = index; return n
    }
    fun after() = variant("after")
    fun before() = variant("before")
    override fun toString(): String = (parent?.toString()?.plus(" > ") ?: "") + tag + classes.joinToString("") { ".$it" } + if (pseudo.isNotEmpty()) "::$pseudo" else ""
}

/** The screen the rules are read for (CSS px = Android dp). */
data class Screen(val width: Float, val height: Float, val reducedMotion: Boolean = false, val insetTop: Float = 0f, val insetBottom: Float = 0f, val container: Float = 0f)

/** Works out a CSS length expression the way the browser does. */
private class LenParser(val s: String, val em: Float, val pct: Float, val sc: Screen) {
    var i = 0
    fun parse(): Float { val v = sum(); ws(); require(i >= s.length); return v }
    private fun ws() { while (i < s.length && s[i] == ' ') i++ }
    private fun sum(): Float {
        var v = prod()
        while (true) { ws(); if (i < s.length && (s[i] == '+' || s[i] == '-') && i + 1 < s.length && s[i + 1] == ' ') { val op = s[i++]; val r = prod(); v = if (op == '+') v + r else v - r } else return v }
    }
    private fun prod(): Float {
        var v = atom()
        while (true) { ws(); if (i < s.length && (s[i] == '*' || s[i] == '/')) { val op = s[i++]; val r = atom(); v = if (op == '*') v * r else v / r } else return v }
    }
    private fun args(): List<String> {
        val out = mutableListOf<String>(); var depth = 0; val b = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            if (c == '(') depth++
            if (c == ')') { if (depth == 0) { out += b.toString().trim(); return out }; depth-- }
            if (c == ',' && depth == 0) { out += b.toString().trim(); b.clear() } else b.append(c)
        }
        error("no )")
    }
    private fun sub(t: String) = LenParser(t, em, pct, sc).parse()
    private fun atom(): Float {
        ws()
        if (s[i] == '(') { i++; val v = sum(); ws(); require(s[i] == ')'); i++; return v }
        val name = Regex("^[a-z-]+\\(").find(s.substring(i))?.value
        if (name != null) {
            i += name.length
            val a = args()
            return when (name.dropLast(1)) {
                "calc" -> sub(a[0])
                "min" -> a.minOf { sub(it) }
                "max" -> a.maxOf { sub(it) }
                "clamp" -> maxOf(sub(a[0]), minOf(sub(a[1]), sub(a[2])))
                "env" -> when (a[0]) { "safe-area-inset-top" -> sc.insetTop; "safe-area-inset-bottom" -> sc.insetBottom; else -> a.getOrNull(1)?.let { sub(it) } ?: 0f }
                else -> error("fn")
            }
        }
        val m = Regex("^(-?[\\d.]+)(px|em|rem|%|vw|vh|dvh|svh|lvh|ch|cqw|cqi)?").find(s.substring(i)) ?: error("len")
        i += m.value.length
        val n = m.groupValues[1].toFloat()
        return when (m.groupValues[2]) { "px", "" -> n; "em" -> n * em; "rem" -> n * 16f; "%" -> n / 100f * pct; "vw" -> n * sc.width / 100f; "cqw", "cqi" -> n * (if (sc.container > 0f) sc.container else sc.width) / 100f; "ch" -> n * em * 0.614f; else -> n * sc.height / 100f }   // ch: the width of Mona Sans' "0"
    }
}

object Css {
    private class Compound(val tag: String?, val classes: List<String>, val attrs: List<Pair<String, String?>>, val pseudos: List<Pair<String, String>>, val nots: List<Sel>, val has: List<Sel>, val free: Int = 0)
    private class Sel(val parts: List<Pair<Char, Compound>>, val pseudoElement: String, val spec: Int)   // combinator before each part: ' ', '>', '+' or '~'
    private class Parsed(val sel: Sel, val media: String, val props: List<Pair<String, String>>, val order: Int)

    private val parsed: List<Parsed> by lazy {
        CssData.rules.mapIndexedNotNull { i, r -> parse(r.selector)?.let { Parsed(it, r.media, r.props, i) } }
    }
    /** Rules filed under the last part of their selector (a class, else the tag), so an element only checks the few that can match. */
    private val byKey: Map<String, List<Parsed>> by lazy {
        parsed.groupBy { p -> p.sel.parts.last().second.let { c -> c.classes.firstOrNull()?.let { ".$it" } ?: c.tag?.takeIf { it != "*" } ?: "*" } }
    }
    private fun candidates(n: Node): List<Parsed> {
        val keys = n.classes.map { ".$it" } + n.tag + "*"
        return keys.flatMap { byKey[it] ?: emptyList() }.sortedBy { it.order }
    }

    private fun splitList(s: String): List<String> {
        val out = mutableListOf<String>(); var depth = 0; val b = StringBuilder()
        for (ch in s) { if (ch == '(') depth++; if (ch == ')') depth--; if (ch == ',' && depth == 0) { out += b.toString().trim(); b.clear() } else b.append(ch) }
        if (b.isNotBlank()) out += b.toString().trim(); return out
    }

    private fun parse(s0: String, relative: Boolean = false): Sel? {
        var s = s0.trim()
        var pe = ""
        Regex("::?(after|before|placeholder)$").find(s)?.let { pe = it.groupValues[1]; s = s.substring(0, it.range.first) }
        if (s.contains("::")) return null
        if (relative && (s.startsWith(">") || s.startsWith("+") || s.startsWith("~"))) s = ":scope " + s   // :has(> x)
        // split into compounds and combinators, outside brackets
        val tokens = mutableListOf<String>(); var depth = 0; val b = StringBuilder()
        fun flush() { if (b.isNotEmpty()) { tokens += b.toString(); b.clear() } }
        for (ch in s) {
            if (ch == '(' || ch == '[') depth++
            if (ch == ')' || ch == ']') depth--
            if (depth == 0 && (ch == '>' || ch == '+' || ch == '~')) { flush(); tokens += ch.toString() }
            else if (depth == 0 && ch == ' ') { flush(); if (tokens.isNotEmpty() && tokens.last() !in setOf(">", "+", "~", " ")) tokens += " " }
            else b.append(ch)
        }
        flush()
        while (tokens.isNotEmpty() && tokens.last() == " ") tokens.removeAt(tokens.size - 1)
        val parts = mutableListOf<Pair<Char, Compound>>()
        var comb = ' '; var spec = 0
        for (t in tokens) {
            if (t == " " || t == ">" || t == "+" || t == "~") { if (t != " " || comb == ' ') comb = t[0]; continue }
            val c = compound(t) ?: return null
            spec += c.classes.size * 10 + c.attrs.size * 10 + c.pseudos.count { it.first != "where" && it.first != "scope" } * 10 + (if (c.tag != null && c.tag != "*") 1 else 0) +
                c.nots.maxOfOrNull { it.spec } .let { it ?: 0 } + c.has.maxOfOrNull { it.spec }.let { it ?: 0 } - c.free
            parts += comb to c; comb = ' '
        }
        if (parts.isEmpty()) return null
        if (pe.isNotEmpty()) spec += 1
        return Sel(parts, pe, spec)
    }

    private val PSEUDOS = setOf("hover", "focus", "focus-visible", "focus-within", "active", "disabled", "checked", "first-child", "last-child", "only-child", "first-of-type", "last-of-type", "empty", "root", "scope", "nth-child", "nth-last-child", "nth-of-type", "where", "is", "fullscreen", "-webkit-full-screen", "open")
    private fun compound(t: String): Compound? {
        var tag: String? = null; val cls = mutableListOf<String>(); val at = mutableListOf<Pair<String, String?>>(); val ps = mutableListOf<Pair<String, String>>()
        val nots = mutableListOf<Sel>(); val has = mutableListOf<Sel>()
        var free = 0   // what :where(...) adds counts for nothing (".mt :where(button)" is as strong as ".mt")
        var i = 0
        Regex("^[a-zA-Z0-9*]+").find(t)?.let { tag = it.value; i = it.range.last + 1 }
        while (i < t.length) {
            when (t[i]) {
                '.' -> { val m = Regex("^\\.([-_a-zA-Z0-9]+)").find(t.substring(i)) ?: return null; cls += m.groupValues[1]; i += m.value.length }
                '[' -> { val e = t.indexOf(']', i); if (e < 0) return null; val body = t.substring(i + 1, e); val eq = body.indexOf('=')
                    at += if (eq < 0) body to null else body.substring(0, eq) to body.substring(eq + 1).trim('"', '\''); i = e + 1 }
                ':' -> {
                    val m = Regex("^:([-a-zA-Z]+)").find(t.substring(i)) ?: return null
                    val name = m.groupValues[1]; i += m.value.length
                    var arg = ""
                    if (i < t.length && t[i] == '(') { var d = 0; val st = i; while (i < t.length) { if (t[i] == '(') d++; if (t[i] == ')') { d--; if (d == 0) break }; i++ }; arg = t.substring(st + 1, i); i++ }
                    when (name) {
                        "not" -> splitList(arg).forEach { nots += parse(it) ?: return null }
                        "has" -> splitList(arg).forEach { has += parse(it, relative = true) ?: return null }
                        "is", "where" -> { val alts = splitList(arg); if (alts.size != 1) return null; val inner = compound(alts[0].trim()) ?: return null
                            if (inner.tag != null) tag = inner.tag; cls += inner.classes; at += inner.attrs; ps += inner.pseudos; nots += inner.nots; has += inner.has
                            if (name == "where") { ps += "where" to ""; free += (inner.classes.size + inner.attrs.size + inner.pseudos.size) * 10 + (if (inner.tag != null && inner.tag != "*") 1 else 0) } }
                        in PSEUDOS -> ps += name to arg
                        else -> return null
                    }
                }
                else -> return null
            }
        }
        return Compound(tag, cls, at, ps, nots, has, free)
    }

    private fun nth(arg: String, i: Int): Boolean {
        val a0 = arg.trim().lowercase()
        if (a0 == "odd") return i % 2 == 1
        if (a0 == "even") return i % 2 == 0
        a0.toIntOrNull()?.let { return i == it }
        val m = Regex("^([+-]?\\d*)n\\s*([+-]\\s*\\d+)?$").find(a0) ?: return false
        val a = when (m.groupValues[1]) { "", "+" -> 1; "-" -> -1; else -> m.groupValues[1].toInt() }
        val b = m.groupValues[2].replace(" ", "").toIntOrNull() ?: 0
        if (a == 0) return i == b
        val k = (i - b).toDouble() / a
        return k >= 0 && k == Math.floor(k)
    }

    private fun matches(c: Compound, n: Node, scope: Node? = null): Boolean {
        if (c.tag != null && c.tag != "*" && c.tag != n.tag) return false
        if (!n.classes.containsAll(c.classes)) return false
        for ((k0, v) in c.attrs) {
            // [a=x], and [a*=x] [a^=x] [a$=x] (contains, starts, ends)
            val op = k0.lastOrNull()?.takeIf { it == '*' || it == '^' || it == '$' }; val k = if (op != null) k0.dropLast(1) else k0
            val have = n.attrs[k] ?: return false
            if (v != null && !when (op) { '*' -> have.contains(v); '^' -> have.startsWith(v); '$' -> have.endsWith(v); else -> have == v }) return false
        }
        val p = n.place
        for ((ps, arg) in c.pseudos) if (!when (ps) {
            "first-child" -> p.index == 1
            "last-child" -> p.index == p.total
            "only-child" -> p.total == 1
            "nth-child" -> nth(arg, p.index)
            "nth-last-child" -> nth(arg, p.total - p.index + 1)
            "first-of-type" -> generateSequence(p.prev) { it.prev }.none { it.tag == p.tag }
            "last-of-type" -> p.parent?.kids?.drop(p.index)?.none { it.tag == p.tag } ?: true
            "nth-of-type" -> nth(arg, generateSequence(p.prev) { it.prev }.count { it.tag == p.tag } + 1)
            "empty" -> p.kids.isEmpty() && !p.text
            "root" -> n.tag == "html"
            "scope" -> scope == null || n === scope
            "where" -> true
            "disabled" -> n.attrs.containsKey("disabled")
            "checked" -> n.attrs.containsKey("checked")
            "open" -> n.attrs.containsKey("open")
            else -> ps in n.states
        }) return false
        for (x in c.nots) if (matches(x, n)) return false
        for (x in c.has) if (!hasMatch(x, n)) return false
        return true
    }
    private val selCache = java.util.concurrent.ConcurrentHashMap<String, List<Sel>>()
    /** document.querySelector's test: does this element match the selector (list)? */
    fun select(sel: String, n: Node): Boolean = selCache.getOrPut(sel) { splitList(sel).mapNotNull { parse(it) } }.any { matches(it, n) }

    private fun hasMatch(s: Sel, n: Node): Boolean {
        fun all(x: Node): Sequence<Node> = x.kids.asSequence().flatMap { sequenceOf(it) + all(it) }
        return all(n.place).any { matches(s, it, n.place) }
    }

    private fun matches(s: Sel, n: Node, scope: Node? = null): Boolean {
        if (s.pseudoElement != n.pseudo && !(s.pseudoElement == "" && n.pseudo == "")) return false
        if (s.pseudoElement == "" && n.pseudo != "" && n.pseudo != "placeholder") return false
        var i = s.parts.size - 1
        if (!matches(s.parts[i].second, n, scope)) return false
        var cur: Node = n.place
        while (i > 0) {
            val comb = s.parts[i].first; i--
            val want = s.parts[i].second
            when (comb) {
                '>' -> { cur = cur.parent ?: return false; if (!matches(want, cur, scope)) return false }
                '+' -> { cur = cur.prev ?: return false; if (!matches(want, cur, scope)) return false }
                '~' -> { var x = cur.prev; while (x != null && !matches(want, x, scope)) x = x.prev; cur = x ?: return false }
                else -> { var x = cur.parent; while (x != null && !matches(want, x, scope)) x = x.parent; cur = x ?: return false }
            }
        }
        return true
    }

    private val fits = java.util.concurrent.ConcurrentHashMap<Pair<String, Screen>, Boolean>()
    /** whether a media query holds on this screen (asked for every rule on every element: kept) */
    private fun mediaFits(m: String, sc: Screen): Boolean {
        if (m.isEmpty() || m == "ua") return true
        val k = m to sc
        fits[k]?.let { return it }
        if (fits.size > 2000) fits.clear()
        return mediaFits0(m, sc).also { fits[k] = it }
    }
    private fun mediaFits0(m: String, sc: Screen): Boolean {
        return m.split(" and ").all { q ->
            val r = Regex("\\(([-a-z]+)\\s*:\\s*([^)]+)\\)").find(q) ?: return@all false
            val v = r.groupValues[2].trim().removeSuffix("px").toFloatOrNull()
            when (r.groupValues[1]) {
                "max-width" -> v != null && sc.width <= v
                "min-width" -> v != null && sc.width >= v
                "max-height" -> v != null && sc.height <= v
                "min-height" -> v != null && sc.height >= v
                "prefers-reduced-motion" -> sc.reducedMotion == (r.groupValues[2].trim() == "reduce")
                "hover" -> r.groupValues[2].trim() == "none"
                "pointer" -> r.groupValues[2].trim() == "coarse"
                else -> false
            }
        }
    }

    private val inherited = setOf("color", "font-size", "font-weight", "font-family", "line-height", "letter-spacing", "font-stretch", "text-align", "white-space", "font-variant-numeric", "color-scheme", "accent-color", "visibility", "cursor", "text-transform", "word-break", "overflow-wrap", "font-style", "list-style-type", "list-style-position", "pointer-events")

    /** Shorthands written out as the longhands they stand for (the cascade works on longhands, like the browser). */
    fun expand(k: String, v: String): List<Pair<String, String>> {
        fun four(prefix: String, suffix: String = ""): List<Pair<String, String>> {
            val p = CssValue.words(v); if (p.isEmpty()) return listOf(k to v)
            val t = p[0]; val r = p.getOrElse(1) { t }; val b = p.getOrElse(2) { t }; val l = p.getOrElse(3) { r }
            return listOf("$prefix-top$suffix" to t, "$prefix-right$suffix" to r, "$prefix-bottom$suffix" to b, "$prefix-left$suffix" to l)
        }
        return when (k) {
            "padding", "margin" -> if (v in setOf("inherit", "initial", "unset")) listOf("$k-top", "$k-right", "$k-bottom", "$k-left").map { it to v } else four(k)
            "inset" -> CssValue.words(v).let { p -> val t = p[0]; val r = p.getOrElse(1) { t }; val b = p.getOrElse(2) { t }; val l = p.getOrElse(3) { r }; listOf("top" to t, "right" to r, "bottom" to b, "left" to l) }
            "border", "border-top", "border-right", "border-bottom", "border-left" -> {
                val sides = if (k == "border") listOf("top", "right", "bottom", "left") else listOf(k.removePrefix("border-"))
                val (w, st, c) = borderParts(v)
                sides.flatMap { sd -> listOf("border-$sd-width" to w, "border-$sd-style" to st, "border-$sd-color" to c) }
            }
            "border-width", "border-style", "border-color" -> { val prop = k.removePrefix("border-"); four("border").map { (kk, vv) -> kk + "-" + prop to vv } }
            "background" -> {
                if (v in setOf("inherit", "initial", "unset")) listOf("background-image" to v, "background-color" to v)
                else {
                    val layers = CssValue.splitTop(v); val imgs = mutableListOf<String>(); val sizes = mutableListOf<String>(); var color = "transparent"
                    layers.forEachIndexed { i, l -> val t = l.trim()
                        if (t.contains("gradient(") || t.startsWith("url(")) {
                            // a gradient layer can carry position/size words after it; the colour can only sit in the last layer
                            val g = Regex("^((?:repeating-)?(?:linear|radial|conic)-gradient\\(.*\\)|url\\([^)]*\\))(.*)$").find(t)
                            imgs += g?.groupValues?.get(1) ?: t
                            sizes += g?.groupValues?.get(2)?.let { rest -> if (rest.contains("/")) CssValue.words(rest.substringAfter("/").trim()).take(2).joinToString(" ") else null } ?: "auto"
                            if (i == layers.size - 1) g?.groupValues?.get(2)?.trim()?.let { rest -> CssValue.words(rest).lastOrNull { w -> CssValue.color(w) != null || w.startsWith("color-mix(") }?.let { color = it } }
                        } else if (i == layers.size - 1) { CssValue.words(t).lastOrNull { w -> w != "none" && !w.contains("/") && Style.len(w, 16f, 0f) == null && w !in setOf("center", "top", "bottom", "left", "right", "no-repeat", "repeat", "cover", "contain", "fixed", "scroll") }?.let { color = it } }
                    }
                    listOf("background-image" to (if (imgs.isEmpty()) "none" else imgs.joinToString(", ")), "background-color" to color, "background-size" to (if (sizes.isEmpty()) "auto" else sizes.joinToString(", ")))
                }
            }
            "gap" -> CssValue.words(v).let { p -> listOf("row-gap" to p[0], "column-gap" to p.getOrElse(1) { p[0] }) }
            "flex" -> {
                // flex: grow shrink basis, so a later flex-basis (a phone rule) can change only the basis
                val p = CssValue.words(v); fun num(x: String?) = x?.toFloatOrNull() != null
                val (g, sh, b) = when {
                    v == "none" -> Triple("0", "0", "auto"); v == "auto" -> Triple("1", "1", "auto"); v == "initial" -> Triple("0", "1", "auto")
                    v in setOf("inherit", "unset") -> Triple(v, v, v)
                    p.size == 1 && num(p[0]) -> Triple(p[0], "1", "0%"); p.size == 1 -> Triple("1", "1", p[0])
                    p.size == 2 && num(p[1]) -> Triple(p[0], p[1], "0%"); p.size == 2 -> Triple(p[0], "1", p[1])
                    else -> Triple(p[0], p[1], p[2])
                }
                listOf("flex" to v, "flex-grow" to g, "flex-shrink" to sh, "flex-basis" to b)
            }
            "place-items" -> CssValue.words(v).let { p -> listOf("align-items" to p[0], "justify-items" to p.getOrElse(1) { p[0] }) }
            "font" -> {
                if (v in setOf("inherit", "initial", "unset")) listOf("font-family", "font-size", "font-weight", "line-height", "font-style", "font-stretch").map { it to v }
                else {
                    // [style] [weight] size[/line-height] family
                    val m = Regex("^(.*?)\\s*(\\d*\\.?\\d+(?:px|em|rem|%))(?:\\s*/\\s*(\\S+))?\\s+(.+)$").find(v)
                    if (m == null) listOf(k to v) else {
                        val pre = m.groupValues[1].split(" ").filter { it.isNotBlank() }
                        val weight = pre.firstOrNull { it.toIntOrNull() != null || it == "bold" } ?: "normal"
                        listOf("font-size" to m.groupValues[2], "line-height" to m.groupValues[3].ifEmpty { "normal" }, "font-family" to m.groupValues[4], "font-weight" to weight, "font-style" to (if ("italic" in pre) "italic" else "normal"))
                    }
                }
            }
            else -> listOf(k to v)
        }
    }

    private val STYLES = setOf("none", "hidden", "solid", "dashed", "dotted", "double", "groove", "ridge", "inset", "outset")
    /** "1px solid #333" -> width, style, colour (what's missing takes the initial value). */
    fun borderParts(v: String): Triple<String, String, String> {
        if (v in setOf("inherit", "initial", "unset")) return Triple(v, v, v)
        var w = "medium"; var st = "none"; var c = "currentcolor"
        for (p in CssValue.words(v)) when {
            p in STYLES -> st = p
            p == "0" || p == "thin" || p == "medium" || p == "thick" || Style.len(p, 16f, 0f) != null -> w = p
            else -> c = p
        }
        return Triple(w, st, c)
    }

    private const val BAD = "\u0000invalid"
    /** All the values for an element, with var(--x) filled in and inherited values from its parents. */
    fun of(n: Node, sc: Screen): Style = of(n, sc, n.parent?.let { of(it, sc) })

    /** A ::before or ::after box exists only when a rule for it gives it content: most elements have none, and this says so quickly. */
    fun mayHaveContent(n: Node, sc: Screen): Boolean = candidates(n).any { p -> p.sel.pseudoElement == n.pseudo && p.props.any { it.first == "content" } && mediaFits(p.media, sc) && matches(p.sel, n) }

    /** The same, with the parent's values already worked out (screens style a whole tree at once). */
    /** Elements with the same rules, the same style="" and the same parent values get the same values: worked out once and kept
     *  (a window opening, a page coming back: its boxes are found here instead of being worked out again). */
    private val known = java.util.concurrent.ConcurrentHashMap<Long, Style>()
    private fun mixL(h: Long, x: Long): Long { var z = (h xor x) * -0x61c8864680b583ebL; z = z xor (z ushr 29); return z * -0x4b47d5b1b3b3c0d5L }
    private fun strL(h: Long, v: String): Long { var z = mixL(h, v.length.toLong() + 11); for (c in v) z = z * 1099511628211L xor c.code.toLong(); return mixL(z, 13L) }

    fun of(n: Node, sc: Screen, parentStyle: Style?, inline: Map<String, String> = emptyMap()): Style {
        val hit = ArrayList<Parsed>()
        for (p in candidates(n)) if (mediaFits(p.media, sc) && matches(p.sel, n)) hit += p
        var sig = mixL(parentStyle?.sig ?: 1L, sc.hashCode().toLong())
        for (p in hit) sig = mixL(sig, p.order.toLong() + 1)
        for ((k, v) in inline) sig = strL(strL(sig, k), v)
        sig = mixL(sig, hit.size.toLong() * 31 + inline.size)
        known[sig]?.let { return it }
        return work(hit, sc, parentStyle, inline).also { it.sig = sig; if (known.size > 20000) known.clear(); known[sig] = it }
    }
    private fun work(hit: List<Parsed>, sc: Screen, parentStyle: Style?, inline: Map<String, String>): Style {
        val own = HashMap<String, Pair<Long, String>>()   // prop -> (weight, value)
        for (p in hit) {
            for ((k0, v0) in p.props) {
                val imp = v0.endsWith("!important"); val v1 = v0.removeSuffix("!important").trim()
                val w = (if (imp) 1L shl 42 else 0L) + (if (p.media == "ua") 0L else 1L shl 40) + p.sel.spec.toLong() * 100000L + p.order
                for ((k, v) in expand(k0, v1)) { val prev = own[k]; if (prev == null || prev.first <= w) own[k] = w to v }
            }
        }
        // a style="" value beats every rule except an !important one (as in the browser)
        for ((k0, v0) in inline) for ((k, v) in expand(k0, v0)) { val prev = own[k]; if (prev == null || prev.first < (1L shl 42)) own[k] = ((1L shl 42) - 1) to v }
        val vals = HashMap<String, String>()
        if (parentStyle != null) for ((k, v) in parentStyle.values) if (k.startsWith("--") || k in inherited) vals[k] = v
        for ((k, v) in own) vals[k] = v.second
        // fill var(--x, fallback)
        fun resolve(v: String, depth: Int = 0): String {
            if (depth > 8 || !v.contains("var(")) return v
            val r = Regex("var\\(\\s*(--[-a-zA-Z0-9]+)\\s*(?:,\\s*([^()]*(?:\\([^()]*\\))?[^()]*))?\\)")
            var bad = false
            val once = r.replace(v) { m -> vals[m.groupValues[1]] ?: m.groups[2]?.value?.trim() ?: run { bad = true; "" } }
            return if (bad) BAD else resolve(once, depth + 1)
        }
        val out = HashMap<String, String>()
        // a var() with nothing behind it and no fallback makes the whole value invalid: the property acts as unset (like Chrome)
        for ((k, v) in vals) { val r = resolve(v); if (r.contains(BAD)) { if (!k.startsWith("--")) out[k] = "unset" } else out[k] = r }
        // inherit / initial / unset
        for (k in out.keys.toList()) when (out[k]) {
            "inherit" -> { val pv = parentStyle?.values?.get(k); if (pv != null) out[k] = pv else out.remove(k) }
            "initial" -> out.remove(k)
            "unset" -> { val pv = parentStyle?.values?.get(k); if (k in inherited && pv != null) out[k] = pv else out.remove(k) }
        }
        // computed values: font sizes and line heights with units become px here, so children inherit the number
        val pfs = parentStyle?.fontSize() ?: 16f
        out["font-size"]?.let { v -> (when (v) { "smaller" -> pfs / 1.2f; "larger" -> pfs * 1.2f; else -> Style.len(v, pfs, pfs) })?.let { out["font-size"] = "${it}px" } }
        out["line-height"]?.let { v -> if (v != "normal" && v.toFloatOrNull() == null) { val fs = Style.len(out["font-size"], pfs, pfs) ?: pfs; Style.len(v, fs, fs)?.let { out["line-height"] = "${it}px" } } }
        out["letter-spacing"]?.let { v -> if (v.contains("em")) { val fs = Style.len(out["font-size"], pfs, pfs) ?: pfs; Style.len(v, fs, fs)?.let { out["letter-spacing"] = "${it}px" } } }
        return Style(out, parentStyle)
    }
}

/** An element's values, read as Android numbers (px values are dp). */
class Style(val values: Map<String, String>, val parent: Style?) {
    /** what its values were worked out from (Css.of): equal for equal styles, so a child's values can be found again */
    @JvmField var sig: Long = next.incrementAndGet() * -0x61c8864680b583ebL
    operator fun get(k: String) = values[k]
    fun has(k: String) = values.containsKey(k)

    private var fs = Float.NaN
    /** worked out once per element (it is asked for again and again while laying out; each answer climbs the parents) */
    fun fontSize(): Float { if (fs.isNaN()) fs = len(values["font-size"], parent?.fontSize() ?: 16f, 16f) ?: 16f; return fs }
    fun px(k: String, base: Float = 0f): Float? = len(values[k], fontSize(), base)
    fun color(k: String = "color"): Int? = values[k]?.let { CssValue.color(it) }

    /** "12px 20px" style boxes: top, right, bottom, left. */
    fun box(k: String): FloatArray {
        if (values[k] == null) return floatArrayOf(side("$k-top"), side("$k-right"), side("$k-bottom"), side("$k-left"))
        val parts = CssValue.words(values[k]!!).map { len(it, fontSize(), 0f) ?: 0f }
        return when (parts.size) { 1 -> floatArrayOf(parts[0], parts[0], parts[0], parts[0]); 2 -> floatArrayOf(parts[0], parts[1], parts[0], parts[1])
            3 -> floatArrayOf(parts[0], parts[1], parts[2], parts[1]); else -> floatArrayOf(parts[0], parts[1], parts[2], parts[3]) }
    }
    private fun side(k: String) = values[k]?.let { len(it, fontSize(), 0f) } ?: 0f
    fun padding(): FloatArray {
        val b = box("padding")
        values["padding-top"]?.let { b[0] = len(it, fontSize(), 0f) ?: b[0] }; values["padding-right"]?.let { b[1] = len(it, fontSize(), 0f) ?: b[1] }
        values["padding-bottom"]?.let { b[2] = len(it, fontSize(), 0f) ?: b[2] }; values["padding-left"]?.let { b[3] = len(it, fontSize(), 0f) ?: b[3] }
        return b
    }
    fun lineHeight(): Float {
        val v = values["line-height"] ?: return fontSize() * Fonts.normal(this)
        if (v == "normal") return fontSize() * Fonts.normal(this)
        v.toFloatOrNull()?.let { return it * fontSize() }
        return len(v, fontSize(), fontSize()) ?: fontSize() * 1.2f
    }
    fun weight(): Int = values["font-weight"]?.let { when (it) {
        "bold" -> 700; "normal" -> 400
        "bolder" -> parent?.weight()?.let { p -> if (p < 350) 400 else if (p < 550) 700 else 900 }
        "lighter" -> parent?.weight()?.let { p -> if (p < 550) 100 else if (p < 750) 400 else 700 }
        else -> it.toIntOrNull() } } ?: 400
    fun letterSpacing(): Float = values["letter-spacing"]?.let { if (it == "normal") 0f else len(it, fontSize(), 0f) } ?: 0f
    fun display(): Boolean = values["font-family"]?.contains("hubot", true) == true

    companion object {
        private val next = java.util.concurrent.atomic.AtomicLong()
        /** The screen lengths are measured against (vw, vh, the system bars for env(safe-area-inset-*)). */
        var screen = Screen(390f, 844f)
        private data class Key(val v: String, val em: Float, val pct: Float, val sc: Screen)
        private val lens = java.util.concurrent.ConcurrentHashMap<Key, Float>()
        /** A CSS length: px, em, rem, %, vw, vh, calc(), min(), max(), clamp(), env(). null when it isn't one. */
        fun len(v0: String?, em: Float, pct: Float): Float? {
            val v = v0?.trim() ?: return null
            if (v.isEmpty() || v == "auto" || v == "none") return null
            // the common cases straight away: 12px, 0, 1.5 (no parsing, no exceptions)
            if (v.endsWith("px")) v.substring(0, v.length - 2).toFloatOrNull()?.let { return it }
            v.toFloatOrNull()?.let { return it }
            val c0 = v[0]
            if (!(c0.isDigit() || c0 == '.' || c0 == '-' || c0 == '+' || c0 == '(' || v.startsWith("calc(") || v.startsWith("min(") || v.startsWith("max(") || v.startsWith("clamp(") || v.startsWith("env("))) return null   // a word: normal, inherit, bold...
            val sc = screen; val key = Key(v, em, pct, sc)
            lens[key]?.let { return if (it.isNaN()) null else it }
            val r = runCatching { LenParser(v, em, pct, sc).parse() }.getOrNull()
            if (lens.size > 4000) lens.clear()
            lens[key] = r ?: Float.NaN
            return r
        }
    }
}

/** CSS values: colours, gradients, shadows. */
object CssValue {
    private val colors = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** a colour value, worked out once per text (NO_COLOR: not a colour) */
    fun color(v0: String): Int? {
        colors[v0]?.let { return if (it == NO_COLOR) null else it }
        val r = color0(v0)
        if (!v0.contains("var(")) { if (colors.size > 4000) colors.clear(); colors[v0] = r ?: NO_COLOR }
        return r
    }
    private const val NO_COLOR = 0x00010203
    private fun color0(v0: String): Int? {
        var v = v0.trim().lowercase()
        // a number worked out inside a colour, e.g. rgba(143,227,106,calc(.12 + 0 * .3))
        while (v.startsWith("rgb") && v.contains("calc(")) {
            val a = v.indexOf("calc("); var d = 0; var e = a + 4
            while (e < v.length) { if (v[e] == '(') d++ else if (v[e] == ')') { d--; if (d == 0) break }; e++ }
            val n = runCatching { LenParser(v.substring(a, e + 1), 16f, 0f, Screen(0f, 0f)).parse() }.getOrNull() ?: return null
            v = v.substring(0, a) + n.toString() + v.substring(e + 1)
        }
        when (v) { "transparent", "none" -> return 0; "white", "#fff" -> return 0xffffffff.toInt(); "black", "#000" -> return 0xff000000.toInt() }
        if (v.startsWith("#")) {
            val h = v.substring(1)
            val full = when (h.length) { 3 -> h.map { "$it$it" }.joinToString(""); 4 -> h.map { "$it$it" }.joinToString(""); else -> h }
            return when (full.length) {
                6 -> (0xff000000 or full.toLong(16)).toInt()
                8 -> { val n = full.toLong(16); (((n and 0xff) shl 24) or (n shr 8)).toInt() }
                else -> null
            }
        }
        Regex("^rgba?\\(([^)]*)\\)$").find(v)?.let { m ->
            val p = m.groupValues[1].split(Regex("[,/\\s]+")).filter { it.isNotBlank() }
            if (p.size < 3) return null
            val r = p[0].toFloat().toInt(); val g = p[1].toFloat().toInt(); val b = p[2].toFloat().toInt()
            val a = p.getOrNull(3)?.let { if (it.endsWith("%")) it.removeSuffix("%").toFloat() / 100f else it.toFloat() } ?: 1f
            return (Math.round(a * 255) shl 24) or (r shl 16) or (g shl 8) or b
        }
        return null
    }

    /** Splits on commas that are not inside brackets. */
    /** Splits at spaces outside brackets: "calc(1px + 2px) 4px" -> two parts. */
    fun words(v: String): List<String> {
        val out = mutableListOf<String>(); var depth = 0; val b = StringBuilder()
        for (ch in v.trim()) { if (ch == '(') depth++; if (ch == ')') depth--; if (ch == ' ' && depth == 0) { if (b.isNotEmpty()) out += b.toString(); b.clear() } else b.append(ch) }
        if (b.isNotEmpty()) out += b.toString(); return out
    }
    fun splitTop(v: String): List<String> {
        val out = mutableListOf<String>(); var depth = 0; var start = 0
        v.forEachIndexed { i, ch -> when (ch) { '(' -> depth++; ')' -> depth--; ',' -> if (depth == 0) { out += v.substring(start, i).trim(); start = i + 1 } } }
        out += v.substring(start).trim(); return out
    }

    data class Shadow(val x: Float, val y: Float, val blur: Float, val spread: Float, val color: Int, val inset: Boolean)
    fun shadows(v: String?): List<Shadow> {
        if (v == null || v == "none") return emptyList()
        return splitTop(v).mapNotNull { s ->
            val col = Regex("(rgba?\\([^)]*\\)|#[0-9a-fA-F]{3,8})").find(s)
            val c = col?.let { color(it.value) } ?: 0x55000000
            val rest = (if (col != null) s.removeRange(col.range) else s).replace("inset", "").trim().split(Regex("\\s+")).mapNotNull { Style.len(it, 16f, 0f) }
            if (rest.size < 2) null else Shadow(rest[0], rest[1], rest.getOrElse(2) { 0f }, rest.getOrElse(3) { 0f }, c, s.contains("inset"))
        }
    }
}
