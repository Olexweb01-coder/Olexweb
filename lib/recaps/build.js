// Olexweb Wrapped from 2027: builds a quarter's (or a year's) recap from real records only.
// Updates: the site's own update history on GitHub (each change pushed to main). LinkedIn: posts that went out.
// Apps: Apps and products added that went live. Moments: only what Olaitan writes in Admin → Recaps.
// Nothing is invented: a card with no data is left out.
import 'server-only'
import { q, one } from '@/lib/admin/db'
import { periodInfo, fmtDay } from './data'

let READY = null
export function ensureTables() {
  return (READY ||= q(`create table if not exists recaps (key text primary key, data jsonb not null default '{}', status text not null default 'draft' check (status in ('draft', 'live')),
      headline text not null default '', built_at timestamptz, updated_at timestamptz not null default now());
    create table if not exists recap_moments (id serial primary key, day date not null, text text not null, created_at timestamptz not null default now());`).catch((e) => { READY = null; throw e }))
}

const LAGOS = 60 * 60 * 1000   // Lagos is UTC+1 all year
const dayOf = (iso) => new Date(new Date(iso).getTime() + LAGOS).toISOString().slice(0, 10)
const REPO = () => process.env.RECAP_REPO || (process.env.VERCEL_GIT_REPO_OWNER && process.env.VERCEL_GIT_REPO_SLUG ? `${process.env.VERCEL_GIT_REPO_OWNER}/${process.env.VERCEL_GIT_REPO_SLUG}` : 'Olexweb01-coder/Olexweb')

async function commits(from, to) {
  const since = new Date(new Date(from + 'T00:00:00Z').getTime() - LAGOS).toISOString(), until = new Date(new Date(to + 'T23:59:59Z').getTime() - LAGOS).toISOString()
  const tok = process.env.RECAP_GH_TOKEN || process.env.FACTORY_GH_TOKEN || ''
  const get = async (page, auth) => fetch(`https://api.github.com/repos/${REPO()}/commits?sha=main&since=${since}&until=${until}&per_page=100&page=${page}`,
    { headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'olexweb-recaps', ...(auth && tok ? { Authorization: 'Bearer ' + tok } : {}) }, cache: 'no-store', signal: AbortSignal.timeout(20000) })
  const out = []
  let auth = !!tok
  for (let page = 1; page <= 15; page++) {
    let r = await get(page, auth)
    if (auth && [401, 403, 404].includes(r.status)) { auth = false; r = await get(page, false) }   // that key may not cover this repository: the public list is enough
    if (!r.ok) throw new Error(`GitHub answered ${r.status} while counting updates. Try again in an hour.`)
    const list = await r.json(); if (!Array.isArray(list)) break
    for (const c of list) out.push({ day: dayOf(c.commit?.author?.date || c.commit?.committer?.date), subject: String(c.commit?.message || '').split('\n')[0] })
    if (list.length < 100) break
  }
  return out
}
// "Meet: louder voices" → Meet; "Olex AI: …" → Olex AI; "Install 58b: …" counts but has no area
function area(subject) {
  const m = /^([^:]{2,28}):/.exec(subject); if (!m) return ''
  let a = m[1].trim().replace(/\s+\(.*\)$/, '')
  if (/^install\b/i.test(a) || /^installs?\s*\d/i.test(a)) return ''
  if (/^meet\b|^meetings?\b/i.test(a)) return 'Olexweb Meet'
  if (/^olex ai\b|^assistant\b/i.test(a)) return 'Olex AI'
  if (/^admin\b/i.test(a)) return 'Admin'
  return a.length > 22 ? '' : a[0].toUpperCase() + a.slice(1)
}
const months3 = (p) => { const out = []; const [y, m] = p.from.split('-').map(Number); for (let i = 0; i < 3; i++) out.push(`${y}-${String(m + i).padStart(2, '0')}`); return out }
const MSHORT = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

