// Olexweb Wrapped player (public/recaps/wrap.js): taps, progress bars, count-ups, the site's music after one tap,
// sharing, and saving each 4:5 flyer as a picture.
(function () {
  var $ = function (id) { return document.getElementById(id) }
  var body = document.body, url = body.dataset.url || location.href, key = body.dataset.name || 'wrap'

  // ---- the story ----
  var cards = [].slice.call(document.querySelectorAll('#cards .card'))
  if (cards.length) {
    var bars = [].slice.call(document.querySelectorAll('#bars i')), DUR = 7000, cur = 0, t0 = 0, el = 0, paused = true
    var count = function (card) {
      [].forEach.call(card.querySelectorAll('[data-count]'), function (n) {
        var to = +n.dataset.count, st = performance.now()
        var f = function (now) { var p = Math.min(1, (now - st - 350) / 1100); n.textContent = Math.round(to * (p < 0 ? 0 : 1 - Math.pow(1 - p, 3))); if (p < 1) requestAnimationFrame(f) }
        requestAnimationFrame(f)
      })
    }
    var show = function (i) {
      cur = Math.max(0, Math.min(cards.length - 1, i))
      cards.forEach(function (c, k) { c.classList.remove('on'); if (k === cur) { void c.offsetWidth; c.classList.add('on') } })
      bars.forEach(function (b, k) { b.firstChild.style.width = k < cur ? '100%' : '0' })
      el = 0; t0 = performance.now(); count(cards[cur])
    }
    var setPP = function () { $('ppi').setAttribute('d', paused ? 'M7 5l12 7-12 7z' : 'M8 5v14M16 5v14'); $('pp').setAttribute('aria-label', paused ? 'Play' : 'Pause') }
    var tick = function (now) {
      if (!paused) { el = now - t0; bars[cur].firstChild.style.width = Math.min(100, el / DUR * 100) + '%'; if (el >= DUR) { if (cur < cards.length - 1) show(cur + 1); else { paused = true; setPP() } } }
      requestAnimationFrame(tick)
    }
    // music: the site's own track; if it can't play, a short beat made in the browser
    var music = { on: true, el: null, ctx: null, timer: 0, step: 0, next: 0, failed: false,
      start: function () {
        if (!this.on) return
        var src = body.dataset.music
        if (src && !this.failed) {
          if (!this.el) { this.el = new Audio(src); this.el.loop = true; this.el.volume = .85; var me = this; this.el.addEventListener('error', function () { me.failed = true; me.beat() }) }
          var p = this.el.play(); if (p && p.catch) { var me2 = this; p.catch(function () { me2.failed = true; me2.beat() }) }
          return
        }
        this.beat()
      },
      beat: function () {
        try {
          if (!this.ctx) this.ctx = new (window.AudioContext || window.webkitAudioContext)()
          this.ctx.resume(); var me = this
          if (!this.timer) { this.next = this.ctx.currentTime + .05; this.timer = setInterval(function () { me.sched() }, 50) }
        } catch (e) {}
      },
      pause: function () { if (this.el) this.el.pause(); if (this.ctx) this.ctx.suspend() },
      sched: function () { var c = this.ctx, spb = 60 / 118 / 4; while (this.next < c.currentTime + .15) { this.note(this.step, this.next); this.next += spb; this.step = (this.step + 1) % 64 } },
      note: function (s, t) {
        var c = this.ctx, b = s % 16, bar = Math.floor(s / 16), o, g
        var hz = function (m) { return 440 * Math.pow(2, (m - 69) / 12) }
        if (b % 4 === 0) { o = c.createOscillator(); g = c.createGain(); o.frequency.setValueAtTime(140, t); o.frequency.exponentialRampToValueAtTime(42, t + .18); g.gain.setValueAtTime(.55, t); g.gain.exponentialRampToValueAtTime(.001, t + .25); o.connect(g).connect(c.destination); o.start(t); o.stop(t + .26) }
        if (b % 4 === 2) { var n = c.createBufferSource(), buf = c.createBuffer(1, 2205, 44100), d = buf.getChannelData(0); for (var i = 0; i < d.length; i++) d[i] = (Math.random() * 2 - 1) * (1 - i / d.length); n.buffer = buf; var f = c.createBiquadFilter(); f.type = 'highpass'; f.frequency.value = 7000; g = c.createGain(); g.gain.value = .18; n.connect(f).connect(g).connect(c.destination); n.start(t) }
        var ch = [[57, 60, 64], [53, 57, 60], [48, 52, 55], [55, 59, 62]][bar]
        if (b === 0) ch.forEach(function (m) { var o2 = c.createOscillator(), g2 = c.createGain(); o2.type = 'triangle'; o2.frequency.value = hz(m); g2.gain.setValueAtTime(0, t); g2.gain.linearRampToValueAtTime(.05, t + .3); g2.gain.linearRampToValueAtTime(0, t + 2); o2.connect(g2).connect(c.destination); o2.start(t); o2.stop(t + 2.05) })
        var at = [0, 3, 6, 10, 12].indexOf(b)
        if (at >= 0) { o = c.createOscillator(); g = c.createGain(); o.type = 'square'; o.frequency.value = hz(ch[[0, 1, 2, 1, 0][at]] + 12); g.gain.setValueAtTime(.035, t); g.gain.exponentialRampToValueAtTime(.001, t + .2); o.connect(g).connect(c.destination); o.start(t); o.stop(t + .21) }
      } }
    var setSnd = function () { $('mx').hidden = music.on; $('w1').style.display = music.on ? '' : 'none'; $('snd').setAttribute('aria-label', music.on ? 'Sound on' : 'Sound off') }
    $('next').onclick = function () { if (cur < cards.length - 1) show(cur + 1) }
    $('prev').onclick = function () { show(cur - 1) }
    $('pp').onclick = function () { paused = !paused; if (!paused) { t0 = performance.now() - el; music.start() } else music.pause(); setPP() }
    $('snd').onclick = function () { music.on = !music.on; setSnd(); if (music.on && !paused) music.start(); else music.pause() }
    $('start').onclick = function () { $('start').hidden = true; paused = false; setPP(); setSnd(); show(0); music.start() }
    $('restart').onclick = function () { $('start').hidden = true; paused = false; setPP(); show(0); music.start() }
    document.addEventListener('keydown', function (e) { if (e.key === 'ArrowRight') $('next').click(); if (e.key === 'ArrowLeft') $('prev').click() })
    document.addEventListener('visibilitychange', function () { if (document.hidden && !paused) { paused = true; setPP(); music.pause() } })
    show(0); paused = true; setPP(); requestAnimationFrame(tick)
  }
  var share = $('share')
  if (share) share.onclick = function () {
    if (navigator.share) { navigator.share({ title: document.title, url: url }).catch(function () {}); return }
    if (navigator.clipboard) navigator.clipboard.writeText(url).then(function () { share.textContent = 'Link copied' }, function () { share.textContent = url })
  }

  // ---- flyers: each card drawn at 1080 × 1350 into a PNG, with the site's fonts and pictures inside it ----
  var cache = {}
  var asData = function (src) {
    if (cache[src]) return cache[src]
    return (cache[src] = fetch(src).then(function (r) { if (!r.ok) throw new Error('fetch'); return r.blob() }).then(function (b) {
      return new Promise(function (ok) { var fr = new FileReader(); fr.onload = function () { ok(fr.result) }; fr.readAsDataURL(b) })
    }))
  }
  var cssText = null
  var styles = function () {
    if (cssText) return cssText
    return (cssText = fetch('/recaps/wrap.css?v=1').then(function (r) { return r.text() }).then(function (css) {
      var urls = []; css.replace(/url\((\/[^)]+\.woff2)\)/g, function (m, u) { urls.push(u) })
      return Promise.all(urls.map(asData)).then(function (d) { urls.forEach(function (u, i) { css = css.split('url(' + u + ')').join('url(' + d[i] + ')') }); return css })
    }))
  }
  var render = function (i) {
    var card = document.querySelectorAll('.fly .card')[i]; if (!card) return Promise.reject(new Error('none'))
    var clone = card.cloneNode(true), imgs = [].slice.call(clone.querySelectorAll('img'))
    return Promise.all([styles()].concat(imgs.map(function (im) { return asData(im.getAttribute('src')).then(function (d) { im.setAttribute('src', d) }) }))).then(function (all) {
      var W = 1080, H = 1350
      clone.style.cssText += ';width:' + W + 'px;height:' + H + 'px;border-radius:0;aspect-ratio:auto;margin:0'
      var xml = new XMLSerializer().serializeToString(clone)
      var svg = '<svg xmlns="http://www.w3.org/2000/svg" width="' + W + '" height="' + H + '"><foreignObject width="100%" height="100%"><div xmlns="http://www.w3.org/1999/xhtml" class="fly" style="width:' + W + 'px;height:' + H + 'px;font-family:\'Mona Sans\',\'Segoe UI\',Arial,sans-serif;line-height:1.55;color:#f2efe9"><style>' + all[0].replace(/<\//g, '<\\/') + '.fly .card{font-size:' + (W / 280 * 16) + 'px}</style>' + xml + '</div></foreignObject></svg>'
      return new Promise(function (ok, bad) {
        var img = new Image()
        img.onload = function () {
          setTimeout(function () {   // fonts inside the picture need a moment
            try { var cv = document.createElement('canvas'); cv.width = W; cv.height = H; var g = cv.getContext('2d'); g.drawImage(img, 0, 0); cv.toBlob(function (b) { b ? ok(b) : bad(new Error('blob')) }, 'image/png') } catch (e) { bad(e) }
          }, 250)
        }
        img.onerror = function () { bad(new Error('img')) }
        img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg)
      })
    })
  }
  var download = function (blob, i) { var a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = 'olexweb-wrapped-' + key + '-' + (i + 1) + '.png'; document.body.appendChild(a); a.click(); setTimeout(function () { URL.revokeObjectURL(a.href); a.remove() }, 4000) }
  var fallback = function (i) {   // where a browser won't make the picture (some iPhones): show the flyer big to screenshot
    var card = document.querySelectorAll('.fly .card')[i], box = document.createElement('div'); box.className = 'shot'
    var c = card.cloneNode(true); c.style.width = 'min(92vw,540px)'; box.appendChild(c)
    var p = document.createElement('p'); p.textContent = 'Take a screenshot of this flyer. Tap anywhere to close.'; box.appendChild(p)
    box.onclick = function () { box.remove() }; document.body.appendChild(box)
  }
  ;[].forEach.call(document.querySelectorAll('.fly .save'), function (b) {
    b.onclick = function () { var i = +b.dataset.i, t = b.textContent; b.disabled = true; b.textContent = 'Making the picture…'
      render(i).then(function (bl) { download(bl, i) }, function () { fallback(i) }).then(function () { b.disabled = false; b.textContent = t }) }
  })
  var all = $('saveall')
  if (all) all.onclick = function () {
    var n = document.querySelectorAll('.fly .card').length, i = 0, t = all.textContent; all.disabled = true
    var go = function () { if (i >= n) { all.disabled = false; all.textContent = t; return } all.textContent = 'Saving ' + (i + 1) + ' of ' + n + '…'
      render(i).then(function (bl) { download(bl, i); i++; setTimeout(go, 400) }, function () { all.disabled = false; all.textContent = t; fallback(i) }) }
    go()
  }
})()
