'use client'
// Partner of lib/keepAlive.js: a long job's answer arrives as "200" with its real status inside (`_status`).
// This puts the real status back, so a page that checks r.ok sees exactly what it would have seen before. Any other answer
// passes through untouched.
if (typeof window !== 'undefined' && window.fetch && !window.__olexLate) {
  window.__olexLate = true
  const orig = window.fetch.bind(window)
  window.fetch = async (...args) => {
    const r = await orig(...args)
    if (r.headers.get('x-olex-late') !== '1') return r
    const text = await r.text()
    let status = 200
    try { const j = JSON.parse(text); const s = j && Number(j._status); if (Number.isInteger(s) && s >= 200 && s <= 599 && ![204, 205, 304].includes(s)) status = s } catch {}
    const h = new Headers(r.headers); h.delete('x-olex-late'); h.set('Content-Type', 'application/json')
    return new Response(text, { status, headers: h })
  }
}
export default function LateFetch() { return null }
