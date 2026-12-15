// Peer-to-peer calls (stage 1): a device in the call checks in every 30 s ({ code, as, seat, name }) and says when it
// leaves ({ ..., leaving: true }), for minutes and who's in. The seat key (given only by Olexweb when joining) proves who
// it is, so nobody can check in or out for someone else. It also reports data received through the relay ({ relay: bytes })
// and can ask for a fresh relay pass ({ renew: true }). Same-site only. lib/meet/p2p.js checkIn.
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { p2pCheckIn } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(() => p2pCheckIn(String(b.code || ''), b.as, b.seat, b.name, b.leaving === true, Number(b.relay) || 0, b.renew === true))
}
