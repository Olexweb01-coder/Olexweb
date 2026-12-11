// Where a course buyer comes back from Paystack (?reference=…). The payment is checked with Paystack before access is given;
// the access key goes to the course page once, which keeps it on the phone and removes it from the address.
import { NextResponse } from 'next/server'
import { confirmBuy } from '@/lib/site/aoc'
import { mainOrigin } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const ref = new URL(request.url).searchParams.get('reference') || ''
  const r = await confirmBuy(ref).catch(() => ({ ok: false }))
  return NextResponse.redirect(`${mainOrigin()}/aoc?${r.ok ? 'k=' + encodeURIComponent(r.token) : 'paid=0'}#access`, 303)
}
