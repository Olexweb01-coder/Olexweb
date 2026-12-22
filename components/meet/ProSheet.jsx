'use client'
// One sheet for every locked Pro feature inside a call (2026-12-16). A free host still sees each Pro feature; tapping it
// opens this sheet: what it is, and two ways to unlock it, at the prices set in Admin → Meetings → Revenue → Pricing.
//   Pro for this meeting: the same payment as before (/api/meet/dash pay, kind 'meeting'); "I've paid: check" turns it on.
//   Go Pro monthly: the Billing page of the Meet app, in a new tab (the call keeps going).
// People who aren't the host see who can unlock it.
import { useState } from 'react'
import { sayErr } from './why'

async function post(path, body) {
  const r = await fetch(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify(body) })
  const j = await r.json().catch(() => ({}))
  if (!r.ok) throw new Error(j.error || 'That didn’t work. Try again.')
  return j
}
const appHome = () => (typeof location !== 'undefined' && location.pathname.startsWith('/meet/') ? '/meet' : '/')

export default function ProSheet({ feature, host, code, proPrice, monthPrice, onClose, onPro, toast }) {
  const [step, setStep] = useState('')
  async function oneMeeting() {
    setStep('go')
    try {
      const r = await post('/api/meet/dash', { action: 'pay', kind: 'meeting', code })
      if (r.url) window.open(r.url, '_blank', 'noopener')
      else { window.open(appHome() + '#dashboard', '_blank', 'noopener'); toast && toast('Bank transfer details are in your dashboard. Once Olexweb confirms it, Pro turns on.') }
      setStep('wait')
    } catch (e) { setStep(''); toast && toast(sayErr(e, '', 'Paying for Pro')) }
  }
  async function check() {
    try { const r = await post('/api/meet/dash', { action: 'pro-check', code }); if (r.pro) { toast && toast('Pro is on for this meeting.'); onPro && onPro(); onClose() } else toast && toast('Not paid yet. Finish the payment, then check again.') } catch (e) { toast && toast(e.message) }
  }
  return (<div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="pro-h" onClick={(e) => { if (e.target === e.currentTarget) onClose() }}>
    <div className="mt-card mt-dialog">
      <h2 className="mt-h2" id="pro-h"><span className="mt-probadge">PRO</span> {feature}</h2>
      <p className="mt-hint">This is a Pro feature. {host ? 'Unlock it now and it works straight away in this call.' : 'Only the host can unlock it for this meeting.'}</p>
      {host ? <div className="mt-col">
        <button className="mt-btn mt-go" disabled={step === 'go'} onClick={step === 'wait' ? check : oneMeeting}>{step === 'wait' ? 'I’ve paid: check' : `Pro for this meeting · ₦${proPrice || '1,000'}`}</button>
        <button className="mt-btn" onClick={() => window.open(appHome() + '#billing', '_blank', 'noopener')}>{`Go Pro monthly${monthPrice ? ' · ₦' + monthPrice : ''}`}</button>
        <button className="mt-btn mt-ghost" onClick={onClose}>Not now</button>
      </div> : <div className="mt-col"><button className="mt-btn mt-ghost" onClick={onClose}>OK</button></div>}
    </div></div>)
}
