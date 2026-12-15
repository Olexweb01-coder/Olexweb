// Tests for the meeting point: correctness first, then crowds (hundreds and thousands of fake devices at once).
//   node test/run.mjs                          → starts the Node meeting point in-process and tests it
//   node test/run.mjs --url ws://127.0.0.1:8787 → tests a running one (e.g. `wrangler dev`, the real Cloudflare code)
//   add --quick for a short run
// Fake devices behave like phones: they join in bursts, send connection notes to the people they'd link to, update
// their details, drop off without saying goodbye (signal lost), come back (network switch), and leave.
import WebSocket from 'ws'
import { makeTicket, LIMITS } from '../src/core.js'
import { spawn } from 'node:child_process'

const args = process.argv.slice(2), arg = (k) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : null }
const SECRET = process.env.SIGNAL_SECRET || 'test-secret-only-for-tests-0123456789'
const quick = args.includes('--quick')
// --lag 250: pretend every note takes this long each way (like Lagos to Cloudflare), to prove the checks don't depend on a fast line
const LAG = Number(arg('--lag')) || 0
const later = (fn) => (LAG ? setTimeout(fn, LAG) : fn())
let BASE = arg('--url'), local = null
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const results = []
// wait until something is true (checked every 50 ms), up to `ms`; real networks are slower than a sandbox
const until = async (fn, ms = 8000) => { const end = Date.now() + ms; while (Date.now() < end) { if (fn()) return true; await sleep(50) } return !!fn() }
function check(name, ok, detail = '') { results.push({ name, ok, detail }); console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  — ' + detail : ''}`) }
const pct = (arr, p) => { if (!arr.length) return 0; const s = [...arr].sort((a, b) => a - b); return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))] }

// one fake device
class Device {
  constructor(room, id, { host = 0, name = id } = {}) { this.room = room; this.id = id; this.host = host; this.name = name; this.peers = new Map(); this.got = []; this.errs = []; this.count = 0; this.closedCode = null; this.lat = [] }
  async connect(ticket) {
    const t = ticket || await makeTicket(SECRET, { r: this.room, i: this.id, n: this.name, h: this.host, e: Math.floor(Date.now() / 1000) + 3600 })
    return new Promise((resolve) => {
      const ws = this.ws = new WebSocket(`${BASE}/room/${this.room}?t=${encodeURIComponent(t)}`)
      let done = false
      const fin = (v) => { if (!done) { done = true; clearTimeout(limit); resolve(v) } }
      // never wait forever: a connection with no answer in 20 s counts as failed (and the test says so)
      const limit = setTimeout(() => { this.timedOut = true; try { ws.terminate() } catch {}; fin(false) }, 20000)
      ws.on('message', (raw) => later(() => {
        const s = raw.toString(); if (s === 'pong') { this.pong = true; return }
        const m = JSON.parse(s)
        if (m.t === 'hello') { for (const p of m.peers) this.peers.set(p.i, p); this.count = m.count; this.hello = m; if (this.onHello) this.onHello(); fin(true) }
        else if (m.t === 'roster') { if (m.gone) this.gone = (this.gone || []).concat(m.gone); for (const p of m.add) if (p.i !== this.id) this.peers.set(p.i, p); for (const i of m.del) this.peers.delete(i); this.count = m.count }
        else if (m.t === 'from') { this.got.push(m); if (m.d && m.d.at) this.lat.push(Date.now() - m.d.at); if (m.d && m.d.kind === 'offer' && !m.all) this.send({ t: 'to', to: m.f, d: { kind: 'answer', sdp: 'x'.repeat(2500), at: Date.now() } }) }
        else if (m.t === 'meta') { const p = this.peers.get(m.i); if (p) p.m = m.d }
        else if (m.t === 'err') this.errs.push(m)
      }))
      ws.on('close', (code) => later(() => { this.closedCode = code; fin(false) }))
      ws.on('error', () => later(() => fin(false)))
      ws.on('unexpected-response', (_, res) => { this.refused = res.statusCode; fin(false) })
    })
  }
  send(o) { const t = typeof o === 'string' ? o : JSON.stringify(o); later(() => { if (this.ws && this.ws.readyState === 1) this.ws.send(t) }) }
  drop() { later(() => { try { this.ws.terminate() } catch {} }) }            // signal lost: no goodbye
  bye() { this.send({ t: 'bye' }) }
  offerTo(ids) { for (const i of ids) this.send({ t: 'to', to: i, d: { kind: 'offer', sdp: 'x'.repeat(4000), at: Date.now() } }) }
}
const join = async (devs, spread = 0) => { await Promise.all(devs.map(async (d, k) => { if (spread) await sleep(Math.random() * spread); await d.connect() })); return devs }

