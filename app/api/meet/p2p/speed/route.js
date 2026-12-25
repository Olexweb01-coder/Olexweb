// The upload test of a peer-to-peer call (components/meet/p2p/power.js): counts what arrives, keeps nothing. At most a
// few at once, so a crowd testing together can't slow Meet down (the others try again a little later).
import { sameOrigin } from '@/lib/admin/auth'
export const dynamic = 'force-dynamic'
const MAX = 700 * 1024
let busy = 0
export async function POST(request) {
  if (!sameOrigin(request)) return new Response(null, { status: 403 })
  if (Number(request.headers.get('content-length')) > MAX) return new Response(null, { status: 413 })
  if (busy >= 12) return new Response(null, { status: 429 })
  busy++
  try {
    let n = 0
    const r = request.body && request.body.getReader()
    if (r) for (;;) { const { done, value } = await r.read(); if (done) break; n += value.length; if (n > MAX) { r.cancel().catch(() => {}); return new Response(null, { status: 413 }) } }
    return Response.json({ ok: true, n }, { headers: { 'Cache-Control': 'no-store' } })
  } catch { return new Response(null, { status: 400 }) } finally { busy-- }
}
