'use client'
// Admin → Olexweb Meet → Reviews: type in what people say about Meet (with their permission), and see the reviews guests
// chose to share after a meeting (5 stars appear by themselves; the rest wait here). Shown reviews appear on
// meet.olexweb.com/reviews; hidden ones stay here. Hide, show again or delete any time; only typed-in ones can be edited.
import { useCallback, useEffect, useState } from 'react'
import { toast, Sheet } from './ui'
import { useList } from './ListTools'

async function act(body) {
  try {
    const r = await fetch('/admin/api/meetings', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify(body) })
    const j = await r.json().catch(() => ({}))
    if (r.status === 401) { window.location.assign('/admin/login'); return { error: 'Sign in again.' } }
    return r.ok ? j : { error: j.error || 'That didn’t work. Try again.' }
  } catch { return { error: 'No connection. Try again.' } }
}
const day = (s) => new Date(s).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })

export default function AdminMeetReviews({ base }) {
  const [list, setList] = useState(null), [err, setErr] = useState(''), [show, setShow] = useState('shown'), [edit, setEdit] = useState(null), [busy, setBusy] = useState(null)
  const page = (base ? base : '/meet') + '/reviews'
  const load = useCallback(async () => { const j = await act({ action: 'reviews' }); if (j.error) setErr(j.error); else { setErr(''); setList(j.reviews) } }, [])
  useEffect(() => { load() }, [load])
  const shown = (list || []).filter((r) => r.shown), waiting = (list || []).filter((r) => !r.shown && r.waiting), hidden = (list || []).filter((r) => !r.shown && !r.waiting)
  const rows = show === 'shown' ? shown : show === 'waiting' ? waiting : hidden
  const L = useList(rows, { text: (r) => [r.name, r.role, r.text].join(' '), date: (r) => r.created_at, label: 'review' })
  async function flip(r) {
    setBusy(r.id); const j = await act({ action: 'review-show', id: r.id, shown: !r.shown }); setBusy(null)
    if (j.error) toast(j.error); else { toast(r.shown ? 'Hidden from the page.' : r.waiting ? 'On the page now.' : 'Showing on the page again.', true); load() }
  }
  async function drop(r) {
    if (!window.confirm(`Delete ${r.name}’s review for good? To keep it but take it off the page, use Hide instead.`)) return
    setBusy(r.id); const j = await act({ action: 'review-delete', id: r.id }); setBusy(null)
    if (j.error) toast(j.error); else { toast('Deleted.'); load() }
  }
  const close = useCallback(() => setEdit(null), [])
  return (<>
    <section className="mg-box" style={{ minWidth: 0 }}>
      <div className="mc-row" style={{ alignItems: 'center' }}><h2 style={{ margin: 0 }}>Reviews</h2><button className="btn btn-green" onClick={() => setEdit({})}>Add a review</button></div>
      <p className="mg-dim" style={{ margin: '8px 0 12px' }}>Guests can share their review after a meeting: 5-star reviews with no links go on the page by themselves, the rest wait here for you. Shown reviews appear on <a href={page} target="_blank" rel="noopener" style={{ textDecoration: 'underline', overflowWrap: 'anywhere' }}>{page.replace(/^https?:\/\//, '')}</a>. Your website’s client reviews are separate (Admin → Reviews).</p>
      <div className="seg mr-seg" role="group" aria-label="Show">{[['shown', `On the page (${shown.length})`], ['waiting', `Waiting for you (${waiting.length})`], ['hidden', `Hidden (${hidden.length})`]].map(([k, l]) => <button key={k} type="button" aria-pressed={show === k} onClick={() => setShow(k)}>{l}</button>)}</div>
      {list === null ? <p className="mg-dim">{err || 'Loading…'}</p>
        : !rows.length ? <p className="mg-dim">{show === 'shown' ? 'No reviews on the page yet. Press “Add a review” to type one in.' : show === 'waiting' ? 'Nothing waiting. Shared reviews with 1 to 4 stars, or with links, wait here.' : 'Nothing hidden.'}</p>
        : <>{L.tools}<ul className="mc-list mr-list">{L.slice.map((r) => <li key={r.id} className="mr-item">
          <div className="mr-top"><b>{r.name}</b>{r.role ? <span className="mg-dim">{r.role}</span> : null}<span className="mr-pill">{r.source === 'meeting' ? 'From a meeting' : 'Typed in'}</span></div>
          {r.stars ? <span className="mc-stars" aria-label={r.stars + ' out of 5'}>{'★'.repeat(r.stars)}<span style={{ opacity: 0.25 }}>{'★'.repeat(5 - r.stars)}</span></span> : null}
          <p className="mr-text">“{r.text}”</p>
          <div className="mr-foot"><small className="mg-dim">{r.source === 'meeting' ? 'Shared' : 'Added'} {day(r.created_at)}</small>
            <span className="mr-acts">{r.source === 'meeting' ? null : <button className="btn btn-line" disabled={busy === r.id} onClick={() => setEdit(r)}>Edit</button>}
              {r.waiting ? <><button className="btn btn-green" disabled={busy === r.id} onClick={() => flip(r)}>Show on the page</button><button className="btn btn-line" disabled={busy === r.id} onClick={() => flip({ ...r, shown: true, waiting: false })}>Leave it off</button></>
                : <button className="btn btn-line" disabled={busy === r.id} onClick={() => flip(r)}>{r.shown ? 'Hide' : 'Show'}</button>}
              <button className="btn btn-bad" disabled={busy === r.id} onClick={() => drop(r)}>Delete</button></span></div>
        </li>)}</ul>{L.empty}{L.pager}</>}
    </section>
    {edit ? <ReviewSheet r={edit} onClose={close} onDone={(msg) => { setEdit(null); toast(msg, true); setShow('shown'); load() }} /> : null}
    <style>{MR_CSS}</style>
  </>)
}

function ReviewSheet({ r, onClose, onDone }) {
  const isNew = !r.id
  const [f, setF] = useState({ name: r.name || '', role: r.role || '', text: r.text || '', stars: r.stars || 0, consent: !isNew }), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  async function save() {
    setBusy(true); setErr('')
    const j = await act({ action: isNew ? 'review-add' : 'review-edit', data: { ...f, id: r.id, stars: f.stars || null } }); setBusy(false)
    if (j.error) { setErr(j.error); return }
    onDone(isNew ? 'Added. It’s on the Meet reviews page now.' : 'Saved.')
  }
  return (<Sheet title={isNew ? 'Add a Meet review' : 'Edit the review'} onClose={onClose} foot={<button className="btn btn-green" disabled={busy} onClick={save}>{busy ? 'Saving…' : isNew ? 'Add to the page' : 'Save'}</button>}>
    <div className="field"><label htmlFor="mr1">Their name</label><input className="input" id="mr1" value={f.name} maxLength={80} onChange={(e) => setF({ ...f, name: e.target.value })} /></div>
    <div className="field"><label htmlFor="mr2">Who they are (optional)</label><input className="input" id="mr2" value={f.role} maxLength={120} placeholder="e.g. Teacher, Lagos" onChange={(e) => setF({ ...f, role: e.target.value })} /></div>
    <div className="field"><label htmlFor="mr3">What they said</label><textarea className="input" id="mr3" value={f.text} maxLength={800} onChange={(e) => setF({ ...f, text: e.target.value })} /><small className="mg-dim">{f.text.length} / 800</small></div>
    <div className="field"><span style={{ fontSize: 13.5, fontWeight: 600, color: 'var(--dim)' }}>Rating (optional)</span>
      <div style={{ display: 'flex', gap: 4 }}>{[1, 2, 3, 4, 5].map((n) => <button key={n} type="button" aria-label={n + ' out of 5'} aria-pressed={f.stars === n} onClick={() => setF({ ...f, stars: f.stars === n ? 0 : n })}
        style={{ appearance: 'none', background: 'none', border: 0, cursor: 'pointer', fontSize: 28, padding: 2, color: n <= f.stars ? '#f5c542' : 'rgba(242,239,233,.25)' }}>★</button>)}</div></div>
    {isNew ? <div className="switch"><span><b>I have their permission to show this</b></span><input type="checkbox" className="toggle" checked={f.consent} onChange={(e) => setF({ ...f, consent: e.target.checked })} aria-label="I have their permission to show this" /></div> : null}
    {err ? <p className="err" role="alert">{err}</p> : null}
  </Sheet>)
}
const MR_CSS = `.mr-seg{flex-wrap:wrap;max-width:100%}.mr-seg button{white-space:normal}
.mc-list.mr-list{grid-template-columns:minmax(0,1fr)}
.mr-list .mr-item{display:grid!important;min-width:0;grid-template-columns:minmax(0,1fr);gap:6px;justify-content:stretch!important;padding:14px 0}
.mr-top{display:flex;flex-wrap:wrap;gap:2px 10px;align-items:baseline;min-width:0}.mr-top b,.mr-top span{overflow-wrap:anywhere}
.mr-pill{font-size:12px;font-weight:700;padding:2px 9px;border-radius:999px;border:1px solid var(--line);color:var(--dim);white-space:nowrap}
.mr-text{margin:0;line-height:1.55;overflow-wrap:anywhere}
.mr-foot{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px 12px}.mr-acts{display:flex;flex-wrap:wrap;gap:8px}`
