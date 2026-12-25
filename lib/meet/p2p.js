// Peer-to-peer Meet, stage 0: the money guard. Calls will run between people's own devices; a small free "meeting
// point" on Cloudflare (meet-signal/ in this repo) only introduces them. Cloudflare's free plan never bills (no card):
// at a daily limit it just refuses. So this counts the day's free budget, and from 80%, or whenever that meeting point
// doesn't answer, meetings use a second one inside Meet itself (lib/meet/point.js).
//
// Stage 1: with the switch in Admin → Meetings → Usage set to "Test group", a meeting STARTED by someone in the test group
// (their Meet account email) runs peer to peer, for up to 5,000 people. Everyone who joins that
// meeting uses peer to peer with it (one meeting can't be split). Every other meeting is exactly as before (LiveKit).
// Switch off = new meetings go back to LiveKit at once; meetings already running peer to peer carry on until they end.
//
// Settings (on the server, never in the code): MEET_SIGNAL_URL (e.g. https://olexweb-meet-signal.<name>.workers.dev),
// MEET_SIGNAL_SECRET (32+ characters, the same as the meeting point's SIGNAL_SECRET).
// Since 25 Dec every call stays peer to peer at every size; none moves to LiveKit (hub.js: a bigger call has more people to
// carry it). The budget guard now chooses the meeting point instead (pointFor).
// Database: new tables (meet_p2p_points, meet_p2p, meet_p2p_days, meet_p2p_relay_days, meet_p2p_relay_passes), created here when first needed. No existing table is changed.
//
// Relay (for strict networks, e.g. some mobile data, where two devices can't reach each other directly): Cloudflare's
// TURN relay. Devices always try a direct link first; only links that can't go direct pass through the relay. Settings:
// MEET_TURN_KEY_ID and MEET_TURN_KEY_SECRET (Cloudflare dashboard → Realtime → TURN Server → Create), plus a read-only
// Cloudflare API token to read Cloudflare's own figures: MEET_CF_ACCOUNT_ID, MEET_CF_READ_TOKEN (Account Analytics Read,
// Billing Read). Passes last 6 hours and are renewed during a call. The limit is explained at "the relay" below.
import 'server-only'
import crypto from 'node:crypto'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'

// Cloudflare's free daily limits (checked 15 Dec 2026, developers.cloudflare.com: Workers limits; Durable Objects pricing)
export const FREE = { requests: 100_000, gbs: 13_000 }
export const GUARD = 0.8                          // new meetings use the second meeting point from 80% of any daily limit
// what one person joining costs at the meeting point, on the generous side (connection, notes counted 20 to 1, a
// reconnect, and about 2 wakes of the meeting room at 128 MB for ~10 s each). Replaced by measured numbers in stage 1.
export const PER_JOIN = { requests: 8, gbs: 4 }

const env = (k) => String(process.env[k] || '').trim()
export const signalUrl = () => env('MEET_SIGNAL_URL').replace(/\/$/, '')
// how often an ordinary device in a crowd (over 50 people) checks in, in seconds: MEET_CROWD_CHECKIN, 60 to 3600
export const crowdEvery = () => Math.min(3600, Math.max(60, Number(env('MEET_CROWD_CHECKIN')) || 120))
export const configured = () => !!signalUrl() && env('MEET_SIGNAL_SECRET').length >= 32

let ready = false
async function ensure() {
  if (ready) return
  await q(`create table if not exists meet_p2p (id int primary key default 1 check (id = 1), engine text not null default 'off',
    testers jsonb not null default '[]', updated_at timestamptz not null default now())`)
  await q('insert into meet_p2p (id) values (1) on conflict do nothing')
  await q('create table if not exists meet_p2p_days (day date primary key, joins int not null default 0, checks int not null default 0)')
  await q('alter table meet_p2p_days add column if not exists moves int not null default 0')
  ready = true
}

