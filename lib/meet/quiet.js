// Lets the databases sleep (Meet's own, and the main one). Each is free for a set number of hours a month and only sleeps after 5 minutes without a
// question, so a job that asks every 5 or 10 minutes, day and night, would use the whole month up on its own.
// A timed job therefore runs only when it can matter: somebody used Meet (or the admin) since its last run (the database
// is awake anyway), a reminder is due, or a new hour has begun (every hour, or every few hours, as the job asks).
import 'server-only'
import { AsyncLocalStorage } from 'node:async_hooks'

const S = (globalThis.__olexQuiet ||= { uses: 0, admin: 0, moves: 0, kept: new Map(), jobs: {}, job: new AsyncLocalStorage() })
export const used = () => { if (!S.job.getStore()) { S.uses++; S.moves++ } }   // lib/meet/db.js: every question that isn't a timed job's own, or a page's saved answer (kept, below)
export const answered = () => { if (!S.job.getStore()) S.moves++ }             // and again once it's answered: something may have changed
export const changed = () => { S.moves++ }                                     // a timed job changed something the public pages show
export const adminUsed = () => { if (!S.job.getStore()) S.admin++ }            // lib/admin/auth.js: someone signed in opened or changed something in the admin
const slot = (t, hours) => Math.floor(t / (hours * 3600e3))                    // by the clock, so the jobs wake the database together

// When Meet's next reminder is due (24 hours, 1 hour and 10 minutes before, and the owner's own choices), or null
async function nextDue() {
  const { one } = await import('./db')
  const r = await one(`select min(t) as t from (
    select starts_at - make_interval(mins => b.m::int) as t from meetings, lateral (select unnest(array[1450, 1440, 65, 12, 0]) as m
      union all select x::numeric from jsonb_array_elements_text(case when jsonb_typeof(reminders) = 'array' then reminders else '[]' end) x) b
    where ended_at is null and started_at is null and starts_at between now() and now() + interval '32 days') d where t > now()`)
  return r && r.t ? new Date(r.t).getTime() : null
}
// When the main database's next timed thing is due: something scheduled, or an article's review time (told 70 minutes before)
export async function nextDueMain() {
  const { one } = await import('@/lib/admin/db')
  const r = await one(`select min(t) as t from (select run_at as t from scheduled_changes where done_at is null
    union all select x from posts, lateral (values (auto_publish_at), (auto_publish_at - interval '70 minutes')) v(x) where status = 'waiting' and origin = 'assistant' and auto_publish_at is not null) d where t > now()`)
  return r && r.t ? new Date(r.t).getTime() : null
}
// by: whose use counts, 'uses' (Meet) or 'admin'; due: what is due next
export async function whenItMatters(name, hours, work, { by = 'uses', due = nextDue } = {}) {
  const j = (S.jobs[name] ||= { at: 0, uses: -1, next: null }), t = Date.now()
  if (j.uses === S[by] && slot(t, hours) === slot(j.at, hours) && !(j.next && t >= j.next)) return { asleep: true }
  const uses = S[by]
  return S.job.run(name, async () => {
    const r = await work()                                                     // (if it fails, the next run tries again)
    if (r && r.skipped) return r                                               // it didn't run (another run just had): not counted
    j.uses = uses; j.at = t
    j.next = await due().catch(() => t + 5 * 60e3)                         // not known: look again on the next run
    return r
  })
}

// What the public pages show to visitors who aren't signed in (prices, the leaderboard, public meetings and profiles).
// Search engines and other robots open these pages all day, and each visit used to wake the database. The answer is now
// remembered and used again for as long as nobody has asked the database anything since: then nothing can have changed.
// It is fetched again as soon as somebody does, when a new stretch of `hours` begins (by the clock, so pages wake the
// database together), or at `until(answer)`, for things that change by the time of day. A failed question is never
// remembered; if there is an older answer, visitors get that one.
export async function kept(name, hours, work, until) {
  const k = S.kept.get(name), t = Date.now()
  if (k && k.moves === S.moves && slot(t, hours) === slot(k.at, hours) && !(k.until && t >= k.until)) return k.value
  if (k && k.busy) return k.busy
  const moves = S.moves, e = k || { value: undefined, at: 0, moves: -1, until: null }
  const get = S.job.run('kept', async () => {
    try {
      const value = await work()
      Object.assign(e, { value, at: t, moves, until: until ? until(value) : null })
      S.kept.delete(name); S.kept.set(name, e)
      if (S.kept.size > 400) S.kept.delete(S.kept.keys().next().value)          // the one not fetched for longest
      return value
    } catch (x) { if (e.at && t - e.at < 24 * 3600e3) return e.value; throw x } finally { e.busy = null }
  })
  if (k) k.busy = get
  return get
}