async function functional() {
  const R = 'm_func_' + Date.now()
  const a = new Device(R, 'h_a', { host: 1 }), b = new Device(R, 'g_b')
  check('a device with a good ticket joins', await a.connect())
  await b.connect(); await until(() => a.peers.has('g_b') && a.count === 2)
  check('the first device is told who joined', a.peers.has('g_b') && a.count === 2, `count ${a.count}`)
  check('the new device gets the list of who is here', b.peers.has('h_a'))
  b.send({ t: 'to', to: 'h_a', d: { kind: 'offer', sdp: 'x', at: Date.now() } }); await until(() => b.got.some((m) => m.f === 'h_a' && m.d.kind === 'answer'))
  check('a note reaches one person', a.got.some((m) => m.f === 'g_b' && m.d.kind === 'offer'))
  check('the answer comes back', b.got.some((m) => m.f === 'h_a' && m.d.kind === 'answer'))
  a.send({ t: 'meta', d: { wifi: 1, score: 90 } }); await until(() => b.peers.get('h_a') && b.peers.get('h_a').m)
  check('details updates reach others', b.peers.get('h_a') && b.peers.get('h_a').m && b.peers.get('h_a').m.score === 90)
  b.send('ping'); await until(() => b.pong)
  check('keep-alive ping is answered', !!b.pong)
  const bad = new Device(R, 'x_bad'); const forged = (await makeTicket('wrong-secret', { r: R, i: 'x_bad', n: 'x', h: 1, e: Math.floor(Date.now() / 1000) + 60 }))
  check('a forged ticket is refused', !(await bad.connect(forged)))
  const wrongRoom = new Device(R, 'x_wr'); const other = await makeTicket(SECRET, { r: 'm_other', i: 'x_wr', n: 'x', h: 0, e: Math.floor(Date.now() / 1000) + 60 })
  check("a ticket for another meeting is refused", !(await wrongRoom.connect(other)))
  const old = new Device(R, 'x_old'); const expired = await makeTicket(SECRET, { r: R, i: 'x_old', n: 'x', h: 0, e: Math.floor(Date.now() / 1000) - 5 })
  check('an expired ticket is refused', !(await old.connect(expired)))
  // the same person again (network switch): the old connection gives way, others see no "left"
  const b2 = new Device(R, 'g_b'); await b2.connect(); await until(() => b.closedCode != null); await sleep(500 + 2 * LAG)
  check('rejoining replaces the old connection', b.closedCode === 4001, `old closed with ${b.closedCode}`)
  check('others still see them (no false "left")', a.peers.has('g_b') && a.count === 2, `count ${a.count}`)
  b2.send({ t: 'to', to: 'nobody', d: 1 }); await until(() => b2.errs.some((e) => e.c === 'gone'))
  check('a note to someone who left says so', b2.errs.some((e) => e.c === 'gone'))
  b2.send('{"t":"all","d":"' + 'x'.repeat(LIMITS.noteBytes + 10) + '"}'); await until(() => b2.errs.some((e) => e.c === 'big')); await sleep(300)
  check('an oversized note is refused, connection kept', b2.errs.some((e) => e.c === 'big') && b2.ws.readyState === 1)
  for (let i = 0; i < LIMITS.burst + 50; i++) b2.send({ t: 'all', d: i }); await until(() => b2.errs.some((e) => e.c === 'slow')); await sleep(1500 + 2 * LAG)
  check('a flood is slowed, not passed on', b2.errs.some((e) => e.c === 'slow') && a.got.filter((m) => m.all).length <= LIMITS.burst + 5, `${a.got.filter((m) => m.all).length} passed`)
  b2.drop(); await until(() => !a.peers.has('g_b') && a.count === 1, 15000)
  // a full meeting turns the next person away clearly. It needs 1,000 connections at once, so it runs only in the
  // sandbox (a home internet line shouldn't carry it, and it isn't worth 1,000 of Cloudflare's free requests); add --full to force it
  if (local || args.includes('--full')) {
  const F = 'm_full_' + Date.now(), fill = []; for (let i = 0; i < LIMITS.maxPeople; i++) fill.push(new Device(F, 'g_' + i))
  await join(fill, 2000)
  const extra = new Device(F, 'g_extra'); await extra.connect()
  check(`a meeting of ${LIMITS.maxPeople} turns the next person away with "full"`, extra.refused === 409 || (extra.errs.some((e) => e.c === 'full') && extra.closedCode === 4009), `answer ${extra.refused || extra.closedCode}`)
  for (const d of fill) d.drop()
  }
  check('signal lost: others are told they left', !a.peers.has('g_b') && a.count === 1, `count ${a.count}`)
  a.bye(); await until(() => a.closedCode != null)
  check('saying goodbye closes cleanly', a.closedCode === 1000, `code ${a.closedCode}`)
}

