// A host's tracked link (Install 58): counts the open, remembers the link for 7 days (so a sale is credited to it),
// then goes to what it's for. Unknown links go to Meet's home.
import { NextResponse } from 'next/server'
import { openLink, COOKIE } from '@/lib/meet/links'
import { meetBase } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET(request, { params }) {
  const url = new URL(request.url)
  const l = await openLink(params.slug).catch(() => null)
  const res = new NextResponse(null, { status: 302, headers: { Location: l ? l.to : (meetBase() ? '/' : '/meet') } })   // a path only: behind Caddy, request.url is the server's inside address
  if (l) res.cookies.set(COOKIE, String(l.id), { httpOnly: true, secure: url.protocol === 'https:', sameSite: 'lax', path: '/', maxAge: 7 * 86400 })
  return res
}
