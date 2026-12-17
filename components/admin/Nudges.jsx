'use client'
// Admin → Meet notifications: the notifications agent. One switch, how it's doing, and every message it sends by type,
// with how many people each one brought back. New AI messages start with 10% of people and grow as they work.
import { useEffect, useState } from 'react'
import { toast } from './ui'

async function call(body) {
  try {
    const r = await fetch('/admin/api/nudges', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), credentials: 'same-origin' })
    const j = await r.json().catch(() => ({})); if (r.status === 401) window.location.assign('/admin/login')
    return r.ok ? j : { error: j.error || 'Something went wrong. Try again.' }
  } catch { return { error: 'No connection. Try again.' } }
}
const card = { padding: 16, borderRadius: 18, background: 'var(--raise)', border: '1px solid var(--line)' }
const dim = { color: 'var(--dim)' }
const pctOf = (a, b) => (b ? Math.round((a / b) * 100) + '%' : '–')
const ago = (iso) => { if (!iso) return 'never'; const m = Math.round((Date.now() - new Date(iso).getTime()) / 60000); return m < 1 ? 'just now' : m < 60 ? m + ' min ago' : m < 1440 ? Math.round(m / 60) + ' h ago' : Math.round(m / 1440) + ' days ago' }
const SRC = { seed: 'Starter', ai: 'AI', admin: 'Yours' }

function Switch({ on, label, onChange, busy }) {
  return (<button role="switch" aria-checked={on} disabled={busy} onClick={() => onChange(!on)} style={{ display: 'flex', alignItems: 'center', gap: 12, background: 'none', border: 0, padding: 0, cursor: 'pointer', color: 'inherit', textAlign: 'left' }}>
    <span aria-hidden="true" style={{ width: 50, height: 30, borderRadius: 99, background: on ? 'var(--green)' : 'var(--raise2)', border: '1px solid var(--line)', position: 'relative', flex: 'none', transition: 'background .2s' }}>
      <span style={{ position: 'absolute', top: 3, left: on ? 23 : 3, width: 22, height: 22, borderRadius: 99, background: on ? 'var(--ink)' : 'var(--paper)', transition: 'left .2s' }} /></span>
    <span style={{ fontWeight: 700 }}>{label}</span></button>)
}

