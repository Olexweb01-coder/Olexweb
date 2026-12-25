// Olexweb Meet's meeting point on Cloudflare's FREE Workers plan. One small "room" (a Durable Object) per meeting.
// The room sleeps between notes (WebSocket hibernation), so a quiet meeting costs nothing, and keep-alive pings are
// answered without waking it. The meeting logic itself is in core.js, shared with src/node.js (your own server later).
//
// Free plan: if a daily limit is ever reached, Cloudflare refuses with an error. It never bills (no card on file).
// Olexweb's money guard (lib/meet/p2p.js) moves new meetings to LiveKit well before that.
//
// Addresses:
//   GET /health                          → { ok: true, v }            (Olexweb checks this; nothing else is woken)
//   GET /room/<meeting>?t=<ticket>       → the meeting's connection     (WebSocket; the ticket comes from Olexweb)
//   GET /room/<meeting>?t=<end ticket>   → Olexweb ends the meeting: everyone is told, and nobody can join again
//   GET /usage  (Authorization: Bearer <ticket for room "usage">)  → today's Cloudflare request counts, when the optional
//        CF_API_TOKEN (Account Analytics: Read) and CF_ACCOUNT_ID are set; else { ok: false }
// Secrets (set with `npx wrangler secret put`, never in the code): SIGNAL_SECRET (the same as MEET_SIGNAL_SECRET on Olexweb)
import { DurableObject } from 'cloudflare:workers'
import { Room, readTicket, validRoom, VERSION } from './core.js'

const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } })

export default {
  async fetch(request, env) {
    const url = new URL(request.url)
    if (url.pathname === '/health') return json({ ok: true, v: VERSION })
    if (url.pathname === '/usage') return usage(request, env)
    const m = url.pathname.match(/^\/room\/([^/]+)$/)
    if (!m) return json({ error: 'Not found.' }, 404)
    const room = m[1]
    if (!validRoom(room)) return json({ error: 'Bad meeting.' }, 400)
    // the ticket is checked here first, so junk never reaches (or costs) a room
    const claims = await readTicket(env.SIGNAL_SECRET, url.searchParams.get('t'))
    if (!claims || claims.r !== room) return json({ error: 'Ticket refused.' }, 403)
    const ending = claims.o === 'end' && claims.i === 'olexweb'                   // Olexweb ending the meeting (no WebSocket)
    if (!ending && request.headers.get('Upgrade') !== 'websocket') return json({ error: 'Expected a WebSocket.' }, 426)
    return env.ROOMS.get(env.ROOMS.idFromName(room)).fetch(request)
  },
}

export class MeetRoom extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env)
    this.env = env
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'))   // free keep-alive
    this.room = new Room({
      sockets: () => ctx.getWebSockets(),
      get: (ws) => ws.deserializeAttachment(),
      set: (ws, a) => ws.serializeAttachment(a),
      send: (ws, text) => { try { ws.send(text) } catch {} },
      close: (ws, code, why) => { try { ws.close(code, why) } catch {} },
      seen: (ws) => { const t = ctx.getWebSocketAutoResponseTimestamp(ws); return t ? t.getTime() : 0 },   // the last 'ping' (answered without waking the meeting)
      now: () => Date.now(),
      timeout: (fn, ms) => setTimeout(fn, ms),
      ban: (id) => { ctx.storage.put('ban:' + id, 1) },                            // kept even when the room sleeps
    })
  }
  async fetch(request) {
    const url = new URL(request.url)
    const claims = await readTicket(this.env.SIGNAL_SECRET, url.searchParams.get('t'))
    if (!claims) return json({ error: 'Ticket refused.' }, 403)
    if (claims.o === 'end' && claims.i === 'olexweb') { this.room.end(); await this.ctx.storage.put('ended', Date.now()); return json({ ok: true }) }
    if (await this.ctx.storage.get('ended')) return json({ error: 'This meeting has ended.', c: 'ended' }, 410)
    if (await this.ctx.storage.get('ban:' + claims.i)) return json({ error: 'The host removed you from this meeting.', c: 'removed' }, 403)
    if (this.room.isFull(claims)) return json({ error: 'This meeting is full.', c: 'full' }, 409)
    const [client, server] = Object.values(new WebSocketPair())
    this.ctx.acceptWebSocket(server)
    this.room.open(server, claims, url.searchParams.get('m'))
    return new Response(null, { status: 101, webSocket: client })
  }
  webSocketMessage(ws, msg) { this.room.message(ws, typeof msg === 'string' ? msg : '') }
  webSocketClose(ws, code) { this.room.closed(ws, code === 1000 || code === 1001 ? 'bye' : ''); try { ws.close(code === 1005 ? 1000 : code, 'Closed') } catch {} }
  webSocketError(ws) { this.room.closed(ws) }
}

// Optional: today's real request counts from Cloudflare's own analytics (needs a read-only analytics token).
async function usage(request, env) {
  const auth = (request.headers.get('Authorization') || '').replace(/^Bearer /, '')
  const c = await readTicket(env.SIGNAL_SECRET, auth)
  if (!c || c.r !== 'usage') return json({ error: 'Refused.' }, 403)
  if (!env.CF_API_TOKEN || !env.CF_ACCOUNT_ID) return json({ ok: false, why: 'no-token' })
  const day = new Date().toISOString().slice(0, 10)
  const query = `query($a: String!, $d: Date!) { viewer { accounts(filter: { accountTag: $a }) {
    w: workersInvocationsAdaptive(limit: 100, filter: { date: $d }) { sum { requests } }
    o: durableObjectsInvocationsAdaptiveGroups(limit: 100, filter: { date: $d }) { sum { requests } } } } }`
  try {
    const r = await fetch('https://api.cloudflare.com/client/v4/graphql', { method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + env.CF_API_TOKEN },
      body: JSON.stringify({ query, variables: { a: env.CF_ACCOUNT_ID, d: day } }) })
    const j = await r.json(), acc = j && j.data && j.data.viewer && j.data.viewer.accounts && j.data.viewer.accounts[0]
    if (!acc) return json({ ok: false, why: 'analytics' })
    const sum = (rows) => (rows || []).reduce((n, x) => n + ((x.sum && x.sum.requests) || 0), 0)
    return json({ ok: true, day, worker: sum(acc.w), rooms: sum(acc.o) })
  } catch { return json({ ok: false, why: 'analytics' }) }
}
