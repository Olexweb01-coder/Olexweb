// Apps and products from a link. Signed-in admin users with the right to change ventures only (checked when it's saved).
import { NextResponse } from 'next/server'
import { currentUser, sameOrigin, clientIp, can } from '@/lib/admin/auth'
import { Refused } from '@/lib/admin/content'
import { appFromLink } from '@/lib/site/products'
import { keepAlive } from '@/lib/keepAlive'
export const dynamic = 'force-dynamic'
export const maxDuration = 120
// past Cloudflare's 100-second cut-off for long AI work (lib/keepAlive.js)
export const POST = (request) => keepAlive(() => post(request))
async function post(request) {
  if (!sameOrigin(request)) return NextResponse.json({ error: 'Request refused.' }, { status: 403 })
  const u = await currentUser(); if (!u) return NextResponse.json({ error: 'Sign in again.' }, { status: 401 })
  if (!can(u, 'ventures')) return NextResponse.json({ error: 'Only Olaitan can change apps and products.' }, { status: 403 })
  let b; try { b = await request.json() } catch { return NextResponse.json({ error: 'Request refused.' }, { status: 400 }) }
  try {
    if (b.action === 'from-link') return NextResponse.json(await appFromLink(u, clientIp(), b.url))
    return NextResponse.json({ error: 'Request refused.' }, { status: 400 })
  } catch (e) {
    if (e instanceof Refused) return NextResponse.json({ error: e.message }, { status: e.status })
    console.error('app from link failed', e)
    return NextResponse.json({ error: 'Something went wrong. Try again.' }, { status: 500 })
  }
}
