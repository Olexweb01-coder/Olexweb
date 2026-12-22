// Phone notifications for Meet users: this phone's subscription, the person's choices (Settings → Phone notifications),
// taps on a notification (from the service worker), app opens (for "came back"), and the 5-minute run of the
// notifications agent (called by the server itself, see instrumentation.js; or by a scheduler with CRON_SECRET).
import { NextResponse } from 'next/server'
import { createHmac, timingSafeEqual } from 'node:crypto'
import { sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { currentMeetUser } from '@/lib/meet/auth'
import { limit, clientIp } from '@/lib/meet/limit'
import * as P from '@/lib/meet/push'
export const dynamic = 'force-dynamic'
export const maxDuration = 300

const same = (a, b) => a.length === b.length && timingSafeEqual(Buffer.from(a), Buffer.from(b))
const tickKey = () => (process.env.AUTH_SECRET ? createHmac('sha256', process.env.AUTH_SECRET).update('meet-nudge-tick').digest('hex') : '')
function tickAllowed(request) {
  const k = tickKey(), got = request.headers.get('x-olex-tick') || ''
  if (k && got && same(got, k)) return true
  const want = process.env.CRON_SECRET ? 'Bearer ' + process.env.CRON_SECRET : '', auth = request.headers.get('authorization') || ''
  return !!(want && auth && same(auth, want))
}
export async function GET(request) {
  const sp = new URL(request.url).searchParams
  if (sp.get('tap')) {                                                       // a tap on a notification: the token is the proof
    try { await limit('tap:' + clientIp(), 120, 3600); return NextResponse.json(await P.tapped(sp.get('tap'))) } catch { return NextResponse.json({ ok: false }) }
  }
  if (sp.has('tick')) {
    if (!tickAllowed(request)) return refuse('Not allowed.', 401)
    return respond(async () => (await import('@/lib/meet/quiet')).whenItMatters('nudges', 1, async () => (await import('@/lib/meet/nudges')).tick()))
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