// ---------- the key log (the safety check) ----------
// Every device key Olexweb vouches for in a meeting is written down here (only a fingerprint: a hash of the public half).
// Devices in the call fetch the list and check that every key the meeting point showed them is one Olexweb really
// vouched for, so a meeting point that swapped someone's key is caught. (The safety code people can read out to each
// other covers the rest: it differs if anyone, Olexweb included, put a key in the middle.)
let keysReady = false
async function ensureKeys() {
  if (keysReady) return
  await q('create table if not exists meet_p2p_keys (code text not null, identity text not null, fp text not null, at timestamptz not null default now(), primary key (code, identity, fp))')
  keysReady = true
}
export const fingerprint = (key) => crypto.createHash('sha256').update(String(key)).digest('base64url').slice(0, 22)
export async function logKey(code, identity, key) {
  if (!key || !KEY_RE.test(String(key))) return
  await ensureKeys()
  await q('insert into meet_p2p_keys (code, identity, fp) values ($1, $2, $3) on conflict do nothing', [code, identity, fingerprint(key)])
  if (Math.random() < 0.01) await q("delete from meet_p2p_keys where at < now() - interval '30 days'").catch(() => {})
}
export async function keyLog(code, ids = null) {
  await ensureKeys()
  if (Array.isArray(ids)) return (await q('select identity as i, fp as f from meet_p2p_keys where code = $1 and identity = any($2::text[]) order by at limit 3000', [code, ids.filter((x) => typeof x === 'string' && x.length <= 80).slice(0, 600)])).rows
  return (await q('select identity as i, fp as f from meet_p2p_keys where code = $1 order by at limit 3000', [code])).rows
}