// stage 1: device keys on cards, the host removing someone, Olexweb ending a meeting
async function stage1() {
  const R = 'm_s1_' + Date.now(), exp = Math.floor(Date.now() / 1000) + 3600
  const key = 'B' + 'x'.repeat(86)   // the size of a device's public key
  const h = new Device(R, 'h_1', { host: 1 }), g = new Device(R, 'g_2'), g3 = new Device(R, 'g_3')
  await h.connect(await makeTicket(SECRET, { r: R, i: 'h_1', n: 'Host', h: 1, e: exp, k: key }))
  await g.connect(); await g3.connect()
  check("a person's card carries their device key and when they joined", g.peers.get('h_1') && g.peers.get('h_1').k === key && g.peers.get('h_1').j > 0)
  await until(() => h.peers.has('g_3'))
  check('people with no key get an empty key, not an error', h.peers.get('g_2') && h.peers.get('g_2').k === null)
  g.send({ t: 'kick', i: 'g_3' }); await sleep(600 + 2 * LAG)
  check('a guest cannot remove anyone', g3.ws.readyState === 1 && g3.closedCode == null)
  h.send({ t: 'kick', i: 'g_3' }); await until(() => g3.closedCode != null || g3.errs.some((e) => e.c === 'removed'))
  // they're told "removed" (their device then leaves by itself) and the line is closed; anything they still send is ignored
  const before = h.got.length; g3.send({ t: 'all', d: 'still here?' }); await sleep(600 + 2 * LAG)
  check('the host removes someone', g3.errs.some((e) => e.c === 'removed') && h.got.length === before, `told: ${g3.errs.some((e) => e.c === 'removed')}, closed ${g3.closedCode}`)
  await until(() => !g.peers.has('g_3'))
  check('others see the removed person leave, marked as removed (devices let go at once)', !g.peers.has('g_3') && (g.gone || []).includes('g_3'))
  const d4 = new Device(R, 'g_4'); await d4.connect(); await until(() => g.peers.has('g_4')); d4.drop(); await until(() => !g.peers.has('g_4'), 15000)
  check('a dropped line is not marked as gone (they may still be in the call device to device)', !g.peers.has('g_4') && !(g.gone || []).includes('g_4'))
  const again = new Device(R, 'g_3'); await again.connect()
  check('a removed person cannot come back', !again.hello && again.refused === 403, `answer ${again.refused}`)
  const endUrl = BASE.replace(/^ws/, 'http') + `/room/${R}?t=` + encodeURIComponent(await makeTicket(SECRET, { r: R, i: 'olexweb', n: '', h: 0, e: exp, o: 'end' }))
  const fake = BASE.replace(/^ws/, 'http') + `/room/${R}?t=` + encodeURIComponent(await makeTicket(SECRET, { r: R, i: 'h_1', n: '', h: 1, e: exp, o: 'end' }))
  const f = await fetch(fake).catch(() => ({ status: 0 }))
  check('only Olexweb can end a meeting', f.status !== 200 && h.ws.readyState === 1, `answer ${f.status}`)
  const e = await fetch(endUrl)
  await until(() => h.closedCode != null && g.closedCode != null)
  check('Olexweb ends a meeting: everyone is told', e.status === 200 && h.closedCode === 4004 && g.closedCode === 4004, `answer ${e.status}, closed ${h.closedCode}/${g.closedCode}`)
  const late = new Device(R, 'g_9'); await late.connect()
  check('nobody can join an ended meeting', !late.hello && late.refused === 410, `answer ${late.refused}`)
}

