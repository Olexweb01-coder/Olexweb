'use client'
// meet.olexweb.com/delete-account: sign in, then delete the account with the same two steps and checks as Meet's own
// Settings → Delete my account (POST /api/meet/me { action: 'delete-check' }, then { action: 'delete', confirm: 'DELETE' }).
import { useEffect, useState } from 'react'
async function post(body) {
  const r = await fetch('/api/meet/me', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify(body) })
  const j = await r.json().catch(() => ({})); if (!r.ok) throw new Error(j.error || 'That didn’t work. Try again.'); return j
}
export default function DeleteBox() {
  const [user, setUser] = useState(undefined), [step, setStep] = useState(0), [blockers, setBlockers] = useState(null), [typed, setTyped] = useState(''), [busy, setBusy] = useState(false), [err, setErr] = useState(''), [done, setDone] = useState(false)
  useEffect(() => { fetch('/api/meet/me', { credentials: 'same-origin', cache: 'no-store' }).then((r) => r.json()).then((j) => setUser(j.user || null)).catch(() => setUser(null)) }, [])
  const meetHost = typeof location !== 'undefined' && location.host.startsWith('meet.')
  const signIn = `${meetHost ? '/' : '/meet'}?next=${encodeURIComponent(meetHost ? '/delete-account' : '/meet/delete-account')}#signin`
  async function check() { setErr(''); setStep(1); setBlockers(null); try { setBlockers((await post({ action: 'delete-check' })).blockers || []) } catch (e) { setErr(e.message) } }
  async function go() { setBusy(true); setErr(''); try { await post({ action: 'delete', confirm: typed.trim() }); setDone(true) } catch (e) { setErr(e.message) } setBusy(false) }
  const box = { margin: 0 }
  if (done) return <div className="pb-card pb-stack" role="status"><p style={box}><b>Your account and everything in it has been deleted.</b> You have been signed out.</p></div>
  if (user === undefined) return <div className="pb-card"><p className="pb-dim" style={box}>Checking whether you’re signed in…</p></div>
  if (!user) return <div className="pb-card pb-stack"><p style={box}>You’re not signed in.</p><p style={box}><a className="pb-btn pb-go" href={signIn}>Sign in to delete your account</a></p></div>
  return (<div className="pb-card pb-stack">
    <p style={box}>Signed in as <b>{user.name || user.email}</b>{user.name && user.email ? <> ({user.email})</> : null}.</p>
    {step === 0 ? <p style={box}><button className="pb-btn" onClick={check}>Delete my account</button></p> : null}
    {step === 1 ? <>
      <p style={box}><b>Warning:</b> deleting your account removes everything you have on Olexweb Meet, for good.</p>
      {blockers == null && !err ? <p className="pb-dim" style={box}>Checking your account…</p> : null}
      {blockers && blockers.length ? <div><b>You can’t delete your account yet:</b><ul style={box}>{blockers.map((x) => <li key={x}>{x}</li>)}</ul></div> : null}
      <p className="pb-row" style={box}><button className="pb-btn" onClick={() => setStep(0)}>Keep my account</button>
        <button className="pb-btn" disabled={!blockers || blockers.length > 0} onClick={() => setStep(2)}>Continue</button></p>
    </> : null}
    {step === 2 ? <>
      <p style={box}><b>Final warning.</b> Your account and everything in it will be deleted forever. We can’t bring any of it back, not even if you ask us.</p>
      <label style={{ display: 'grid', gap: 6 }}><span>Type <b>DELETE</b> to confirm</span><input value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" autoCapitalize="characters" spellCheck={false} placeholder="DELETE" style={{ font: 'inherit', padding: '10px 12px', borderRadius: 10, border: '1px solid rgba(127,127,127,.4)', background: 'transparent', color: 'inherit', maxWidth: 260 }} /></label>
      <p className="pb-row" style={box}><button className="pb-btn" disabled={busy} onClick={() => setStep(0)}>Keep my account</button>
        <button className="pb-btn" style={{ background: '#d93a2b', color: '#fff', borderColor: '#d93a2b' }} disabled={busy || typed.trim() !== 'DELETE'} onClick={go}>{busy ? 'Deleting…' : 'Delete my account forever'}</button></p>
    </> : null}
    {err ? <p role="alert" style={{ ...box, color: '#e5534b' }}>{err}</p> : null}
  </div>)
}
