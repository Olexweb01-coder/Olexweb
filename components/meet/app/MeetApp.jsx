'use client'
// The signed-in Olexweb Meet app (Install 58): a menu on every screen (a drawer on phones), the bell top-right,
// light and dark, celebrations for every milestone, What's new, and the pages. Everything comes from /api/meet/home.
import { useCallback, useEffect, useRef, useState } from 'react'
import { I } from './icons'
import { api, homePath, pathFor, linkFor, onMeetApp, Ring, Sheet, JoinBox, cached, remember, fresh, forgetCache, PATHS } from './ui'
import { InstallButton, InstallSteps } from './Install'
import HomePage from './HomePage'
import MeetingsPage from './MeetingsPage'
import EarnPage from './EarnPage'
import ProfilePage from './ProfilePage'
import LeadersPage from './LeadersPage'
import HelpPage, { SettingsPage, BillingPage } from './HelpPage'
import Celebrate from './Celebrate'
import Tour, { startTour } from './Tour'
import CommunityPage from './CommunityPage'                                  // Install 74: Community inside the app
import { lockedFor, askPro } from './ProLock'
import Announce, { announceDue, ANNOUNCE, openWhatsNew } from './Announce'
import WhyCard from '../WhyCard'                                      // why something can't work, and the way out
import { PushAsk } from './PushCard'                                     // phone notifications: the one-time ask

const PAGES = [['home', 'Home', 'home'], ['meetings', 'Meetings', 'cal'], ['room', 'My room', 'door'], ['notes', 'Recordings and notes', 'spark'],
  ['-Grow'], ['profile', 'My profile', 'user'], ['leaders', 'Leaderboard', 'trophy'], ['community', 'Community', 'users'], ['earn', 'Earn', 'wallet'], ['-More'], ['billing', 'Billing', 'coin'], ['help', 'Help', 'help'], ['whatsnew', 'What’s new', 'rocket'], ['settings', 'Settings', 'gear']]
// forget the copy of the app the phone keeps for opening fast (public/meet/sw.js): on signing out
function forgetPage() { forgetCache(); try { if (navigator.serviceWorker && navigator.serviceWorker.controller) navigator.serviceWorker.controller.postMessage('forget-page'); return caches.delete('olexweb-meet-page-v1').catch(() => {}) } catch { return Promise.resolve() } }
const HOME = '/api/meet/home'
let ahead = false
const ALIAS = { dashboard: 'home', '': 'home', whatsnew: 'home' }

