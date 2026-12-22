// Lets Meet's database sleep. It is free for a set number of hours a month and only sleeps after 5 minutes without a
// question, so a job that asks every 5 or 10 minutes, day and night, would use the whole month up on its own.
// A timed job therefore runs only when it can matter: somebody used Meet since its last run (the database is awake
// anyway), a reminder is due, or a new hour has begun (every hour, or every few hours, as the job asks).
import 'server-only'
import { AsyncLocalStorage } from 'node:async_hooks'

const S = (globalThis.__olexQuiet ||= { uses: 0, jobs: {}, job: new AsyncLocalStorage() })
export const used = () => { if (!S.job.getStore()) S.uses++ }                 // lib/meet/db.js: every question that isn't a timed job's own
const slot = (t, hours) => Math.floor(t / (hours * 3600e3))                    // by the clock, so the jobs wake the database together

// When the next reminder is due (24 hours, 1 hour and 10 minutes before, and the owner's own choices), or null
async function nextDue() {
  const { one } = await import('./db')
  const r = await one(`select min(t) as t from (
    select starts_at - make_interval(mins => b.m::int) as t from meetings, lateral (select unnest(array[1450, 1440, 65, 12, 0]) as m
      union all select x::numeric from jsonb_array_elements_text(case when jsonb_typeof(reminders) = 'array' then reminders else '[]' end) x) b
    where ended_at is null and started_at is null and starts_at between now() and now() + interval '32 days') d where t > now()`)
  return r && r.t ? new Date(r.t).getTime() : null
}
export async function whenItMatters(name, hours, work) {
  const j = (S.jobs[name] ||= { at: 0, uses: -1, next: null }), t = Date.now()
  if (j.uses === S.uses && slot(t, hours) === slot(j.at, hours) && !(j.next && t >= j.next)) return { asleep: true }
  const uses = S.uses
  return S.job.run(name, async () => {
    const r = await work()                                                     // (if it fails, the next run tries again)
    if (r && r.skipped) return r                                               // it didn't run (another run just had): not counted
    j.uses = uses; j.at = t
    j.next = await nextDue().catch(() => t + 5 * 60e3)                         // not known: look again on the next run
    return r
  })
}
