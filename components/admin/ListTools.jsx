'use client'
// Long lists in the admin, made easy on a phone: 10 at a time, a search box, jump to a date, and (where the cards are big)
// each card folds to one line, with Open all / Close all. Used by any list: const L = useList(items, { text, date, fold })
import { useState } from 'react'

const dayOf = (d) => { if (!d) return ''; const x = new Date(d); return isNaN(x) ? '' : x.toLocaleDateString('en-CA', { timeZone: 'Africa/Lagos' }) }
const nice = (d) => new Date(d + 'T12:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })

// items: the full list. text(x): words to search. date(x): the date to jump to (optional). id(x): a stable key.
// pin(x): true for one to always show first (a link to it). search: false when the page already has its own search box. per: how many at a time (10). fold: true to fold each card to one line. min: below this many, no tools show at all.
export function useList(items, { text = () => '', date = null, id = (x) => x.id, per = 10, fold = false, min = 11, label = 'item', search = true, pin = null, plural = null } = {}) {
  const [find, setFind] = useState(''), [onDay, setOnDay] = useState(''), [page, setPage] = useState(0), [open, setOpen] = useState({})
  const all = pin ? [...(items || []).filter(pin), ...(items || []).filter((x) => !pin(x))] : (items || []), used = all.length >= min || find || onDay
  const [seen, setSeen] = useState(all.length)
  if (seen !== all.length) { setSeen(all.length); setPage(0) }                // a filter on the page changed the list: back to page 1
  const needle = find.trim().toLowerCase()
  const shown = !used ? all : all.filter((x) => (!needle || String(text(x) || '').toLowerCase().includes(needle)) && (!onDay || (date && dayOf(date(x)) === onDay)))
  const pages = Math.max(1, Math.ceil(shown.length / per)), pg = Math.min(page, pages - 1)
  const slice = !used ? all : shown.slice(pg * per, pg * per + per)
  const allOpen = slice.length > 0 && slice.every((x) => open[id(x)])
  const flipAll = () => setOpen((o) => { const n = { ...o }; for (const x of slice) n[id(x)] = !allOpen; return n })
  const isOpen = (x) => !fold || !!open[id(x)]
  const flip = (x) => setOpen((o) => ({ ...o, [id(x)]: !o[id(x)] }))
  const go = (n) => { setPage(n); if (typeof window !== 'undefined') { const el = document.querySelector('.lt-tools'); if (el) el.scrollIntoView({ block: 'start', behavior: 'smooth' }) } }
  const many = (n) => `${n} ${n === 1 ? label : plural || label + 's'}`
  const pager = used && shown.length > per ? <div className="lt-pager"><button type="button" disabled={pg === 0} onClick={() => go(pg - 1)}>‹ Back</button><span>Page {pg + 1} of {pages}</span><button type="button" disabled={pg >= pages - 1} onClick={() => go(pg + 1)}>Next ›</button></div> : null
  const tools = used || fold ? (<div className="lt-tools">
    {used && (search || date) ? <div className="lt-find">
      {search ? <input className="input" type="search" value={find} onChange={(e) => { setFind(e.target.value); setPage(0) }} placeholder="Search" aria-label={'Search ' + (plural || label + 's')} /> : null}
      {date ? <label className="lt-date"><span>Date</span><input className="input" type="date" value={onDay} onChange={(e) => { setOnDay(e.target.value); setPage(0) }} aria-label="Show only this date" /></label> : null}
      {find || onDay ? <button type="button" className="btn btn-line" onClick={() => { setFind(''); setOnDay(''); setPage(0) }}>Clear</button> : null}
    </div> : null}
    <div className="lt-bar"><span>{shown.length === all.length ? many(all.length) : `${shown.length} of ${many(all.length)} match`}{onDay ? ' on ' + nice(onDay) : ''}</span>
      {fold && slice.length ? <button type="button" onClick={flipAll}>{allOpen ? 'Close all' : 'Open all'}</button> : null}</div>
    {pager}
  </div>) : null
  const empty = used && !slice.length && all.length ? <p className="lt-none">Nothing matches. Try another word or date, or tap Clear.</p> : null
  // A folded card: one line (title, a short note, the date) that opens to the full card underneath.
  // Called as a function (not a component) so the card inside keeps its state while you type in it.
  const wrap = (x, title, sub, children) => !fold ? children : (<div key={id(x)} className={'lt-fold' + (open[id(x)] ? ' open' : '')}>
    <button type="button" className="lt-head" aria-expanded={!!open[id(x)]} onClick={() => flip(x)}><span><b>{title}</b>{sub ? <small>{sub}</small> : null}</span><i aria-hidden="true">›</i></button>
    {open[id(x)] ? <div className="lt-body">{children}</div> : null}
  </div>)
  return { slice, tools, pager, empty, wrap, isOpen, flip, used }
}
