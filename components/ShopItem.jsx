'use client'
// olexweb.com/courses/<slug>: one item's sales page, the buy box, and (for someone with access) the files, link and group.
// Everything is visible without JavaScript except the buy box; the access key is kept on this phone only.
import { useEffect, useState } from 'react'
import { SHOP_CSS } from './shopCss'

async function api(body) {
  const r = await fetch('/api/shop', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
  const j = await r.json().catch(() => ({})); if (!r.ok) throw new Error(j.error || 'Something went wrong. Try again.'); return j
}
const ytId = (u) => { const m = String(u || '').match(/(?:youtube\.com\/(?:watch\?v=|embed\/|shorts\/|live\/)|youtu\.be\/)([\w-]{11})/); return m ? m[1] : null }
const ICON = { audio: '🎧', pdf: '📄', video: '🎬', file: '📦' }

export default function ShopItem({ item }) {
  const p = item.page || {}, KEY = 'shop:' + item.slug, free = item.priceNgn === 0
  const [token, setToken] = useState(null), [got, setGot] = useState(null), [ready, setReady] = useState(false)
  const [name, setName] = useState(''), [email, setEmail] = useState(''), [code, setCode] = useState(''), [codeOpen, setCodeOpen] = useState(false), [codeMsg, setCodeMsg] = useState('')
  const [old, setOld] = useState(false), [ref, setRef] = useState(''), [busy, setBusy] = useState(false), [err, setErr] = useState('')
  const button = p.button || (free ? 'Get it free' : `Get it, ${item.price}`)

  useEffect(() => {
    let t = null
    try { t = localStorage.getItem(KEY) } catch {}
    try {
      const u = new URL(window.location.href), k = u.searchParams.get('k')
      if (k) { t = k.slice(0, 64); try { localStorage.setItem(KEY, t) } catch {} }
      if (u.searchParams.get('paid') === '0') setErr('The payment didn’t go through, so you weren’t charged. Try again, or message Olaitan if money left your account.')
      if (k || u.searchParams.has('paid')) { u.searchParams.delete('k'); u.searchParams.delete('paid'); window.history.replaceState(null, '', u.pathname + u.search + u.hash) }
    } catch {}
    if (t) setToken(t)
    else api({ action: 'view', slug: item.slug }).catch(() => {})                // counted for the admin's numbers (not for people who already have it)
    setReady(true)
  }, [KEY])
  useEffect(() => {
    if (!token) return
    api({ action: 'access', slug: item.slug, token }).then((j) => { setGot(j); setErr('') }).catch((x) => { setErr(x.message); setToken(null); try { localStorage.removeItem(KEY) } catch {} })
  }, [token, item.slug, KEY])

  async function buy(e) {
    e.preventDefault(); setErr(''); setBusy(true)
    try {
      const j = await api({ action: 'buy', slug: item.slug, name, email, coupon: codeOpen ? code : '' })
      if (j.url) return window.location.assign(j.url)                       // Paystack, then back here
      try { localStorage.setItem(KEY, j.token) } catch {} setToken(j.token)
    } catch (x) { setErr(x.message) }
    setBusy(false)
  }
  async function tryCode() { setCodeMsg(''); try { const j = await api({ action: 'coupon', slug: item.slug, code }); setCodeMsg('✓ ' + j.text) } catch (x) { setCodeMsg(x.message) } }
  async function reopen(e) {
    e.preventDefault(); setErr(''); setBusy(true)
    try { const j = await api({ action: 'restore', slug: item.slug, email, reference: ref }); try { localStorage.setItem(KEY, j.token) } catch {} setToken(j.token) } catch (x) { setErr(x.message) } finally { setBusy(false) }
  }

  const box = got ? (<div className="card" aria-label="What you got">
      <span className="eyebrow"><i />Yours</span><h3>{got.name ? `Here you go, ${got.name.split(' ')[0]}.` : 'Here you go.'}</h3>
      {got.files.map((f) => <div key={f.title + f.play} className="file"><b>{ICON[f.type] || '📦'} {f.title}</b>
        {f.type === 'audio' ? <audio controls preload="none" src={f.play} /> : f.type === 'video' ? <video controls preload="none" src={f.play} /> : null}
        <span className="row">{f.type === 'pdf' ? <a className="mini" href={f.play} target="_blank" rel="noopener">Open</a> : null}<a className="mini" href={f.download} download>⬇ Download</a></span></div>)}
      {got.link ? (ytId(got.link) ? <div className="yt"><iframe src={`https://www.youtube-nocookie.com/embed/${ytId(got.link)}`} title={item.title} allow="accelerometer; encrypted-media; picture-in-picture; fullscreen" allowFullScreen loading="lazy" /></div>
        : <a className="btn wide" href={got.link} target="_blank" rel="noopener">Open it ↗</a>) : null}
      {got.whatsapp ? <a className="btn g wide" href={got.whatsapp} target="_blank" rel="noopener">Join the WhatsApp group</a> : null}
      <p className="small">To open this on another phone: tap “Already have it?” and use your email and this reference: <b>{got.reference}</b>. Or sign in to <a href="/library">My library</a> with Google (same email) to see everything you got.</p>
    </div>) : !ready || token ? <div className="card" aria-busy="true"><div className="skel" /></div>
    : old ? (<form className="card" onSubmit={reopen} aria-label="Open what you got">
      <span className="eyebrow"><i />Already have it</span><h3>Open it here</h3>
      <label className="f">The email you used<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required maxLength={120} autoComplete="email" /></label>
      <label className="f">Your reference (on your Paystack receipt, starts with shp_)<input type="text" value={ref} onChange={(e) => setRef(e.target.value)} required maxLength={40} autoCapitalize="none" spellCheck={false} placeholder="shp_…" /></label>
      {err ? <p role="alert" className="err">{err}</p> : null}
      <button type="submit" className="btn g wide" disabled={busy}>{busy ? 'Opening…' : 'Open it'}</button>
      <a className="mini" href="/library">Or sign in with Google to see My library</a>
      <button type="button" className="mini" onClick={() => { setOld(false); setErr('') }}>← Back</button>
    </form>) : (<form className="card" onSubmit={buy} aria-label={free ? 'Get it free' : 'Buy it'}>
      <span className="eyebrow"><i />{free ? 'Free' : item.price}</span><h3>{free ? 'Get it now' : 'Get it now'}</h3>
      <label className="f">Your name<input type="text" value={name} onChange={(e) => setName(e.target.value)} required minLength={2} maxLength={60} autoComplete="name" /></label>
      <label className="f">Your email{free ? '' : ' (for your Paystack receipt)'}<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required maxLength={120} autoComplete="email" /></label>
      {!free && item.coupons ? (codeOpen ? <div className="code"><input type="text" value={code} onChange={(e) => { setCode(e.target.value); setCodeMsg('') }} maxLength={30} placeholder="Discount code" aria-label="Discount code" autoCapitalize="characters" /><button type="button" className="mini" onClick={tryCode}>Apply</button>{codeMsg ? <p className="small left">{codeMsg}</p> : null}</div>
        : <button type="button" className="mini" onClick={() => setCodeOpen(true)}>Have a discount code?</button>) : null}
      {err ? <p role="alert" className="err">{err}</p> : null}
      <button type="submit" className="btn g wide" disabled={busy}>{busy ? (free ? 'Opening…' : 'Opening Paystack…') : button}</button>
      <p className="small">{free ? 'It opens right here, on this page.' : 'Secure payment by Paystack, charged in naira. It opens right here after you pay.'}</p>
      <button type="button" className="mini" onClick={() => { setOld(true); setErr('') }}>Already have it?</button>
    </form>)

  return (<div className="shop" id="top">
    <style dangerouslySetInnerHTML={{ __html: SHOP_CSS }} />
    <header className="nav"><div className="wrap"><a className="brand" href="/">Olexweb</a><a className="lnk" href="/courses">All courses & resources</a><a className="btn" href="#get">{got ? 'Open it' : free ? 'Get it free' : 'Get it'}</a></div></header>
    <main>
      <section className="hero"><div className="wrap herogrid">
        <div>
          <span className="eyebrow"><i />{item.kindLabel}</span>
          <h1 className="disp">{item.title}</h1>
          {item.tagline ? <p className="lead">{item.tagline}</p> : null}
          <div className="proof"><span>{free ? 'Free' : item.price}</span>{item.files.length ? <span>{item.files.length} {item.files.length === 1 ? 'file' : 'files'}</span> : null}{item.hasGroup ? <span>Private WhatsApp group</span> : null}<span>Opens on this page</span></div>
          <a className="btn g" href="#get">{got ? 'Open it' : button}</a>
        </div>
        {item.cover ? <img className="cover" src={item.cover} alt="" /> : null}
      </div></section>
      {p.about ? <section className="s"><div className="wrap narrow"><span className="eyebrow"><i />What it’s about</span>{p.about.split(/\n\s*\n/).map((x, i) => <p key={i} className="body">{x}</p>)}</div></section> : null}
      {p.gets && p.gets.length ? <section className="s alt"><div className="wrap"><span className="eyebrow"><i />What you’ll get</span><h2 className="disp">What you walk away with</h2>
        <ul className="gets">{p.gets.map((t, i) => <li key={t}><span className="n">{String(i + 1).padStart(2, '0')}</span>{t}</li>)}</ul>
        {item.files.length || item.hasLink || item.hasGroup ? <div className="inside"><b>What’s inside</b>{item.files.map((f) => <span key={f.title}>{ICON[f.type] || '📦'} {f.title}</span>)}{item.hasLink ? <span>🔗 A private link</span> : null}{item.hasGroup ? <span>💬 The private WhatsApp group</span> : null}</div> : null}
      </div></section> : null}
      {p.forWho && p.forWho.length ? <section className="s"><div className="wrap"><span className="eyebrow"><i />Who it’s for</span><div className="chips">{p.forWho.map((x) => <span key={x}>{x}</span>)}</div></div></section> : null}
      <section className="s get" id="get"><div className="wrap getgrid">
        <div><span className="eyebrow"><i />{got ? 'Yours' : 'Get it'}</span><h2 className="disp">{got ? 'It’s all here.' : free ? 'Free. Right here.' : `${item.price}. Yours to keep.`}</h2>
          <p className="body">{got ? 'Come back to this page any time on this phone.' : 'Pay once and it opens on this page straight away. Nothing to wait for.'}</p></div>
        {box}
      </div></section>
      {p.faq && p.faq.length ? <section className="s"><div className="wrap narrow"><span className="eyebrow"><i />Questions</span>{p.faq.map((x) => <details key={x.q} className="faq"><summary>{x.q}</summary><p>{x.a}</p></details>)}</div></section> : null}
      <section className="final"><div className="wrap"><p className="disp">{item.title}</p><a className="btn g" href="#get">{got ? 'Open it' : button}</a></div></section>
    </main>
    <footer className="foot"><div className="wrap"><a href="/courses">All courses & resources</a><a href="/">olexweb.com</a><a href="/privacy">Privacy</a><a href="/terms">Terms</a><small>© {new Date().getFullYear()} Olaitan Adebayo</small></div></footer>
  </div>)
}
