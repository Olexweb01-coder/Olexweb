'use client'
// Presentation mode (Pro, 2026-12-17): present a PDF (or pictures) as slides, from a phone or a computer. The device turns
// each page into a picture on its own screen (pdf.js, Mozilla's PDF reader, runs here; nothing is uploaded) and shows it
// in the call's screen-share lane as a near-still picture: a frame when the slide changes and one a second, so a slide costs almost no data and looks
// sharp on weak connections. Everyone sees it the way they see a shared screen. Phones can present too (they can't
// share their screen). The presenter sees a small bar: previous, page n of N, next, stop. Arrow keys work on computers.
import { useEffect, useRef, useState } from 'react'

const W = 1280, H = 720

async function pdfPages(file) {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs')
  if (!globalThis.pdfjsWorker) globalThis.pdfjsWorker = await import('pdfjs-dist/legacy/build/pdf.worker.min.mjs')   // runs on this page: no extra file to host
  const doc = await pdfjs.getDocument({ data: new Uint8Array(await file.arrayBuffer()), isEvalSupported: false }).promise
  return { count: doc.numPages, draw: async (n, ctx) => {
    const page = await doc.getPage(n), v = page.getViewport({ scale: 1 }), s = Math.min(W / v.width, H / v.height), vp = page.getViewport({ scale: s })
    const c = document.createElement('canvas'); c.width = Math.round(vp.width); c.height = Math.round(vp.height)
    await page.render({ canvasContext: c.getContext('2d'), viewport: vp, background: '#ffffff' }).promise
    ctx.drawImage(c, Math.round((W - c.width) / 2), Math.round((H - c.height) / 2))
  }, close: () => doc.destroy() }
}
async function imagePages(files) {
  const list = [...files].filter((f) => /^image\//.test(f.type)).slice(0, 300)
  return { count: list.length, draw: async (n, ctx) => {
    const b = await createImageBitmap(list[n - 1]), s = Math.min(W / b.width, H / b.height), w = Math.round(b.width * s), h = Math.round(b.height * s)
    ctx.drawImage(b, Math.round((W - w) / 2), Math.round((H - h) / 2), w, h); b.close()
  }, close: () => {} }
}

// start presenting: returns the video track to put in the screen lane, and the controls
export async function startSlides(files) {
  const first = files[0]
  const deck = first && (first.type === 'application/pdf' || /\.pdf$/i.test(first.name)) ? await pdfPages(first) : await imagePages(files)
  if (!deck.count) throw new Error('Choose a PDF, or pictures of your slides.')
  const canvas = document.createElement('canvas'); canvas.width = W; canvas.height = H
  const ctx = canvas.getContext('2d', { willReadFrequently: true })
  const track = canvas.captureStream(0).getVideoTracks()[0]                 // frames only when asked: a still slide costs almost nothing
  const dot = () => { try { ctx.putImageData(ctx.getImageData(0, 0, 1, 1), 0, 0) } catch {} }   // the browser only sends a frame when the picture was touched
  const frame = () => { dot(); try { track.requestFrame() } catch {} }
  const beat = setInterval(frame, 1000)                                      // one a second, so people who join late see it at once
  try { track.contentHint = 'detail' } catch {}
  let page = 0, busy = Promise.resolve()
  const show = (n) => (busy = busy.then(async () => {
    n = Math.min(deck.count, Math.max(1, n)); if (n === page) return page
    ctx.fillStyle = '#000'; ctx.fillRect(0, 0, W, H)
    await deck.draw(n, ctx); page = n; frame(); setTimeout(frame, 150); return page
  }).catch(() => page))
  await show(1)
  return { track, canvas, count: deck.count, page: () => page, show, stop: () => { clearInterval(beat); try { track.stop() } catch {} deck.close() } }
}

// the presenter's bar
export function SlideBar({ deck, onStop }) {
  const [n, setN] = useState(deck.page())
  const go = async (k) => setN(await deck.show(k))
  const ref = useRef(go); ref.current = go
  useEffect(() => {
    const key = (e) => { if (e.target && /input|textarea/i.test(e.target.tagName)) return; if (e.key === 'ArrowRight' || e.key === 'PageDown' || e.key === ' ') { e.preventDefault(); ref.current(deck.page() + 1) } if (e.key === 'ArrowLeft' || e.key === 'PageUp') { e.preventDefault(); ref.current(deck.page() - 1) } }
    window.addEventListener('keydown', key); return () => window.removeEventListener('keydown', key)
  }, [deck])
  return (<div className="sl-bar" role="toolbar" aria-label="Your slides">
    <button type="button" className="mt-btn" onClick={() => go(n - 1)} disabled={n <= 1} aria-label="Previous slide">‹</button>
    <span aria-live="polite">Slide {n} of {deck.count}</span>
    <button type="button" className="mt-btn mt-go" onClick={() => go(n + 1)} disabled={n >= deck.count} aria-label="Next slide">›</button>
    <button type="button" className="mt-btn mt-ghost" onClick={onStop}>Stop</button>
  </div>)
}
