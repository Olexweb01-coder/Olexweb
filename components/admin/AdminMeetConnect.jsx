'use client'
// Admin → Meetings → Setup: the after-meeting "connect with the creator" card (lib/meet/connect.js).
import { useEffect, useState } from 'react'
import { toast } from './ui'

const call = (body) => fetch('/admin/api/meetings', { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }).then(async (r) => { const j = await r.json().catch(() => ({})); if (!r.ok) throw new Error(j.error || 'That didn’t save.'); return j })

export default function AdminMeetConnect() {
  const [d, setD] = useState(null), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  useEffect(() => { call({ action: 'connect' }).then(setD, (e) => setErr(e.message)) }, [])
  async function save(e) {
    e.preventDefault(); setBusy(true)
    try { setD(await call({ action: 'connect-save', ...d })); toast(d.on ? 'Saved. People see the card after their meetings.' : 'Saved. The card is off.') } catch (x) { toast(x.message) } finally { setBusy(false) }
  }
  const set = (k) => (e) => setD({ ...d, [k]: k === 'on' ? e.target.checked : e.target.value })
  return (<section className="mg-box" id="connect"><h2>Connect with you after a meeting</h2>
    <p className="mg-dim">After a meeting, each person sees this card once: who built Olexweb Meet, and a button that opens WhatsApp to your chat with the message below ready to send. The meeting’s host doesn’t see it.</p>
    {err ? <p className="mg-dim">{err}</p> : !d ? <p className="mg-dim">Loading…</p> : <form onSubmit={save} style={{ display: 'grid', gap: 12, maxWidth: 520 }}>
      <label><input type="checkbox" checked={d.on} onChange={set('on')} /> Show the card</label>
      <label style={{ display: 'grid', gap: 4 }}>Your name<input className="input" value={d.name} maxLength={60} onChange={set('name')} /></label>
      <label style={{ display: 'grid', gap: 4 }}>WhatsApp number (with country code)<input className="input" value={d.number} inputMode="tel" onChange={set('number')} placeholder="+234 701 172 6321" /></label>
      <label style={{ display: 'grid', gap: 4 }}>Message people send you<textarea className="input" rows={3} maxLength={300} value={d.message} onChange={set('message')} /></label>
      <p className="mg-dim">People will see: “{d.name || 'Your name'} is a creator and built Olexweb Meet. Want to connect?”</p>
      <button className="btn btn-green" style={{ justifySelf: 'start' }} disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
    </form>}
  </section>)
}
