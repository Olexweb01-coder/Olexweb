// Phone notifications for Olexweb Meet users (Web Push, free: sent from this server straight to Google, Apple, Mozilla
// or Microsoft's push service, encrypted for each device). The same VAPID keys as the admin's notifications.
// Nothing is sent until the owner turns notifications on in Admin → Meet notifications. Every person can mute any type,
// set quiet hours, and has a daily cap (meeting reminders don't count towards it). Never email.
import 'server-only'
import { randomBytes } from 'node:crypto'
import webpush from 'web-push'
import { q, one } from './db'
import { notifyReady, pushEndpointOk } from '@/lib/assistant/notify'
import { Refused } from '@/lib/admin/content'

// The types a person can mute (Settings → Phone notifications). Order = how they're listed.
export const KINDS = {
  reminder: ['Meeting reminders', 'The day before, 1 hour before and 10 minutes before your meetings'],
  live: ['People you follow', 'When someone you follow goes live or schedules a meeting'],
  social: ['Follows, sign-ups and reviews', 'When someone follows you, signs up for your meeting or leaves a review'],
  updates: ['Badges, rewards and updates', 'New badges, free Pro, leaderboard moves and account updates'],
  streak: ['Streak alerts', 'When your weekly hosting streak is about to end'],
  comeback: ['We miss you', 'A gentle nudge after a few quiet days (it stops if you ignore it)'],
  motivation: ['Daily creator motivation', 'One short line a day, around the time you usually open Meet'],
}
export const CAPPED = (kind) => kind !== 'reminder'          // meeting reminders never count towards the daily cap

let ready = false
export async function ensure() {
  if (ready) return
  await q(`create table if not exists meet_push_subs (id bigserial primary key, user_id int not null references meet_users (id) on delete cascade,
    endpoint text not null unique, keys jsonb not null, device text, created_at timestamptz not null default now(), last_ok timestamptz, failures int not null default 0)`)
  await q('create index if not exists meet_push_subs_user on meet_push_subs (user_id)')
  await q(`create table if not exists meet_push_prefs (user_id int primary key references meet_users (id) on delete cascade, muted text[] not null default '{}',
    quiet_from int not null default 22, quiet_to int not null default 7, cap int not null default 2, tz text not null default 'Africa/Lagos',
    hours jsonb not null default '{}', last_open timestamptz, ignored int not null default 0, created_at timestamptz not null default now())`)
  await q(`create table if not exists meet_nudge_msgs (id bigserial primary key, kind text not null, title text not null, body text not null,
    status text not null default 'live', share int not null default 100, source text not null default 'seed', parent bigint, angle text not null default '',
    sends int not null default 0, taps int not null default 0, returns int not null default 0, grow_sends int not null default 0,
    created_at timestamptz not null default now(), updated_at timestamptz not null default now())`)
  await q(`create table if not exists meet_nudge_sends (id bigserial primary key, user_id int not null references meet_users (id) on delete cascade,
    msg_id bigint, kind text not null, dedupe text not null, token text not null unique, title text not null, body text not null,
    sent_at timestamptz not null default now(), tapped_at timestamptz, returned_at timestamptz, unique (user_id, dedupe))`)
  await q('create index if not exists meet_nudge_sends_recent on meet_nudge_sends (user_id, sent_at desc)')
  await q('create index if not exists meet_nudge_sends_msg on meet_nudge_sends (msg_id, sent_at desc)')
  await q(`create table if not exists meet_nudge_cfg (id int primary key default 1 check (id = 1), on_ boolean not null default false, auto boolean not null default true,
    inspiration text not null default '', last_write timestamptz, last_tick timestamptz, last_notice bigint, last_grow timestamptz, report jsonb)`)
  await q('insert into meet_nudge_cfg (id) values (1) on conflict do nothing')
  ready = true
}
export async function cfg() { await ensure(); return one('select * from meet_nudge_cfg where id = 1') }

