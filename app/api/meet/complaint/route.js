// "Lodge a complaint" about a fault on Meet's own side (lib/meet/faults.js). Same-site only, limited per address.
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { currentMeetUser } from '@/lib/meet/auth'
import { clientIp } from '@/lib/meet/limit'
import { lodge } from '@/lib/meet/faults'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(async () => lodge(b, clientIp(), await currentMeetUser().catch(() => null)))
}
