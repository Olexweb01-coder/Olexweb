// Peer-to-peer calls (stage 1): a device in the call checks in every 30 s ({ code, as, seat, name }) and says when it
// leaves ({ ..., leaving: true }), for minutes and who's in. The seat key (given only by Olexweb when joining) proves who
// it is, so nobody can check in or out for someone else. It also reports data received through the relay ({ relay: bytes })
// and can ask for a fresh relay pass ({ renew: true }). Older pages may ask for the whole call to
// move to LiveKit ({ move: true }); { keys: true } reads the meeting's key log (the safety check); { sign: command } (host or co-host) gets a command signed for people in other cells of a big event; { cells: true } (a cell's bridge) asks how many cells there are. (since 25 Dec: calls stay peer to peer at every size, so this is never granted.) The answer to any check-in may name another meeting point ({ point }), when Cloudflare's can't be reached. Same-site only. lib/meet/p2p.js checkIn.
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { p2pCheckIn, p2pMove, p2pKeys, p2pSign } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  if (b.keys === true) return respond(() => p2pKeys(String(b.code || ''), b.as, b.seat, b.ids))   // the key log, for the safety check (ids: just these people)
  if (b.sign) return respond(() => p2pSign(String(b.code || ''), b.as, b.seat, b.sign))   // big events: a host command Olexweb signs for other cells
  if (b.move === true) return respond(() => p2pMove(String(b.code || ''), b.as, b.seat))   // from older pages: calls stay peer to peer now
  return respond(() => p2pCheckIn(String(b.code || ''), b.as, b.seat, b.name, b.leaving === true, Number(b.relay) || 0, b.renew === true, b.cells === true, { every: Number(b.every) || 30, point: typeof b.point === 'string' ? b.point.slice(0, 200) : null, down: b.down === true }))
}
