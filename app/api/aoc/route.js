// The audio course page talks to this: join (name + tick), listening progress, "what I learned", the recordings' links,
// paying (Paystack) and opening a bought course on another phone.
import { sameOrigin, clientIp } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { join, track, feedback, links, buy, restore, AocError } from '@/lib/site/aoc'
import { Refused } from '@/lib/admin/content'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(async () => {
    try {
      if (b.action === 'join') return await join(b, clientIp())
      if (b.action === 'track') return await track(b)
      if (b.action === 'feedback') return await feedback(b)
      if (b.action === 'links') return await links(b)
      if (b.action === 'buy') return await buy(b, clientIp())
      if (b.action === 'restore') return await restore(b)
      throw new AocError('Unknown action.')
    } catch (e) { if (e instanceof AocError) throw new Refused(e.message); throw e }
  })
}
