// Where a buyer comes back from Paystack (?reference=…). The payment is checked with Paystack before access is given;
// the access key goes to the item's page once, which keeps it on the phone and removes it from the address.
import { NextResponse } from 'next/server'
import { confirmOrder } from '@/lib/site/shop'
import { mainOrigin } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const ref = new URL(request.url).searchParams.get('reference') || ''
  const r = await confirmOrder(ref).catch(() => ({ ok: false }))
  const to = r.slug ? `/courses/${encodeURIComponent(r.slug)}?${r.ok ? 'k=' + encodeURIComponent(r.token) : 'paid=0'}#get` : '/courses'
  return NextResponse.redirect(mainOrigin() + to, 303)
}
