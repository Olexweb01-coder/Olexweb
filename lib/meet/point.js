// The second meeting point, inside Meet itself: used by a meeting when Cloudflare's meeting point doesn't answer or its
// free day is nearly used up (lib/meet/p2p.js pointFor). It runs the very same rules (meet-signal/src/core.js), introduces
// devices, passes short notes, and never sees sound or pictures. One process keeps the rooms in memory; after a restart,
// devices simply come back (their calls carry on meanwhile, device to device).
import 'server-only'
import { Room, readTicket, validRoom, LIMITS } from '@/meet-signal/src/core'

const S = globalThis.__olexPoint || (globalThis.__olexPoint = { rooms: new Map(), bans: new Map(), ended: new Map(), sids: new Map() })
const secret = () => String(process.env.MEET_SIGNAL_SECRET || '').trim()
const te = new TextEncoder()
function roomFor(id) {
  let r = S.rooms.get(id)
  if (!r) {
    const sockets = new Set()
    r = { sockets, room: new Room({
      sockets: () => sockets, get: (w) => w.att, set: (w, a) => { w.att = a },
      send: (w, text) => w.write(`data: ${text}\n\n`),
      close: (w, code) => { w.write(`event: close-as\ndata: ${code}\n\n`); w.shut() },
      pinged: (w) => { w.ping = Date.now() }, seen: (w) => w.ping || 0,
      now: () => Date.now(), timeout: (fn, ms) => setTimeout(fn, ms),
      ban: (who) => { if (!S.bans.has(id)) S.bans.set(id, new Set()); S.bans.get(id).add(who) },
    }, LIMITS) }
    S.rooms.set(id, r)
  }
  return r
}
const claimsOf = async (room, t) => { if (!validRoom(room) || secret().length < 32) return null; const c = await readTicket(secret(), t); return c && c.r === room && c.o !== 'end' ? c : null }

export async function openStream(room, t, meta) {
  const claims = await claimsOf(room, t)
  if (!claims) return new Response(null, { status: 403 })
  if (S.ended.has(room)) return new Response(null, { status: 410 })
  if (S.bans.get(room) && S.bans.get(room).has(claims.i)) return new Response(null, { status: 403 })
  if (roomFor(room).room.isFull(claims)) return new Response(null, { status: 409 })
  const sid = crypto.randomUUID()
  let w
  const gone = () => {
    if (w.over) return
    w.over = true; clearInterval(w.beat); S.sids.delete(sid)
    const r = S.rooms.get(room); if (!r) return
    r.room.closed(w, ''); r.sockets.delete(w)
    if (!r.sockets.size) setTimeout(() => { if (!r.sockets.size && S.rooms.get(room) === r) S.rooms.delete(room) }, 5000)
  }
  const stream = new ReadableStream({
    start(ctrl) {
      w = { att: null, ping: Date.now(), write: (x) => { if (w.over) return; try { if (ctrl.desiredSize < -4_000_000) return gone(); ctrl.enqueue(te.encode(x)) } catch { gone() } },
        shut: () => { try { ctrl.close() } catch {} gone() } }
      S.sids.set(sid, { w, room, i: claims.i })
      const r = roomFor(room); r.sockets.add(w)
      w.write(`event: open-as\ndata: ${sid}\n\n`)
      w.beat = setInterval(() => w.write(': on\n\n'), 20_000)            // keeps the stream open through Cloudflare's 100 s limit
      r.room.open(w, claims, meta)
    },
    cancel() { gone() },
  }, new ByteLengthQueuingStrategy({ highWaterMark: 1 << 20 }))
  return new Response(stream, { headers: { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache, no-transform', 'X-Accel-Buffering': 'no' } })
}
export async function takeNotes({ room, t, sid, m }) {
  const s = S.sids.get(String(sid || ''))
  if (!s || s.room !== room || !Array.isArray(m)) return false
  const c = await claimsOf(room, t); if (!c || c.i !== s.i) return false
  s.w.ping = Date.now()
  for (const x of m.slice(0, 100)) if (typeof x === 'string') S.rooms.get(room)?.room.message(s.w, x)
  return true
}
export function endHere(room) { const r = S.rooms.get(room); if (r) r.room.end(); S.ended.set(room, Date.now()); if (S.ended.size > 5000) for (const [k, at] of S.ended) if (Date.now() - at > 86_400_000) S.ended.delete(k) }