export async function buildRecap(key, headline = '') {
  const p = periodInfo(key); if (!p || p.fixed) throw new Error('That recap can’t be built.')
  await ensureTables()
  const list = await commits(p.from, p.to)
  const days = new Set(list.map((c) => c.day))
  const areas = {}; for (const c of list) { const a = area(c.subject); if (a) areas[a] = (areas[a] || 0) + 1 }
  const ranked = Object.entries(areas).sort((a, b) => b[1] - a[1])
  const li = await one(`select count(distinct (posted_at at time zone 'Africa/Lagos')::date)::int as n from li_posts where status = 'posted' and (posted_at at time zone 'Africa/Lagos')::date between $1 and $2`, [p.from, p.to]).catch(() => ({ n: 0 }))
  const blog = await one(`select count(*)::int as n from posts where published_on between $1 and $2`, [p.from, p.to]).catch(() => ({ n: 0 }))
  const apps = (await q(`select name from apps where status = 'live' and (created_at at time zone 'Africa/Lagos')::date between $1 and $2 order by created_at`, [p.from, p.to]).catch(() => ({ rows: [] }))).rows.map((r) => r.name)
  const moments = (await q(`select day::text as day, text from recap_moments where day between $1 and $2 order by day, id`, [p.from, p.to])).rows
  const name = p.q ? `Q${p.q}` : String(p.year)
  // the busiest stretch: months in a quarter, quarters in a year
  const buckets = p.q ? months3(p).map((ym) => [MSHORT[Number(ym.slice(5)) - 1], list.filter((c) => c.day.startsWith(ym)).length])
    : [1, 2, 3, 4].map((qq) => [`Q${qq}`, list.filter((c) => { const m = Number(c.day.slice(5, 7)); return m > (qq - 1) * 3 && m <= qq * 3 }).length])
  const best = buckets.reduce((a, b) => (b[1] > a[1] ? b : a), buckets[0])
  const fullName = p.q ? { Jan: 'January', Feb: 'February', Mar: 'March', Apr: 'April', May: 'May', Jun: 'June', Jul: 'July', Aug: 'August', Sep: 'September', Oct: 'October', Nov: 'November', Dec: 'December' }[best[0]] : best[0]
  const span = Math.round((new Date(p.to) - new Date(p.from)) / 864e5) + 1
  const nextKey = p.q ? (p.q === 4 ? null : `${p.year}-q${p.q + 1}`) : `${p.year + 1}-q1`
  const nextOn = nextKey ? periodInfo(nextKey).readyOn : periodInfo(String(p.year)).readyOn
  const cards = [{ kind: 'cover', ring: `OLEXWEB WRAPPED · ${p.label.toUpperCase()} · ${p.months.toUpperCase()}`, kicker: `Olexweb Wrapped · ${p.label}`, name: 'Olaitan,', title: `your ${name}\nis wrapped.`, line: headline || p.months + '.' }]
  const ms = moments.slice(0, p.q ? 3 : 6)
  if (ms[0]) cards.push({ kind: 'moment', kicker: 'A moment', date: fmtDay(ms[0].day), text: ms[0].text })
  if (list.length) cards.push({ kind: 'count', kicker: 'Updates shipped', n: list.length, line: 'Every one of them live\non olexweb.com.', bands: [`${list.length} UPDATES SHIPPED`, 'LIVE ON OLEXWEB.COM'] })
  if (list.length && best[1]) cards.push({ kind: 'months', kicker: p.q ? 'Your busiest month' : 'Your busiest quarter', title: fullName, months: buckets, line: `${best[1]} updates in ${fullName}.` })
  if (ranked.length) cards.push({ kind: 'orbit', kicker: 'What grew most', title: ranked[0][0], n: ranked[0][1], chips: ranked.slice(1, 6).map(([a]) => a), line: 'updates, more than anything else.' })
  for (const m of ms.slice(1)) cards.push({ kind: 'moment', kicker: 'A moment', date: fmtDay(m.day), text: m.text })
  if (apps.length || blog.n) cards.push({ kind: 'sticks', kicker: 'What you launched', title: apps.length ? 'New on\nolexweb.com.' : 'New on\nthe blog.', items: [...apps, ...(blog.n ? [`${blog.n} blog article${blog.n === 1 ? '' : 's'}`] : [])] })
  if (days.size) cards.push({ kind: 'days', kicker: 'Days you shipped something', n: days.size, unit: `*days*\nout of ${span}`, line: 'Showing up is the whole secret.' })
  if (li.n) cards.push({ kind: 'count', theme: '', kicker: 'Days you showed up on LinkedIn', n: li.n, line: 'Sharing the journey,\nout loud.', bands: [`${li.n} DAYS ON LINKEDIN`, 'BUILDING IN PUBLIC'] })
  const badges = [list.length && `${list.length} updates`, days.size && `${days.size} days shipping`, li.n && `${li.n} days on LinkedIn`].filter(Boolean)
  if (badges.length) cards.push({ kind: 'type', kicker: `Your ${name} creator type`, title: days.size >= span * 0.5 ? 'The Everyday\nBuilder.' : list.length >= 100 ? 'The Shipper.' : 'The True\nCreator.', badges, line: 'From creator to *true creator*.' })
  cards.push({ kind: 'outro', kicker: 'That’s a wrap', title: p.q === 4 ? 'Your year\nwrap is next.' : p.q ? `See you\nin Q${p.q + 1}.` : `See you\nin ${p.year + 1}.`, line: `Your next recap opens on ${fmtDay(nextOn)}.`, bands: [p.q ? `${p.label.toUpperCase()} WRAPPED` : `SEE YOU IN ${p.year + 1}`, 'OLEXWEB ✦ OLAITAN ADEBAYO'] })
  const data = { title: `Olexweb Wrapped · ${p.label}`, cards, counts: { updates: list.length, days: days.size, linkedin: li.n, blog: blog.n, apps: apps.length, moments: moments.length } }
  await q(`insert into recaps (key, data, headline, built_at, updated_at) values ($1, $2, $3, now(), now())
    on conflict (key) do update set data = excluded.data, headline = excluded.headline, built_at = now(), updated_at = now()`, [key, JSON.stringify(data), headline])
  return data
}
