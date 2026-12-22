// The app's call bars: the app draws the call's top bar and controls itself, as native Android views, in exactly the
// places and looks of the website's own bars. This reads what the website's bars show right now (positions, colours,
// words, icons, badges) so the app can draw the same, and passes the app's taps back to the matching button.
// While a menu, panel or window is open over them, the website's own bars show instead.
(function () {
  if (window.__olexMirror) return
  var css = document.createElement('style')
  css.textContent = 'html.olex-bars .mt-in-room>.mt-top,html.olex-bars .mt-in-room>.mt-bar{visibility:hidden}'
  document.documentElement.appendChild(css)
  var els = []
  function rgba(s) {
    if (!s) return 0
    var m = s.match(/color\(srgb ([\d.]+) ([\d.]+) ([\d.]+)(?: \/ ([\d.]+))?\)/)
    var r, g, b, a
    if (m) { r = +m[1] * 255; g = +m[2] * 255; b = +m[3] * 255; a = m[4] == null ? 1 : +m[4] }
    else { m = s.match(/rgba?\(([\d.]+),\s*([\d.]+),\s*([\d.]+)(?:,\s*([\d.]+))?\)/); if (!m) return 0; r = +m[1]; g = +m[2]; b = +m[3]; a = m[4] == null ? 1 : +m[4] }
    return ((Math.round(a * 255) & 255) * 16777216) + (Math.round(r) << 16) + (Math.round(g) << 8) + Math.round(b)
  }
  function px(v) { return parseFloat(v) || 0 }
  function ring(sh) {                                                   // an inset ring drawn with box-shadow (0 0 0 Npx inset)
    var m = sh && sh.match(/(rgba?\([^)]*\)|color\([^)]*\)) 0px 0px 0px ([\d.]+)px inset/)
    return m ? [px(m[2]), rgba(m[1])] : null
  }
  function glow(sh) {                                                   // an outer glow (x y blur [spread] colour)
    var m = sh && sh.match(/(rgba?\([^)]*\)|color\([^)]*\)) (-?[\d.]+)px (-?[\d.]+)px ([\d.]+)px/)
    return m && !/inset/.test(sh) && px(m[4]) > 0 ? [rgba(m[1]), px(m[3]), px(m[4])] : null
  }
  function shown(el) {
    for (var e = el; e && e !== document.body; e = e.parentElement) {
      var c = getComputedStyle(e)
      if (c.display === 'none' || c.opacity === '0') return false
      if (c.clip && c.clip !== 'auto' && /rect\(0/.test(c.clip)) return false
    }
    return true
  }
  function opacity(el) { var o = 1; for (var e = el; e && e !== document.body; e = e.parentElement) o *= +getComputedStyle(e).opacity; return o }
  function svgOf(el, c) {
    var parts = []
    el.querySelectorAll('path,circle,rect,line,polyline,polygon,ellipse').forEach(function (s) {
      var a = {}; for (var i = 0; i < s.attributes.length; i++) a[s.attributes[i].name] = s.attributes[i].value
      var sc = getComputedStyle(s)
      parts.push({ t: s.tagName.toLowerCase(), a: a, f: sc.fill === 'none' ? 0 : rgba(sc.fill), s: sc.stroke === 'none' ? 0 : rgba(sc.stroke), w: px(sc.strokeWidth), cap: sc.strokeLinecap, join: sc.strokeLinejoin })
    })
    var vb = (el.getAttribute('viewBox') || '0 0 24 24').split(/[\s,]+/).map(Number)
    return { vb: vb, p: parts }
  }
  function read(root, out) {
    var all = [root].concat([].slice.call(root.querySelectorAll('*')))
    all.forEach(function (el) {
      if (el.closest('.mt-pop')) return
      if (el.parentElement && el.parentElement.closest('svg')) return
      var r = el.getBoundingClientRect()
      if (r.width < 2 || r.height < 2 || !shown(el)) return
      var c = getComputedStyle(el), it = { x: r.left, y: r.top, w: r.width, h: r.height, o: opacity(el) }
      var cl = [-1e4, -1e4, 1e4, 1e4]                                     // what the website hides of it (overflow: hidden)
      for (var e = el; e && e !== document.body; e = e.parentElement) {
        var ec = getComputedStyle(e); if (ec.overflowX === 'visible' && ec.overflowY === 'visible') continue
        var er = e.getBoundingClientRect(); cl = [Math.max(cl[0], er.left), Math.max(cl[1], er.top), Math.min(cl[2], er.right), Math.min(cl[3], er.bottom)]
      }
      if (cl[0] > -1e4 || cl[2] < 1e4) it.cl = cl
      var bg = rgba(c.backgroundColor); if (bg >>> 24) it.bg = bg
      var rad = [px(c.borderTopLeftRadius), px(c.borderTopRightRadius), px(c.borderBottomRightRadius), px(c.borderBottomLeftRadius)].map(function (v, i) { return /%/.test([c.borderTopLeftRadius, c.borderTopRightRadius, c.borderBottomRightRadius, c.borderBottomLeftRadius][i]) ? Math.min(r.width, r.height) * v / 100 : v })
      if (rad.some(function (v) { return v > 0 })) it.r = rad
      if (px(c.borderTopWidth) > 0 && (rgba(c.borderTopColor) >>> 24)) { it.bw = px(c.borderTopWidth); it.bc = rgba(c.borderTopColor) }
      var rg = ring(c.boxShadow); if (rg) it.ring = rg
      var gl = glow(c.boxShadow); if (gl) it.glow = gl
      if (el.tagName === 'svg') { it.svg = svgOf(el, c); it.col = rgba(c.color) }
      else if (el.tagName === 'IMG') it.img = el.getAttribute('src') || ''
      var texts = []
      el.childNodes.forEach(function (n) {
        if (n.nodeType !== 3 || !n.textContent.trim()) return
        var rg2 = document.createRange(); rg2.selectNodeContents(n)
        var rs = rg2.getClientRects()
        for (var i = 0; i < rs.length; i++) if (rs[i].width > 1) { texts.push({ s: n.textContent.trim(), x: rs[i].left, y: rs[i].top, h: rs[i].height }); break }
      })
      if (texts.length) { it.tx = texts; it.fs = px(c.fontSize); it.fw = +c.fontWeight || 400; it.ff = /hubot/i.test(c.fontFamily) ? 'hubot' : 'mona'; it.fc = rgba(c.color); it.fst = c.fontStretch; it.num = /tabular/.test(c.fontVariantNumeric); if (c.textOverflow === 'ellipsis' && c.overflowX !== 'visible') it.ell = r.right - px(c.paddingRight) }
      var b = el.closest('button,a,[role=button],[role=link]')
      if (b && root.contains(b)) { var k = els.indexOf(b); if (k < 0) { els.push(b); k = els.length - 1 } it.tap = k }
      out.push(it)
    })
  }
  // the app asks this a few times a second while in a call; it answers what to draw (or that the website's bars show)
  window.__olexMirror = function () {
    var room = document.querySelector('.mt-in-room'), html = document.documentElement
    if (!room) { html.classList.remove('olex-bars'); return '{"on":false}' }
    var top = room.querySelector(':scope>.mt-top'), bar = room.querySelector(':scope>.mt-bar')
    var over = !!room.querySelector('.mt-pop') || room.classList.contains('mt-panel-on')
    if (!over && bar) {                                                  // a window or its shade over the controls
      var br = bar.getBoundingClientRect(), y = br.top + br.height / 2, xs = [br.left + 20, br.left + br.width / 2, br.right - 20]
      html.classList.add('olex-bars')
      for (var i = 0; i < xs.length && !over; i++) {
        for (var e = document.elementFromPoint(xs[i], y); e && e !== room && e !== document.body; e = e.parentElement) {
          var cs = getComputedStyle(e)
          if ((cs.position === 'fixed' || cs.position === 'absolute') && (+cs.zIndex || 0) > 10) { over = true; break }
        }
      }
    }
    if (over) { html.classList.remove('olex-bars'); return '{"on":false}' }
    html.classList.add('olex-bars')
    els = []; var items = []
    if (top) read(top, items)
    if (bar) read(bar, items)
    return JSON.stringify({ on: true, dpr: window.devicePixelRatio, items: items })
  }
  window.__olexMirrorTap = function (k) { var b = els[k]; if (b && b.isConnected) b.click() }
  window.__olexMirrorOff = function () { document.documentElement.classList.remove('olex-bars') }
})()
