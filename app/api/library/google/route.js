// My library: GET /api/library/google sends the person to Google to sign in (lib/site/mylibrary.js).
import { NextResponse } from 'next/server'
import { startLibrary } from '@/lib/site/mylibrary'
import { mainOrigin } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET() {
  try { const s = startLibrary(); const res = NextResponse.redirect(s.url, 302); res.cookies.set(s.cookie); return res }
  catch (e) { return NextResponse.redirect(`${mainOrigin()}/library?err=${encodeURIComponent(e.message)}`, 302) }
}