// a crowd: `rooms` meetings of `size` people, joining within `spread` ms; each new person sends connection notes to
// up to `links` people (mesh ≤ 8 → everyone; bigger → the hubs), then some drop, some come back, some leave.
async function crowd(label, { rooms, size, spread, links, churn = 0.1 }) {
  const t0 = Date.now(), all = []
  for (let r = 0; r < rooms; r++) { const R = `m_load_${label.replace(/\W/g, '')}_${r}_${t0}`; for (let i = 0; i < size; i++) all.push(new Device(R, (i === 0 ? 'h_' : 'g_') + i, { host: i === 0 ? 1 : 0 })) }
  // as each device arrives it does what a phone does: sends connection notes to the people it will link to (in a
  // small meeting everyone; in a big one a few picked from those it knows about) and shares its details
  for (const d of all) d.onHello = () => {
    const known = [...d.peers.keys()], pick = size <= 8 ? known : known.sort(() => Math.random() - 0.5)
    d.planned = pick.slice(0, links).length; d.offerTo(pick.slice(0, links))
    d.send({ t: 'meta', d: { wifi: Math.random() < 0.3 ? 1 : 0, score: Math.round(Math.random() * 100) } })
  }
  await join(all, spread)
  const joined = all.filter((d) => d.hello).length
  check(`${label}: everyone joined`, joined === all.length, `${joined}/${all.length} in ${((Date.now() - t0) / 1000).toFixed(1)} s`)
  await sleep(1500 + size)
  const sent = all.reduce((n, d) => n + (d.planned || 0), 0)
  const answered = all.reduce((n, d) => n + d.got.filter((m) => m.d && m.d.kind === 'answer').length, 0)
  const lat = all.flatMap((d) => d.lat)
  check(`${label}: every connection note answered`, answered >= sent * 0.999, `${answered}/${sent}`)
  // over a home internet line to Cloudflare (not this machine), a crowd of fake people all on one line is slower than real phones each on their own
  const slack = /127\.0\.0\.1|localhost/.test(BASE) ? 500 : 1500
  check(`${label}: notes arrive fast`, pct(lat, 95) < slack + 2 * LAG, `p50 ${pct(lat, 50)} ms, p95 ${pct(lat, 95)} ms, p99 ${pct(lat, 99)} ms`)
  // churn: some lose signal, some come back on a new network, some leave properly
  const n = Math.max(1, Math.floor(all.length * churn)), shuffled = [...all].sort(() => Math.random() - 0.5)
  const dropped = shuffled.slice(0, n), back = dropped.slice(0, Math.floor(n / 2)), leavers = shuffled.slice(n, n + Math.floor(n / 2))
  for (const d of dropped) d.drop(); for (const d of leavers) d.bye()
  await sleep(700)
  const fresh = back.map((d) => new Device(d.room, d.id, { host: d.host }))
  await join(fresh, 300)
  await sleep(1200 + size * 2)
  const live = all.filter((d) => !dropped.includes(d) && !leavers.includes(d)).concat(fresh)
  const expect = new Map(); for (const d of live) expect.set(d.room, (expect.get(d.room) || 0) + 1)
  const wrong = live.filter((d) => d.count !== expect.get(d.room))
  check(`${label}: after drops and returns, everyone has the right head count`, wrong.length === 0, wrong.length ? `${wrong.length} wrong, e.g. ${wrong[0].count} vs ${expect.get(wrong[0].room)}` : `${live.length} people`)
  if (size <= LIMITS.fullList) {
    const stale = live.filter((d) => { const want = live.filter((x) => x.room === d.room && x.id !== d.id).map((x) => x.id); return want.some((i) => !d.peers.has(i)) || [...d.peers.keys()].some((i) => !want.includes(i)) })
    check(`${label}: everyone's list of people is exact`, stale.length === 0, stale.length ? `${stale.length} off` : '')
  }
  const errs = live.flatMap((d) => d.errs.filter((e) => e.c !== 'gone'))
  check(`${label}: no errors`, errs.length === 0, errs.length ? JSON.stringify(errs[0]) : '')
  for (const d of live) d.drop()
  await sleep(500)
}

