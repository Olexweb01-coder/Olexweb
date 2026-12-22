'use client'
// Phone notifications for Meet users: Settings → Phone notifications (turn on for this phone, choose types, quiet hours,
// how many a day), and a gentle one-time ask on the home screen. Works in the Meet app's own address (meet.olexweb.com).
// iPhones show web notifications only once Meet is added to the Home Screen (Apple's rule).
import { useEffect, useState } from 'react'
import { I } from './icons'
import { api, onMeetApp } from './ui'
import { showWhy, whyNotifications } from '../why'

const keyBytes = (b64) => { const p = '='.repeat((4 - (b64.length % 4)) % 4), s = atob((b64 + p).replace(/-/g, '+').replace(/_/g, '/')); return Uint8Array.from(s, (c) => c.charCodeAt(0)) }
const device = () => { const u = navigator.userAgent; return /iPhone|iPad/.test(u) ? 'iPhone or iPad' : /Android/.test(u) ? 'Android phone' : /Mac/.test(u) ? 'Mac' : /Windows/.test(u) ? 'Windows computer' : 'This device' }
const supported = () => typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
const isIos = () => /iPhone|iPad/.test(navigator.userAgent)
const installed = () => window.matchMedia('(display-mode: standalone)').matches || navigator.standalone === true
async function helper() {                                                    // Meet's own service worker (/sw.js), running
  const reg = await navigator.serviceWorker.register('/sw.js', { scope: '/' })
  if (reg.active) return reg
  const w = reg.installing || reg.waiting
  await new Promise((ok, no) => {
    const t = setTimeout(() => no(new Error('Notifications didn’t start. Try again.')), 15000)
    if (!w) { clearTimeout(t); return ok() }
    w.addEventListener('statechange', () => { if (w.state === 'activated') { clearTimeout(t); ok() } else if (w.state === 'redundant') { clearTimeout(t); no(new Error('Notifications didn’t start. Try again.')) } })
  })
  return reg
}
async function thisPhoneOn() { try { const reg = await navigator.serviceWorker.getRegistration('/'); return !!(reg && (await reg.pushManager.getSubscription())) } catch { return false } }
export async function turnOnPush(key) {
  const perm = await Notification.requestPermission()
  if (perm === 'denied') { showWhy(whyNotifications()); throw new Error('Notifications are blocked for Meet on this device. The steps to allow them are on screen.') }
  if (perm !== 'granted') throw new Error('Notifications weren’t allowed. Tap the button again and choose Allow.')
  const reg = await helper()
  const sub = (await reg.pushManager.getSubscription()) || (await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) }))
  let tz = 'Africa/Lagos'; try { tz = Intl.DateTimeFormat().resolvedOptions().timeZone || tz } catch {}
  return api('/api/meet/push', { action: 'subscribe', sub: sub.toJSON(), device: device(), tz })
}
const HOURS = Array.from({ length: 24 }, (_, h) => [h, new Date(2000, 0, 1, h).toLocaleTimeString(undefined, { hour: 'numeric' })])

