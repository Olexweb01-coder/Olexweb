'use client'
// Admin → Recaps (Olexweb Wrapped): 2026's wrap, then a recap every quarter and a full-year wrap from 2027.
// Each one plays as an animated story with the site's music and saves as 4:5 flyers. Built from real records only;
// the personal stories come only from the moments written here.
import { useEffect, useState } from 'react'
import { toast } from './ui'

async function call(body) {
  try {
    const r = await fetch('/admin/api/recaps', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), credentials: 'same-origin' })
    const j = await r.json().catch(() => ({})); if (r.status === 401) window.location.assign('/admin/login')
    return r.ok ? j : { error: j.error || 'Something went wrong. Try again.' }
  } catch { return { error: 'No connection. Try again.' } }
}
const MON = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']
const day = (iso) => { const [y, m, d] = String(iso).split('-').map(Number); return `${d} ${MON[m - 1]} ${y}` }
const STATE = { live: ['Published', 'var(--green, #8fe36a)'], draft: ['Draft, only you see it', ''], ready: ['Ready to build', 'var(--green, #8fe36a)'], running: ['In progress', ''], upcoming: ['Upcoming', ''] }

export default function RecapsBoard() {
  const [d, setD] = useState(null), [err, setErr] = useState(''), [busy, setBusy] = useState(''), [year, setYear] = useState(null), [pick, setPick] = useState('2026')
  const [mDay, setMDay] = useState(''), [mText, setMText] = useState(''), [heads, setHeads] = useState({}), [frame, setFrame] = useState(0)
  const apply = (j) => { if (j.error) { toast(j.error); return false } setD(j); setErr(''); return true }
  useEffect(() => { call({ action: 'list' }).then((j) => { if (j.error) setErr(j.error); else { setD(j); setMDay(j.today); const y = j.years.find((x) => x.periods.some((p) => p.state === 'ready' || p.state === 'running')); setYear(y ? y.year : 2026) } }) }, [])
  async function build(p) { setBusy(p.key); const j = await call({ action: 'build', key: p.key, headline: heads[p.key] ?? p.headline }); setBusy(''); if (apply(j)) { toast(`${p.label} is built: ${j.cards} cards. Check it, then publish.`, true); setPick(p.key); setFrame((n) => n + 1) } }
  async function publish(p, live) { setBusy(p.key + 'p'); const j = await call({ action: 'publish', key: p.key, live }); setBusy(''); if (apply(j)) toast(live ? `${p.label} is live. Share the link.` : `${p.label} is hidden again.`, true) }
  async function addMoment() { setBusy('m'); const j = await call({ action: 'moment-add', day: mDay, text: mText }); setBusy(''); if (apply(j)) { setMText(''); toast('Moment saved. It shows in the recap for that date once you build it.', true) } }
  async function delMoment(id) { setBusy('d' + id); const j = await call({ action: 'moment-delete', id }); setBusy(''); apply(j) }
  const link = (k) => `${window.location.origin}/wrapped/${k}`
  const copy = async (k) => { try { await navigator.clipboard.writeText(link(k)); toast('Link copied.', true) } catch { toast(link(k)) } }
  if (err) return <div className="empty" role="alert">{err}</div>
  if (!d) return <div className="empty">Loading…</div>
  const yr = d.years.find((x) => x.year === year) || d.years[0]
  const cur = d.years.flatMap((x) => x.periods).find((p) => p.key === pick)
  const canSee = cur && (cur.fixed || cur.built)
  return (<>
    <div className="top"><h1 className="d">Recaps</h1></div>
    <p className="note" style={{ marginTop: -6 }}>Olexweb Wrapped: a recap every 3 months and a full wrap at the end of each year. Each one plays as an animated story with your site’s music, and saves as 4:5 flyers. Everything comes from your real records; personal stories come only from the moments you write below.</p>
    <div className="seg" role="tablist">{d.years.map((x) => <button key={x.year} role="tab" aria-selected={x.year === yr.year} className={'btn ' + (x.year === yr.year ? '' : 'btn-line')} onClick={() => setYear(x.year)}>{x.year}</button>)}</div>
    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 24, alignItems: 'flex-start' }}>
      <div style={{ flex: '999 1 420px', minWidth: 0, display: 'grid', gap: 12 }}>
        {yr.periods.map((p) => { const [st, col] = STATE[p.state] || ['', '']; const open = p.fixed || p.built
          return (<section key={p.key} className="stat" style={{ display: 'grid', gap: 10, outline: pick === p.key ? '2px solid var(--green, #8fe36a)' : 'none' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 10, flexWrap: 'wrap', alignItems: 'baseline' }}>
              <h2 className="d" style={{ margin: 0, fontSize: 24 }}>{p.label}</h2>
              <span className="pill" style={col ? { borderColor: col, color: col } : null}>{st}</span></div>
            <span className="row-s" style={{ whiteSpace: 'normal' }}>{p.months}{p.fixed ? '' : ` · ready on ${day(p.readyOn)}`}{p.counts ? ` · ${p.counts.updates} updates, ${p.counts.days} days, ${p.counts.linkedin} LinkedIn days, ${p.counts.moments} moments` : ''}</span>
            {!p.fixed && p.state !== 'upcoming' ? <div className="field" style={{ margin: 0 }}><label htmlFor={'h' + p.key}>Your line under the title (optional)</label>
              <input className="input" id={'h' + p.key} maxLength={90} placeholder="For example: The quarter I learned to say no." value={heads[p.key] ?? p.headline} onChange={(e) => setHeads({ ...heads, [p.key]: e.target.value })} /></div> : null}
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
              {open ? <button className="btn btn-line" onClick={() => { setPick(p.key); setFrame((n) => n + 1) }}>Preview</button> : null}
              {open ? <a className="btn btn-line" href={`/wrapped/${p.key}`} target="_blank" rel="noopener">Animated story ↗</a> : null}
              {open ? <a className="btn btn-line" href={`/wrapped/${p.key}?view=flyers`} target="_blank" rel="noopener">Flyer by flyer ↗</a> : null}
              {p.state === 'live' ? <button className="btn btn-line" onClick={() => copy(p.key)}>Copy link</button> : null}
              {!p.fixed && p.state !== 'upcoming' ? <button className="btn" disabled={busy === p.key} onClick={() => build(p)}>{busy === p.key ? 'Building…' : p.built ? 'Build again' : p.state === 'running' ? 'Build so far' : 'Build it'}</button> : null}
              {!p.fixed && p.built ? <button className={'btn ' + (p.state === 'live' ? 'btn-line' : 'btn-green')} disabled={busy === p.key + 'p'} onClick={() => publish(p, p.state !== 'live')}>{p.state === 'live' ? 'Unpublish' : 'Publish'}</button> : null}
            </div>
          </section>) })}
      </div>
      <div style={{ flex: '1 1 300px', minWidth: 0, display: 'grid', gap: 8, justifyItems: 'center' }}>
        {canSee ? <iframe key={pick + frame} title={`${cur.label} preview`} src={`/wrapped/${pick}`} style={{ width: '100%', maxWidth: 360, aspectRatio: '9 / 17', border: 0, borderRadius: 24, background: '#0a0b0a' }} />
          : <div className="empty" style={{ width: '100%' }}>Build a recap to preview it here.</div>}
        {canSee ? <span className="row-s">{cur.label}: tap the preview to play</span> : null}
      </div>
    </div>
    <h2 className="d" style={{ marginTop: 36, fontSize: 24 }}>Your moments</h2>
    <p className="note">Write real moments as they happen: a win, a hard week, a lesson. A recap shows the moments from its dates, in your words. Nothing else personal is ever added.</p>
    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10, alignItems: 'flex-end' }}>
      <div className="field" style={{ margin: 0 }}><label htmlFor="mday">Date</label><input className="input" id="mday" type="date" value={mDay} onChange={(e) => setMDay(e.target.value)} /></div>
      <div className="field" style={{ margin: 0, flex: '1 1 260px' }}><label htmlFor="mtext">What happened</label><input className="input" id="mtext" maxLength={160} value={mText} placeholder="For example: First paying client for Meet." onChange={(e) => setMText(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter' && mText.trim()) addMoment() }} /></div>
      <button className="btn" disabled={busy === 'm' || !mText.trim()} onClick={addMoment}>Add a moment</button>
    </div>
    {d.moments.length ? <ul className="rows" style={{ marginTop: 14 }}>{d.moments.map((m) => <li key={m.id} className="row" style={{ gridTemplateColumns: 'minmax(0,1fr) auto' }}><span><span className="row-t" style={{ fontWeight: 600 }}>{m.text}</span><span className="row-s">{day(m.day)}</span></span><button className="btn btn-line" disabled={busy === 'd' + m.id} onClick={() => delMoment(m.id)}>Remove</button></li>)}</ul>
      : <div className="empty" style={{ marginTop: 14 }}>No moments yet.</div>}
  </>)
}
