'use client'
// Course & links: every course and resource (Anatomy of Creation first, with its own page), each opening to its own numbers;
// then Sales and Discount codes. Items each have a sales page at olexweb.com/courses/<name>.
// Files go from this browser straight to private storage; the AI drafts a sales page from your own notes only.
import { useMemo, useState } from 'react'
import { useRouter } from 'next/navigation'
import { toast, ImagePicker } from './ui'

const dim = { color: 'var(--dim)' }
const naira = (n) => '₦' + Number(n || 0).toLocaleString('en-NG')
const when = (d) => (d ? new Date(d).toLocaleString('en-GB', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : '')
const BLANK = { id: null, title: '', slug: '', kind: 'audio', price_ngn: 0, price_label: '', status: 'draft', cover: null, notes: '', tagline: '', page: { about: '', gets: [], forWho: [], faq: [], button: '' }, files: [], link: '', whatsapp: '' }
const toForm = (i) => ({ ...BLANK, ...i, link: i.link || '', whatsapp: i.whatsapp || '', oldSlug: i.slug, page: { ...BLANK.page, ...(i.page || {}), gets: ((i.page || {}).gets || []).join('\n'), forWho: ((i.page || {}).forWho || []).join('\n') } })
const fromForm = (f) => ({ ...f, page: { ...f.page, gets: String(f.page.gets || '').split('\n'), forWho: String(f.page.forWho || '').split('\n') } })

async function post(body) {
  const r = await fetch('/admin/api/shop', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify(body) })
  const j = await r.json().catch(() => ({})); if (r.status === 401) { window.location.assign('/admin/login'); throw new Error('Sign in again.') }
  if (!r.ok) throw new Error(j.error || 'Something went wrong.'); return j
}

