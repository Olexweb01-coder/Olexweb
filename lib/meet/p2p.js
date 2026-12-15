// Peer-to-peer Meet, stage 0: the money guard. Calls will run between people's own devices; a small free "meeting
// point" on Cloudflare (meet-signal/ in this repo) only introduces them. Cloudflare's free plan never bills (no card):
// at a daily limit it just refuses. So before any meeting uses peer to peer, this checks the day's free budget and
// sends the meeting to LiveKit (today's Meet) at 80%, or whenever the meeting point doesn't answer.
//
// Stage 1: with the switch in Admin → Meetings → Usage set to "Test group", a meeting STARTED by someone in the test group
// (their Meet account email) runs peer to peer, for up to 50 people, while the guard allows it. Everyone who joins that
// meeting uses peer to peer with it (one meeting can't be split). Every other meeting is exactly as before (LiveKit).
// Switch off = new meetings go back to LiveKit at once; meetings already running peer to peer carry on until they end.
//
// Settings (on the server, never in the code): MEET_SIGNAL_URL (e.g. https://olexweb-meet-signal.<name>.workers.dev),
// MEET_SIGNAL_SECRET (32+ characters, the same as the meeting point's SIGNAL_SECRET).
// Database: two new tables (meet_p2p, meet_p2p_days), created here when first needed. No existing table is changed.
import 'server-only'
import crypto from 'node:crypto'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'

// Cloudflare's free daily limits (checked 15 Dec 2026, developers.cloudflare.com: Workers limits; Durable Objects pricing)
export const FREE = { requests: 100_000, gbs: 13_000 }
export const GUARD = 0.8                          // new meetings go to LiveKit at 80% of any daily limit
// what one person joining costs at the meeting point, on the generous side (connection, notes counted 20 to 1, a
// reconnect, and about 2 wakes of the meeting room at 128 MB for ~10 s each). Replaced by measured numbers in stage 1.
export const PER_JOIN = { requests: 8, gbs: 4 }

const env = (k) => String(process.env[k] || '').trim()
export const signalUrl = () => env('MEET_SIGNAL_URL').replace(/\/$/, '')
export const configured = () => !!signalUrl() && env('MEET_SIGNAL_SECRET').length >= 32

let ready = false
async function ensure() {
  if (ready) return
  await q(`create table if not exists meet_p2p (id int primary key default 1 check (id = 1), engine text not null default 'off',
    testers jsonb not null default '[]', updated_at timestamptz not null default now())`)
  await q('insert into meet_p2p (id) values (1) on conflict do nothing')
  await q('create table if not exists meet_p2p_days (day date primary key, joins int not null default 0, checks int not null default 0)')
  ready = true
}

// A ticket lets one person into one meeting at the meeting point, for a while. Same format as meet-signal/src/core.js.
const b64u = (buf) => Buffer.from(buf).toString('base64url')
//   key: the device's own public key (it makes its encryption keys itself; Olexweb never sees them), vouched for here
//   end: Olexweb's ticket to end a meeting (identity 'olexweb')
export const KEY_RE = /^[A-Za-z0-9_-]{40,200}$/
export function ticket({ room, identity, name = '', host = false, seconds = 6 * 3600, key = null, end = false }) {
  const body = b64u(JSON.stringify({ r: room, i: identity, n: String(name).slice(0, 60), h: host ? 1 : 0, e: Math.floor(Date.now() / 1000) + seconds, t: Date.now(),
    ...(key && KEY_RE.test(key) ? { k: key } : {}), ...(end ? { o: 'end' } : {}) }))
  return body + '.' + b64u(crypto.createHmac('sha256', env('MEET_SIGNAL_SECRET')).update(body).digest())
}

const today = () => new Date().toISOString().slice(0, 10)                       // Cloudflare's day: midnight UTC (1 AM Lagos)
async function count(field, n = 1) {
  await ensure()
  await q(`insert into meet_p2p_days (day, ${field}) values ($1, $2) on conflict (day) do update set ${field} = meet_p2p_days.${field} + $2`, [today(), n])
}
export const countJoin = () => count('joins')                                   // stage 1: each ticket given out

async function timed(url, init = {}, ms = 2500) {
  const ac = new AbortController(), t = setTimeout(() => ac.abort(), ms)
  try { return await fetch(url, { ...init, signal: ac.signal, cache: 'no-store' }) } finally { clearTimeout(t) }
}
// is the meeting point answering? asked at most once a minute (each ask is one of Cloudflare's free requests)
let seen = { at: 0, ok: false, v: null }
export async function healthy() {
  if (!configured()) return false
  if (Date.now() - seen.at < 60_000) return seen.ok
  seen = { at: Date.now(), ok: false, v: null }
  try { const r = await timed(signalUrl() + '/health'); const j = r.ok ? await r.json() : null; seen = { at: Date.now(), ok: !!(j && j.ok), v: (j && j.v) || null } } catch {}
  await count('checks').catch(() => {})
  return seen.ok
}
// Cloudflare's own count of today's requests, when the meeting point has an analytics token (optional). Every 5 minutes.
let cf = { at: 0, v: null }
async function cloudflareCount() {
  if (!configured() || Date.now() - cf.at < 300_000) return cf.v
  cf = { at: Date.now(), v: null }
  try {
    const r = await timed(signalUrl() + '/usage', { headers: { Authorization: 'Bearer ' + ticket({ room: 'usage', identity: 'olexweb', seconds: 60 }) } }, 4000)
    const j = r.ok ? await r.json() : null
    if (j && j.ok && j.day === today()) cf.v = { worker: j.worker || 0, rooms: j.rooms || 0 }
  } catch {}
  return cf.v
}

