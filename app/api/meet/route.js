// Joining a meeting (public): GET ?code= says whether it has started (the waiting screen asks every few seconds);
// POST { code, name } returns a signed join token. Signed in as the owner = the host. Same-site requests only.
import { currentUser, sameOrigin } from '@/lib/admin/auth'
import { respond, refuse, readJson } from '@/lib/admin/respond'
import { meetingState, joinMeeting, moveRoom, calendarFile, hostOf } from '@/lib/site/meet'
import { currentMeetUser } from '@/lib/meet/auth'
export const dynamic = 'force-dynamic'
export async function GET(request) {
  const sp = new URL(request.url).searchParams, code = sp.get('code')
  if (sp.get('calendar') === '1') {                                       // the guest's "Add to calendar" file
    try { const text = await calendarFile(code, new URL(request.url).origin); return new Response(text, { headers: { 'Content-Type': 'text/calendar; charset=utf-8', 'Content-Disposition': 'attachment; filename="meeting.ics"', 'Cache-Control': 'no-store' } }) }
    catch (e) { return refuse(e.message || 'No calendar for this meeting.', e.status || 404) }
  }
  const u = await currentUser().catch(() => null), mu = await currentMeetUser()   // opened from WhatsApp, the page load had no cookie; this fetch does
  return respond(async () => { const h = await hostOf(code, u, mu); return { ...(await meetingState(code)), host: h.host, hostName: h.name } })
}
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  const u = await currentUser().catch(() => null), mu = await currentMeetUser()
  if (b.room != null) return respond(() => moveRoom(b.code, b.name, b.as, b.seat, b.room, b.key))     // Install D: breakout rooms
  return respond(() => joinMeeting(b.code, b.name, u, mu, b.details && typeof b.details === 'object' ? b.details : null, typeof b.pass === 'string' ? b.pass : null, { key: typeof b.key === 'string' ? b.key.slice(0, 200) : null, again: b.again && typeof b.again === 'object' ? { as: String(b.again.as || '').slice(0, 20), seat: String(b.again.seat || '').slice(0, 40) } : null, hold: typeof b.hold === 'string' ? b.hold.slice(0, 20) : null, takeOver: b.takeOver === true, v: Number(b.v) || 1 }))
}
