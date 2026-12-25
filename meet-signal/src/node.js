// Olexweb Meet's meeting point on a server you own: the same meeting logic as on Cloudflare (core.js), for when you
// move off Cloudflare's free plan. Nothing in the app changes: point MEET_SIGNAL_URL at this server instead.
//
//   cd meet-signal && npm install --omit=dev ws && SIGNAL_SECRET=... PORT=8787 node src/node.js
// Put it behind Caddy or nginx for https (wss://). Also used by the load tests in test/.
import http from 'node:http'
import { WebSocketServer } from 'ws'
import { Room, readTicket, validRoom, LIMITS, VERSION } from './core.js'

export function startServer({ port = 8787, secret = process.env.SIGNAL_SECRET, limits = LIMITS, quiet = false } = {}) {
  if (!secret) throw new Error('SIGNAL_SECRET is not set.')
  const rooms = new Map()                       // meeting → { room, sockets: Set }
  const att = new WeakMap(), pings = new WeakMap()
  const bans = new Map(), ended = new Set()                                  // meeting → Set of removed people; ended meetings
  const stats = { opened: 0, messages: 0 }
  const roomFor = (id) => {
    let r = rooms.get(id)
    if (!r) {
      const sockets = new Set()
      r = { sockets, room: new Room({
        sockets: () => sockets, get: (ws) => att.get(ws), set: (ws, a) => att.set(ws, a),
        send: (ws, text) => { if (ws.readyState === 1) ws.send(text) },
        close: (ws, code, why) => { try { ws.close(code, why) } catch {} },
        pinged: (ws) => pings.set(ws, Date.now()), seen: (ws) => pings.get(ws) || 0,
        now: () => Date.now(), timeout: (fn, ms) => setTimeout(fn, ms),
        ban: (who) => { if (!bans.has(id)) bans.set(id, new Set()); bans.get(id).add(who) },
      }, limits) }
      rooms.set(id, r)
    }
    return r
  }
  const server = http.createServer(async (req, res) => {
    const u = new URL(req.url, 'http://x'), em = u.pathname.match(/^\/room\/([^/]+)$/)
    if (em) {                                                                   // Olexweb ending a meeting
      const c = await readTicket(secret, u.searchParams.get('t'))
      if (c && c.r === em[1] && c.o === 'end' && c.i === 'olexweb') { roomFor(em[1]).room.end(); ended.add(em[1]); res.writeHead(200, { 'content-type': 'application/json' }); res.end('{"ok":true}'); return }
      res.writeHead(403); res.end(); return
    }
    if (req.url === '/health') { res.writeHead(200, { 'content-type': 'application/json' }); res.end(JSON.stringify({ ok: true, v: VERSION })); return }
    res.writeHead(404); res.end()
  })
  const wss = new WebSocketServer({ noServer: true, maxPayload: limits.noteBytes + 1024 })
  server.on('upgrade', async (req, socket, head) => {
    const url = new URL(req.url, 'http://x'), m = url.pathname.match(/^\/room\/([^/]+)$/)
    const claims = m && validRoom(m[1]) ? await readTicket(secret, url.searchParams.get('t')) : null
    if (!claims || claims.r !== m[1]) { socket.write('HTTP/1.1 403 Forbidden\r\n\r\n'); socket.destroy(); return }
    if (ended.has(m[1])) { socket.write('HTTP/1.1 410 Gone\r\n\r\n'); socket.destroy(); return }
    if (bans.get(m[1]) && bans.get(m[1]).has(claims.i)) { socket.write('HTTP/1.1 403 Forbidden\r\n\r\n'); socket.destroy(); return }
    if (roomFor(m[1]).room.isFull(claims)) { socket.write('HTTP/1.1 409 Conflict\r\n\r\n'); socket.destroy(); return }
    wss.handleUpgrade(req, socket, head, (ws) => {
      const r = roomFor(m[1])
      r.sockets.add(ws); stats.opened++
      ws.on('message', (data, isBinary) => { stats.messages++; r.room.message(ws, isBinary ? '' : data.toString()) })
      ws.on('close', (code) => { r.room.closed(ws, code === 1000 || code === 1001 ? 'bye' : ''); r.sockets.delete(ws); if (!r.sockets.size) setTimeout(() => { if (!r.sockets.size) rooms.delete(m[1]) }, 1000) })
      ws.on('error', () => {})
      r.room.open(ws, claims, url.searchParams.get('m'))
    })
  })
  return new Promise((resolve) => server.listen(port, () => { if (!quiet) console.log(`Meeting point on :${server.address().port}`); resolve({ server, wss, rooms, stats, port: server.address().port }) }))
}

if (import.meta.url === `file://${process.argv[1]}`) startServer({ port: Number(process.env.PORT) || 8787 })