// today's free budget: the larger of our own estimate and Cloudflare's real count
export async function budget() {
  await ensure()
  const d = (await one('select joins, checks from meet_p2p_days where day = $1', [today()])) || { joins: 0, checks: 0 }
  const real = await cloudflareCount()
  const estReq = d.joins * PER_JOIN.requests + d.checks, estGbs = d.joins * PER_JOIN.gbs
  const requests = Math.max(estReq, real ? Math.max(real.worker, real.rooms) : 0)
  const pct = Math.round(Math.max(requests / FREE.requests, estGbs / FREE.gbs) * 1000) / 10
  const reset = new Date(); reset.setUTCHours(24, 0, 0, 0)
  return { joins: d.joins, checks: d.checks, requests, gbs: estGbs, real: !!real, pct, resetsAt: reset.toISOString(),
    joinsLeft: Math.max(0, Math.floor(Math.min((FREE.requests * GUARD - requests) / PER_JOIN.requests, (FREE.gbs * GUARD - estGbs) / PER_JOIN.gbs))) }
}

// where a new meeting would go right now, and why (when the switch is on, for the test group)
export async function verdict() {
  await ensure()
  if (!configured()) return { use: 'livekit', why: 'not-set-up' }
  if (!(await healthy())) return { use: 'livekit', why: 'not-answering' }
  const b = await budget()
  if (b.pct >= GUARD * 100) return { use: 'livekit', why: 'free-budget', pct: b.pct }
  return { use: 'p2p', why: 'ok', pct: b.pct }
}

// stage 1: does a meeting being started now run peer to peer? Only when the switch is on "test group", the person
// starting it is in the test group, and the guard says the meeting point is answering with free budget to spare.
export const ENGINES = ['off', 'testers']
export const MAX_P2P = 50
export async function chooseP2P(admin, meet) {
  if (!configured()) return false
  const s = await settings().catch(() => null)
  if (!s || s.engine !== 'testers') return false
  const email = String((meet && meet.email) || (admin && admin.email) || '').trim().toLowerCase()
  if (!email || !(s.testers || []).includes(email)) return false
  return (await verdict()).use === 'p2p'
}
export async function saveEngine(engine) {
  if (!ENGINES.includes(engine)) throw new Refused('Choose off or test group.')
  await ensure()
  await q('update meet_p2p set engine = $1, updated_at = now() where id = 1', [engine])
  return { ok: true, engine }
}
// Olexweb ends a peer-to-peer meeting: the meeting point tells everyone and lets nobody back in
export async function endRoom(room) {
  if (!configured()) return false
  try { const r = await timed(signalUrl() + '/room/' + room + '?t=' + encodeURIComponent(ticket({ room, identity: 'olexweb', seconds: 120, end: true })), {}, 5000); return r.ok } catch { return false }
}
// how many are in a peer-to-peer meeting now (their devices check in every 30 s)
export async function peopleIn(code) {
  return (await one("select count(*)::int as n from meet_usage where code = $1 and server = 'p2p' and left_at > now()", [code])).n
}
// minutes and who's in: each device checks in every 30 s while in the call (kept to a minute ahead), and says when it
// leaves. A device that vanishes stops counting within a minute. Rows use the same table as LiveKit's, marked 'p2p'
// (not counted against LiveKit's minutes or our own server's).
export async function checkIn(code, identity, name, leaving = false) {
  if (leaving) { await q("update meet_usage set left_at = least(left_at, now()) where identity = $1 and code = $2 and server = 'p2p'", [identity, code]); return { ok: true } }
  await q(`insert into meet_usage (identity, code, server, name, left_at) values ($1, $2, 'p2p', $3, now() + interval '1 minute')
    on conflict (identity) do update set left_at = now() + interval '1 minute' where meet_usage.code = $2 and meet_usage.server = 'p2p'`, [identity, code, String(name || '').slice(0, 60) || null])
  return { ok: true }
}

export async function settings() {
  await ensure()
  return (await one('select engine, testers from meet_p2p where id = 1')) || { engine: 'off', testers: [] }
}
// the test group: Meet account emails (people signed in with these try each stage first)
export async function saveTesters(list) {
  const emails = [...new Set((Array.isArray(list) ? list : String(list || '').split(/[\s,;]+/)).map((e) => String(e).trim().toLowerCase()).filter(Boolean))]
  if (emails.length > 50) throw new Refused('The test group can have up to 50 people.')
  const bad = emails.find((e) => !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(e) || e.length > 120)
  if (bad) throw new Refused(`“${bad}” doesn’t look like an email address.`)
  await ensure()
  await q('update meet_p2p set testers = $1::jsonb, updated_at = now() where id = 1', [JSON.stringify(emails)])
  return { ok: true, testers: emails }
}

// for Admin → Meetings → Usage
export async function adminStatus() {
  const s = await settings(), set = configured()
  const ok = set ? await healthy() : false
  return { stage: 1, configured: set, answering: ok, version: seen.v, engine: s.engine, testers: s.testers, budget: await budget(), verdict: await verdict(),
    free: FREE, guard: GUARD, perJoin: PER_JOIN }
}
