// Courses & resources (owner only): items and their sales pages, uploads to private storage, discount codes, AI drafts.
import { currentUser, sameOrigin, ownerOnly } from '@/lib/admin/auth'
import { respondLong, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { saveItem, deleteItem, uploadLink, uploadDone, saveCoupon, setCoupon, deleteCoupon, aiWrite, ShopError } from '@/lib/site/shop'
export const dynamic = 'force-dynamic'
export const maxDuration = 120                                     // the AI draft can take a while
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const u = await currentUser(); if (!u) return refuse('Sign in again.', 401)
  if (!ownerOnly(u)) return refuse('Only Olaitan can do this.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respondLong(async () => {
    try {
      if (b.action === 'save') return await saveItem(b.item || {})
      if (b.action === 'delete') return await deleteItem(b.id)
      if (b.action === 'upload-link') return await uploadLink(b)
      if (b.action === 'upload-done') return await uploadDone(b)
      if (b.action === 'coupon-add') return await saveCoupon(b.coupon || {})
      if (b.action === 'coupon-set') return await setCoupon(b.id, b.active)
      if (b.action === 'coupon-delete') return await deleteCoupon(b.id)
      if (b.action === 'ai-write') return await aiWrite(b.item || {})
      throw new ShopError('Unknown action.')
    } catch (e) { if (e instanceof ShopError) throw new Refused(e.message); throw e }
  })
}
