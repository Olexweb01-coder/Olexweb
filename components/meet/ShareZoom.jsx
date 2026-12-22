'use client'
// Zoom into a shared screen to read small text or diagrams: pinch or double-tap on phones (and in the Meet app), the
// mouse wheel or double-click on computers, drag to move around, and + / − / Fit buttons everywhere. Full screen too,
// where the device allows it. Zooming makes the picture itself bigger (not just magnified), so in big calls the server
// sends the sharp full-size picture to this viewer only while they're zoomed in; small calls always get the full size.
import { useCallback, useEffect, useRef, useState } from 'react'

const MAX = 5, STEP = 1.5
const clamp = (v, a, b) => Math.min(b, Math.max(a, v))

export function useShareZoom() {
  const box = useRef(null), z = useRef({ s: 1, x: 0, y: 0 }), [s, setS] = useState(1)
  // the picture's own size inside the box (no black bars), and where it sits: zooming makes the picture itself bigger
  const fitted = () => {
    const el = box.current, v = el && el.querySelector('video'); if (!v) return null
    const W = el.clientWidth, H = el.clientHeight, vw = v.videoWidth || W, vh = v.videoHeight || H, f = Math.min(W / vw, H / vh)
    return { el, v, W, H, cw: vw * f, ch: vh * f }
  }
  const apply = useCallback(() => {
    const m = fitted(); if (!m) return
    const { v, W, H, cw, ch } = m, k = z.current
    k.s = clamp(k.s, 1, MAX)
    const w = cw * k.s, h = ch * k.s
    if (k.s === 1 || k.x == null) { k.x = (W - w) / 2; k.y = (H - h) / 2 }
    k.x = w <= W ? (W - w) / 2 : clamp(k.x, W - w, 0); k.y = h <= H ? (H - h) / 2 : clamp(k.y, H - h, 0)
    Object.assign(v.style, k.s === 1 ? { width: '', height: '', left: '', top: '', inset: '' }
      : { inset: 'auto', width: w + 'px', height: h + 'px', left: k.x + 'px', top: k.y + 'px' })
    setS(Math.round(k.s * 10) / 10)
  }, [])
  // zoom to scale ns, keeping the point (px, py) inside the box where it is
  const zoomAt = useCallback((ns, px, py) => {
    const m = fitted(); if (!m) return
    const k = z.current, n = clamp(ns, 1, MAX)
    if (k.s === 1 || k.x == null) { k.x = (m.W - m.cw) / 2; k.y = (m.H - m.ch) / 2 }
    if (px == null) { px = m.W / 2; py = m.H / 2 }
    k.x = px - ((px - k.x) * n) / k.s; k.y = py - ((py - k.y) * n) / k.s; k.s = n
    apply()
  }, [apply])
  useEffect(() => {
    const el = box.current; if (!el) return
    const pts = new Map(); let pinch = null, lastTap = 0, moved = false, tapZoomAt = 0
    const at = (e) => { const r = el.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top] }
    const down = (e) => {
      if (e.target.closest('button')) return
      pts.set(e.pointerId, at(e)); moved = false
      try { el.setPointerCapture(e.pointerId) } catch {}
      if (pts.size === 2) { const [a, b] = [...pts.values()]; pinch = { d: Math.hypot(a[0] - b[0], a[1] - b[1]) || 1, s: z.current.s } }
    }
    const move = (e) => {
      if (!pts.has(e.pointerId)) return
      const p = at(e), was = pts.get(e.pointerId); pts.set(e.pointerId, p)
      if (pts.size >= 2 && pinch) {
        const [a, b] = [...pts.values()], d = Math.hypot(a[0] - b[0], a[1] - b[1]) || 1
        zoomAt(pinch.s * (d / pinch.d), (a[0] + b[0]) / 2, (a[1] + b[1]) / 2); moved = true; return
      }
      if (z.current.s > 1) { const dx = p[0] - was[0], dy = p[1] - was[1]; if (Math.abs(dx) + Math.abs(dy) > 1) moved = true; z.current.x += dx; z.current.y += dy; apply() }
    }
    const up = (e) => {
      if (!pts.has(e.pointerId)) return
      const p = pts.get(e.pointerId); pts.delete(e.pointerId); if (pts.size < 2) pinch = null
      if (e.pointerType !== 'mouse' && !moved && pts.size === 0) {        // double-tap: zoom in there, or back to fit
        const now = Date.now()
        if (now - lastTap < 320) { lastTap = 0; tapZoomAt = now; zoomAt(z.current.s > 1 ? 1 : 2.5, p[0], p[1]) } else lastTap = now
      }
    }
    const dbl = (e) => { if (Date.now() - tapZoomAt < 600) return; const [x, y] = at(e); zoomAt(z.current.s > 1 ? 1 : 2.5, x, y) }
    const wheel = (e) => { e.preventDefault(); const [x, y] = at(e); zoomAt(z.current.s * Math.exp(-e.deltaY * (e.ctrlKey ? 0.01 : 0.002)), x, y) }
    const fit = () => apply()
    el.addEventListener('pointerdown', down); el.addEventListener('pointermove', move); el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up)
    el.addEventListener('dblclick', dbl); el.addEventListener('wheel', wheel, { passive: false })
    const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(fit) : null; if (ro) ro.observe(el)
    return () => {
      el.removeEventListener('pointerdown', down); el.removeEventListener('pointermove', move); el.removeEventListener('pointerup', up); el.removeEventListener('pointercancel', up)
      el.removeEventListener('dblclick', dbl); el.removeEventListener('wheel', wheel); if (ro) ro.disconnect()
    }
  }, [apply, zoomAt])
  return { box, s, zoomAt }
}