export default function AdminShop({ data }) {
  const router = useRouter(), [tab, setTab] = useState('items'), [f, setF] = useState(null), [busy, setBusy] = useState(''), [err, setErr] = useState(''), [up, setUp] = useState(null)
  const [stat, setStat] = useState(null), [find, setFind] = useState(''), [only, setOnly] = useState(''), [cp, setCp] = useState({ code: '', percent: 20, item_id: '', max_uses: '', expires: '' })
  const paid = data.orders.filter((o) => o.status === 'paid'), byItem = useMemo(() => Object.fromEntries(data.items.map((i) => [i.id, i])), [data.items])
  const money = paid.reduce((n, o) => n + o.amount, 0), share = (slug) => `https://olexweb.com/courses/${slug}`
  const set = (k, v) => setF((x) => ({ ...x, [k]: v })), setP = (k, v) => setF((x) => ({ ...x, page: { ...x.page, [k]: v } }))
  async function run(name, fn, ok) { setBusy(name); setErr(''); try { const r = await fn(); if (ok) toast(ok); return r } catch (e) { setErr(e.message); return null } finally { setBusy('') } }

  async function save(status) {
    const item = fromForm({ ...f, status: status || f.status })
    const r = await run('save', () => post({ action: 'save', item }), status === 'live' ? 'Saved and live.' : 'Saved.')
    if (r) { setF((x) => ({ ...x, id: r.id, slug: r.slug, oldSlug: r.slug, status: item.status })); router.refresh() }
  }
  async function ai() {
    const r = await run('ai', () => post({ action: 'ai-write', item: fromForm(f) }), 'Draft written. Read it, change anything, then save.')
    if (r) setF((x) => ({ ...x, tagline: r.tagline, page: { ...x.page, about: r.page.about, gets: r.page.gets.join('\n'), forWho: r.page.forWho.join('\n'), faq: r.page.faq, button: r.page.button } }))
  }
  async function upload(i, file) {
    if (!file) return; setErr(''); setUp({ i, pct: 0 })
    try {
      const l = await post({ action: 'upload-link', name: file.name })
      await new Promise((ok, no) => { const x = new XMLHttpRequest(); x.open('PUT', l.url); x.setRequestHeader('Content-Type', l.type)
        x.upload.onprogress = (e) => { if (e.lengthComputable) setUp({ i, pct: Math.round((e.loaded / e.total) * 100) }) }
        x.onload = () => (x.status < 300 ? ok() : no(new Error('Private storage refused the upload (' + x.status + ').')))
        x.onerror = () => no(new Error('The upload was blocked. Check the bucket’s CORS rule (olexweb.com, PUT).')); x.send(file) })
      const d = await post({ action: 'upload-done', key: l.key })
      setF((x) => ({ ...x, files: x.files.map((g, j) => (j === i ? { title: g.title || file.name.replace(/\.[^.]+$/, ''), file: d.file } : g)) })); toast('Uploaded. Save to keep it.')
    } catch (e) { setErr(e.message) } finally { setUp(null) }
  }

  if (stat && !f) return <Stats i={data.items.find((x) => x.id === stat) || {}} data={data} back={() => setStat(null)} edit={(i) => { setF(toForm(i)); setErr('') }} share={share} />
  const T = [['items', 'Items', data.items.length + (data.aoc ? 1 : 0)], ['sales', 'Sales', paid.length], ['codes', 'Discount codes', data.coupons.length]]
  if (f) return (<div style={{ maxWidth: 860 }}>
    <div className="sh-top"><button className="btn btn-line" onClick={() => { setF(null); setErr('') }}>← All items</button>
      <span style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>{f.id && f.status === 'live' ? <a className="btn btn-line" href={'/courses/' + f.oldSlug} target="_blank" rel="noopener">View page ↗</a> : null}
        <button className="btn btn-line" disabled={!!busy} onClick={() => save()}>{busy === 'save' ? 'Saving…' : 'Save'}</button>
        {f.status !== 'live' ? <button className="btn btn-green" disabled={!!busy} onClick={() => save('live')}>Save and put live</button> : <button className="btn btn-line" disabled={!!busy} onClick={() => save('draft')}>Hide (draft)</button>}</span></div>
    {err ? <p className="err" role="alert">{err}</p> : null}
    <section className="ca-card sh-g"><h2>The basics</h2>
      <label className="ca-l">Title<input className="input" value={f.title} onChange={(e) => set('title', e.target.value)} placeholder="e.g. Build your first website" /></label>
      <label className="ca-l">Link name<input className="input" value={f.slug} onChange={(e) => set('slug', e.target.value.toLowerCase().replace(/[^a-z0-9-]/g, '-'))} placeholder="made from the title if empty" /><small style={dim}>Share link: {share(f.slug || 'your-link')}</small></label>
      <div className="sh-3"><label className="ca-l">What it is<select className="input" value={f.kind} onChange={(e) => set('kind', e.target.value)}>{Object.entries(data.kinds).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></label>
        <label className="ca-l">Price in naira (0 = free)<input className="input" type="number" min={0} value={f.price_ngn} onChange={(e) => set('price_ngn', e.target.value)} /></label>
        <label className="ca-l">Price people see<input className="input" value={f.price_label} onChange={(e) => set('price_label', e.target.value)} placeholder="e.g. $5 (empty = the naira price)" /></label></div>
      <ImagePicker value={f.cover} onChange={(u) => set('cover', u)} kind="photo" label="Cover picture (shows on the list and the page)" />
    </section>
    <section className="ca-card sh-g"><h2>What people get</h2><p style={{ margin: 0, fontSize: 14, ...dim }}>Shown only after they pay (or claim it free). Paid files must be uploaded here.</p>
      {f.files.map((x, i) => <div key={i} className="sh-file"><input className="input" value={x.title} onChange={(e) => set('files', f.files.map((g, j) => (j === i ? { ...g, title: e.target.value } : g)))} placeholder="Name, e.g. Part 1" aria-label="File name" />
        <span className="sh-fs">{x.file ? (x.file.startsWith('r2:') ? '🔒 Uploaded' : x.file) : 'No file yet'}{up && up.i === i ? ` · uploading ${up.pct}%` : ''}</span>
        <span style={{ display: 'flex', gap: 6 }}><label className={'btn btn-line' + (up ? ' dis' : '')}>{x.file ? 'Replace' : 'Upload'}<input type="file" hidden accept="audio/*,.m4a,.mp3,.wav,.pdf,.mp4,.zip,.epub" disabled={!!up || !data.r2} onChange={(e) => { const file = e.target.files[0]; e.target.value = ''; upload(i, file) }} /></label>
          <button className="ca-x" aria-label="Remove" onClick={() => set('files', f.files.filter((_, j) => j !== i))}>×</button></span></div>)}
      {!data.r2 ? <p className="err" style={{ margin: 0 }}>Private storage isn’t connected yet (the 4 R2 settings in Vercel), so files can’t be uploaded.</p> : null}
      <div><button className="btn btn-line" onClick={() => set('files', [...f.files, { title: '', file: '' }])}>+ Add a file</button></div>
      <label className="ca-l">A link (YouTube video or any page; optional)<input className="input" value={f.link} onChange={(e) => set('link', e.target.value)} placeholder="https://…" /></label>
      <label className="ca-l">WhatsApp group link (optional)<input className="input" value={f.whatsapp} onChange={(e) => set('whatsapp', e.target.value)} placeholder="https://chat.whatsapp.com/…" /><small style={dim}>Shown only to people who got it. Check the Sales tab before you accept someone.</small></label>
    </section>
    <section className="ca-card sh-g"><h2>The sales page</h2>
      <label className="ca-l">What it is, in your words (the AI uses only this)<textarea className="input" rows={5} value={f.notes} onChange={(e) => set('notes', e.target.value)} placeholder="What it teaches, what's inside, who you made it for, why. Only true things: the AI won't add anything you don't say." /></label>
      <div><button className="btn btn-green" disabled={!!busy} onClick={ai}>{busy === 'ai' ? 'Writing… (up to a minute)' : '✨ Write the sales page for me'}</button></div>
      <label className="ca-l">One line under the title<input className="input" value={f.tagline} onChange={(e) => set('tagline', e.target.value)} /></label>
      <label className="ca-l">What it’s about (a blank line between paragraphs)<textarea className="input" rows={6} value={f.page.about} onChange={(e) => setP('about', e.target.value)} /></label>
      <label className="ca-l">What they’ll get (one per line)<textarea className="input" rows={5} value={f.page.gets} onChange={(e) => setP('gets', e.target.value)} /></label>
      <label className="ca-l">Who it’s for (one per line)<textarea className="input" rows={4} value={f.page.forWho} onChange={(e) => setP('forWho', e.target.value)} /></label>
      <b style={{ fontSize: 14.5 }}>Questions and answers</b>
      {(f.page.faq || []).map((x, i) => <div key={i} className="sh-faq"><input className="input" value={x.q} placeholder="Question" aria-label="Question" onChange={(e) => setP('faq', f.page.faq.map((g, j) => (j === i ? { ...g, q: e.target.value } : g)))} />
        <textarea className="input" rows={2} value={x.a} placeholder="Answer" aria-label="Answer" onChange={(e) => setP('faq', f.page.faq.map((g, j) => (j === i ? { ...g, a: e.target.value } : g)))} /><button className="ca-x" aria-label="Remove" onClick={() => setP('faq', f.page.faq.filter((_, j) => j !== i))}>×</button></div>)}
      <div><button className="btn btn-line" onClick={() => setP('faq', [...(f.page.faq || []), { q: '', a: '' }])}>+ Add a question</button></div>
      <label className="ca-l">Buy button words (optional)<input className="input" value={f.page.button} onChange={(e) => setP('button', e.target.value)} placeholder="e.g. Get the course" /></label>
    </section>
    {f.id ? <div style={{ margin: '6px 0 30px' }}><button className="btn btn-line" style={{ color: '#ff8a8a' }} disabled={!!busy} onClick={async () => { if (window.confirm('Delete this item? Its page stops working.') && await run('del', () => post({ action: 'delete', id: f.id }), 'Deleted.')) { setF(null); router.refresh() } }}>Delete</button></div> : null}
    <style dangerouslySetInnerHTML={{ __html: CSS }} />
  </div>)

  return (<>
    <div className="sh-top"><div><h1 className="d" style={{ margin: 0 }}>Course & links</h1><p style={{ margin: '6px 0 0', ...dim }}>Everything here is listed at <a href="/courses" target="_blank" rel="noopener">olexweb.com/courses</a>. Tap one to see its numbers.</p></div>
      <button className="btn btn-green" onClick={() => { setF(toForm(BLANK)); setErr('') }}>+ Add new</button></div>
    <div className="ca-tabs" role="tablist">{T.map(([k, l, n]) => <button key={k} role="tab" aria-selected={tab === k} className={'ca-tab' + (tab === k ? ' on' : '')} onClick={() => setTab(k)}>{l}<i>{n}</i></button>)}</div>
    {err ? <p className="err" role="alert">{err}</p> : null}
    {!data.paystack ? <p className="err">Paystack isn’t set up on this site, so paid items can’t be sold yet.</p> : null}

    {tab === 'items' ? <div className="sh-list">
      {data.aoc ? <a className="ca-card sh-it sh-click" href="/admin/aoc"><img src={data.aoc.sell ? '/aoc/card-paid-900.webp' : '/aoc/card-900.webp'} alt="" />
        <div><b>Anatomy of Creation</b><p>Audio course · {data.aoc.sell ? `${data.aoc.label} · ${data.aoc.paid} sold · ${naira(data.aoc.money)}` : 'Free'} · {data.aoc.people} listeners</p>
          <span className={'ca-pill ' + (data.aoc.accepting ? '' : 'few')}><i />{data.aoc.accepting ? (data.aoc.sell ? 'Selling' : 'Free, open') : 'Closed'}</span></div>
        <span className="btn btn-line">Open →</span></a> : null}
      {data.items.map((i) => { const n = paid.filter((o) => o.item_id === i.id).length; return <div key={i.id} className="ca-card sh-it sh-click" role="button" tabIndex={0} onClick={() => setStat(i.id)} onKeyDown={(e) => { if (e.key === 'Enter') setStat(i.id) }}>
      {i.cover ? <img src={i.cover} alt="" /> : <span className="sh-ph" />}
      <div><b>{i.title}</b><p>{data.kinds[i.kind]} · {i.price_ngn ? (i.price_label ? `${i.price_label} (${naira(i.price_ngn)})` : naira(i.price_ngn)) : 'Free'} · {n} {i.price_ngn ? 'sold' : 'got it'}</p>
        <span className={'ca-pill ' + (i.status === 'live' ? '' : 'few')}><i />{i.status === 'live' ? 'Live' : 'Draft'}</span></div>
      <span className="btn btn-line">Open →</span></div> })}
      {!data.items.length ? <section className="ca-card"><p style={{ margin: 0, ...dim }}>Nothing yet. Tap “Add new” to add a course, PDF, video or link, free or paid.</p></section> : null}</div> : null}

    {tab === 'sales' ? <>
      <div className="ca-nums"><div><b>{paid.filter((o) => o.amount > 0).length}</b><span>paid</span></div><div><b>{naira(money)}</b><span>taken (before Paystack’s fee)</span></div><div><b>{paid.filter((o) => o.amount === 0).length}</b><span>got it free</span></div></div>
      <section className="ca-card" style={{ maxWidth: 900 }}>
        <div className="ca-ph"><input className="input" type="search" placeholder="Search name, email or reference" value={find} onChange={(e) => setFind(e.target.value)} /><select className="input" value={only} onChange={(e) => setOnly(e.target.value)} style={{ maxWidth: 260 }}><option value="">Everything</option>{data.items.map((i) => <option key={i.id} value={i.id}>{i.title}</option>)}</select></div>
        {data.orders.filter((o) => (!only || String(o.item_id) === only) && (!find || [o.name, o.email, o.reference].some((v) => String(v).toLowerCase().includes(find.toLowerCase())))).slice(0, 300).map((o) => <div key={o.id} className="ca-row" style={{ gridTemplateColumns: 'minmax(0,1fr) auto' }}>
          <div><b>{o.name}</b><p>{(byItem[o.item_id] || {}).title} · {o.email} · {o.reference}{o.coupon ? ' · code ' + o.coupon : ''} · {when(o.paid_at || o.created_at)}</p></div>
          <span className={'ca-pill ' + (o.status === 'paid' ? '' : 'few')} style={{ marginTop: 0 }}>{o.status === 'paid' ? (o.amount ? 'Paid ' + naira(o.amount) : 'Free') : 'Not paid'}</span></div>)}
        {!data.orders.length ? <p style={dim}>No one has bought or claimed anything yet.</p> : <p className="ca-key">Check a name here before you let someone into a WhatsApp group. “Not paid” means they opened Paystack but didn’t finish.</p>}
      </section></> : null}

    {tab === 'codes' ? <section className="ca-card sh-g" style={{ maxWidth: 860 }}>
      <h2>New discount code</h2>
      <div className="sh-3"><label className="ca-l">Code<input className="input" value={cp.code} onChange={(e) => setCp({ ...cp, code: e.target.value.toUpperCase() })} placeholder="e.g. LAUNCH20" /></label>
        <label className="ca-l">% off (100 = free)<input className="input" type="number" min={1} max={100} value={cp.percent} onChange={(e) => setCp({ ...cp, percent: e.target.value })} /></label>
        <label className="ca-l">For<select className="input" value={cp.item_id} onChange={(e) => setCp({ ...cp, item_id: e.target.value })}><option value="">Everything</option>{data.items.map((i) => <option key={i.id} value={i.id}>{i.title}</option>)}</select></label>
        <label className="ca-l">How many times (empty = no limit)<input className="input" type="number" min={1} value={cp.max_uses} onChange={(e) => setCp({ ...cp, max_uses: e.target.value })} /></label>
        <label className="ca-l">Last day (optional)<input className="input" type="date" value={cp.expires} onChange={(e) => setCp({ ...cp, expires: e.target.value })} /></label></div>
      <div><button className="btn btn-green" disabled={!!busy} onClick={async () => { if (await run('cp', () => post({ action: 'coupon-add', coupon: cp }), 'Code added.')) { setCp({ code: '', percent: 20, item_id: '', max_uses: '', expires: '' }); router.refresh() } }}>{busy === 'cp' ? 'Adding…' : 'Add code'}</button></div>
      {data.coupons.map((c) => <div key={c.id} className="ca-row" style={{ gridTemplateColumns: 'minmax(0,1fr) auto' }}><div><b>{c.code} · {c.percent}% off</b><p>{c.item_id ? (byItem[c.item_id] || {}).title : 'Everything'} · used {c.used}{c.max_uses ? ` of ${c.max_uses}` : ''}{c.expires_at ? ' · until ' + new Date(c.expires_at).toLocaleDateString('en-GB') : ''}</p></div>
        <span style={{ display: 'flex', gap: 6 }}><button className="btn btn-line" onClick={async () => { if (await run('c', () => post({ action: 'coupon-set', id: c.id, active: !c.active }))) router.refresh() }}>{c.active ? 'Turn off' : 'Turn on'}</button>
          <button className="ca-x" aria-label={'Delete ' + c.code} onClick={async () => { if (window.confirm('Delete ' + c.code + '?') && await run('c', () => post({ action: 'coupon-delete', id: c.id }))) router.refresh() }}>×</button></span></div>)}
      <p className="ca-key">Codes work only on Courses & resources items. Anatomy of Creation has its own price in Course & links.</p>
    </section> : null}
    <style dangerouslySetInnerHTML={{ __html: CSS }} />
  </>)
}

// one item's numbers: visits, buyers, money, codes used, and the people
function Stats({ i, data, back, edit, share }) {
  const os = data.orders.filter((o) => o.item_id === i.id), paid = os.filter((o) => o.status === 'paid'), money = paid.reduce((n, o) => n + o.amount, 0)
  const days = data.days.filter((d) => d.item_id === i.id), week = days.slice(-7).reduce((n, d) => n + d.views, 0), max = Math.max(1, ...days.map((d) => d.views))
  const pct = (a, b) => (b ? Math.round((a / b) * 100) : 0), codes = [...new Set(paid.map((o) => o.coupon).filter(Boolean))]
  return (<div style={{ maxWidth: 900 }}>
    <div className="sh-top"><button className="btn btn-line" onClick={back}>← All courses & links</button>
      <span style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>{i.status === 'live' ? <><a className="btn btn-line" href={'/courses/' + i.slug} target="_blank" rel="noopener">View page ↗</a>
        <button className="btn btn-line" onClick={() => { navigator.clipboard.writeText(share(i.slug)); toast('Share link copied.') }}>Copy share link</button></> : null}
        <button className="btn btn-green" onClick={() => edit(i)}>Edit</button></span></div>
    <h1 className="d" style={{ margin: '0 0 6px' }}>{i.title}</h1>
    <p style={{ margin: '0 0 14px', ...dim }}>{data.kinds[i.kind]} · {i.price_ngn ? (i.price_label ? `${i.price_label} (${naira(i.price_ngn)})` : naira(i.price_ngn)) : 'Free'} · {i.status === 'live' ? share(i.slug) : 'Draft (hidden)'}</p>
    <div className="ca-nums">
      <div><b>{i.views || 0}</b><span>page visits</span><small>{week} this week</small></div>
      <div><b>{paid.length}</b><span>{i.price_ngn ? 'bought it' : 'got it'}</span><small>{pct(paid.length, i.views)}% of visits</small></div>
      {i.price_ngn ? <><div><b style={{ fontSize: 30 }}>{naira(money)}</b><span>taken (before Paystack’s fee)</span></div><div><b>{os.length - paid.length}</b><span>started paying, didn’t finish</span></div></> : null}
      {codes.length ? <div><b>{paid.filter((o) => o.coupon).length}</b><span>used a code</span><small>{codes.join(', ')}</small></div> : null}
    </div>
    <section className="ca-card" style={{ marginBottom: 14 }}><h2>Visits, last 30 days</h2>
      {days.length ? <div className="sh-bars" aria-label="Visits per day">{days.map((d) => <span key={d.day} title={`${d.day}: ${d.views}`} style={{ height: Math.max(4, (d.views / max) * 100) + '%' }} />)}</div> : <p style={{ margin: 0, ...dim }}>No visits yet. Share the link to start.</p>}</section>
    <section className="ca-card"><h2>People</h2>
      {os.map((o) => <div key={o.id} className="ca-row" style={{ gridTemplateColumns: 'minmax(0,1fr) auto' }}><div><b>{o.name}</b><p>{o.email} · {o.reference}{o.coupon ? ' · code ' + o.coupon : ''} · {when(o.paid_at || o.created_at)}</p></div>
        <span className={'ca-pill ' + (o.status === 'paid' ? '' : 'few')} style={{ marginTop: 0 }}>{o.status === 'paid' ? (o.amount ? 'Paid ' + naira(o.amount) : 'Free') : 'Not paid'}</span></div>)}
      {!os.length ? <p style={{ margin: 0, ...dim }}>No one yet.</p> : null}</section>
    <style dangerouslySetInnerHTML={{ __html: CSS }} />
  </div>)
}

const CSS = `
.ca-hero{display:flex;justify-content:space-between;gap:14px;align-items:center;flex-wrap:wrap;margin:4px 0 14px}.ca-hb{display:flex;gap:8px;flex-wrap:wrap}
.ca-pill{display:inline-flex;gap:8px;align-items:center;margin-top:8px;padding:7px 13px;border-radius:999px;background:rgba(143,227,106,.12);color:var(--green);font-weight:700;font-size:13.5px}.ca-pill i{width:8px;height:8px;border-radius:50%;background:currentColor}.ca-pill.few,.ca-pill.bonus{background:rgba(255,201,77,.12);color:#ffc94d}.ca-pill.closed{background:rgba(255,138,138,.12);color:#ff8a8a}
.ca-tabs{display:flex;gap:4px;flex-wrap:nowrap;overflow-x:auto;margin:0 0 16px;border-bottom:1px solid var(--line)}.ca-tab{flex:none;padding:10px 14px;border:0;border-bottom:2px solid transparent;margin-bottom:-1px;background:none;color:var(--dim);font:700 14.5px inherit;cursor:pointer}.ca-tab.on{color:var(--paper);border-color:var(--green)}.ca-tab i{font-style:normal;margin-left:6px;padding:1px 7px;border-radius:99px;background:var(--raise);font-size:12px}
.ca-nums{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin-bottom:14px}.ca-nums div{padding:16px;border-radius:20px;background:var(--raise);border:1px solid var(--line)}.ca-nums b{display:block;font-family:var(--display);font-stretch:80%;font-weight:900;font-size:40px;line-height:1}.ca-nums span{font-size:13.5px;color:var(--dim)}.ca-nums small{display:block;margin-top:6px;font-size:12.5px;color:var(--green)}
.ca-two{display:grid;gap:14px;align-items:start}@media(min-width:900px){.ca-two{grid-template-columns:1.25fr .75fr}}
.ca-card{padding:18px;border-radius:20px;background:var(--raise);border:1px solid var(--line)}.ca-card h2{margin:0 0 10px;font-size:18px}
.ca-row{display:grid;grid-template-columns:38px minmax(0,1fr) auto;gap:12px;align-items:center;padding:11px 2px;border-bottom:1px solid var(--line)}.ca-row b{font-size:15px}.ca-row p{margin:2px 0 0;font-size:13px;color:var(--dim)}
.ca-av{width:38px;height:38px;border-radius:50%;background:var(--raise2,rgba(242,239,233,.08));display:grid;place-items:center;font-weight:800;font-size:13.5px}
.ca-dots{display:flex;gap:4px}.ca-dots i{width:12px;height:12px;border-radius:50%;background:rgba(242,239,233,.14)}.ca-dots i.on{background:var(--green)}
.ca-pr{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:8px;align-items:center}.ca-x{width:30px;height:30px;border-radius:50%;border:1px solid var(--line);background:transparent;color:var(--dim);cursor:pointer;font-size:16px}
.ca-ph{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:6px}.ca-ph input{flex:1;min-width:200px}.ca-key{margin:10px 0 0;font-size:13px;color:var(--dim)}
.ca-fb{padding:14px;border-radius:16px;background:rgba(242,239,233,.05);margin-bottom:10px;font-size:14.5px;line-height:1.5;white-space:pre-wrap}.ca-fb span{display:block;margin-top:6px;font-size:12.5px;color:var(--dim)}
.ca-more{margin-top:10px;padding:0;border:0;background:none;color:var(--green);font:700 14px inherit;cursor:pointer}
.ca-url{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;padding:12px 14px;border-radius:14px;background:rgba(242,239,233,.05);font-size:17px}
.ca-msg{padding:12px 14px;border-radius:14px;border:1px solid var(--line);font-size:14.5px;color:var(--dim)}.ca-msg .ca-more{margin:0 0 0 6px}
.ca-l{display:grid;gap:6px;font-size:14px}.ca-up{display:flex;justify-content:space-between;gap:10px;align-items:center;flex-wrap:wrap;padding:12px 0;border-bottom:1px solid var(--line)}.ca-up p{margin:2px 0 0;font-size:13px;color:var(--dim)}.ca-up label.btn{cursor:pointer}.ca-up label.dis{opacity:.5;pointer-events:none}.ca-part{display:grid;gap:8px;padding:12px;border-radius:14px;border:1px solid var(--line)}@media(min-width:760px){.ca-part{grid-template-columns:1fr 1fr}.ca-part textarea{grid-column:1/-1}}
.sh-top{display:flex;justify-content:space-between;gap:12px;align-items:center;flex-wrap:wrap;margin:4px 0 14px}
.sh-g{display:grid;gap:12px;margin-bottom:14px}.sh-g h2{margin:0}.sh-3{display:grid;gap:10px;grid-template-columns:repeat(auto-fit,minmax(190px,1fr))}
.sh-file{display:grid;gap:8px;grid-template-columns:minmax(0,1fr) auto;align-items:center;padding:10px 0;border-bottom:1px solid var(--line)}.sh-file .input{grid-column:1/-1}@media(min-width:760px){.sh-file{grid-template-columns:minmax(0,1.2fr) minmax(0,1fr) auto}.sh-file .input{grid-column:auto}}
.sh-fs{font-size:13px;color:var(--dim);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.sh-file label.btn{cursor:pointer}.sh-file label.dis{opacity:.5;pointer-events:none}
.sh-faq{display:grid;gap:6px;grid-template-columns:minmax(0,1fr) auto;align-items:start}.sh-faq textarea{grid-column:1}.sh-faq .ca-x{grid-row:1}
.sh-list{display:grid;gap:12px;max-width:900px}.sh-it{display:grid;grid-template-columns:96px minmax(0,1fr) auto;gap:14px;align-items:center}.sh-it img,.sh-ph{width:96px;height:52px;border-radius:10px;object-fit:cover;background:var(--raise2,rgba(242,239,233,.08))}
.sh-click{cursor:pointer;text-decoration:none;color:inherit}.sh-click:hover{border-color:var(--green)}.sh-bars{display:flex;align-items:flex-end;gap:3px;height:110px}.sh-bars span{flex:1;min-width:3px;max-width:26px;border-radius:3px 3px 0 0;background:var(--green);opacity:.85}
.sh-it b{font-size:16px}.sh-it p{margin:2px 0 6px;font-size:13.5px;color:var(--dim)}.sh-it .ca-pill{margin-top:0}
@media(max-width:620px){.sh-it{grid-template-columns:64px minmax(0,1fr)}.sh-it>span:last-child{grid-column:1/-1}.sh-it img,.sh-ph{width:64px;height:40px}}
`
