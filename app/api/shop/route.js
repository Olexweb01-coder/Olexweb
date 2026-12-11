// The Courses & resources pages talk to this: buying (Paystack) or claiming a free one, checking a discount code,
// opening something you got on another phone, and the files and links for someone with access.
import { sameOrigin, clientIp } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { buy, checkCoupon, restore, access, countView, ShopError } from '@/lib/site/shop'
import { Refused } from '@/lib/admin/content'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respond(async () => {
    try {
      if (b.action === 'buy') return await buy(b, clientIp())
      if (b.action === 'coupon') return await checkCoupon(b)
      if (b.action === 'restore') return await restore(b)
      if (b.action === 'access') return await access(b)
      if (b.action === 'view') return await countView(b.slug)
      throw new ShopError('Unknown action.')
    } catch (e) { if (e instanceof ShopError) throw new Refused(e.message); throw e }
  })
}
