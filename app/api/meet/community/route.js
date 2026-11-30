// The dashboard's community part (badges, streak, recap, leaderboard, invite link, profile) and following a host.
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { currentMeetUser } from '@/lib/meet/auth'
import { meetBase, mainOrigin } from '@/lib/site/meet'
import { limit } from '@/lib/meet/limit'
import * as C from '@/lib/meet/community'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const mu = await currentMeetUser(); if (!mu) return refuse('Sign in first.', 401)
  const sp = new URL(request.url).searchParams
  if (sp.get('find')) return respond(async () => {                       // Install 74: the in-app Community page (same data as the website page)
    await limit('find:' + mu.id, 120, 3600)
    const D = await import('@/lib/meet/discover'), o = { search: sp.get('q') || '', when: sp.get('when') || '', price: sp.get('price') || '', topic: sp.get('topic') || '' }
    const [meetings, people, lb] = await Promise.all([D.publicMeetings(o), D.publicPeople({ search: o.search }), o.search ? null : C.leaderboard(undefined, 5).catch(() => null)])
    return { meetings, people, top: lb ? lb.hours : [], topics: D.TOPICS }
  })
  if (sp.get('board')) return respond(async () => ({ leaderboard: await C.leaderboard(undefined, 10) }))   // Install 58: the full board
  return respond(() => C.myCommunity(mu, meetBase() || mainOrigin() + '/meet'))
}
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const mu = await currentMeetUser(); if (!mu) return refuse('Sign in to follow hosts.', 401)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(async () => {
    await limit('community:' + mu.id, 60, 3600)
    if (b.action === 'profile') return C.saveProfile(mu, b)
    if (b.action === 'follow') return C.follow(mu, b.handle, b.on !== false)
    throw new Refused('Unknown action.')
  })
}
