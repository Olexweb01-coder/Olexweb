// Olexweb Meet's meeting point: the part that introduces devices to each other. It only passes short text notes
// (who is here, "here's how to reach me") between the people in one meeting. Voice and video never come here.
//
// This file is the same everywhere: Cloudflare (src/worker.js) and any Node.js server you own (src/node.js) both use it.
// It keeps nothing important in memory: everything about a person lives on their own connection (its "attachment"),
// so Cloudflare can put a quiet meeting to sleep for free and wake it with nothing lost.
//
// Messages, as JSON text. From a device:
//   { t: 'to', to: id, d }   a note for one person          → they get { t: 'from', f: myId, d }
//   { t: 'all', d }          a note for everyone else       → they get { t: 'from', f: myId, d, all: 1 }
//   { t: 'meta', d }         my small public details         → everyone gets { t: 'meta', i: myId, d }
//   { t: 'bye' }             I'm leaving on purpose (closing the connection with code 1000, or 1001 when the tab closes, says the same)
//   { t: 'kick', i }         (hosts only) someone must leave; they can't come back to this meeting point room
//   { t: 'many', d: { id: note or [notes], … } }  notes for several people in one message (each gets only their own)
//   { t: 'lost', i }         this person's device doesn't answer me: if it's quiet here too, everyone is told they dropped
//   'ping'                   keep-alive, answered 'pong' (on Cloudflare without waking the meeting, so it's free)
// To a device:
//   { t: 'hello', you, j, peers: [...], count, now } on joining (j: my place in the queue) (peers: everyone, or a sample in very big meetings; f: what this meeting point can do)
//   { t: 'roster', add: [...], del: [ids], gone: [ids], count }   people who came and went (grouped every 250 ms; may
//                                                    include you: ignore). gone: those of del who left on purpose or were removed
//   { t: 'err', c: code, m: message }
//   { t: 'ended' }                                   the meeting was ended (by Olexweb); the connection then closes
// A person's card: { i: id, n: name, h: 1 if host, j: when they joined (ms; from the ticket when it says, so it survives reconnects), k: their device's public key, m: details }

export const VERSION = 'crowd-1'
export const CAN = ['many', 'lost']
export const LIMITS = {
  answerMs: 1500,         // 'lost': the device is asked { t: 'here' } and says 'ping' at once; no answer in this time, and 'lost' is believed
  quietMs: 60_000,        // an older page doesn't know 'here': it says 'ping' every 25 s
  noteBytes: 16_384,      // one note (a connection offer is ~3–6 KB)
  metaBytes: 512,         // a person's public details
  nameChars: 60,
  perSecond: 20,          // notes a person may send each second on average…
  burst: 100,             // …with this much room for a quick burst (joining a 50-person meeting sends many at once).
                          // Both grow with the meeting (×2 per person present), because a hub answers many people at once.
  dropsBeforeClose: 1000, // a device that keeps flooding is disconnected
  fullList: 1000,         // up to this many people, everyone gets the full list (devices work out the call's tree from it); above, a sample
  sample: 60,             // the sample: hosts first, then the most recent
  batchMs: 250,           // joins and leaves are grouped this long, so a crowd joining at once isn't a flood
  maxPeople: 1200,        // per meeting room. Bigger meetings (stage 3) are split over several linked rooms, because one
                          // room on Cloudflare handles about 1,000 notes a second; until then they stay on LiveKit.
}