export default function Nudges() {
  const [d, setD] = useState(null), [err, setErr] = useState(''), [busy, setBusy] = useState(''), [kind, setKind] = useState('reminder')
  const [edit, setEdit] = useState(null), [idea, setIdea] = useState(null), [showOld, setShowOld] = useState(false)
  const apply = (j, ok) => { if (j.error) { toast(j.error); return false } setD(j); if (ok) toast(ok, true); return true }
  useEffect(() => { call({ action: 'list' }).then((j) => (j.error ? setErr(j.error) : setD(j))) }, [])
  async function go(body, ok, key = body.action) { setBusy(key); const j = await call(body); setBusy(''); return apply(j, typeof ok === 'function' ? ok(j) : ok) }
  async function test(id) { setBusy('t' + (id || '')); const j = await call({ action: 'test', id }); setBusy(''); if (j.error) toast(j.error); else toast('Sent to your phone. Check it now.', true) }
  if (err) return <div className="empty" role="alert">{err}</div>
  if (!d) return <div className="empty">Loading…</div>
  const k = d.kinds.find((x) => x.id === kind) || d.kinds[0]
  const msgs = d.messages.filter((m) => m.kind === k.id), live = msgs.filter((m) => m.status !== 'retired'), old = msgs.filter((m) => m.status === 'retired')
  const best = live.filter((m) => m.sends >= 10).sort((a, b) => b.score - a.score)[0]
  return (<>
    <div className="top"><h1 className="d">Meet notifications</h1></div>
    <p className="note" style={{ marginTop: -14 }}>Your notifications agent for Olexweb Meet users. It sends reminders, follows, streaks, comebacks and daily motivation to people’s phones, counts which messages bring people back to Meet, and writes new ones in the direction of the winners. New messages start with 10% of people and grow as they work. Never email.</p>

    {!d.keys ? <section style={{ ...card, borderColor: 'rgba(240,179,94,.5)', marginBottom: 12 }}><b>Notification keys are missing on the server</b><p style={{ margin: '6px 0 0', ...dim }}>VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY (the same ones the admin’s phone alerts use). Nothing can be sent until they’re back.</p></section> : null}

    <section style={{ ...card, display: 'grid', gap: 14, marginBottom: 12 }}>
      <Switch on={d.on} busy={busy === 'cfg'} label={d.on ? 'On: sending to Meet users' : 'Off: nothing is sent'} onChange={(on) => go({ action: 'cfg', on }, on ? 'Meet notifications are on.' : 'Meet notifications are off. Nothing more is sent.', 'cfg')} />
      <Switch on={d.auto} busy={busy === 'cfg'} label={d.auto ? 'AI writes new messages every week' : 'AI writing paused (only your messages and the ones you have)'} onChange={(auto) => go({ action: 'cfg', auto }, null, 'cfg')} />
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
        <button className="btn btn-line" disabled={!!busy} onClick={() => test()}>{busy === 't' ? 'Sending…' : 'Send a test to my phone'}</button>
        <button className="btn btn-line" disabled={!!busy || !d.on} onClick={() => go({ action: 'run' }, (j) => `Checked now: ${Object.entries(j.ran || {}).filter(([x, v]) => typeof v === 'number' && v).map(([x, v]) => `${v} ${x}`).join(', ') || 'nothing due'}.`)}>{busy === 'run' ? 'Checking…' : 'Check now'}</button>
      </div>
      <p style={{ margin: 0, fontSize: 13, ...dim }}>Last check {ago(d.lastTick)} · AI last wrote {ago(d.lastWrite)}. It checks every 5 minutes by itself.</p>
    </section>

    <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(150px, 44%), 1fr))', gap: 10, marginBottom: 18 }}>
      {[['People with it on', d.people, `${d.devices} device${d.devices === 1 ? '' : 's'}`], ['Sent, 7 days', d.week.sent], ['Tapped', pctOf(d.week.taps, d.week.sent), `${d.week.taps} taps`], ['Came back', pctOf(d.week.back, d.week.sent), 'opened Meet within 24 h']].map(([a, b, c]) => (
        <div key={a} className="stat"><span style={{ fontSize: 13, ...dim }}>{a}</span><strong className="d" style={{ display: 'block', fontSize: 28, margin: '4px 0' }}>{b}</strong>{c ? <span style={{ fontSize: 12, ...dim }}>{c}</span> : null}</div>))}
    </div>

    <div className="seg" role="tablist" aria-label="Type">{d.kinds.map((x) => <button key={x.id} aria-pressed={x.id === k.id} onClick={() => { setKind(x.id); setEdit(null); setShowOld(false) }}>{x.name}</button>)}</div>
    <section style={{ ...card, marginBottom: 12 }}>
      <p style={{ margin: 0 }}><b>{k.name}</b> <span style={dim}>· {k.desc}</span></p>
      <p style={{ margin: '6px 0 0', fontSize: 13.5, ...dim }}>Last 30 days: {k.sent} sent · {pctOf(k.taps, k.sent)} tapped · <b style={{ color: 'var(--paper)' }}>{pctOf(k.back, k.sent)} came back</b>{best ? ` · best: #${best.id} (${best.score}%)` : ''}</p>
      {k.learned ? <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, marginTop: 12 }}>
        <button className="btn btn-green" disabled={!!busy} onClick={() => go({ action: 'write', kind: k.id }, (j) => (j.wrote || []).join(' · ') || 'Done.')}>{busy === 'write' ? 'Writing…' : 'AI: write 3 new ones'}</button>
        <button className="btn btn-line" disabled={!!busy} onClick={() => setEdit({ add: true, title: '', body: '' })}>Add your own</button></div>
        : <p style={{ margin: '10px 0 0', fontSize: 13.5, ...dim }}>These are sent word for word from what happens in Meet (badges, rewards, payments, follows’ schedules), so there are no messages to learn here.</p>}
      {k.learned ? <p style={{ margin: '10px 0 0', fontSize: 12.5, ...dim }}>Blanks you can use: {k.vars.map((v) => '{' + v + '}').join(' ')}</p> : null}
    </section>

    {edit ? <section style={{ ...card, marginBottom: 12, borderColor: 'rgba(143,227,106,.4)' }}>
      <div className="field"><label htmlFor="nz-t">Title (up to 45 characters works best)</label><input id="nz-t" className="input" maxLength={60} value={edit.title} onChange={(e) => setEdit({ ...edit, title: e.target.value })} /></div>
      <div className="field"><label htmlFor="nz-b">Text (up to 110 works best)</label><textarea id="nz-b" className="input" rows={3} maxLength={140} value={edit.body} onChange={(e) => setEdit({ ...edit, body: e.target.value })} /></div>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}><button className="btn btn-green" disabled={!!busy} onClick={() => go(edit.add ? { action: 'add', kind: k.id, title: edit.title, body: edit.body } : { action: 'edit', id: edit.id, title: edit.title, body: edit.body }, edit.add ? 'Added. It starts with 10% of people.' : 'Saved.', 'save').then((ok) => ok && setEdit(null))}>{busy === 'save' ? 'Saving…' : 'Save'}</button>
        <button className="btn btn-line" onClick={() => setEdit(null)}>Cancel</button></div>
    </section> : null}

    {k.learned ? <div style={{ display: 'grid', gap: 10, marginBottom: 12 }}>
      {live.map((m) => <Msg key={m.id} m={m} best={best && best.id === m.id} busy={busy} onEdit={() => setEdit({ id: m.id, title: m.title, body: m.body })} onTest={() => test(m.id)}
        onStatus={(status) => go({ action: 'status', id: m.id, status }, status === 'paused' ? 'Paused.' : status === 'retired' ? 'Retired.' : 'Live again.', 's' + m.id)}
        onAll={() => go({ action: 'share', id: m.id, share: 100 }, 'It now goes to everyone.', 's' + m.id)} />)}
      {!live.length ? <p style={dim}>No messages yet. Tap “AI: write 3 new ones”.</p> : null}
      {old.length ? <button className="btn btn-line" onClick={() => setShowOld(!showOld)}>{showOld ? 'Hide' : 'Show'} {old.length} retired</button> : null}
      {showOld ? old.map((m) => <Msg key={m.id} m={m} busy={busy} onTest={() => test(m.id)} onStatus={(status) => go({ action: 'status', id: m.id, status }, 'Live again at 10%.', 's' + m.id)} />) : null}
    </div> : null}

    <section style={{ ...card, marginBottom: 12 }}>
      <h2 className="d" style={{ margin: '0 0 6px', fontSize: 19 }}>Ideas for the AI</h2>
      <p style={{ margin: '0 0 10px', fontSize: 13.5, ...dim }}>Paste notifications you liked from any app, or angles you want tried. The AI learns the technique, never copies the words.</p>
      <textarea className="input" rows={4} maxLength={3000} value={idea ?? d.inspiration} onChange={(e) => setIdea(e.target.value)} placeholder="e.g. playful guilt when a streak is about to break; celebrate small wins; mention what friends are doing" />
      <div style={{ marginTop: 10 }}><button className="btn btn-line" disabled={idea === null || !!busy} onClick={() => go({ action: 'cfg', inspiration: idea }, 'Saved. The AI uses it next time it writes.', 'cfg').then((ok) => ok && setIdea(null))}>Save ideas</button></div>
      <details style={{ marginTop: 14 }}><summary style={{ cursor: 'pointer', fontWeight: 700 }}>The playbook the AI follows</summary>
        <ol style={{ margin: '10px 0 0', paddingLeft: 20, lineHeight: 1.6, fontSize: 14, ...dim }}>{d.playbook.map((p) => <li key={p}>{p}</li>)}</ol></details>
    </section>

    <section style={card}>
      <h2 className="d" style={{ margin: '0 0 10px', fontSize: 19 }}>Latest sent</h2>
      {d.recent.length ? <div style={{ display: 'grid', gap: 8 }}>{d.recent.map((r, i) => <div key={i} style={{ borderTop: i ? '1px solid var(--line)' : 0, paddingTop: i ? 8 : 0 }}>
        <b style={{ fontSize: 14 }}>{r.title}</b> <span style={{ fontSize: 12.5, ...dim }}>· {ago(r.sent_at)}{r.back ? ' · came back ✓' : r.tapped ? ' · tapped' : ''}</span><div style={{ fontSize: 13.5, ...dim, overflowWrap: 'anywhere' }}>{r.body}</div></div>)}</div>
        : <p style={{ margin: 0, ...dim }}>Nothing sent yet.</p>}
    </section>
  </>)
}

