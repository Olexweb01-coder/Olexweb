'use client'
// Community inside the app (Install 74): the same public meetings, people and top hosts as the website's Community
// page, in the app's own layout for phones and computers. Search by title or host, filter by when, price and topic,
// then join, register, add to calendar or invite on WhatsApp. No messaging.
import { useEffect, useRef, useState } from 'react'
import { I } from './icons'
import { api, Avatar, Empty, naira, cached, fresh, PATHS } from './ui'
import { waText, waOpen } from '../waInvite'

const WHENS = [['', 'Any time'], ['live', 'Live now'], ['today', 'Today'], ['week', 'This week']]
const PRICES = [['', 'Free or paid'], ['free', 'Free'], ['paid', 'Paid']]
const z = (x) => new Date(x).toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '')
const google = (m) => 'https://calendar.google.com/calendar/render?' + new URLSearchParams({ action: 'TEMPLATE', text: m.title, dates: `${z(m.startsAt)}/${z(new Date(m.startsAt).getTime() + m.minutes * 60e3)}`, details: 'Join: ' + m.link, location: m.link })
const at = (iso) => new Date(iso).toLocaleString(undefined, { weekday: 'short', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })

export default function CommunityPage({ ctx }) {
  const { nav } = ctx
  const [f, setF] = useState({ q: '', when: '', price: '', topic: '' }), [d, setD] = useState(() => cached(PATHS.community)), [err, setErr] = useState(''), [busy, setBusy] = useState(() => !cached(PATHS.community))
  const timer = useRef(0)
  useEffect(() => {
    const path = '/api/meet/community?find=1&' + new URLSearchParams(Object.entries(f).filter(([, v]) => v)), had = cached(path)
    clearTimeout(timer.current); if (had) setD(had); setBusy(!had)                // seen before: shown at once, refreshed behind
    timer.current = setTimeout(() => {
      fresh(path, path === PATHS.community).then((r) => { setD(r); setErr('') }, (e) => setErr(e.message)).finally(() => setBusy(false))
    }, f.q ? 350 : 0)
    return () => clearTimeout(timer.current)
  }, [f])
  const set = (o) => setF((x) => ({ ...x, ...o })), filtered = !!(f.q || f.when || f.price || f.topic)
  const meetings = (d && d.meetings) || [], people = (d && d.people) || [], top = (d && d.top) || []
  return (<div className="wrap">
    <div className="pghead"><div><h1>Community</h1><p className="dim">Public meetings hosts chose to share. Find one by title, host or topic, then join or register.</p></div>
      <button className="btn go" onClick={() => nav('meetings')}><I n="plus" />List yours</button></div>
    <section className="card stack">
      <label className="search" style={{ maxWidth: 'none' }}><I n="search" /><input value={f.q} onChange={(e) => set({ q: e.target.value.slice(0, 60) })} placeholder="Search meetings or hosts" aria-label="Search meetings or hosts" style={{ flex: 1, minWidth: 0, border: 0, background: 'none', outline: 'none', color: 'var(--fg)', font: 'inherit' }} /></label>
      <div className="seg" role="group" aria-label="When">{WHENS.map(([k, l]) => <button key={k || 'any'} type="button" aria-pressed={f.when === k} onClick={() => set({ when: k })}>{l}</button>)}</div>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <div className="seg" role="group" aria-label="Price">{PRICES.map(([k, l]) => <button key={k || 'all'} type="button" aria-pressed={f.price === k} onClick={() => set({ price: k })}>{l}</button>)}</div>
        <select className="in" style={{ width: 'auto', minWidth: 170, flex: '1 1 170px', maxWidth: 260 }} value={f.topic} onChange={(e) => set({ topic: e.target.value })} aria-label="Topic"><option value="">All topics</option>{((d && d.topics) || []).map((t) => <option key={t} value={t}>{t}</option>)}</select>
      </div>
    </section>
    {err ? <p className="dim" role="alert">{err}</p> : null}
    <section className="card"><div className="ch"><h3>{filtered ? `Meetings${d ? ` (${meetings.length})` : ''}` : 'Live and coming up'}</h3>{busy ? <small className="dim">Loading…</small> : null}</div>
      {meetings.length ? meetings.map((m) => { const dt = m.startsAt ? new Date(m.startsAt) : null
        return (<div key={m.code} className="mrow wrap-sm"><div className={'when' + (m.live ? ' live' : '')}>{m.live ? <><b>●</b><small>Live</small></> : dt ? <><b>{dt.getDate()}</b><small>{dt.toLocaleDateString(undefined, { month: 'short' })}</small></> : <><b>–</b><small>Open</small></>}</div>
          <div className="t"><b>{m.title}</b><span>{m.live ? 'Happening now' : dt ? at(m.startsAt) : 'Open now'} · {m.host.name}{m.topic ? ' · ' + m.topic : ''} · {m.price ? naira(m.price) : 'Free'}</span></div>
          <div className="acts"><a className="btn sm go" href={m.link}>{m.live ? 'Enter now' : m.reg ? 'Register' : 'Join'}</a>
            {!m.live && m.startsAt ? <><a className="btn sm" href={google(m)} target="_blank" rel="noopener">Google Calendar</a><a className="btn sm" href={'/api/meet?calendar=1&code=' + m.code} download="meeting.ics">Apple or Outlook</a></> : null}
            <button className="btn sm" onClick={() => waOpen(waText({ title: m.title, link: m.link, live: m.live, reg: m.reg, future: !m.live && !!m.startsAt, when: dt ? at(m.startsAt) : '' }))}>Invite</button></div></div>) })
        : d ? <Empty icon="search" title={filtered ? 'Nothing matches yet' : 'No public meetings right now'}>{filtered ? 'Try another search or filter.' : 'When you schedule a meeting, tick List publicly on Community and it shows here.'}</Empty> : null}
    </section>
    {top.length ? <section className="card"><div className="ch"><h3>Top hosts this month</h3><a href="#leaders">Leaderboard</a></div>
      {top.map((x, i) => <a key={x.handle} className="mrow" href={'/meet/h/' + x.handle}><span className="when" style={{ width: 40 }}><b style={{ fontSize: 17 }}>{i + 1}</b></span><Avatar name={x.name} picture={x.picture} size={36} /><span className="t"><b>{x.name}</b><span>{x.value} h hosted</span></span></a>)}</section> : null}
    <section className="card"><div className="ch"><h3>{f.q ? `People${d ? ` (${people.length})` : ''}` : 'People'}</h3></div>
      {people.length ? people.map((p) => <a key={p.handle} className="mrow" href={'/meet/h/' + p.handle}><Avatar name={p.name} picture={p.picture} size={40} /><span className="t"><b>{p.name}</b><span>{p.bio || '@' + p.handle}{p.upcoming ? ` · ${p.upcoming} public meeting${p.upcoming === 1 ? '' : 's'}` : ''}</span></span></a>)
        : d ? <Empty icon="user" title={f.q ? 'Nobody matches that' : 'No public profiles yet'}>Turn on your public profile in My profile to appear here.</Empty> : null}
    </section>
    <p className="dim sm">Only meetings and profiles their owners chose to make public appear here. There’s no messaging: join, register or share.</p>
  </div>)
}
