'use client'
// A gentle suggestion while sharing a screen (2026-12-17): when a free host seems to be showing slides or a PDF page by
// page, suggest Present slides (Pro), which sends each page as a sharp still picture with far less data. Screen sharing
// itself stays free and keeps going whatever they tap.
// How it notices, on this computer only (nothing is uploaded or kept, no AI): every 2 seconds a tiny 160 x 90 copy of the
// shared screen is compared with the one before. It suggests only when ALL of these hold:
//   - sharing for at least 3 minutes;
//   - at least 3 "page turns": most of the picture changed in one jump, after at least 8 seconds of stillness, and then
//     stayed still for at least 8 seconds again;
//   - each turn lands on a page not seen before (going back and forth between two pages counts once);
//   - the screen looks like a page most of the time: mostly one plain light background, with some text-like detail;
//   - little in-between movement (scrolling, video, typing, dragging windows reset the count).
// At most once per call. "Keep sharing" stays quiet for the rest of the call; "Don't suggest again" for good on this device.
import { useEffect, useRef, useState } from 'react'

const W = 160, H = 90, EVERY = 2000, MIN_SHARE = 180_000, STILL = 8_000, TURNS = 3
const NEVER = 'meet-slide-hint-off'
export const hintOff = () => { try { return localStorage.getItem(NEVER) === '1' } catch { return false } }

// one frame: grey levels, how much of it is a single plain background, and how much fine (text-like) detail it has
function look(g) {
  const hist = new Uint32Array(16); let edges = 0
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) { const i = y * W + x; hist[g[i] >> 4]++; if (x && Math.abs(g[i] - g[i - 1]) > 40) edges++ }
  let bin = 0; for (let k = 1; k < 16; k++) if (hist[k] > hist[bin]) bin = k
  const top = hist[bin] / (W * H), detail = edges / (W * H)
  return bin >= 11 && top >= 0.55 && detail >= 0.01 && detail <= 0.3       // a page: a plain light background with writing on it (dark code editors and apps don't count)
}
// how much changed between two frames, and in how many of the 16 parts of the screen (a 4 x 4 grid): a new page changes
// most parts at once; a pop-up, a menu or a notification changes only one or two
function changed(a, b) {
  const cells = new Uint16Array(16); let n = 0
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) { const i = y * W + x; if (Math.abs(a[i] - b[i]) > 24) { n++; cells[((y * 4 / H) | 0) * 4 + ((x * 4 / W) | 0)]++ } }
  const per = (W / 4) * (H / 4); let wide = 0; for (const c of cells) if (c / per > 0.02) wide++
  return { f: n / a.length, wide }
}

// the counting, on its own (tested in the sandbox with made-up screens): feed it each tiny frame; true = looks like slides
export function watcher(start) {
  const st = { prev: null, still: start, turn: 0, turns: 0, n: 0, page: 0, busy: 0, seen: [] }
  // a small 16 x 9 fingerprint of a settled page, so going back and forth between the same two pages counts once
  const print = (g) => { const p = new Float32Array(144); for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) p[((y * 9 / H) | 0) * 16 + ((x * 16 / W) | 0)] += g[y * W + x] / 100; return p }
  const isNew = (p) => { for (const q of st.seen) { let d = 0; for (let i = 0; i < 144; i++) d += Math.abs(p[i] - q[i]); if (d / 144 < 6) return false } st.seen.push(p); if (st.seen.length > 40) st.seen.shift(); return true }
  return (g, now) => {
    const page = look(g); st.n++; if (page) st.page++
    if (st.prev) {
      const { f, wide } = changed(g, st.prev)
      if (f < 0.004) { if (!st.seen.length && page && now - st.still >= STILL) isNew(print(g)); if (st.turn && now - st.turn >= STILL && page) { if (isNew(print(g))) st.turns++; st.turn = 0 } }   // still: a new page counts once it has settled
      else if (f >= 0.05 && wide >= 8 && now - st.still >= STILL) { st.turn = now; st.still = now }      // a whole-page jump after a pause
      else { st.busy++; st.turn = 0; st.still = now }                                                    // scrolling, video, typing, windows moving
    }
    st.prev = g
    return now - start >= MIN_SHARE && st.turns >= TURNS && st.page / st.n >= 0.7 && st.busy / st.n <= 0.25
  }
}

// watch the shared screen; true once it looks like slides or a document being paged through
export function useSlideHint(track, on) {
  const [hit, setHit] = useState(false)
  useEffect(() => {
    if (!on || !track || hit) return
    const v = document.createElement('video'); v.muted = true; v.playsInline = true; v.srcObject = new MediaStream([track]); v.play().catch(() => {})
    const c = document.createElement('canvas'); c.width = W; c.height = H; const ctx = c.getContext('2d', { willReadFrequently: true })
    const w = watcher(Date.now())
    const tick = () => {
      if (!v.videoWidth || document.hidden) return
      try { ctx.drawImage(v, 0, 0, W, H) } catch { return }
      const d = ctx.getImageData(0, 0, W, H).data, g = new Uint8Array(W * H)
      for (let i = 0, j = 0; i < d.length; i += 4, j++) g[j] = (d[i] * 3 + d[i + 1] * 6 + d[i + 2]) / 10
      if (w(g, Date.now())) setHit(true)
    }
    const t = setInterval(tick, EVERY)
    return () => { clearInterval(t); v.srcObject = null }
  }, [track, on, hit])
  return hit
}

export function SlideHint({ onTry, onKeep, onNever }) {
  return (<div className="sn-card" role="dialog" aria-labelledby="sn-h">
    <h3 id="sn-h">Showing slides? <b className="mt-pro">PRO</b></h3>
    <p>Present slides sends each page as a sharp picture. It looks clearer for everyone and uses far less data than sharing your screen. You can keep sharing your screen for free.</p>
    <div className="sn-row"><button type="button" className="mt-btn mt-go" onClick={onTry}>Try Present slides</button><button type="button" className="mt-btn" onClick={onKeep}>Keep sharing</button>
      <button type="button" className="mt-link" onClick={() => { try { localStorage.setItem(NEVER, '1') } catch {} onNever() }}>Don’t suggest again</button></div>
  </div>)
}