const canFull = () => typeof document !== 'undefined' && !!(document.fullscreenEnabled || document.webkitFullscreenEnabled)
export function ZoomBar({ zoom }) {
  const { box, s, zoomAt } = zoom
  const [full, setFull] = useState(false), [hint, setHint] = useState(false)
  useEffect(() => {
    const f = () => setFull(!!(document.fullscreenElement || document.webkitFullscreenElement)); document.addEventListener('fullscreenchange', f); document.addEventListener('webkitfullscreenchange', f)
    let seen = false; try { seen = localStorage.getItem('meet-zoom-hint') === '1' } catch {}
    let t = null; if (!seen) { setHint(true); t = setTimeout(() => { setHint(false); try { localStorage.setItem('meet-zoom-hint', '1') } catch {} }, 6000) }
    return () => { document.removeEventListener('fullscreenchange', f); document.removeEventListener('webkitfullscreenchange', f); clearTimeout(t) }
  }, [])
  const toggleFull = () => {
    const el = box.current; if (!el) return
    if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document)
    else (el.requestFullscreen || el.webkitRequestFullscreen).call(el).catch?.(() => {})
  }
  return (<>
    {hint && s === 1 ? <span className="mt-zhint">Pinch, double-tap or scroll to zoom</span> : null}
    <div className="mt-zbar" role="group" aria-label="Zoom the shared screen">
      <button type="button" onClick={() => zoomAt(s / STEP)} disabled={s <= 1} aria-label="Zoom out">−</button>
      <button type="button" onClick={() => zoomAt(1)} disabled={s <= 1} className="mt-zfit" aria-label="Fit the whole screen">{s > 1 ? `${s}×` : 'Fit'}</button>
      <button type="button" onClick={() => zoomAt(s * STEP)} disabled={s >= MAX} aria-label="Zoom in">+</button>
      {canFull() ? <button type="button" onClick={toggleFull} aria-label={full ? 'Exit full screen' : 'Full screen'}>{full ? '⤡' : '⤢'}</button> : null}
    </div>
  </>)
}
