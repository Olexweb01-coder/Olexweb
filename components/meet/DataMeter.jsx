'use client'
// The data meter: how much mobile data or Wi‑Fi this call has used so far, and this month on this device. Read from
// the browser's own connection counters every few seconds (everything sent and received by the call), so it matches
// what the phone's own data settings show, give or take a few percent of network packaging. Kept on this device only.
// Tap it to switch between this call and this month.
import { useEffect, useRef, useState } from 'react'

const KEY = 'olexMeetData'
const month = () => new Date().toISOString().slice(0, 7)
export const fmt = (b) => (b < 1024 ** 2 ? `${Math.max(0, Math.round(b / 1024))} KB` : b < 1024 ** 3 ? `${(b / 1024 ** 2).toFixed(b < 10 * 1024 ** 2 ? 1 : 0)} MB` : `${(b / 1024 ** 3).toFixed(2)} GB`)
function monthTotal(add = 0) {
  try {
    const s = JSON.parse(localStorage.getItem(KEY) || '{}'), m = month()
    const v = { m, b: (s.m === m ? Number(s.b) || 0 : 0) + add }
    if (add) localStorage.setItem(KEY, JSON.stringify(v))
    return v.b
  } catch { return null }
}
// bytes sent + received on one connection, from its stats report (the pair of addresses actually in use)
function pairBytes(report) {
  let sel = null, best = 0
  const pairs = new Map()
  report.forEach((s) => { if (s.type === 'transport' && s.selectedCandidatePairId) sel = s.selectedCandidatePairId; if (s.type === 'candidate-pair') pairs.set(s.id, s) })
  if (sel && pairs.has(sel)) { const p = pairs.get(sel); return (p.bytesSent || 0) + (p.bytesReceived || 0) }
  pairs.forEach((p) => { if (p.nominated || p.selected) best += (p.bytesSent || 0) + (p.bytesReceived || 0) })   // Firefox marks it this way
  return best
}
// LiveKit's call: one or two connections (sending and receiving)
async function callBytes(room) {
  const pm = room && room.engine && room.engine.pcManager
  if (!pm) return null
  let n = 0
  for (const t of [pm.publisher, pm.subscriber]) { if (!t || typeof t.getStats !== 'function') continue; const r = await t.getStats().catch(() => null); if (r) n += pairBytes(r) }
  return n
}

// bytesOf: for peer-to-peer calls (many connections), a function giving the call's total so far
export default function DataMeter({ roomRef, bytesOf = null }) {
  const [call, setCall] = useState(0), [mon, setMon] = useState(null), [show, setShow] = useState('call'), [ok, setOk] = useState(false)
  const st = useRef({ carried: 0, last: 0, counted: 0 })
  useEffect(() => {
    setMon(monthTotal())
    let stop = false
    const tick = async () => {
      const now = await (bytesOf ? Promise.resolve(bytesOf()) : callBytes(roomRef.current)).catch(() => null)
      if (stop || now == null) return
      const s = st.current
      if (now < s.last) s.carried += s.last           // a new connection (breakout room, reconnect): keep what the old one used
      s.last = now
      const total = s.carried + now
      const add = total - s.counted; s.counted = total
      setCall(total); setOk(true)
      if (add > 0) setMon(monthTotal(add))
    }
    const t = setInterval(tick, 4000); tick()
    return () => { stop = true; clearInterval(t) }
  }, [roomRef, bytesOf])
  if (!ok) return null
  const label = show === 'call' ? `Data this call: about ${fmt(call)}` : `Data this month on this device: about ${fmt(mon || 0)}`
  return <button type="button" className="mt-recbadge mt-datameter" onClick={() => setShow(show === 'call' ? 'month' : 'call')} title={label + '. Tap to switch.'} aria-label={label + '. Tap to switch between this call and this month.'}
    style={{ cursor: 'pointer', border: 0, font: 'inherit', fontSize: 12.5, fontWeight: 700, color: 'inherit', background: 'rgba(242,239,233,.08)', marginLeft: 6, minHeight: 24 }}>
    <span aria-hidden="true">⇅</span>{show === 'call' ? fmt(call) : `${fmt(mon || 0)} this month`}
  </button>
}