;(async () => {
  setTimeout(() => { console.log('\nFAIL  the tests took over 10 minutes, so they were stopped'); if (local) local.kill(); process.exit(1) }, 600_000).unref()
  if (!BASE) {   // the meeting point in its own process, like a real server (so the fake devices don't slow it down)
    local = spawn(process.execPath, [new URL('../src/node.js', import.meta.url).pathname], { env: { ...process.env, SIGNAL_SECRET: SECRET, PORT: '18787' }, stdio: ['ignore', 'pipe', 'inherit'] })
    await new Promise((r) => local.stdout.once('data', r)); BASE = 'ws://127.0.0.1:18787'
  }
  console.log(`Testing ${BASE}${quick ? ' (quick)' : ''}\n`)
  await functional()
  await stage1()
  const plan = quick ? [['8 meetings of 8', { rooms: 8, size: 8, spread: 500, links: 7 }], ['one meeting of 50, everyone linked to everyone', { rooms: 1, size: 50, spread: 2000, links: 49 }]]
    : [['100 meetings of 8 (800 people)', { rooms: 100, size: 8, spread: 3000, links: 7 }],
       ['20 meetings of 50 (1,000 people), everyone linked to everyone', { rooms: 20, size: 50, spread: 3000, links: 49 }],
       ['one meeting of 500', { rooms: 1, size: 500, spread: 5000, links: 3 }],
       ['one meeting of 1,000 (the most one room holds) joining within 10 s', { rooms: 1, size: 1000, spread: 10000, links: 2 }],
       ['3 meetings of 1,000 at once (3,000 people)', { rooms: 3, size: 1000, spread: 10000, links: 2 }],
       ['5,000 people at once (100 meetings of 50)', { rooms: 100, size: 50, spread: 8000, links: 3 }]]
  for (const [label, o] of plan) await crowd(label, o)
  const failed = results.filter((r) => !r.ok)
  console.log(`\n${results.length - failed.length}/${results.length} passed${failed.length ? ', FAILED: ' + failed.map((f) => f.name).join('; ') : ''}`)
  if (local) local.kill()
  process.exit(failed.length ? 1 : 0)
})()
