'use client'
// The host's recording while they're out of the meeting (they tapped Leave by mistake, the call screen closed, or the
// call dropped and had to be joined again): it pauses instead of stopping and waits on this page for up to 10 minutes.
// Joining the same meeting again within that time carries on in the same file (P2PRoom takes it back); after 10 minutes
// it stops and saves, as it always did. If the page itself closed, the saved pieces are carried on instead
// (recorder.js resumable), so nothing is lost either way.
import { HOST_HOLD_MS } from './p2p/engine'

let held = null                                                     // { code, r, rec, until, timer }
export function holdRecording(code, r, rec) {
  if (held) finishHeld().catch(() => {})
  try { r.pause(); r.tracks = () => []; r.stage = null; r.syncAudio() } catch {}
  held = { code, r, rec: { ...rec, pausedAt: rec.pausedAt || Date.now() }, until: Date.now() + HOST_HOLD_MS }
  held.timer = setTimeout(() => { finishHeld().catch(() => {}) }, HOST_HOLD_MS)
  return held.until
}
export const heldFor = (code) => (held && held.code === code && Date.now() < held.until ? { until: held.until, audioOnly: !!held.rec.audioOnly } : null)
export function takeHeld(code) {
  if (!heldFor(code)) return null
  const h = held; held = null; clearTimeout(h.timer); return h
}
// stops and saves the held recording now (10 minutes passed, or the host chose to save it)
export async function finishHeld(code) {
  if (!held || (code && held.code !== code)) return null
  const h = held; held = null; clearTimeout(h.timer)
  try { return await h.r.stop() } catch { return null }
}