function Msg({ m, best, busy, onEdit, onTest, onStatus, onAll }) {
  const st = m.status === 'retired' ? ['Retired', ''] : m.status === 'paused' ? ['Paused', 'draft'] : [m.share >= 100 ? 'Everyone' : `Testing · ${m.share}%`, 'live']
  return (<article style={{ ...card, padding: 14, opacity: m.status === 'retired' ? 0.7 : 1, borderColor: best ? 'rgba(143,227,106,.45)' : 'var(--line)' }}>
    <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', marginBottom: 8 }}><span className={'pill ' + st[1]}>{st[0]}</span><span className="pill">{SRC[m.source] || m.source}{m.angle && m.angle !== 'starter' && m.angle !== 'yours' ? ' · ' + m.angle : ''}</span>{best ? <span className="pill live">Best so far</span> : null}<span className="pill">#{m.id}</span></div>
    <b style={{ display: 'block', overflowWrap: 'anywhere' }}>{m.title}</b><p style={{ margin: '4px 0 10px', ...dim, overflowWrap: 'anywhere' }}>{m.body}</p>
    <p style={{ margin: '0 0 10px', fontSize: 13 }}><b>{m.sends ? Math.round((m.returns / m.sends) * 100) + '% came back' : 'Not sent yet'}</b><span style={dim}> · {m.sends} sent · {m.taps} tapped · {m.returns} came back</span></p>
    <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
      {m.status !== 'retired' ? <><button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={onEdit}>Edit</button>
        <button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={onTest}>Test</button>
        <button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={() => onStatus(m.status === 'paused' ? 'live' : 'paused')}>{m.status === 'paused' ? 'Resume' : 'Pause'}</button>
        {m.share < 100 && m.status === 'live' ? <button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={onAll}>Send to everyone</button> : null}
        <button className="btn btn-bad" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={() => onStatus('retired')}>Retire</button></>
        : <><button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={onTest}>Test</button><button className="btn btn-line" style={{ padding: '8px 14px' }} disabled={!!busy} onClick={() => onStatus('live')}>Bring back</button></>}
    </div>
  </article>)
}
