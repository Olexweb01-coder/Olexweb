// What the notifications agent sends, worked out every 5 minutes from what's really happening in Meet.
// Every send goes through lib/meet/push.js sendTo (switch, mutes, quiet hours, daily cap, once-only), so running this
// twice never sends anything twice.
import 'server-only'
import { q, one } from './db'
import { ensure, cfg, sendTo, blocked, localDate } from './push'
import { pick, seed, grow, writeNew } from './nudgeAgent'

const first = (n) => String(n || '').trim().split(/\s+/)[0] || 'there'
// Notifications only reach phones through the Meet app's own address (meet.olexweb.com), so links are paths there
const room = (code) => '/' + code
const home = () => '/'
function toPath(link) {
  const s = String(link || ''); if (/^\/(?!\/)/.test(s)) return s.replace(/^\/meet(?=\/|$)/, '') || '/'
  try { const u = new URL(s), base = String(process.env.MEET_ORIGIN || '').replace(/\/$/, ''); if (base && u.origin === new URL(base).origin) return u.pathname + u.search + u.hash } catch {}
  return '/'
}
function whenFor(slot, startsAt, tz) {
  if (slot === 'hour') return 'in 1 hour'
  if (slot === 'ten') return 'in 10 minutes'
  try { return 'tomorrow at ' + new Date(startsAt).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit', timeZone: tz }) } catch { return 'tomorrow' }
}
async function tzOf(userId) { const p = await one('select tz from meet_push_prefs where user_id = $1', [userId]); return p ? p.tz : 'Africa/Lagos' }
// send one learned message (picked for this person) of a kind
async function learned(kind, userId, vars, url, dedupe) {
  if (await blocked(userId, kind)) return 0
  const msg = await pick(kind, userId); if (!msg) return 0
  return (await sendTo(userId, { kind, msg, vars, url, dedupe })).sent
}

// 1. meeting reminders: the day before, 1 hour before, 10 minutes before (hosts, and guests who signed up with their Meet account's email)
async function reminders() {
  let n = 0
  const SLOTS = [['day', "interval '23 hours'", "interval '24 hours 10 minutes'"], ['hour', "interval '50 minutes'", "interval '65 minutes'"], ['ten', "interval '4 minutes'", "interval '12 minutes'"]]
  for (const [slot, lo, hi] of SLOTS) {
    const ms = (await q(`select code, title, starts_at, host_user from meetings where ended_at is null and started_at is null and starts_at between now() + ${lo} and now() + ${hi}
      and (${slot === 'day' ? "created_at < starts_at - interval '25 hours'" : 'true'}) limit 300`)).rows
    for (const m of ms) {
      const people = new Set(m.host_user ? [Number(m.host_user)] : [])
      for (const r of (await q(`select distinct u.id from meet_regs g join meet_users u on lower(u.email) = lower(g.email) and u.email_verified where g.code = $1 limit 500`, [m.code])).rows) people.add(Number(r.id))
      for (const id of people) {
        const u = await one('select name from meet_users where id = $1', [id])
        n += await learned('reminder', id, { first: first(u && u.name), title: m.title, when: whenFor(slot, m.starts_at, await tzOf(id)) }, room(m.code), `r:${slot}:${m.code}`)
      }
    }
  }
  return n
}
// 2. someone you follow is live (public, listed meetings only: never a private call)
async function live() {
  let n = 0
  const ms = (await q(`select m.code, m.title, m.host_user, u.name from meetings m join meet_users u on u.id = m.host_user
    where m.listed and m.ended_at is null and m.started_at > now() - interval '15 minutes' and u.public limit 50`)).rows
  for (const m of ms) for (const f of (await q('select follower from meet_follows where host = $1 limit 2000', [m.host_user])).rows)
    n += await learned('live', f.follower, { host: m.name, title: m.title }, room(m.code), `live:${m.code}`)
  return n
}
// 3. social: new followers (learned), new reviews and sign-ups (plain)
async function social() {
  let n = 0
  for (const f of (await q(`select f.follower, f.host, u.name from meet_follows f join meet_users u on u.id = f.follower where f.created_at > now() - interval '20 minutes' limit 500`)).rows)
    n += await learned('social', f.host, { name: first(f.name) === 'there' ? 'Someone' : f.name }, home() + '#community', `follow:${f.follower}`)
  for (const r of (await q(`select m.host_user, m.code, m.title, r.stars, r.id from meet_ratings r join meetings m on m.code = r.code
    where not r.host and r.stars >= 4 and r.created_at > now() - interval '20 minutes' and m.host_user is not null limit 300`)).rows)
    n += (await sendTo(r.host_user, { kind: 'social', title: `${'★'.repeat(r.stars)} for “${r.title}”`, body: 'Someone just rated your meeting. Tap to read what they said.', url: home() + '#meetings', dedupe: `rate:${r.id}` })).sent
  for (const g of (await q(`select m.host_user, m.code, m.title, count(*)::int as n from meet_regs g join meetings m on m.code = g.code
    where g.created_at > now() - interval '20 minutes' and m.host_user is not null and m.ended_at is null group by 1, 2, 3 limit 200`)).rows)
    n += (await sendTo(g.host_user, { kind: 'social', title: `${g.n} new sign-up${g.n === 1 ? '' : 's'} 🎟️`, body: `for “${g.title}”. Share the link again to fill the room.`, url: home() + '#meetings', dedupe: `regs:${g.code}:${new Date().toISOString().slice(0, 13)}` })).sent
  return n
}
// 4. badges, rewards, "X scheduled…" and every other notice the app writes to the bell: also to their phone
async function notices() {
  const c = await cfg()
  if (c.last_notice === null) { const m = await one('select coalesce(max(id), 0) as id from meet_notices'); await q('update meet_nudge_cfg set last_notice = $1 where id = 1', [m.id]); return 0 }   // start from now
  const rows = (await q('select id, user_id, title, body, link from meet_notices where id > $1 order by id limit 500', [c.last_notice])).rows
  let n = 0
  for (const r of rows) {
    const kind = / scheduled “/.test(r.title) ? 'live' : 'updates'
    const url = toPath(r.link)
    n += (await sendTo(r.user_id, { kind, title: r.title, body: r.body, url, dedupe: `notice:${r.id}` })).sent
  }
  if (rows.length) await q('update meet_nudge_cfg set last_notice = $1 where id = 1', [rows[rows.length - 1].id])
  return n
}
// 5. once a day per person, at the hour they usually open Meet: a streak alert, a comeback, or a little motivation
const usualHour = (hours) => { const e = Object.entries(hours || {}); if (!e.length) return 10; return Number(e.sort((a, b) => b[1] - a[1])[0][0]) }
async function daily() {
  let n = 0
  const people = (await q(`select p.user_id, p.tz, p.hours, p.ignored, greatest(p.last_open, u.last_seen) as last, u.name
    from meet_push_prefs p join meet_users u on u.id = p.user_id where u.banned_at is null and exists (select 1 from meet_push_subs s where s.user_id = p.user_id) limit 5000`)).rows
  for (const p of people) {
    let h; try { h = Number(new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone: p.tz }).format(new Date())) % 24 } catch { continue }
    if (h !== usualHour(p.hours)) continue
    const today = localDate(p.tz), days = p.last ? Math.floor((Date.now() - new Date(p.last).getTime()) / 864e5) : 99
    if (days === 0) continue                                                 // they've been here today: nothing needed
    const dow = new Date(today + 'T12:00:00Z').getUTCDay()                   // 0 Sunday … 6 Saturday, their own date
    if ([5, 6, 0].includes(dow)) {
      const { streakOf } = await import('./community')
      const s = await streakOf(p.user_id).catch(() => 0)
      const hosted = s ? await one(`select 1 from meetings where host_user = $1 and started_at >= date_trunc('week', now()) limit 1`, [p.user_id]) : true
      if (s >= 1 && !hosted && (await learned('streak', p.user_id, { first: first(p.name), streak: s }, home(), `streak:${today}`))) { n++; continue }
    }
    if (days >= 3) {
      const step = [60, 30, 14, 7, 3].find((d) => days >= d)
      if (p.ignored >= 4) continue                                           // they said goodbye with silence: wait for them
      if (p.ignored === 3) { n += (await sendTo(p.user_id, { kind: 'comeback', title: 'We’ll give you some space', body: 'No more nudges for a while. Your room stays open whenever you’re ready. 💛', url: home(), dedupe: `cb:bye:${String(p.last || '').slice(0, 10)}` })).sent; continue }
      n += await learned('comeback', p.user_id, { first: first(p.name), days }, home(), `cb:${step}:${String(p.last ? new Date(p.last).toISOString() : '').slice(0, 10)}`)
      continue
    }
    n += await learned('motivation', p.user_id, { first: first(p.name) }, home(), `mot:${today}`)
  }
  return n
}

// The whole run. Only one at a time (a lock row), never while the owner has it off.
export async function tick() {
  await ensure()
  const got = await one("update meet_nudge_cfg set last_tick = now() where id = 1 and (last_tick is null or last_tick < now() - interval '4 minutes') returning on_, auto, last_write, last_grow")
  if (!got) return { skipped: 'ran recently' }
  if (!got.on_) return { off: true }
  await seed()
  const out = { at: new Date().toISOString() }
  for (const [k, fn] of [['reminders', reminders], ['live', live], ['social', social], ['notices', notices], ['daily', daily]]) {
    try { out[k] = await fn() } catch (e) { out[k] = 'error: ' + String(e.message || e).slice(0, 120) }
  }
  if (!got.last_grow || Date.now() - new Date(got.last_grow).getTime() > 3600e3) { out.grow = await grow().catch((e) => ['error: ' + e.message]); await q('update meet_nudge_cfg set last_grow = now() where id = 1') }
  if (got.auto && (!got.last_write || Date.now() - new Date(got.last_write).getTime() > 7 * 864e5)) out.wrote = await writeNew().catch((e) => ['error: ' + e.message])
  await q('update meet_nudge_cfg set report = $1 where id = 1', [JSON.stringify(out)])
  return out
}
