// Back from the sign-in provider: checks it, signs the person in, and returns them to where they were (lib/meet/auth.js).
import { NextResponse } from 'next/server'
import { cookies } from 'next/headers'
import { finishSignIn, sessionCookie, clearStateCookie, stateCookieName, PROVIDERS, AuthError } from '@/lib/meet/auth'
import { meetOrigin, meetHome } from '@/lib/meet/origin'
export const dynamic = 'force-dynamic'
const APP_PACKAGE = 'com.olexweb.meet'                         // the Android app (android/app/build.gradle applicationId)
export async function GET(request, { params }) {
  const p = String(params.provider || ''), origin = meetOrigin(request), home = meetHome(request)
  if (!PROVIDERS[p]) return new NextResponse('Not found', { status: 404 })
  try {
    const r = await finishSignIn(p, origin, new URL(request.url).searchParams, cookies().get(stateCookieName)?.value)
    const to = r.next === '/' ? home : (home === '/meet' && !r.next.startsWith('/meet') ? '/meet' + r.next : r.next)
    if (r.app) {                                                                  // started in the Android app: back to the app with a one-time code
      const code = await (await import('@/lib/meet/apphandoff')).makeHandoff(r.user.id, r.app, to)
      // An Android intent link naming the app's own package: only the installed Olexweb Meet app can receive the code,
      // never another app that claims the same link type. Without the app, the browser goes to Meet's home (no code).
      const fallback = encodeURIComponent(`${origin}${home}?signin=${encodeURIComponent('Open the Olexweb Meet app to finish signing in.')}`)
      const res = NextResponse.redirect(`intent://signin?c=${code}#Intent;scheme=olexwebmeet;package=${APP_PACKAGE};S.browser_fallback_url=${fallback};end`, 302)
      res.cookies.set(clearStateCookie()); res.headers.set('Cache-Control', 'no-store'); res.headers.set('Referrer-Policy', 'no-referrer'); return res
    }
    const res = NextResponse.redirect(origin + to, 302); res.cookies.set(sessionCookie(r.token)); res.cookies.set(clearStateCookie()); return res
  } catch (e) {
    const msg = e instanceof AuthError ? e.message : 'Sign-in didn’t work. Try again.'
    if (!(e instanceof AuthError)) console.error('meet sign-in', e)
    const res = NextResponse.redirect(`${origin}${home}?signin=${encodeURIComponent(msg)}`, 302); res.cookies.set(clearStateCookie()); return res
  }
}
