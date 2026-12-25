// The second meeting point (lib/meet/point.js): GET = the notes for this device, as a stream; POST { room, t, sid, m } =
// notes from it. The ticket (only Olexweb makes them) says who it is and which meeting.
import { sameOrigin } from '@/lib/admin/auth'
import { openStream, takeNotes } from '@/lib/meet/point'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const p = new URL(request.url).searchParams
  return openStream(String(p.get('room') || ''), String(p.get('t') || ''), String(p.get('m') || ''))
}
export async function POST(request) {
  if (!sameOrigin(request)) return new Response(null, { status: 403 })
  const text = await request.text(); if (text.length > 400_000) return new Response(null, { status: 413 })
  let b; try { b = JSON.parse(text) } catch { return new Response(null, { status: 400 }) }
  return (await takeNotes(b || {})) ? Response.json({ ok: true }) : new Response(null, { status: 410 })
}