export default function MeetApp(props) { return <><MeetAppMain {...props} /><WhyCard /></> }
function MeetAppMain({ user, meetings: initial, pricing, morePast = 0, notice = '' }) {
  const [page, setPage] = useState('home'), [drawer, setDrawer] = useState(false), [theme, setTheme] = useState('dark')
  const [h, setH] = useState(null), [list, setList] = useState(initial || []), [bell, setBell] = useState(false), [toast, setToast] = useState(notice || ''), [newMenu, setNewMenu] = useState(false)
  const [touring, setTouring] = useState(false)   // while the tour is open, badges and news wait until it ends
  const [queue, setQueue] = useState([]), [news, setNews] = useState(null), [install, setInstall] = useState(null), [ann, setAnn] = useState(null)   // ann: Install 67 (null = not checked yet)
  const load = useCallback(async () => {
    try {
      const d = await api('/api/meet/home'); setH(d)
      remember(HOME, { ...d, celebrate: { welcome: false, badges: [], level: null }, news: null, uid: user.id }, true)   // kept for the next open (no pop-ups from the old copy)
      if (!ahead) { ahead = true; setTimeout(() => { for (const p of [PATHS.leaders, PATHS.community]) fresh(p, true).catch(() => {}) }, 1500) }   // the public tabs' data, fetched ahead once a visit so they open at once
    }
    catch (e) { if (e && e.status === 401) { let again = false; try { again = Date.now() - Number(sessionStorage.getItem('meet-relogin') || 0) < 60_000; sessionStorage.setItem('meet-relogin', String(Date.now())) } catch {} if (!again) { await forgetPage(); location.reload() } } }   // signed out meanwhile (an old copy opened from the phone): show the real page
  }, []) // eslint-disable-line react-hooks/exhaustive-deps
  const refresh = useCallback(async () => { try { setList((await api('/api/meet/mine', { action: 'list' })).meetings) } catch {} }, [])
  useEffect(() => {
    try { const t = localStorage.getItem('meet-theme'); if (t === 'light' || t === 'dark') setTheme(t) } catch {}
    const go = () => { const k = location.hash.slice(1); if (k === 'whatsnew') { history.replaceState(null, '', location.pathname + location.search); setAnn('all') } if (k === 'room') { history.replaceState(null, '', location.pathname + location.search); openRoom() }   // a saved #room link opens the room instead of an empty page
      const p = k === 'room' ? 'home' : ALIAS[k] ?? k; setPage(PAGES.some((x) => x[0] === p) ? p : 'home'); setDrawer(false); setBell(false) }
    go(); window.addEventListener('hashchange', go)
    const wn = () => { setDrawer(false); setAnn('all') }; window.addEventListener('meet:whatsnew', wn)   // Install 71: What's new, any time
    const kept = cached(HOME); if (kept && kept.uid === user.id) setH(kept)   // the last home screen at once; the fresh one replaces it
    load(); refresh()                                                       // the list too: the page may have opened from the phone's copy
    const sp = new URLSearchParams(location.search)
    if (sp.get('paid')) { setToast(sp.get('paid') === '1' ? (sp.get('member') ? 'Payment received. Welcome to the community!' : 'Payment received. Thank you!') : 'The payment didn’t go through. Nothing was charged.'); history.replaceState(null, '', location.pathname + location.hash) }
    const then = sp.get('then')                                              // after signing in from "New meeting": carry on
    if (then) { history.replaceState(null, '', location.pathname); if (then === 'start') startNow(); if (then === 'start-audio') startNow('audio'); if (then === 'schedule') { location.hash = 'meetings'; setTimeout(() => window.dispatchEvent(new Event('meet:schedule')), 300) } }
    if (onMeetApp() && 'serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch(() => {})
    const nz = sp.get('nz'); if (nz) { sp.delete('nz'); history.replaceState(null, '', location.pathname + (sp.toString() ? '?' + sp : '') + location.hash) }
    api('/api/meet/push', { action: 'open', nz: nz || undefined }).catch(() => {})   // "came back" for the notifications agent
    const p = (e) => { e.preventDefault(); setInstall(e) }; window.addEventListener('beforeinstallprompt', p)
    return () => { window.removeEventListener('meet:whatsnew', wn); window.removeEventListener('hashchange', go); window.removeEventListener('beforeinstallprompt', p) }
  }, [load])
  useEffect(() => { if (!toast) return; const t = setTimeout(() => setToast(''), 6000); return () => clearTimeout(t) }, [toast])
  // celebrations first (once each), then What's new
  useEffect(() => {
    if (!h) return
    const c = h.celebrate, q = []
    if (c.welcome) q.push({ kind: 'welcome', badges: c.badges, level: h.level })
    else {
      if (c.badges.length) q.push({ kind: 'badges', badges: c.badges, level: h.level })
      if (c.level) q.push({ kind: 'level', level: h.level })
    }
    setQueue(q)
    setNews(h.news && !c.welcome ? h.news : null)
    setAnn((a) => (a === null ? announceDue() : a))   // once per page load
    if (c.welcome && h.news) api('/api/meet/home', { action: 'seen', news: h.news.id }).catch(() => {})   // the welcome already says what's new
  }, [h])
  function closeCelebration() {
    const c = queue[0], rest = queue.slice(1); setQueue(rest)
    api('/api/meet/home', { action: 'seen', badges: c.kind !== 'level', level: h.level.level, welcome: c.kind === 'welcome' }).catch(() => {})
  }
  function closeNews() { api('/api/meet/home', { action: 'seen', news: news.id }).catch(() => {}); setNews(null) }
  function toggleTheme() { const t = theme === 'dark' ? 'light' : 'dark'; setTheme(t); try { localStorage.setItem('meet-theme', t) } catch {} }
  async function openBell() { setBell((b) => !b); if (h && h.dash.unread) { api('/api/meet/dash', { action: 'read' }).catch(() => {}); setH({ ...h, dash: { ...h.dash, unread: 0 } }) } }
  async function openRoom() {
    setDrawer(false)
    try { const r = await api('/api/meet/mine', { action: 'room' }); try { await navigator.clipboard.writeText(location.origin + (onMeetApp() ? '/' : '/meet/r/') + r.handle) } catch {} location.assign(pathFor(r.code)) }
    catch (e) { setToast(e.message) }
  }
  async function startNow(mode = 'audio') {
    setNewMenu(false)
    try { const r = await api('/api/meet/mine', { action: 'create', mode, kind: 'instant', title: `${(user.name || '').split(' ')[0] || 'My'}’s ${mode === 'audio' ? 'call' : 'meeting'}` }); location.assign(pathFor(r.code)) }
    catch (e) { setToast(e.message) }
  }
  function nav(p) { if (p === 'room') return openRoom(); location.hash = p === 'home' ? 'home' : p }
  async function signOut() { forgetPage(); await api('/api/meet/me', { action: 'sign-out' }).catch(() => {}); location.assign(homePath()) }

  const lvl = h ? h.level : null, me = h ? h.me : { name: user.name, picture: user.picture }, unread = h ? h.dash.unread : 0
  const ctx = { user, h, me, list, setList, refresh, reload: load, setToast, nav, startNow, openRoom, pricing, morePast, newMeeting: () => setNewMenu(true), theme, toggleTheme, signOut, install, setInstall }
  return (<div className="ma" id="meet-app" data-theme={theme}>   {/* id: the service worker keeps only this signed-in page (public/meet/sw.js) */}
    <div className="mesh" aria-hidden="true" />
    <div className={'app' + (drawer ? ' drawer' : '')}>
      <div className="scrim" onClick={() => setDrawer(false)} />
      <aside className="sb" aria-label="Menu">
        <a className="brand" href={homePath()}><img src="/meet/logo-96.png" alt="" /><span>Olexweb <b>Meet</b></span></a>
        <button className="btn newbtn" onClick={() => { setDrawer(false); setNewMenu(true) }}><I n="plus" />New meeting</button>
        {PAGES.map((p) => p[0].startsWith('-') ? <div key={p[0]} className="sl">{p[0].slice(1)}</div>
          : <a key={p[0]} className={'nl' + (page === p[0] ? ' on' : '')} href={'#' + p[0]} aria-current={page === p[0] ? 'page' : undefined} onClick={(e) => { if (p[0] === 'room') { e.preventDefault(); openRoom() } else if (p[0] === 'whatsnew') { e.preventDefault(); openWhatsNew() } else setDrawer(false) }}>
            <span className="ni"><I n={p[2]} /></span>{p[1]}{p[0] === 'leaders' && h && h.rank ? <span className="new">#{h.rank.rank}</span> : null}{p[0] === 'earn' && h && h.dash.pricing.on ? <span className="new">New</span> : null}</a>)}
        <a className="me" href="#profile" onClick={() => setDrawer(false)}><Ring pct={lvl ? lvl.pct : 0} level={lvl ? lvl.level : null} name={me.name} picture={me.picture} />
          <span><b>{me.name}</b><small>{lvl ? `${lvl.title} · ${lvl.xp.toLocaleString()} XP` : ' '}</small></span></a>
      </aside>
      <main className="main" id="main">
        <div className="top">
          <button className="ib menu-btn" aria-label="Open the menu" aria-expanded={drawer} onClick={() => setDrawer(true)}><I n="menu" /></button>
          <a className="brand tb-brand" href={homePath()}><img src="/meet/logo-96.png" alt="" />Meet</a>
          <JoinBox />
          <span className="grow" style={{ flex: 1 }} />
          <InstallButton />
          <button className="ib theme-btn" aria-label={theme === 'dark' ? 'Switch to light' : 'Switch to dark'} onClick={toggleTheme}><I n="sun" /></button>
          <button className="ib" aria-label={unread ? `${unread} new notifications` : 'Notifications'} aria-expanded={bell} onClick={openBell}><I n="bell" />{unread ? <span className="dot">{unread > 9 ? '9+' : unread}</span> : null}</button>
          <a className="topav" href="#profile"><Ring pct={lvl ? lvl.pct : 0} name={me.name} picture={me.picture} /><span>{(me.name || '').split(' ')[0]}</span></a>
        </div>
        {bell ? <Notifications h={h} onClose={() => setBell(false)} nav={nav} /> : null}
        {h && h.pause && h.pause.restricted ? <Paused p={h.pause} reload={load} setToast={setToast} /> : null}
        <div className="page on" key={page}>
          {page === 'home' ? <HomePage ctx={ctx} /> : page === 'meetings' || page === 'notes' ? <MeetingsPage ctx={ctx} notes={page === 'notes'} /> : page === 'earn' ? <EarnPage ctx={ctx} />
            : page === 'profile' ? <ProfilePage ctx={ctx} /> : page === 'leaders' ? <LeadersPage ctx={ctx} /> : page === 'community' ? <CommunityPage ctx={ctx} /> : page === 'help' ? <HelpPage ctx={ctx} /> : page === 'settings' ? <SettingsPage ctx={ctx} /> : page === 'billing' ? <BillingPage ctx={ctx} /> : null}
        </div>
      </main>
    </div>
    {newMenu ? <Sheet title="New meeting" onClose={() => setNewMenu(false)}>
      <button className="opt" onClick={() => startNow('audio')}><span className="ni bg-b"><I n="mic" /></span><span><b>Start a meeting now</b><br /><small>Audio first, light on data. You can still share your screen</small></span></button>
      <button className="opt" onClick={() => { if (lockedFor(h)) { setNewMenu(false); askPro(h, 'Video meetings'); return } startNow('video') }}><span className="ni bg-g"><I n="video" /></span><span><b>Start a video meeting now</b>{lockedFor(h) ? <b className="probadge">PRO</b> : null}<br /><small>Everyone can turn on their camera</small></span></button>
      <button className="opt" onClick={() => { setNewMenu(false); openRoom() }}><span className="ni bg-v"><I n="door" /></span><span><b>Open my room</b><br /><small>Your own link that never changes</small></span></button>
      <button className="opt" onClick={() => { setNewMenu(false); location.hash = 'meetings'; setTimeout(() => window.dispatchEvent(new Event('meet:schedule')), 50) }}><span className="ni bg-o"><I n="cal" /></span><span><b>Schedule a meeting</b><br /><small>Pick a time, share the invite</small></span></button>
    </Sheet> : null}
    {queue.length && !touring ? <Celebrate c={queue[0]} me={me} onClose={closeCelebration} /> : null}
    {!queue.length && !touring && news ? <WhatsNew news={news} onClose={closeNews} /> : null}
    <InstallSteps />
    {!queue.length && !touring && !news && ann ? <Announce all={ann === 'all'} onClose={() => setAnn(false)} onTour={startTour} /> : null}
    <Tour ready={!!h && !queue.length && !news && ann === false && new Date(h.me.since || 0) >= new Date(ANNOUNCE.newFrom)} setDrawer={setDrawer} onOpen={setTouring} />   {/* the tour starts by itself for new accounts; others open it from Help or the update */}
    <PushAsk ready={!!h && !touring && !queue.length && !news && ann === false && page !== 'settings'} waitTour={!!h && new Date(h.me.since || 0) >= new Date(ANNOUNCE.newFrom)} setToast={setToast} />
    {toast ? <p className="toast" role="status">{toast}</p> : null}
  </div>)
}

function Notifications({ h, onClose, nav }) {
  const close = useRef(onClose); close.current = onClose
  useEffect(() => { const k = (e) => { if (e.key === 'Escape') close.current() }; document.addEventListener('keydown', k); return () => document.removeEventListener('keydown', k) }, [])
  if (!h) return null
  const icon = { soon: ['clock', 'bg-o'], streak: ['flame', 'bg-y'], best: ['rocket', 'bg-g'], rank: ['trophy', 'bg-y'], spot: ['star', 'bg-v'], public: ['user', 'bg-b'] }
  return (<div className="np on" role="dialog" aria-label="Notifications">
    <h3>Notifications <button className="lnk" onClick={onClose}>Close</button></h3>
    {h.nudges.map((n, i) => <div key={'n' + i} className="nt new"><span className={'ni ' + (icon[n.kind] || ['spark', 'bg-b'])[1]}><I n={(icon[n.kind] || ['spark'])[0]} /></span><div><b>{n.title}</b><span>{n.body}</span>
      {n.code ? <div className="acts"><a className="btn go sm" href={pathFor(n.code)}>Open room</a><button className="btn sm" onClick={() => navigator.clipboard && navigator.clipboard.writeText(linkFor(n.code))}>Copy link</button></div> : null}
      {n.kind === 'public' || n.kind === 'public-auto' ? <div className="acts"><button className="btn sm" onClick={() => { onClose(); nav('profile') }}>Edit profile</button></div> : null}<small>Reminder</small></div></div>)}
    {h.dash.notices.map((n) => <div key={n.id} className={'nt' + (n.read ? '' : ' new')}><span className="ni bg-b"><I n="bell" /></span><div><b>{n.title}</b>{n.body ? <span>{n.body}</span> : null}
      {n.link ? <div className="acts"><a className="btn sm" href={n.link}>Open</a></div> : null}<small>{new Date(n.at).toLocaleString(undefined, { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })}</small></div></div>)}
    {!h.nudges.length && !h.dash.notices.length ? <p className="dim" style={{ padding: 12 }}>Nothing yet.</p> : null}
  </div>)
}

// Install 60: every update they haven't read, in one popup. "Got it" wakes up once they've scrolled to the end (at once
// when it all fits), and it's the only way out: no ✕, no Escape, no tap outside.
function WhatsNew({ news, onClose }) {
  const list = news.items && news.items.length ? news.items : [news], box = useRef(null), [read, setRead] = useState(false)
  useEffect(() => {
    const b = box.current; if (!b) return
    const check = () => { if (b.scrollTop + b.clientHeight >= b.scrollHeight - 8) setRead(true) }
    check(); b.addEventListener('scroll', check, { passive: true }); return () => b.removeEventListener('scroll', check)
  }, [])
  return (<Sheet title="What’s new" onClose={onClose} locked>
    <div ref={box} className="whatsnew wn-list">{list.map((n, i) => <article key={n.id} className="wn-item"><span className="pill"><i />{i === 0 ? 'New' : 'Also new'}</span><h2>{n.title}</h2>{n.body ? <p>{n.body}</p> : null}</article>)}</div>
    <div className="wn-foot"><button className="btn go" disabled={!read} onClick={onClose}>{read ? 'Got it' : 'Scroll to read it all'}</button></div>
  </Sheet>)
}

// Install 66: paused for meetings held alone. They can still use everything else; making or starting meetings waits until
// Olexweb lets them back in. One appeal at a time.
function Paused({ p, reload, setToast }) {
  const [t, setT] = useState(''), [busy, setBusy] = useState(false)
  async function send(e) {
    e.preventDefault(); setBusy(true)
    try { await api('/api/meet/dash', { action: 'appeal', text: t }); setT(''); await reload(); setToast('Sent. Olexweb will check it and tell you.') } catch (x) { setToast(x.message) } finally { setBusy(false) }
  }
  return (<section className="card paused" role="alert"><div className="ch"><h3>Your account is paused</h3></div>
    <p className="dim" style={{ marginTop: 0 }}>Nobody else joined {p.limit} of your meetings, so you can’t make or start meetings for now. Everything else still works.</p>
    {p.appealed ? <p><b>Your request was sent.</b> Olexweb will check it and tell you here.</p>
      : <form onSubmit={send} className="appeal"><label className="dim" htmlFor="appeal-t">Tell us why, and ask to be let back in</label>
        <textarea id="appeal-t" className="in" rows={3} maxLength={1000} value={t} onChange={(e) => setT(e.target.value)} placeholder="For example: I was testing my camera before my first class." />
        <div className="row-btns"><button className="btn go" disabled={busy || t.trim().length < 10}>{busy ? 'Sending…' : 'Ask to be let back in'}</button></div></form>}
  </section>)
}
