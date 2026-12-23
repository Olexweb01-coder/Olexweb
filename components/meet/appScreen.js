// Screen sharing from phones. Phone browsers can't share a screen at all; the Olexweb Meet Android app can: it captures
// the screen with Android's own screen recording (after the person allows it) and hands the pictures to the call page,
// which draws them on a canvas and sends that like any shared screen. Computers use the browser's own sharing.
import { appVersion } from '@/lib/meet/appVersion'

export const browserCanShare = () => typeof navigator !== 'undefined' && !!navigator.mediaDevices && typeof navigator.mediaDevices.getDisplayMedia === 'function'
export const appCanShare = () => { try { return !!(window.OlexApp && typeof window.OlexApp.startScreen === 'function') } catch { return false } }
export const canShareHere = () => browserCanShare() || appCanShare()
// what to tell someone whose device can't share
export function noShareText() {
  const inApp = typeof navigator !== 'undefined' && !!appVersion(navigator.userAgent)
  if (inApp) return 'Update the Meet app to share your screen from this phone: open meet.olexweb.com/download.'
  const ios = typeof navigator !== 'undefined' && /iPhone|iPad|iPod/.test(navigator.userAgent)
  return ios ? 'iPhones and iPads can’t share their screen from a browser. Share from a computer (Chrome, Edge, Firefox or Safari).'
    : 'Phone browsers can’t share a screen. Use the Olexweb Meet app for Android (meet.olexweb.com/download), or share from a computer.'
}

let live = null
// asks the app to start; resolves with a video track once the first picture arrives (the person may say no: rejects)
export function startAppScreen() {
  if (live) return Promise.resolve(live.track)
  return new Promise((resolve, reject) => {
    const canvas = document.createElement('canvas'); canvas.width = 1280; canvas.height = 720
    const ctx = canvas.getContext('2d'), stream = canvas.captureStream(0), track = stream.getVideoTracks()[0]
    try { track.contentHint = 'detail' } catch {}
    const img = new Image(); let first = true, busy = false, next = null, again = []
    // the video encoder may skip a picture when it's busy: the newest one is offered again shortly after, so what's on the
    // phone is never left a step behind on the others' screens
    const send = () => { try { track.requestFrame ? track.requestFrame() : stream.requestFrame && stream.requestFrame() } catch {} }
    const redo = () => { if (!busy) try { ctx.drawImage(img, 0, 0, canvas.width, canvas.height) } catch {} send() }   // (a browser only sends a canvas that was drawn on)
    const offer = () => { again.forEach(clearTimeout); send(); again = [120, 350, 800].map((ms) => setTimeout(redo, ms)) }
    const done = () => { if (!live) return; live = null; window.__olexFrame = null; again.forEach(clearTimeout); try { track.stop() } catch {} try { track.dispatchEvent(new Event('ended')) } catch {} }
    const timer = setTimeout(() => { if (first) { done(); reject(new Error('Screen sharing didn’t start.')) } }, 90_000)
    window.__olexFrame = (b64, w, h) => {
      if (!b64) { clearTimeout(timer); if (first) { const er = new Error('Screen sharing didn’t start.'); if (window.__olexScreenWhy === 'denied') er.why = 'denied'; reject(er) } window.__olexScreenWhy = null; done(); return }   // stopped on the phone, or not allowed
      if (busy) { next = [b64, w, h]; return } busy = true                  // still drawing the last one: keep only the newest
      img.onload = () => {
        busy = false
        if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h }
        ctx.drawImage(img, 0, 0, w, h)
        offer()
        if (first) { first = false; clearTimeout(timer); resolve(track) }
        if (next) { const n = next; next = null; if (window.__olexFrame) window.__olexFrame(...n) }
      }
      img.onerror = () => { busy = false; next = null }
      img.src = 'data:image/jpeg;base64,' + b64
    }
    const stop = track.stop.bind(track)
    track.stop = () => { stop(); again.forEach(clearTimeout); if (live && live.track === track) { live = null; window.__olexFrame = null; try { window.OlexApp.stopScreen() } catch {} } }
    live = { track }
    try { window.OlexApp.startScreen() } catch (e) { live = null; window.__olexFrame = null; clearTimeout(timer); reject(e) }
  })
}
