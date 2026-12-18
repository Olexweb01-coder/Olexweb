// Olexweb Meet Android app: added to every page. Saving a recording or a shared file (a blob: or data: download link)
// goes to the phone's Downloads folder through the app, a piece at a time, since the in-app browser can't download them.
(function () {
  if (window.__olexAppInjected || !window.OlexApp) return
  window.__olexAppInjected = true
  async function save(href, name) {
    const blob = await (await fetch(href)).blob()
    const id = 'f' + Date.now() + Math.random().toString(36).slice(2, 6)
    if (!OlexApp.saveStart(id, name || 'Olexweb Meet file', blob.type || '')) return false
    const STEP = 768 * 1024
    for (let at = 0; at < blob.size; at += STEP) {
      const buf = new Uint8Array(await blob.slice(at, at + STEP).arrayBuffer())
      let s = ''; for (let i = 0; i < buf.length; i += 8192) s += String.fromCharCode.apply(null, buf.subarray(i, i + 8192))
      if (!OlexApp.saveChunk(id, btoa(s))) { OlexApp.saveEnd(id, false); return false }
    }
    OlexApp.saveEnd(id, true); return true
  }
  // if something on a page breaks, show it on screen (so a screenshot tells what went wrong), at most 3 lines
  var shown = 0
  function oops(msg) {
    if (shown >= 3) return; shown++
    var d = document.createElement('div')
    d.textContent = 'Olexweb Meet app note: ' + String(msg).slice(0, 300)
    d.setAttribute('style', 'position:fixed;left:8px;right:8px;bottom:' + (8 + (shown - 1) * 64) + 'px;z-index:2147483647;background:#3a1212;color:#fff;font:12px/1.4 sans-serif;padding:8px 10px;border-radius:10px;opacity:.95')
    d.onclick = function () { d.remove() }
    ;(document.body || document.documentElement).appendChild(d)
  }
  window.addEventListener('error', function (e) { oops((e.message || 'error') + (e.filename ? ' @ ' + e.filename.split('/').pop() + ':' + e.lineno : '')) })
  window.addEventListener('unhandledrejection', function (e) { var r = e.reason; oops('promise: ' + (r && (r.message || r.name) || r)) })
  document.addEventListener('click', function (e) {
    const a = e.target && e.target.closest ? e.target.closest('a[download]') : null
    if (!a || !/^(blob|data):/.test(a.href)) return
    e.preventDefault(); e.stopPropagation()
    save(a.href, a.getAttribute('download')).catch(function () {})
  }, true)
})()