// ---------- a person's devices and choices ----------
const cleanTz = (tz) => { try { new Intl.DateTimeFormat('en', { timeZone: String(tz) }); return String(tz).slice(0, 60) } catch { return 'Africa/Lagos' } }
export async function subscribe(user, sub, device, tz) {
  await ensure()
  if (!sub || !pushEndpointOk(sub.endpoint) || !sub.keys || !/^[A-Za-z0-9_-]{40,200}$/.test(sub.keys.p256dh || '') || !/^[A-Za-z0-9_-]{10,60}$/.test(sub.keys.auth || '')) throw new Refused('That notification subscription isn’t valid.')
  await q(`insert into meet_push_subs (user_id, endpoint, keys, device) values ($1, $2, $3, $4)
           on conflict (endpoint) do update set user_id = excluded.user_id, keys = excluded.keys, device = excluded.device, failures = 0`,
  [user.id, sub.endpoint, JSON.stringify({ p256dh: sub.keys.p256dh, auth: sub.keys.auth }), String(device || '').slice(0, 80)])
  await q('insert into meet_push_prefs (user_id, tz) values ($1, $2) on conflict (user_id) do update set tz = excluded.tz', [user.id, cleanTz(tz)])
  return settings(user)
}
export async function unsubscribe(user, endpoint) { await ensure(); await q('delete from meet_push_subs where user_id = $1 and endpoint = $2', [user.id, String(endpoint || '')]); return settings(user) }
export async function settings(user) {
  await ensure()
  const [p, n] = await Promise.all([one('select muted, quiet_from, quiet_to, cap, tz from meet_push_prefs where user_id = $1', [user.id]),
    one('select count(*)::int as n from meet_push_subs where user_id = $1', [user.id])])
  return { ready: notifyReady(), key: process.env.VAPID_PUBLIC_KEY || '', devices: n.n,
    kinds: Object.entries(KINDS).map(([id, [name, desc]]) => ({ id, name, desc, on: !(p && p.muted.includes(id)) })),
    quietFrom: p ? p.quiet_from : 22, quietTo: p ? p.quiet_to : 7, cap: p ? p.cap : 2 }
}
const hour = (v, d) => { const n = Math.round(Number(v)); return Number.isFinite(n) && n >= 0 && n <= 23 ? n : d }
export async function savePrefs(user, b) {
  await ensure()
  const muted = Object.keys(KINDS).filter((k) => b.kinds && b.kinds[k] === false)
  const cap = Math.min(Math.max(Math.round(Number(b.cap)) || 2, 1), 3)
  await q(`insert into meet_push_prefs (user_id, muted, quiet_from, quiet_to, cap) values ($1, $2, $3, $4, $5)
    on conflict (user_id) do update set muted = excluded.muted, quiet_from = excluded.quiet_from, quiet_to = excluded.quiet_to, cap = excluded.cap`,
  [user.id, muted, hour(b.quietFrom, 22), hour(b.quietTo, 7), cap])
  return settings(user)
}

// ---------- coming back: every open of the app, and taps on a notification ----------
const localHour = (tz, d = new Date()) => { try { return Number(new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone: tz }).format(d)) % 24 } catch { return (d.getUTCHours() + 1) % 24 } }
export const localDate = (tz, d = new Date()) => { try { return new Intl.DateTimeFormat('en-CA', { timeZone: tz }).format(d) } catch { return new Date(d.getTime() + 3600e3).toISOString().slice(0, 10) } }
async function credit(sendRow, tapped) {
  if (!sendRow) return
  if (sendRow.msg_id) await q(`update meet_nudge_msgs set returns = returns + $2, taps = taps + $3 where id = $1`, [sendRow.msg_id, sendRow.newReturn ? 1 : 0, tapped && sendRow.newTap ? 1 : 0])
}
// A tap on a notification (the service worker calls this; the token is random and only on that one notification)
export async function tapped(token) {
  await ensure()
  const t = String(token || ''); if (!/^[A-Za-z0-9_-]{16,40}$/.test(t)) return { ok: false }
  const r = await one(`with old as (select id, tapped_at, returned_at from meet_nudge_sends where token = $1)
    update meet_nudge_sends s set tapped_at = coalesce(s.tapped_at, now()), returned_at = coalesce(s.returned_at, now()) from old where s.id = old.id
    returning s.msg_id, old.tapped_at is null as "newTap", old.returned_at is null as "newReturn"`, [t])
  await credit(r, true)
  return { ok: !!r }
}
// The app was opened (signed in). It counts as "came back" for the latest notification of the last 24 hours.
export async function opened(user, token) {
  await ensure()
  if (token) await tapped(token)
  const p = await one('select tz from meet_push_prefs where user_id = $1', [user.id])
  if (p) await q(`update meet_push_prefs set last_open = now(), ignored = 0, hours = jsonb_set(hours, array[$2::text], to_jsonb(coalesce((hours ->> $2)::int, 0) + 1))
    where user_id = $1 and (last_open is null or last_open < now() - interval '20 minutes')`, [user.id, String(localHour(p.tz))])
  const r = await one(`with old as (select id from meet_nudge_sends where user_id = $1 and returned_at is null and sent_at > now() - interval '24 hours' order by sent_at desc limit 1)
    update meet_nudge_sends s set returned_at = now() from old where s.id = old.id returning s.msg_id, false as "newTap", true as "newReturn"`, [user.id])
  await credit(r, false)
  return { ok: true }
}

