// Phone notifications for Meet users: this phone's subscription, the person's choices (Settings → Phone notifications),
// taps on a notification (from the service worker) and app opens (for "came back").
import { NextResponse } from 'next/server'
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { currentMeetUser } from '@/lib/meet/auth'
import { limit, clientIp } from '@/lib/meet/limit'
import * as P from '@/lib/meet/push'
export const dynamic = 'force-dynamic'

export async function GET(request) {
  const sp = new URL(request.url).searchParams
  if (sp.get('tap')) {                                                       // a tap on a notification: the token is the proof
    try { await limit('tap:' + clientIp(), 120, 3600); return NextResponse.json(await P.tapped(sp.get('tap'))) } catch { return NextResponse.json({ ok: false }) }
  }
  const mu = await currentMeetUser(); if (!mu) return refuse('Sign in first.', 401)
  return respond(() => P.settings(mu))
}
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const mu = await currentMeetUser(); if (!mu) return refuse('Sign in first.', 401)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(async () => {
    await limit('push:' + mu.id, 120, 3600)
    if (b.action === 'open') return P.opened(mu, b.nz)
    if (b.action === 'subscribe') return P.subscribe(mu, b.sub, b.device, b.tz)
    if (b.action === 'unsubscribe') return P.unsubscribe(mu, b.endpoint)
    if (b.action === 'prefs') return P.savePrefs(mu, b)
    throw new Refused('Unknown action.')
  })
}
