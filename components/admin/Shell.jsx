'use client'
// The admin frame, Olex AI style: a collapsible sidebar (a drawer on phones) with New chat, the sections and your chats,
// and the page beside it. The look (glass, clay or neumorphic) comes from a cookie, so the first paint is already right.
import Link from 'next/link'
import { useEffect, useState } from 'react'
import { usePathname, useSearchParams, useRouter } from 'next/navigation'
import { Icon } from './icons'
import { sectionOf } from '@/lib/admin/sections'
import { Toast, toast } from './ui'
import Freshness, { RefreshButton } from './Freshness'

const setCookie = (k, v) => { document.cookie = `${k}=${v}; path=/admin; max-age=31536000; samesite=strict${location.protocol === 'https:' ? '; secure' : ''}` }

export default function Shell({ name, owner, nav, chats = [], style = 'glass', mode = 'dark', collapsed = false, version, att: att0 = null, children }) {
  const path = usePathname(), params = useSearchParams(), router = useRouter()
  const [closed, setClosed] = useState(collapsed), [drawer, setDrawer] = useState(false), [list, setList] = useState(chats)
  useEffect(() => { setList(chats) }, [chats])
  useEffect(() => { setDrawer(false) }, [path, params])                    // a drawer closes once you've picked something
  useEffect(() => { const k = (e) => { if (e.key === 'Escape') setDrawer(false) }; window.addEventListener('keydown', k); return () => window.removeEventListener('keydown', k) }, [])
  // The page behind everything (seen when scrolling past the edges) follows the light or dark mode too.
  useEffect(() => {
    const paint = () => { const el = document.querySelector('.olex'); if (!el) return; const cs = getComputedStyle(el)
      document.documentElement.style.background = cs.getPropertyValue('--page').trim() || ''; document.documentElement.style.colorScheme = cs.getPropertyValue('color-scheme') || 'dark' }
    paint(); const mq = window.matchMedia('(prefers-color-scheme: light)'); mq.addEventListener('change', paint); window.addEventListener('olex-look', paint)
    return () => { mq.removeEventListener('change', paint); window.removeEventListener('olex-look', paint) }
  }, [])
  const [md, setMd] = useState(mode)
  function flipMode() {                                                   // quick light/dark switch (Settings → Look has "Match this device")
    const now = md === 'system' ? (window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark') : md
    const next = now === 'light' ? 'dark' : 'light'
    setCookie('olex_mode', next); setMd(next); const el = document.querySelector('.olex'); if (el) el.dataset.mode = next
    setTimeout(() => window.dispatchEvent(new Event('olex-look')), 0)
  }
  // Install 38: red numbers where something needs you, red dots where something is new, and the total on the app icon
  const [att, setAtt] = useState(att0)
  useEffect(() => { setAtt(att0) }, [att0])
  const keyOf = sectionOf
  useEffect(() => {                                                     // opening a section clears its dot
    if (!owner) return
    const k = keyOf(path)
    if (!att || !att.sections[k] || !att.sections[k].fresh) return
    fetch('/admin/api/updates', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ section: k }) }).then((r) => r.json()).then((j) => { if (j && j.sections) setAtt(j) }).catch(() => {})
  }, [path, owner]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {                                                     // and stays fresh while the app is open
    if (!owner) return
    const t = setInterval(() => { if (document.visibilityState === 'visible') fetch('/admin/api/updates', { credentials: 'same-origin' }).then((r) => r.json()).then((j) => { if (j && j.sections) setAtt(j) }).catch(() => {}) }, 120000)
    return () => clearInterval(t)
  }, [owner])
  useEffect(() => {                                                     // the number on the app icon (home screen / dock)
    if (!att || typeof navigator === 'undefined' || !navigator.setAppBadge) return
    try { att.total > 0 ? navigator.setAppBadge(att.total) : navigator.clearAppBadge() } catch {}
  }, [att])
  const isChat = owner && path === '/admin', openChat = isChat ? Number(params.get('c')) || null : null
  const here = (href, also = [], not = []) => !not.some((h) => path === h || path.startsWith(h + '/')) && [href, ...also].some((h) => path === h || path.startsWith(h + '/'))
  // Install 39: the sidebar in groups; the group you're in opens by itself, and the others remember how you left them
  const groupOf = (g) => g.items.some(([href, , , , also, not]) => here(href, also, not))
  const [opened, setOpened] = useState(() => Object.fromEntries(nav.filter((x) => x && x.group).map((g) => [g.group, groupOf(g)])))
  // One group open at a time: the group of the page you're on opens and the rest close (pages outside any group keep how you left them)
  useEffect(() => { try { const saved = JSON.parse(localStorage.getItem('olex_groups') || '{}'), mine = nav.some((g) => g && g.group && groupOf(g)); setOpened((o) => { const n = { ...o }; for (const g of nav) if (g && g.group) n[g.group] = mine ? groupOf(g) : !!saved[g.group]; return n }) } catch {} }, [path]) // eslint-disable-line react-hooks/exhaustive-deps
  // The chats list folds away and shows 8 at a time, so Settings isn't pushed far down (remembered on this device)
  const [chatsOpen, setChatsOpen] = useState(true), [chatMax, setChatMax] = useState(8)
  useEffect(() => { try { if (localStorage.getItem('olex_chats') === 'closed') setChatsOpen(false) } catch {} }, [])
  function flipChats(v) { setChatsOpen(v); try { localStorage.setItem('olex_chats', v ? 'open' : 'closed') } catch {} }
  const groups = nav.filter((x) => x && x.group), anyOpen = chatsOpen || groups.some((g) => opened[g.group])
  function flipEverything() {
    const v = !anyOpen
    setOpened((o) => { const n = { ...o }; for (const g of groups) n[g.group] = v; try { localStorage.setItem('olex_groups', JSON.stringify(n)) } catch {} return n })
    if (owner) flipChats(v)
  }
  function flipGroup(id) { setOpened((o) => { const n = { ...o }; if (!o[id]) for (const k of Object.keys(n)) n[k] = false; n[id] = !o[id]; try { localStorage.setItem('olex_groups', JSON.stringify(n)) } catch {} return n }) }
  const badge = (need, fresh) => (need > 0 ? <span className="count need" title="Needs you">{need}</span> : fresh > 0 ? <span className="dot-new" title={fresh + ' new'} aria-label={fresh + ' new'} /> : null)
  const navLink = ([href, ic, label, count, also, not], sub) => { const a = (att && att.sections[keyOf(href)]) || { need: 0, fresh: 0 }, need = Math.max(count || 0, a.need)
    return <Link key={href} href={href} className={'nav-a' + (sub ? ' sub' : '')} aria-current={here(href, also, not) ? 'page' : undefined}>{Icon[ic]}<span>{label}</span>{badge(need, a.fresh)}</Link> }
  function toggle() {
    if (window.matchMedia('(max-width: 900px)').matches) { setDrawer((d) => !d); return }
    setClosed((c) => { setCookie('olex_side', c ? 'open' : 'closed'); return !c })
  }
  async function removeChat(c) {
    if (!window.confirm(`Delete “${c.title}”? This can’t be undone.`)) return
    const r = await fetch('/admin/api/assistant', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ action: 'delete-chat', chatId: c.id }) }).catch(() => null)
    if (!r || !r.ok) { toast('That chat couldn’t be deleted. Try again.'); return }
    setList((l) => l.filter((x) => x.id !== c.id)); toast('Chat deleted.')
    if (openChat === c.id) router.replace('/admin'); else router.refresh()
  }
  return (
    <div className={'olex' + (closed ? ' side-closed' : '') + (drawer ? ' drawer-on' : '')} data-style={style} data-mode={mode}>
      <div className="olex-bg" aria-hidden="true" />
      <div className="app">
        <aside className="side" aria-label="Olex AI">
          <div className="side-head">
            <Link href={owner ? '/admin' : '/admin/overview'} className="brand"><img src="/studio/mark.png" alt="" width="22" height="26" /><span>Olex AI</span></Link>
            <button type="button" className="icon-btn" onClick={toggle} aria-label="Close the sidebar">{Icon.side}</button>
          </div>
          {owner ? <Link href="/admin" className={'newchat' + (isChat && !openChat ? ' on' : '')}>{Icon.compose}New chat</Link> : null}
          {!closed && groups.length ? <div className="side-row"><p className="side-label">Menu</p><button type="button" className="side-all" onClick={flipEverything}>{anyOpen ? 'Close all' : 'Open all'}</button></div> : null}
          <nav className="side-nav" aria-label="Sections">
            {nav.map((x) => {
              if (!x.group) return navLink(x)
              if (closed) return x.items.map((it) => navLink(it))           // a narrow sidebar shows every page as an icon
              const sum = x.items.reduce((t, [href, , , count]) => { const a = (att && att.sections[keyOf(href)]) || { need: 0, fresh: 0 }; return { need: t.need + Math.max(count || 0, a.need), fresh: t.fresh + a.fresh } }, { need: 0, fresh: 0 })
              const on = !!opened[x.group]
              return <div key={x.group} className={'nav-group' + (on ? ' open' : '')}>
                <button type="button" className="nav-a nav-g" aria-expanded={on} onClick={() => flipGroup(x.group)}>{Icon[x.ic]}<span>{x.label}</span>{on ? null : badge(sum.need, sum.fresh)}<i className="chev">{Icon.chev}</i></button>
                {on ? <div className="nav-sub">{x.items.map((it) => navLink(it, true))}</div> : null}
              </div>
            })}
          </nav>
          {owner ? <div className={'side-chats' + (chatsOpen ? '' : ' shut')}>
            <button type="button" className="side-label side-fold" aria-expanded={chatsOpen} onClick={() => flipChats(!chatsOpen)}><span>Chats{list.length ? ` (${list.length})` : ''}</span><i className="chev">{Icon.chev}</i></button>
            {chatsOpen ? (list.length ? <><ul>{list.slice(0, Math.max(chatMax, list.findIndex((c) => c.id === openChat) + 1)).map((c) => (
              <li key={c.id} className={openChat === c.id ? 'on' : ''}>
                <Link href={'/admin?c=' + c.id} aria-current={openChat === c.id ? 'page' : undefined}>{c.title}</Link>
                <button type="button" aria-label={'Delete ' + c.title} onClick={() => removeChat(c)}>{Icon.close}</button>
              </li>))}</ul>
              {list.length > 8 ? <div className="side-more">{chatMax < list.length ? <button type="button" onClick={() => setChatMax(chatMax + 8)}>Show more</button> : null}{chatMax > 8 ? <button type="button" onClick={() => setChatMax(8)}>Show fewer</button> : null}</div> : null}</>
              : <p className="side-empty">Your chats with Olex AI appear here.</p>) : null}
          </div> : <div className="side-chats" />}
          <div className="side-foot">
            <RefreshButton side />
            <button type="button" className="nav-a modebtn" onClick={flipMode}>{Icon.sun}<span>Light or dark</span></button>
            <Link href="/admin/more" className="me"><img src="/v2/photos/p2.webp" alt="" width="30" height="30" /><span>{name}</span></Link>
          </div>
        </aside>
        <div className="scrim" onClick={() => setDrawer(false)} aria-hidden="true" />
        <div className="stage">
          <header className="topbar">
            <button type="button" className="icon-btn opener" onClick={toggle} aria-label="Open the sidebar" style={{ position: 'relative' }}>{Icon.menu}{att && att.total > 0 ? <span className="menu-badge">{att.total > 99 ? '99+' : att.total}</span> : null}</button>
            <span className="topbar-t">{isChat ? 'Olex AI' : ''}</span>
            <span className="topbar-end">
              {owner ? <Link href="/admin" className="icon-btn" aria-label="New chat">{Icon.compose}</Link> : null}
              <span className="phone-only"><RefreshButton /></span>
            </span>
          </header>
          <main className={'main' + (isChat ? ' main-chat' : '')} id="main">{isChat ? children : <div className="page">{children}</div>}</main>
        </div>
      </div>
      <Freshness version={version} />
      <Toast />
    </div>
  )
}
