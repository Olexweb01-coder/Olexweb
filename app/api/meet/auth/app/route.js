// The Android app finishing a sign-in that happened in the phone's browser (lib/meet/apphandoff.js): a one-time code plus
// the app's own secret. Right: the app is signed in and goes where it was going. Wrong or too late: back to the start.
// ?json=1 (the native app, 2026-12-18): the answer is the sign-in itself as JSON ({ token }), which the app keeps privately
// and sends as its session cookie; no page is opened.
import { NextResponse } from 'next/server'
import { createSession, sessionCookie } from '@/lib/meet/auth'
import { redeemHandoff } from '@/lib/meet/apphandoff'
import { meetOrigin, meetHome } from '@/lib/meet/origin'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const origin = meetOrigin(request), home = meetHome(request), sp = new URL(request.url).searchParams
  const r = await redeemHandoff(sp.get('c'), sp.get('v')).catch(() => null)
  if (sp.get('json') === '1') {
    if (!r) return NextResponse.json({ error: 'That sign-in didn’t finish. Try again.' }, { status: 400, headers: { 'Cache-Control': 'no-store' } })
    return NextResponse.json({ ok: true, token: await createSession(r.user_id) }, { headers: { 'Cache-Control': 'no-store' } })
  }
  if (!r) return NextResponse.redirect(`${origin}${home}?signin=${encodeURIComponent('That sign-in didn’t finish. Try again.')}`, 302)
  const next = /^\/(?!\/)/.test(r.next) ? r.next : home
  const res = NextResponse.redirect(origin + next, 302); res.cookies.set(sessionCookie(await createSession(r.user_id))); return res
}
