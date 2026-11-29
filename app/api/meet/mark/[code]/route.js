// A meeting's watermark picture (Pro). Anyone with the meeting's code may load it, like everyone in the room sees it.
import { markImage } from '@/lib/meet/mark'
import { CODE_RE } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function GET(request, { params }) {
  const code = String(params.code || '').toLowerCase()
  const img = CODE_RE.test(code) ? await markImage(code).catch(() => null) : null
  if (!img) return new Response('Not found', { status: 404 })
  return new Response(img.buf, { headers: { 'Content-Type': img.type, 'Cache-Control': 'public, max-age=86400', 'X-Content-Type-Options': 'nosniff' } })
}