// ---------- sending ----------
async function deliver(sub, payload) {
  const d = webpush.generateRequestDetails({ endpoint: sub.endpoint, keys: sub.keys }, JSON.stringify(payload), {
    vapidDetails: { subject: process.env.VAPID_SUBJECT || 'mailto:info@olexweb.com', publicKey: process.env.VAPID_PUBLIC_KEY, privateKey: process.env.VAPID_PRIVATE_KEY },
    TTL: payload.ttl || 6 * 3600, urgency: payload.kind === 'reminder' ? 'high' : 'normal' })
  const ctl = new AbortController(), timer = setTimeout(() => ctl.abort(), 10000)
  try {
    const r = await fetch(d.endpoint, { method: d.method, headers: d.headers, body: d.body, cache: 'no-store', signal: ctl.signal })
    if (r.status === 404 || r.status === 410) { await q('delete from meet_push_subs where id = $1', [sub.id]); return false }   // that phone unsubscribed
    if (r.ok) { await q('update meet_push_subs set last_ok = now(), failures = 0 where id = $1', [sub.id]); return true }
  } catch {} finally { clearTimeout(timer) }
  await q('update meet_push_subs set failures = failures + 1 where id = $1', [sub.id])
  await q('delete from meet_push_subs where id = $1 and failures > 8', [sub.id])
  return false
}
const inQuiet = (h, from, to) => (from === to ? false : from < to ? h >= from && h < to : h >= from || h < to)
// Why a person can't get this kind right now ('' = they can). Used by the sender and the scheduler.
export async function blocked(userId, kind, { ignoreQuiet = false } = {}) {
  const p = await one(`select p.muted, p.quiet_from, p.quiet_to, p.cap, p.tz, exists (select 1 from meet_push_subs s where s.user_id = p.user_id) as subs
    from meet_push_prefs p where p.user_id = $1`, [userId])
  if (!p || !p.subs) return 'no device'
  if (p.muted.includes(kind)) return 'muted'
  if (!ignoreQuiet && kind !== 'reminder' && inQuiet(localHour(p.tz), p.quiet_from, p.quiet_to)) return 'quiet hours'
  if (CAPPED(kind)) {
    const today = await one(`select count(*)::int as n from meet_nudge_sends where user_id = $1 and kind <> 'reminder' and sent_at > now() - interval '30 hours'
      and to_char(sent_at at time zone $2, 'YYYY-MM-DD') = to_char(now() at time zone $2, 'YYYY-MM-DD')`, [userId, p.tz])
    if (today.n >= p.cap) return 'daily cap'
  }
  return ''
}
const fill = (s, v) => String(s).replace(/\{(\w+)\}/g, (m, k) => (v[k] === undefined || v[k] === null ? '' : String(v[k]))).replace(/\s+/g, ' ').replace(/\s([,.!?])/g, '$1').trim()
// Send one notification to one person (all their devices). dedupe makes it once-only (e.g. 'r:hour:abc-defg-hij').
// test = the owner's test from the admin: skips the switch, cap, quiet hours and counting.
export async function sendTo(userId, { kind, msg = null, title, body, vars = {}, url = '/', dedupe, test = false }) {
  await ensure()
  if (!notifyReady()) return { sent: 0, why: 'no keys' }
  if (!test) {
    const c = await cfg(); if (!c.on_) return { sent: 0, why: 'off' }
    const why = await blocked(userId, kind); if (why) return { sent: 0, why }
  }
  const t = fill(msg ? msg.title : title, vars).slice(0, 80), bd = fill(msg ? msg.body : body, vars).slice(0, 200)
  if (!t) return { sent: 0, why: 'empty' }
  const token = randomBytes(18).toString('base64url')
  const row = await one(`insert into meet_nudge_sends (user_id, msg_id, kind, dedupe, token, title, body) values ($1, $2, $3, $4, $5, $6, $7)
    on conflict (user_id, dedupe) do nothing returning id`, [userId, test ? null : msg ? msg.id : null, kind, test ? 'test:' + token : String(dedupe || kind + ':' + token).slice(0, 200), token, t, bd])
  if (!row) return { sent: 0, why: 'already sent' }
  const subs = (await q('select id, endpoint, keys from meet_push_subs where user_id = $1', [userId])).rows
  let sent = 0
  const safeUrl = /^\/(?!\/)/.test(url) ? url : '/'
  for (const s of subs) if (pushEndpointOk(s.endpoint) && (await deliver(s, { title: t, body: bd, url: safeUrl, tag: kind + (kind === 'reminder' ? ':' + dedupe : ''), kind, t: token }))) sent++
  if (!sent) { await q('delete from meet_nudge_sends where id = $1', [row.id]); return { sent: 0, why: 'delivery failed' } }
  if (msg && !test) await q('update meet_nudge_msgs set sends = sends + 1, grow_sends = grow_sends + 1 where id = $1', [msg.id])
  if (kind === 'comeback' && !test) await q('update meet_push_prefs set ignored = ignored + 1 where user_id = $1', [userId])
  return { sent }
}
