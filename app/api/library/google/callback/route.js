// My library: back from Google. Checks it, keeps the verified email in a signed cookie, and opens /library.
import { NextResponse } from 'next/server'
import { cookies } from 'next/headers'
import { finishLibrary, clearState, stateName, LibError } from '@/lib/site/mylibrary'
import { mainOrigin } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const home = mainOrigin() + '/library'
  try {
    const c = await finishLibrary(new URL(request.url).searchParams, cookies().get(stateName)?.value)
    const res = NextResponse.redirect(home, 302); res.cookies.set(c); res.cookies.set(clearState()); return res
  } catch (e) {
    if (!(e instanceof LibError)) console.error('library sign-in', e)
    const msg = e instanceof LibError ? e.message : 'Sign-in didn’t work. Try again.'
    const res = NextResponse.redirect(`${home}?err=${encodeURIComponent(msg)}`, 302); res.cookies.set(clearState()); return res
  }
}