export function PushCard({ setToast }) {
  const [s, setS] = useState(null), [on, setOn] = useState(false), [busy, setBusy] = useState(false), [dirty, setDirty] = useState(false)
  async function load() { try { const r = await api('/api/meet/push'); setS(r); setOn(supported() && onMeetApp() ? await thisPhoneOn() : false) } catch {} }
  useEffect(() => { load() }, [])
  if (!s || !s.ready) return null                                           // the server has no notification keys yet
  const set = (k, v) => { setS({ ...s, [k]: v }); setDirty(true) }
  async function enable() { setBusy(true); try { setS(await turnOnPush(s.key)); setOn(true); setToast('Notifications are on for this phone.') } catch (e) { setToast(e.message) } finally { setBusy(false) } }
  async function disable() {
    setBusy(true)
    try { const reg = await navigator.serviceWorker.getRegistration('/'); const sub = reg && (await reg.pushManager.getSubscription()); if (sub) { setS(await api('/api/meet/push', { action: 'unsubscribe', endpoint: sub.endpoint })); await sub.unsubscribe() } setOn(false); setToast('Notifications are off for this phone.') }
    catch (e) { setToast(e.message) } finally { setBusy(false) }
  }
  async function save() { setBusy(true); try { setS(await api('/api/meet/push', { action: 'prefs', kinds: Object.fromEntries(s.kinds.map((k) => [k.id, k.on])), quietFrom: s.quietFrom, quietTo: s.quietTo, cap: s.cap })); setDirty(false); setToast('Saved.') } catch (e) { setToast(e.message) } finally { setBusy(false) } }
  return (<section className="card push-card"><div className="ch"><h3>Phone notifications</h3></div>
    {!onMeetApp() ? <p className="dim" style={{ marginTop: 0 }}>Open <a href="https://meet.olexweb.com/#settings">meet.olexweb.com</a> on your phone to turn on notifications there.</p>
      : !supported() ? <p className="dim" style={{ marginTop: 0 }}>{isIos() && !installed() ? 'On iPhone, add Meet to your Home Screen first (Share → Add to Home Screen), then open it from there and turn notifications on here.' : 'This browser can’t show notifications. Try Chrome on Android, or Meet on your Home Screen on iPhone.'}</p>
      : <><p className="dim" style={{ marginTop: 0 }}>{on ? `On for this phone${s.devices > 1 ? ` and ${s.devices - 1} other device${s.devices > 2 ? 's' : ''}` : ''}. Reminders before your meetings, people you follow going live, and a little push to keep your streak.` : 'Get reminders before your meetings, know when people you follow go live, and keep your streak going.'}</p>
        <div className="row-btns">{on ? <button className="btn quiet" disabled={busy} onClick={disable}>Turn off for this phone</button> : <button className="btn go" disabled={busy} onClick={enable}><I n="bell" />{busy ? 'Turning on…' : 'Turn on for this phone'}</button>}</div></>}
    {s.devices ? <div className="push-prefs">
      <p className="sl-h">What to send</p>
      {s.kinds.map((k) => <label key={k.id} className="check"><input type="checkbox" checked={k.on} onChange={(e) => set('kinds', s.kinds.map((x) => (x.id === k.id ? { ...x, on: e.target.checked } : x)))} /><span><b>{k.name}</b><br />{k.desc}</span></label>)}
      <p className="sl-h">Quiet hours <span className="dim sm">(meeting reminders still come)</span></p>
      <div className="row-btns"><select className="in sm" aria-label="Quiet from" value={s.quietFrom} onChange={(e) => set('quietFrom', Number(e.target.value))}>{HOURS.map(([h, t]) => <option key={h} value={h}>{t}</option>)}</select>
        <span className="dim">to</span><select className="in sm" aria-label="Quiet until" value={s.quietTo} onChange={(e) => set('quietTo', Number(e.target.value))}>{HOURS.map(([h, t]) => <option key={h} value={h}>{t}</option>)}</select></div>
      <p className="sl-h">At most a day <span className="dim sm">(besides meeting reminders)</span></p>
      <div className="row-btns">{[1, 2, 3].map((n) => <button key={n} className={'btn sm' + (s.cap === n ? ' go' : '')} aria-pressed={s.cap === n} onClick={() => set('cap', n)}>{n}</button>)}</div>
      <div className="row-btns" style={{ marginTop: 14 }}><button className="btn go" disabled={busy || !dirty} onClick={save}>{dirty ? 'Save' : 'Saved'}</button></div>
    </div> : null}
  </section>)
}

// The ask, every time someone opens the app or comes back to it (after 10 seconds away) until notifications are on for
// this phone. "Not now" hides it until the next time. Phones that allowed notifications before and then turned them off
// are asked too (Turn on works at once, no browser question); only phones that BLOCKED notifications aren't asked.
export function PushAsk({ ready, waitTour, setToast }) {
  const [show, setShow] = useState(false), [key, setKey] = useState(''), [busy, setBusy] = useState(false)
  useEffect(() => {
    if (!ready || !onMeetApp() || !supported()) return
    let live = true, away = 0
    const check = async () => {
      if (Notification.permission === 'denied') return
      try { if (waitTour && localStorage.getItem('meet-tour-v1') !== 'done') return } catch {}   // never on top of the welcome tour
      if (await thisPhoneOn()) { if (live) setShow(false); return }
      try { const r = await api('/api/meet/push'); if (live && r.ready && r.key) { setKey(r.key); setShow(true) } } catch {}
    }
    const vis = () => { if (document.hidden) away = Date.now(); else if (away && Date.now() - away > 10000) { away = 0; check() } }
    check(); document.addEventListener('visibilitychange', vis)
    return () => { live = false; document.removeEventListener('visibilitychange', vis) }
  }, [ready, waitTour])
  if (!show) return null
  const later = () => setShow(false)   // until the app is opened or returned to again
  async function yes() { setBusy(true); try { await turnOnPush(key); setToast('Done. You’ll get reminders on this phone. Change what you get in Settings.'); setShow(false) } catch (e) { setToast(e.message); later() } finally { setBusy(false) } }
  return (<div className="push-ask-wrap" onClick={(e) => { if (e.target === e.currentTarget && !busy) later() }}>
    <div className="push-ask" role="dialog" aria-modal="true" aria-labelledby="push-ask-t"><span className="pa-ic" aria-hidden="true"><I n="bell" /></span>
      <b id="push-ask-t">Never miss a meeting</b>
      <span>Get a reminder before your meetings, and know when people you follow go live. You choose what you get.</span>
      <div className="pa-btns"><button className="btn go" disabled={busy} onClick={yes} autoFocus><I n="bell" />{busy ? 'Turning on…' : 'Turn on notifications'}</button><button className="btn quiet" disabled={busy} onClick={later}>Not now</button></div></div></div>)
}