// ---------- events beyond 500: cells ----------
// A meeting point room holds one "cell" of up to CELL_MAX people (each cell is a call of its own: hubs, a tree). Above
// that, new people go to the next cell (its own meeting point room, `<room>_c<k>`). One device per cell (its bridge,
// a computer at the top of its tree) also joins the bridge room (`<room>_x`), where the cells' bridges link to each
// other and pass on the voices of the people talking, the host's pictures, chat, hands and reactions. The host is
// always in cell 0. New table meet_p2p_cells (no existing table changed).
export const CELL_MAX = 400, CELL_BIG = 800        // 800 once the meeting point can list that many (fewer cells: less of Cloudflare's free day)
const cellMax = (point) => (point === 'site' || /^crowd/.test(seen.v || '') ? CELL_BIG : CELL_MAX)
let cellsReady = false
async function ensureCells() {
  if (cellsReady) return
  await q('create table if not exists meet_p2p_cells (code text not null, identity text not null, cell int not null, at timestamptz not null default now(), primary key (code, identity))')
  cellsReady = true
}
export async function cellFor(code, identity, host = false, point = '') {
  await ensureCells()
  let cell = 0
  if (!host) {
    const rows = (await q(`select c.cell, count(*)::int as n from meet_p2p_cells c join meet_usage u on u.identity = c.identity and u.code = c.code
      where c.code = $1 and u.server = 'p2p' and u.left_at > now() group by c.cell`, [code])).rows
    const n = new Map(rows.map((r) => [r.cell, r.n]))
    const max = cellMax(point), mine = await one('select cell from meet_p2p_cells where code = $1 and identity = $2', [code, identity])
    if (mine) cell = mine.cell                                                      // coming back: the same cell
    else while ((n.get(cell) || 0) >= max) cell++
  }
  await q('insert into meet_p2p_cells (code, identity, cell) values ($1, $2, $3) on conflict (code, identity) do update set cell = $3', [code, identity, cell])
  if (Math.random() < 0.01) await q("delete from meet_p2p_cells where at < now() - interval '30 days'").catch(() => {})
  return cell
}
export async function cellCount(code) {
  await ensureCells()
  return ((await one('select coalesce(max(cell), 0)::int as m from meet_p2p_cells where code = $1', [code])) || { m: 0 }).m + 1
}
// Commands from the host (or a co-host) to people in other cells: a sealed note can't reach across meeting points, so
// Olexweb signs the command (ECDSA P-256; key made from MEET_SIGNAL_SECRET, never stored) and every device checks it
// with the public half it got when joining.
let signer = null
function cmdSigner() {
  if (signer) return signer
  let d = crypto.createHmac('sha256', env('MEET_SIGNAL_SECRET')).update('olexweb-meet command key').digest()
  for (let k = 0; k < 8; k++) {
    try {
      const ecdh = crypto.createECDH('prime256v1'); ecdh.setPrivateKey(d)
      const raw = ecdh.getPublicKey()                              // 0x04 || x || y
      const jwk = { kty: 'EC', crv: 'P-256', d: d.toString('base64url'), x: raw.subarray(1, 33).toString('base64url'), y: raw.subarray(33, 65).toString('base64url') }
      signer = { key: crypto.createPrivateKey({ key: jwk, format: 'jwk' }), pub: raw.toString('base64url') }
      return signer
    } catch { d = crypto.createHash('sha256').update(d).digest() }   // (a key outside the curve's range: practically never)
  }
  throw new Error('No command key.')
}
export const cmdKey = () => (configured() ? cmdSigner().pub : null)
export function signCmd(o) {
  const s = JSON.stringify(o)
  return { s, sig: crypto.sign('sha256', Buffer.from(s), { key: cmdSigner().key, dsaEncoding: 'ieee-p1363' }).toString('base64url') }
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
let asking = null
export async function healthy() {
  if (!configured()) return false
  if (Date.now() - seen.at < 60_000) return seen.ok
  // everyone who asks meanwhile waits for the same answer (counted as "down" while asking, a few people joining at the
  // same moment were enough to send a meeting to the second meeting point), and one missed answer is asked again
  asking = asking || (async () => {
    let ok = false, v = null
    for (let k = 0; k < 2 && !ok; k++) try { const r = await timed(signalUrl() + '/health'); const j = r.ok ? await r.json() : null; ok = !!(j && j.ok); v = (j && j.v) || null } catch {}
    seen = { at: ok ? Date.now() : Date.now() - 45_000, ok, v }                    // down: asked again after 15 s
    await count('checks').catch(() => {})
  })().finally(() => { asking = null })
  await asking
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
  const second = env('MEET_SITE_POINT') !== 'off'
  if (!(await healthy())) return { use: 'p2p', why: second ? 'not-answering' : 'not-answering-only' }
  const b = await budget()
  if (b.pct >= GUARD * 100) return { use: 'p2p', why: second ? 'free-budget' : 'ok', pct: b.pct }
  return { use: 'p2p', why: 'ok', pct: b.pct }
}

// stage 1: does a meeting being started now run peer to peer? Only when the switch is on "test group", the person
// starting it is in the test group, and the guard says the meeting point is answering with free budget to spare.
export const ENGINES = ['off', 'testers', 'everyone']   // everyone: every meeting starting now
export const MAX_P2P = 5000                          // up to 50: every computer linked to every other; above: a tree (components/meet/p2p/hub.js); above CELL_MAX: cells joined by bridges
export async function chooseP2P(admin, meet) {
  if (!configured()) return false
  const s = await settings().catch(() => null)
  if (!s || (s.engine !== 'testers' && s.engine !== 'everyone')) return false
  if (s.engine === 'everyone') return true                                        // every call, of every size (the meeting point: pointFor)
  const email = String((meet && meet.email) || (admin && admin.email) || '').trim().toLowerCase()
  if (!email || !(s.testers || []).includes(email)) return false
  return true
}
export async function saveEngine(engine) {
  if (!ENGINES.includes(engine)) throw new Refused('Choose off, test group or everyone.')
  await ensure()
  await q('update meet_p2p set engine = $1, updated_at = now() where id = 1', [engine])
  return { ok: true, engine }
}
// Olexweb ends a peer-to-peer meeting: the meeting point tells everyone and lets nobody back in
export async function endRoom(room) {
  if (!configured()) return false
  await import('./point').then((p) => p.endHere(room)).catch(() => {})
  try { const r = await timed(signalUrl() + '/room/' + room + '?t=' + encodeURIComponent(ticket({ room, identity: 'olexweb', seconds: 120, end: true })), {}, 5000); return r.ok } catch { return false }
}
// how many are in a peer-to-peer meeting now (their devices check in every 30 s)
export async function peopleIn(code) {
  return (await one("select count(*)::int as n from meet_usage where code = $1 and server = 'p2p' and left_at > now()", [code])).n
}
// minutes and who's in: each device checks in every 30 s while in the call (kept to a minute ahead), and says when it
// leaves. A device that vanishes stops counting within a minute. Rows use the same table as LiveKit's, marked 'p2p'
// (not counted against LiveKit's minutes or our own server's).
//   every: how often this device checks in (seconds): 30, or 120 in a crowd
export async function checkIn(code, identity, name, leaving = false, every = 30) {
  const keep = Math.min(3600, Math.max(30, Number(every) || 30)) + 30
  if (leaving) { await q("update meet_usage set left_at = least(left_at, now()) where identity = $1 and code = $2 and server = 'p2p'", [identity, code]); return { ok: true } }
  const up = await q("update meet_usage set left_at = now() + make_interval(secs => $3) where identity = $1 and code = $2 and server = 'p2p'", [identity, code, keep])
  if (up.rowCount) return { ok: true }
  // extra: they arrived when 100 were already in (billed per 30 minutes after the meeting, as on LiveKit: lib/meet/plans.js billMeeting)
  await q(`insert into meet_usage (identity, code, server, name, left_at, extra) values ($1, $2, 'p2p', $3, now() + interval '1 minute',
      (select count(*) from meet_usage where code = $2 and server = 'p2p' and left_at > now()) >= 100)
    on conflict (identity) do update set left_at = now() + interval '1 minute' where meet_usage.code = $2 and meet_usage.server = 'p2p'`, [identity, code, String(name || '').slice(0, 60) || null])
  return { ok: true }
}

// ---------- which meeting point ----------
// Cloudflare's (meet-signal/) normally. When it doesn't answer, or its free day is nearly used up, the meeting uses the
// second one, inside Meet itself (lib/meet/point.js), and stays there until it ends. Devices already in the call are told
// at their next check-in and change over by themselves; the call isn't interrupted (it runs between the devices).
let pointsReady = false
const sitePoint = () => String(process.env.MEET_ORIGIN || '').trim().replace(/\/$/, '') + '/api/meet/point'
export const pointUrl = (point) => (point === 'site' ? sitePoint() : signalUrl().replace(/^http/, 'ws'))
const downSaid = new Map()                                                       // meeting → who says Cloudflare's doesn't answer
export async function pointFor(code, { starting = false, down = null } = {}) {
  if (env('MEET_SITE_POINT') === 'off') return 'cloudflare'                         // no second meeting point where Meet's site runs as many separate copies (its rooms live in one program's memory)
  if (!pointsReady) { await q('create table if not exists meet_p2p_points (code text primary key, point text not null, at timestamptz not null default now())'); pointsReady = true }
  if (await one("select 1 from meet_p2p_points where code = $1 and point = 'site'", [code])) return 'site'
  let change = false
  if (down) {
    const who = downSaid.get(code) || new Map(), t = Date.now(); for (const [k, at] of who) if (t - at > 120_000) who.delete(k)
    who.set(down, t); downSaid.set(code, who); if (downSaid.size > 500) downSaid.delete(downSaid.keys().next().value)
    change = who.size >= 2 || (await peopleIn(code)) <= 20 || !(await healthy())
  } else change = !(await healthy()) || (starting && (await budget()).pct >= GUARD * 100) || (await budget()).pct >= 97
  if (!change) return 'cloudflare'
  await q("insert into meet_p2p_points (code, point) values ($1, 'site') on conflict (code) do nothing", [code])
  if (Math.random() < 0.05) await q("delete from meet_p2p_points where at < now() - interval '30 days'").catch(() => {})
  return 'site'
}

// ---------- the relay ----------
// Cloudflare charges only for data its relay sends to devices, past 1,000 GB in a billing month (billing dates are UTC,
// set by the account's first payment; 1,000 GB shared by the relay, the SFU and MoQ). The limit follows that month: the
// billing day set in Admin, else read from Cloudflare (read-only key with "Billing Read"), else the 15th (Realtime was
// activated on 15 Dec 2026). Use = the largest of: Cloudflare's relay figure for all relay keys (read-only key with
// "Account Analytics Read", every 5 minutes), Cloudflare's billed Realtime data for the period, and our devices' reports. At 900 GB no passes are handed out, devices are told to stop, and
// every pass still out is cancelled at Cloudflare (it stops counting at once).
export const RELAY = { free: 1000e9, stop: 900e9, ttl: 6 * 3600, overhead: 1.1, maxReport: 300e6 }   // 300 MB per 30 s check-in = 80 Mbit/s, far above any real call
export const relayConfigured = () => /^[A-Za-z0-9_-]{8,128}$/.test(env('MEET_TURN_KEY_ID')) && env('MEET_TURN_KEY_SECRET').length >= 16
const readConfigured = () => /^[a-f0-9]{32}$/.test(env('MEET_CF_ACCOUNT_ID')) && env('MEET_CF_READ_TOKEN').length >= 20
const dayOf = (d) => d.toISOString().slice(0, 10)
let relayReady = false
async function ensureRelay() {
  if (relayReady) return
  await ensure()
  await q('create table if not exists meet_p2p_relay_days (day date primary key, bytes bigint not null default 0, passes int not null default 0)')
  await q('create table if not exists meet_p2p_relay_passes (username text primary key, until timestamptz not null, revoked boolean not null default false)')
  await q('alter table meet_p2p add column if not exists bill_day int, add column if not exists bill_from text, add column if not exists bill_at timestamptz')
  relayReady = true
}

// the billing month containing `now`, for a billing day (1-31; a short month uses its last day)
export function periodFor(day, now = new Date()) {
  const at = (y, m) => new Date(Date.UTC(y, m, Math.min(day, new Date(Date.UTC(y, m + 1, 0)).getUTCDate())))
  let start = at(now.getUTCFullYear(), now.getUTCMonth())
  if (start > now) start = at(now.getUTCFullYear(), now.getUTCMonth() - 1)
  return { start, end: at(start.getUTCFullYear(), start.getUTCMonth() + 1) }
}
const cfApi = (path, init = {}, ms = 8000) => timed('https://api.cloudflare.com/client/v4' + path, { ...init, headers: { Authorization: 'Bearer ' + env('MEET_CF_READ_TOKEN'), 'Content-Type': 'application/json', ...(init.headers || {}) } }, ms)
// Cloudflare's billing record (read-only key with "Billing Read"), every 5 minutes: the billing day, and how much Realtime
// data it has counted this period. Realtime's 1,000 GB is shared by the relay (TURN), the SFU and MoQ; Olexweb only uses
// the relay, but this figure covers all three.
let billSeen = { at: 0, day: null, bytes: null, err: null }
const GB = { gb: 1e9, gib: 2 ** 30, mb: 1e6, mib: 2 ** 20, tb: 1e12, b: 1, byte: 1, bytes: 1 }
async function cloudflareBilling() {
  if (!readConfigured()) return null
  if (Date.now() - billSeen.at < 300_000) return billSeen
  billSeen = { at: Date.now(), day: null, bytes: null, err: null }
  try {
    const r = await cfApi(`/accounts/${env('MEET_CF_ACCOUNT_ID')}/billable-usage`)
    const j = r.ok ? await r.json() : null
    if (!j || !Array.isArray(j.result)) { billSeen.err = 'billing HTTP ' + r.status; return billSeen }
    const start = j.result.map((x) => x && (x.BillingPeriodStart || x.ChargePeriodStart)).find(Boolean), d = start ? new Date(start) : null
    if (d && !isNaN(d)) billSeen.day = d.getUTCDate()
    let bytes = 0
    for (const x of j.result) {
      const what = [x && x.ServiceName, x && x.ServiceFamilyName, x && x.ChargeDescription].join(' ')
      const unit = String((x && (x.ConsumedUnit || x.PricingUnit)) || '').toLowerCase().replace(/[^a-z]/g, '')
      if (/realtime|calls|turn|sfu|moq/i.test(what) && GB[unit]) bytes += (Number(x.ConsumedQuantity) || 0) * GB[unit]
    }
    billSeen.bytes = bytes
  } catch (e) { billSeen.err = String(e && e.message || e) }
  return billSeen
}
// the billing day: set in Admin, else read from Cloudflare (kept), else the day Realtime was turned on (15th: Cloudflare
// sets the billing date at the first paid purchase, and Realtime was activated 15 Dec 2026)
export const ACTIVATED_DAY = 15
async function billingDay() {
  const s = await one('select bill_day, bill_from from meet_p2p where id = 1')
  if (s && s.bill_day && s.bill_from === 'admin') return { day: s.bill_day, from: 'admin' }
  const b = await cloudflareBilling().catch(() => null)
  if (b && b.day) { if (!s || s.bill_day !== b.day || s.bill_from !== 'cloudflare') await q("update meet_p2p set bill_day = $1, bill_from = 'cloudflare', bill_at = now() where id = 1", [b.day]); return { day: b.day, from: 'cloudflare' } }
  if (s && s.bill_day) return { day: s.bill_day, from: s.bill_from || 'cloudflare' }
  return { day: ACTIVATED_DAY, from: 'activation' }
}
export async function relayPeriod(now = new Date()) {
  await ensureRelay()
  const b = await billingDay()
  return { ...periodFor(b.day, now), day: b.day, from: b.from }
}
// Cloudflare's relay figure: bytes its relay (all TURN keys on the account) sent to devices since the first day of the
// period. Every 5 minutes.
let cfSeen = { at: 0, key: '', bytes: null, err: null }
async function cloudflareRelay(start) {
  if (!readConfigured()) return null
  const key = dayOf(start)
  if (cfSeen.key === key && Date.now() - cfSeen.at < 300_000) return cfSeen.bytes
  cfSeen = { at: Date.now(), key, bytes: null, err: null }
  const query = `query($a: string!, $from: Date!, $to: Date!) { viewer { accounts(filter: { accountTag: $a }) {
    callsTurnUsageAdaptiveGroups(limit: 100, filter: { date_geq: $from, date_leq: $to }) { sum { egressBytes } } } } }`
  try {
    const r = await cfApi('/graphql', { method: 'POST', body: JSON.stringify({ query, variables: { a: env('MEET_CF_ACCOUNT_ID'), from: key, to: dayOf(new Date()) } }) })
    const j = r.ok ? await r.json() : null
    const acc = j && j.data && j.data.viewer && j.data.viewer.accounts && j.data.viewer.accounts[0]
    if (!acc || (j.errors && j.errors.length)) { cfSeen.err = (j && j.errors && j.errors[0] && j.errors[0].message) || 'HTTP ' + r.status; return null }
    cfSeen.bytes = (acc.callsTurnUsageAdaptiveGroups || []).reduce((n, x) => n + (Number(x && x.sum && x.sum.egressBytes) || 0), 0)
  } catch (e) { cfSeen.err = String(e && e.message || e) }
  return cfSeen.bytes
}
let stopped = '', useSeen = { at: 0, v: null }
export async function relayUse(fresh = false) {
  if (!fresh && useSeen.v && Date.now() - useSeen.at < 20_000) return useSeen.v       // check-ins come every 30 s from every device
  useSeen = { at: Date.now(), v: await relayUseNow() }
  return useSeen.v
}
async function relayUseNow() {
  const p = await relayPeriod()
  const o = (await one('select coalesce(sum(bytes), 0)::text as bytes, coalesce(sum(passes), 0)::int as passes from meet_p2p_relay_days where day >= $1', [dayOf(p.start)])) || { bytes: '0', passes: 0 }
  const ours = Number(o.bytes) || 0, cf = await cloudflareRelay(p.start).catch(() => null)
  const bill = await cloudflareBilling().catch(() => null), billed = bill && bill.bytes != null ? bill.bytes : null
  const bytes = Math.max(ours, cf || 0, billed || 0), open = bytes < RELAY.stop
  if (!open && stopped !== dayOf(p.start)) { stopped = dayOf(p.start); await revokeAll().catch(() => {}) }   // once per period, then again with each refused pass
  return { bytes, ours, cloudflare: cf, billed, cloudflareError: readConfigured() ? (cf == null ? cfSeen.err : null) || (billed == null && bill ? bill.err : null) : null, reads: readConfigured(), passes: o.passes,
    period: { start: p.start.toISOString(), end: p.end ? p.end.toISOString() : null, day: p.day, from: p.from }, stop: RELAY.stop, free: RELAY.free, open, pct: Math.round(bytes / RELAY.stop * 1000) / 10 }
}
// a device reports what it received through the relay since its last report (counted with 10% for the relay's own overhead)
export async function addRelay(bytes) {
  const n = Math.round(Math.min(Math.max(Number(bytes) || 0, 0), RELAY.maxReport) * RELAY.overhead)
  if (!n) return
  await ensureRelay()
  await q('insert into meet_p2p_relay_days (day, bytes) values ($1, $2) on conflict (day) do update set bytes = meet_p2p_relay_days.bytes + $2', [dayOf(new Date()), n])
}
// cancel every pass still out (Cloudflare stops counting it at once and disconnects it shortly after)
export async function revokeAll() {
  if (!relayConfigured()) return 0
  await ensureRelay()
  const rows = (await q('select username from meet_p2p_relay_passes where until > now() and not revoked limit 2000')).rows
  let n = 0
  for (let i = 0; i < rows.length; i += 20) {
    await Promise.all(rows.slice(i, i + 20).map(async ({ username }) => {
      try {
        const r = await timed(`https://rtc.live.cloudflare.com/v1/turn/keys/${env('MEET_TURN_KEY_ID')}/credentials/${encodeURIComponent(username)}/revoke`, { method: 'POST', headers: { Authorization: 'Bearer ' + env('MEET_TURN_KEY_SECRET') } }, 5000)
        if (r.ok || r.status === 404) { n++; await q('update meet_p2p_relay_passes set revoked = true where username = $1', [username]) }
      } catch {}
    }))
  }
  return n
}
// Admin: the billing day as shown in Cloudflare → Billing (1-31), or empty to let Olexweb find it / use the last 31 days
export async function saveBillDay(day) {
  await ensureRelay()
  const d = day === '' || day == null ? null : Number(day)
  if (d != null && !(Number.isInteger(d) && d >= 1 && d <= 31)) throw new Refused('Choose a day from 1 to 31.')
  await q('update meet_p2p set bill_day = $1, bill_from = $2, bill_at = null where id = 1', [d, d == null ? null : 'admin'])
  useSeen = { at: 0, v: null }
  return { ok: true, day: d }
}
// a short-lived relay pass for one device (null when not set up, at the stop, or when Cloudflare doesn't answer in time:
// the call then works direct-only, as before)
const portOk = (u) => !/:53(\?|$)/.test(u)                                        // browsers stall on port 53
export async function relayPass(who = '') {
  if (!relayConfigured()) return null
  try {
    if (!(await relayUse()).open) { await revokeAll().catch(() => {}); return null }
    const r = await timed(`https://rtc.live.cloudflare.com/v1/turn/keys/${env('MEET_TURN_KEY_ID')}/credentials/generate-ice-servers`, {
      method: 'POST', headers: { Authorization: 'Bearer ' + env('MEET_TURN_KEY_SECRET'), 'Content-Type': 'application/json' },
      body: JSON.stringify({ ttl: RELAY.ttl, ...(who ? { customIdentifier: String(who).replace(/[^A-Za-z0-9_-]/g, '').slice(0, 32) } : {}) }) }, 3000)
    if (!r.ok) return null
    const j = await r.json()
    const list = (Array.isArray(j && j.iceServers) ? j.iceServers : j && j.iceServers ? [j.iceServers] : [])
      .map((x) => ({ ...x, urls: (Array.isArray(x.urls) ? x.urls : [x.urls]).filter((u) => typeof u === 'string' && portOk(u)) }))
      .filter((x) => x.urls.length && (!x.urls.some((u) => /^turns?:/.test(u)) || (x.username && x.credential)))
    const turn = list.find((x) => x.urls.some((u) => /^turns?:/.test(u)))
    if (!turn) return null
    await q('insert into meet_p2p_relay_passes (username, until) values ($1, now() + make_interval(secs => $2)) on conflict do nothing', [String(turn.username), RELAY.ttl])
    await q('insert into meet_p2p_relay_days (day, passes) values ($1, 1) on conflict (day) do update set passes = meet_p2p_relay_days.passes + 1', [dayOf(new Date())]).catch(() => {})
    q("delete from meet_p2p_relay_passes where until < now() - interval '1 day'").catch(() => {})
    return { ice: list, until: Date.now() + RELAY.ttl * 1000 }
  } catch { return null }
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
    free: FREE, guard: GUARD, perJoin: PER_JOIN, relay: { configured: relayConfigured(), ...(await relayUse(true)) } }
}
