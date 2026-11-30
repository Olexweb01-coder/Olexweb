'use client'
// Apps and products on the website (olexweb.com/apps, the homepage cards, the menu and footer links).
// Add one from its link (the site reads it and fills it in as a draft) or by hand; publish when it looks right.
import { useState, useCallback } from 'react'
import { useRouter } from 'next/navigation'
import { act, toast, Sheet, ImagePicker, Notice } from './ui'

const PILL = { live: ['live', 'Live'], hidden: ['', 'Hidden'], draft: ['draft', 'Draft'], waiting: ['draft', 'Waiting for approval'] }
export default function AppsBoard({ items, isOwner }) {
  const router = useRouter(), [edit, setEdit] = useState(null), [link, setLink] = useState(false), close = useCallback(() => setEdit(null), [])
  return (<>
    <div className="top"><h1 className="d">Apps and products on your website</h1><div style={{ display: 'flex', gap: 8 }}><button className="btn btn-line" onClick={() => setLink(true)}>Add from a link</button><button className="btn btn-green" onClick={() => setEdit({ isNew: true, data: { text: [''] } })}>Add</button></div></div>
    <p className="note" style={{ marginTop: -6 }}>Shown at olexweb.com/apps, as cards just above the homepage footer, and each app gets its own page that Google can find.</p>
    {link ? <FromLink onClose={() => setLink(false)} onDone={(r) => { setLink(false); router.refresh(); setEdit({ data: { ...r.data, id: r.id, status: 'draft' } }) }} /> : null}
    <Notice />
    {items.length ? <ul className="rows">{items.map((v) => (
      <li key={v.id} className="row click" onClick={() => setEdit({ data: v })}>
        {v.image ? <img className="thumb" src={v.image.replace(/-full\.webp$/, '.webp')} alt="" width="64" height="44" style={{ objectFit: 'cover' }} /> : <span className="thumb" />}
        <span><span className="row-t">{v.name}</span><span className="row-s">{v.line || v.url}</span></span>
        <span className={'pill ' + (PILL[v.status] || PILL.draft)[0]}>{(PILL[v.status] || PILL.draft)[1]}</span></li>))}</ul>
      : <div className="empty">No apps yet. Paste an app&rsquo;s link to add it.</div>}
    {edit ? <AppEditor key={edit.data.id || 'new'} item={edit} isOwner={isOwner} onClose={close} onDone={() => { setEdit(null); router.refresh() }} /> : null}
  </>)
}
function FromLink({ onClose, onDone }) {
  const [url, setUrl] = useState(''), [busy, setBusy] = useState(false), [err, setErr] = useState('')
  async function go(e) {
    e.preventDefault(); if (!url.trim()) return; setBusy(true); setErr('')
    try {
      const r = await fetch('/admin/api/apps', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ action: 'from-link', url }) }), j = await r.json().catch(() => ({}))
      if (r.status === 401) { window.location.assign('/admin/login'); return }
      if (!r.ok) { setErr(j.error || 'That didn’t work. Try again.'); setBusy(false); return }
      toast(j.note || 'Read the app’s site and filled it in. Check it, then publish.'); onDone(j)
    } catch { setErr('No connection. Try again.'); setBusy(false) }
  }
  return (<Sheet title="Add an app from its link" onClose={busy ? () => {} : onClose} foot={<button className="btn btn-green" form="apl" disabled={busy || !url.trim()}>{busy ? 'Reading the site…' : 'Read the site'}</button>}>
    <form id="apl" onSubmit={go}>
      <div className="field"><label htmlFor="apl1">The app&rsquo;s web address</label><input className="input" id="apl1" value={url} onChange={(e) => setUrl(e.target.value)} inputMode="url" placeholder="https://" maxLength={300} autoFocus disabled={busy} /></div>
      <p className="note">The site reads the app&rsquo;s pages and fills in its name, what it is and what it does, only from what&rsquo;s on them, and takes its preview picture or logo. It&rsquo;s saved as a draft for you to check, and goes on the website when you press Publish. It takes about 30 seconds.</p>
      {err ? <p className="err" role="alert">{err}</p> : null}
    </form>
  </Sheet>)
}
function AppEditor({ item, isOwner, onClose, onDone }) {
  const v = item.data
  const [f, setF] = useState({ name: v.name || '', line: v.line || '', kind: v.kind || '', summary: v.summary || '', url: v.url || '', image: v.image || '' })
  const [paras, setParas] = useState((v.text && v.text.length ? v.text : ['']).map((t, i) => ({ t, k: i + '-' + Math.random() })))
  const [id, setId] = useState(v.id || null), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  const isLive = v.status === 'live', set = (k) => (e) => setF({ ...f, [k]: e.target.value })
  async function go(action, done) {
    setBusy(true); setErr('')
    let r = { id }
    if (['save', 'publish'].includes(action)) { r = await act({ action: 'save', type: 'app', id, data: { ...f, text: paras.map((p) => p.t) } }); if (!r.error) setId(r.id) }
    if (!r.error && action !== 'save') r = await act({ action, type: 'app', id: r.id })
    setBusy(false); if (r.error) { setErr(r.error); return }
    toast(done, action === 'publish'); onDone()
  }
  const foot = isLive ? <><button className="btn btn-line" disabled={busy} onClick={() => go('hide', 'Hidden from the site.')}>Hide from site</button><button className="btn btn-green" disabled={busy} onClick={() => go('publish', 'Published.')}>Save changes</button></>
    : <><button className="btn btn-line" disabled={busy} onClick={() => go('save', 'Draft saved.')}>Save draft</button><button className="btn btn-green" disabled={busy} onClick={() => go('publish', 'Published.')}>Publish</button></>
  return (<Sheet title={item.isNew ? 'Add an app or product' : f.name || 'App'} onClose={onClose} foot={foot}>
    <ImagePicker value={f.image} onChange={(x) => setF({ ...f, image: x })} kind="screenshot" label="Preview picture or logo" />
    <div className="field"><label htmlFor="ap1">Name</label><input className="input" id="ap1" value={f.name} onChange={set('name')} maxLength={80} /></div>
    <div className="field"><label htmlFor="ap2">One line</label><input className="input" id="ap2" value={f.line} onChange={set('line')} maxLength={140} placeholder="For example: Free online meetings, built for weak networks." /></div>
    <div className="field"><label htmlFor="ap5">Short description</label><textarea className="input" id="ap5" style={{ minHeight: 70 }} value={f.summary} onChange={set('summary')} maxLength={300} placeholder="One or two sentences shown on its card." /></div>
    <div className="field"><label htmlFor="ap3">Type</label><input className="input" id="ap3" value={f.kind} onChange={set('kind')} maxLength={80} placeholder="For example: Web app" /></div>
    <div className="field"><label>What it does (its own page)</label>
      {paras.map((p, i) => <textarea key={p.k} className="input" style={{ marginBottom: 8 }} value={p.t} maxLength={1500} aria-label={'Paragraph ' + (i + 1)} onChange={(e) => setParas(paras.map((x, j) => (j === i ? { ...x, t: e.target.value } : x)))} />)}
      <div className="acts"><button type="button" className="btn btn-line" onClick={() => setParas([...paras, { t: '', k: 'n' + Date.now() }])}>Add paragraph</button>{paras.length > 1 ? <button type="button" className="btn btn-line" onClick={() => setParas(paras.slice(0, -1))}>Remove last</button> : null}</div></div>
    <div className="field"><label htmlFor="ap4">Link to the app</label><input className="input" id="ap4" value={f.url} onChange={set('url')} inputMode="url" placeholder="https://" maxLength={300} /></div>
    {err ? <p className="err" role="alert">{err}</p> : null}
    {isOwner && !item.isNew ? <p style={{ marginTop: 22 }}><button className="btn btn-bad" disabled={busy} onClick={() => go('bin', 'Moved to the bin.')}>Move to bin</button></p> : null}
  </Sheet>)
}