const te = new TextEncoder()
const b64u = (bytes) => { let s = ''; for (const b of bytes) s += String.fromCharCode(b); return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '') }
const unb64u = (s) => { const b = atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4)); return Uint8Array.from(b, (c) => c.charCodeAt(0)) }
const keys = new Map()
async function hmacKey(secret) {
  if (!keys.has(secret)) keys.set(secret, crypto.subtle.importKey('raw', te.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign', 'verify']))
  return keys.get(secret)
}
// A ticket says who may join which meeting, until when. Only Olexweb's server can make one (it holds the shared secret).
//   claims: { r: room, i: identity, n: name, h: 1 if host, e: expiry (seconds since 1970) }
export async function makeTicket(secret, claims) {
  const body = b64u(te.encode(JSON.stringify(claims)))
  const sig = new Uint8Array(await crypto.subtle.sign('HMAC', await hmacKey(secret), te.encode(body)))
  return body + '.' + b64u(sig)
}
export async function readTicket(secret, ticket, nowSec = Math.floor(Date.now() / 1000)) {
  if (!secret || typeof ticket !== 'string' || ticket.length > 2048) return null
  const [body, sig] = ticket.split('.')
  if (!body || !sig) return null
  let ok = false
  try { ok = await crypto.subtle.verify('HMAC', await hmacKey(secret), unb64u(sig), te.encode(body)) } catch { return null }
  if (!ok) return null
  let c; try { c = JSON.parse(new TextDecoder().decode(unb64u(body))) } catch { return null }
  if (!c || typeof c.r !== 'string' || typeof c.i !== 'string' || !(c.e > nowSec)) return null
  if (!/^[A-Za-z0-9_-]{1,80}$/.test(c.i)) return null
  const k = typeof c.k === 'string' && /^[A-Za-z0-9_-]{40,200}$/.test(c.k) ? c.k : null   // the device's public key, vouched for by Olexweb
  const t = Number.isFinite(c.t) && c.t > 0 ? Math.floor(c.t) : null                   // when Olexweb let them in (ms): their place in the queue, kept across reconnects
  return { r: c.r, i: c.i, n: String(c.n || '').slice(0, LIMITS.nameChars), h: c.h ? 1 : 0, e: c.e, ...(k ? { k } : {}), ...(t ? { t } : {}), ...(c.o === 'end' ? { o: 'end' } : {}) }
}
export const validRoom = (id) => typeof id === 'string' && /^[A-Za-z0-9_-]{3,80}$/.test(id)

// One meeting. `io` is the adapter: { sockets(), get(ws), set(ws, att), send(ws, text), close(ws, code, why), now(), timeout(fn, ms) }
export class Room {
  constructor(io, limits = LIMITS) { this.io = io; this.L = limits; this.adds = new Map(); this.dels = new Map(); this.timer = null; this.buckets = new WeakMap(); this.asked = new WeakMap(); this.index = null }

  // who's here: id → { ws, a }. Rebuilt from the connections themselves after the meeting wakes from sleep, then kept
  // up to date, so finding one person is instant even in a meeting of thousands.
  here() {
    if (!this.index) {
      this.index = new Map()
      for (const ws of this.io.sockets()) { const a = this.io.get(ws); if (a && !a.gone) { const old = this.index.get(a.i); if (!old || old.a.j <= a.j) this.index.set(a.i, { ws, a }) } }
    }
    return this.index
  }
  people() { return this.here().values() }
  put(ws, a) { this.io.set(ws, a); if (!a.gone) this.here().set(a.i, { ws, a }) }
  card(a) { return { i: a.i, n: a.n, h: a.h, j: a.j, k: a.k || null, m: a.m || null } }

  // checked before a connection is accepted, so a full meeting says so plainly (HTTP 409) instead of a dropped line
  isFull(claims) { const idx = this.here(); return idx.size >= this.L.maxPeople && !idx.has(claims.i) }

  // meta: the device's small public details, given with the connection so its first card already has them
  open(ws, claims, meta = null) {
    const now = this.io.now(), idx = this.here()
    // the same person again (a new tab, or back after losing signal): the older connection gives way quietly
    const prev = idx.get(claims.i)
    if (prev && prev.ws !== ws) { this.io.set(prev.ws, { ...prev.a, gone: 1 }); idx.delete(claims.i); this.io.close(prev.ws, 4001, 'Joined again elsewhere') }
    if (idx.size >= this.L.maxPeople) { this.io.send(ws, JSON.stringify({ t: 'err', c: 'full', m: 'This meeting is full.' })); this.io.set(ws, { i: claims.i, gone: 1 }); this.io.close(ws, 4009, 'Full'); return }
    const cards = [...idx.values()].map((x) => x.a)
    const me = { i: claims.i, n: claims.n, h: claims.h, j: claims.t || now, k: claims.k || null, m: this.details(meta), at: now }
    this.put(ws, me)
    const list = cards.length <= this.L.fullList ? cards
      : [...cards.filter((a) => a.h), ...cards.filter((a) => !a.h).sort((x, y) => y.j - x.j)].slice(0, this.L.sample)
    this.io.send(ws, JSON.stringify({ t: 'hello', you: me.i, j: me.j, peers: list.map((a) => this.card(a)), count: idx.size, now, f: CAN }))
    this.dels.delete(me.i); this.adds.set(me.i, this.card(me)); this.later()
  }

  details(x) {
    if (typeof x !== 'string' || !x || x.length > this.L.metaBytes) return null
    try { const d = JSON.parse(x); return d && typeof d === 'object' ? d : null } catch { return null }
  }

  message(ws, raw) {
    const me = this.io.get(ws)
    if (!me || me.gone) return
    if (raw === 'ping') { if (this.io.pinged) this.io.pinged(ws); this.io.send(ws, 'pong'); return }
    if (!this.allow(ws)) return
    if (typeof raw !== 'string' || raw.length > this.L.noteBytes) return this.err(ws, 'big', 'That note is too big.')
    let m; try { m = JSON.parse(raw) } catch { return this.err(ws, 'bad', 'Not understood.') }
    if (!m || typeof m !== 'object') return
    if (m.t === 'to' && typeof m.to === 'string') {
      const x = this.here().get(m.to)
      if (x) this.io.send(x.ws, JSON.stringify({ t: 'from', f: me.i, d: m.d }))
      else this.err(ws, 'gone', m.to)            // they've just left: the device stops trying
    } else if (m.t === 'many' && m.d && typeof m.d === 'object') {
      const gone = []
      for (const [to, d] of Object.entries(m.d)) {
        const x = this.here().get(to); if (!x) { if (gone.length < 20) gone.push(to); continue }
        for (const one of Array.isArray(d) ? d : [d]) this.io.send(x.ws, JSON.stringify({ t: 'from', f: me.i, d: one }))
      }
      for (const id of gone) this.err(ws, 'gone', id)
    } else if (m.t === 'lost' && typeof m.i === 'string') {
      const x = this.here().get(m.i)
      if (!x) return this.err(ws, 'gone', m.i)
      if (!this.io.seen) return
      const now = this.io.now(), heard = Math.max(x.a.at || 0, this.io.seen(x.ws) || 0), knows = !!(x.a.m && x.a.m.v >= 2), ask = this.asked.get(x.ws)
      if (knows && (!ask || heard >= ask || now - ask > 20_000)) { this.asked.set(x.ws, now); this.io.send(x.ws, JSON.stringify({ t: 'here' })); return }   // the next 'lost' decides
      if (now - (knows ? ask : heard) > (knows ? this.L.answerMs : this.L.quietMs)) { this.closed(x.ws); this.io.close(x.ws, 4000, 'Quiet') }   // dropped: they come back by themselves if they're alive
    } else if (m.t === 'all') {
      const out = JSON.stringify({ t: 'from', f: me.i, d: m.d, all: 1 })
      for (const x of this.people()) if (x.ws !== ws) this.io.send(x.ws, out)
    } else if (m.t === 'meta') {
      const d = m.d == null ? null : m.d
      if (JSON.stringify(d).length > this.L.metaBytes) return this.err(ws, 'big', 'Details too big.')
      this.put(ws, { ...me, m: d })
      const out = JSON.stringify({ t: 'meta', i: me.i, d })
      for (const x of this.people()) if (x.ws !== ws) this.io.send(x.ws, out)
    } else if (m.t === 'kick' && me.h && typeof m.i === 'string') {
      const x = this.here().get(m.i)
      if (this.io.ban) this.io.ban(m.i)
      if (x && !x.a.h) { this.err(x.ws, 'removed', 'The host removed you from this meeting.'); this.closed(x.ws, 'removed'); this.io.close(x.ws, 4003, 'Removed') }
    } else if (m.t === 'bye') {
      this.closed(ws, 'bye'); this.io.close(ws, 1000, 'Bye')
    }
  }

  // the meeting was ended: everyone is told, then every connection closes
  end() {
    for (const x of [...this.people()]) { this.io.send(x.ws, JSON.stringify({ t: 'ended' })); this.io.set(x.ws, { ...x.a, gone: 1 }); this.io.close(x.ws, 4004, 'Ended') }
    this.index = new Map(); this.adds.clear(); this.dels.clear()
  }

  // why: 'bye' (left on purpose) or 'removed' (by the host); none = the line dropped (they may still be in the call
  // device to device, so devices keep their link to them for a while)
  closed(ws, why = '') {
    const me = this.io.get(ws)
    if (!me || me.gone) return
    this.io.set(ws, { ...me, gone: 1 })
    const idx = this.here(), cur = idx.get(me.i)
    if (cur && cur.ws !== ws) return               // they're still here on a newer connection
    idx.delete(me.i)
    this.adds.delete(me.i); this.dels.set(me.i, why); this.later()
  }

  // joins and leaves, grouped
  // in very big meetings the grouping window grows (up to 2 s), so head-count updates stay a trickle
  later() { if (!this.timer) { const n = this.here().size; this.timer = this.io.timeout(() => this.flush(), Math.min(2000, this.L.batchMs * Math.max(1, Math.ceil(n / 500)))) } }
  flush() {
    this.timer = null
    if (!this.adds.size && !this.dels.size) return
    const people = [...this.people()], count = people.length
    const add = [...this.adds.values()], del = [...this.dels.keys()], gone = [...this.dels].filter(([, w]) => w).map(([i]) => i)
    this.adds.clear(); this.dels.clear()
    // in a very big meeting, ordinary people only hear about hosts arriving (plus the new count); hosts hear about
    // everyone. Everybody hears who left (just their ids), so nobody keeps trying to reach someone who's gone.
    // (A device ignores itself if it's in the list.) Two versions of the message, made once, sent to everyone.
    const g = gone.length ? { gone } : {}
    const full = JSON.stringify({ t: 'roster', add, del, ...g, count })
    const lite = count > this.L.fullList ? JSON.stringify({ t: 'roster', add: add.filter((p) => p.h), del, ...g, count }) : full
    for (const { ws: w, a } of people) this.io.send(w, a.h ? full : lite)
  }

  allow(ws) {
    const now = this.io.now(), n = this.here().size || 1
    const burst = Math.max(this.L.burst, 2 * n), rate = Math.max(this.L.perSecond, 2 * n)
    let b = this.buckets.get(ws)
    if (!b) { b = { tokens: burst, at: now, drops: 0 }; this.buckets.set(ws, b) }
    b.tokens = Math.min(burst, b.tokens + ((now - b.at) / 1000) * rate); b.at = now
    if (b.tokens >= 1) { b.tokens -= 1; return true }
    if (++b.drops === 1) this.err(ws, 'slow', 'Too many notes, slow down.')
    if (b.drops >= this.L.dropsBeforeClose) { this.closed(ws); this.io.close(ws, 4008, 'Too many notes') }
    return false
  }
  err(ws, c, m) { this.io.send(ws, JSON.stringify({ t: 'err', c, m })) }
}
