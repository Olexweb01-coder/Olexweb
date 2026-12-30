// Called by Vercel's scheduler (vercel.json) twice a day, and optionally every few minutes by a free pinger
// (?run=due) so review windows and reminders happen on time. Only you and Vercel know CRON_SECRET.
import { NextResponse } from 'next/server'
import { timingSafeEqual } from 'node:crypto'
import { waitUntil } from '@vercel/functions'
import { dailyRun, quickRun } from '@/lib/assistant/autopilot'
import { withRunLock } from '@/lib/assistant/runlock'
import { one } from '@/lib/admin/db'
import { whenItMatters, nextDueMain } from '@/lib/meet/quiet'
export const dynamic = 'force-dynamic'
// Never let Next.js cache outside requests made here (it caches fetch in some routes by default).
export const fetchCache = 'force-no-store'
export const maxDuration = 300
export async function GET(request) {
  const want = 'Bearer ' + (process.env.CRON_SECRET || ''), got = request.headers.get('authorization') || ''
  if (!process.env.CRON_SECRET || got.length !== want.length || !timingSafeEqual(Buffer.from(got), Buffer.from(want))) return NextResponse.json({ error: 'Not allowed.' }, { status: 401 })
  const url = new URL(request.url), which = url.searchParams.get('run')
  // Install 75: the heavy part (YouTube, Facebook, LinkedIn, sales, blog, directory) runs on GitHub Actions, which starts its
  // own copy of the site and calls this there (.github/workflows/autopilot.yml). Same lock as the full run: never both at once.
  // Install 76: the GitHub job's "check keys" run: each setting it was given, tested read-only (names and ok/wrong only)
  if (which === 'check') return NextResponse.json(await (await import('@/lib/assistant/keycheck')).checkKeys())
  if (which === 'heavy') return NextResponse.json(await withRunLock('quick', 20, () => quickRun({ part: 'heavy' })))
  if (which === 'due') {                                                      // every few minutes: reminders, review windows, scheduled items
    // The main database is free for a set number of hours a month and must be left to sleep, so the run reaches it only when
    // something is due, someone used the admin since the last run, or a new hour has begun (lib/meet/quiet.js). Meet's own
    // jobs decide for themselves.
    const run = async () => {
      const r = await whenItMatters('main', 1, async () => {
        // AUTOPILOT_ON_GITHUB=1 in Vercel (once the GitHub job runs): Vercel does only the light, on-time part
        const light = process.env.AUTOPILOT_ON_GITHUB === '1'
        // Install 75c: while the heavy part stays on Vercel, it runs only every AUTOPILOT_HEAVY_EVERY_MIN minutes (default 30);
        // the pings in between do only the light, on-time part. Fewer heavy runs = less Vercel compute.
        const every = Math.max(10, Number(process.env.AUTOPILOT_HEAVY_EVERY_MIN) || 30)
        const heavyDue = async () => !!(await one(`insert into run_locks (name, until, started_at) values ('quick-heavy-at', now(), now())
          on conflict (name) do update set started_at = now() where run_locks.started_at < now() - ($1 || ' minutes')::interval + interval '2 minutes' returning name`, [String(every)]))
        // Install 77: safety net. If GitHub hasn't finished a heavy run for 3 hours (job stopped, failed or stuck), Vercel does
        // the whole run itself (at most about once an hour, same lock, so never at the same time as GitHub) until GitHub is back.
        // (GitHub works from 5:00 to 22:59 UTC, so its silence at night is normal.)
        const hour = new Date().getUTCHours(), githubQuiet = light && hour >= 8 && hour < 23 && !!(await one("select 1 from run_locks where name = 'quick' and until < now() and coalesce(finished_at, started_at) < now() - interval '3 hours'").catch(() => null))
        const go = githubQuiet ? () => withRunLock('quick', 6, () => quickRun({ part: 'all' }))
          : light ? () => withRunLock('quick-light', 6, () => quickRun({ part: 'light' }))
          : () => withRunLock('quick', 6, async () => quickRun({ part: (await heavyDue()) ? 'all' : 'light' }))   // never two at once (two schedulers, or a slow run)
        return go()
      }, { by: 'admin', due: nextDueMain }).catch((e) => ({ failed: String((e && e.message) || e) }))
      // asleep, or the main database can't be reached: Meet has its own database, so its reminders and payments still run
      if (r && r.failed) { const m = await quickRun({ part: 'meet' }); m.errors.push('main database: ' + r.failed); return m }
      return r && r.asleep ? quickRun({ part: 'meet' }) : r
    }
    if (url.searchParams.get('bg') === '1') {                                 // schedulers that hang up after 30 s (cron-job.org): answer now,
      waitUntil(run().catch(() => {}))                                        // and keep working in the background (up to maxDuration)
      return NextResponse.json({ ok: true, started: true }, { status: 202 })
    }
    return NextResponse.json(await run())
  }
  return NextResponse.json(await dailyRun({ retry: which === 'retry' }))
}
