// The daily run (Vercel's scheduler calls it once a day).
// 1. Today's research. 2. A new draft if the weekly pace allows (and the last was at least 2 days ago).
// 3. Drafts whose review window (7, 12 or 24 hours) ran out get the safety pass, then publish if everything passes.
import { salesRun } from '@/lib/sales'
import 'server-only'
import { q, one } from '@/lib/admin/db'
import { refreshResearch } from './research'
import { Busy } from './llm'
import { processDue } from './schedule'
import { notify } from './notify'
import { fetchSearchConsole, gscReady } from '@/lib/site/gsc'
import { syncYouTube, youtubeConnected, ytReady, youtubeHousekeeping } from '@/lib/site/youtube'
import { directoryTick } from '@/lib/site/directory'
import { postNext as facebookNext } from '@/lib/site/meta'
import { findIdeas, ideasDue } from '@/lib/site/ideas'
import { writeNextScript } from '@/lib/site/scripts'
import { longDue, writeLong } from '@/lib/site/longform'
import { sagaDue, writeSaga } from '@/lib/site/saga'
import { taleDue, writeTale } from '@/lib/site/tale'
import { explainOn, explainDue, writeExplain } from '@/lib/site/explain'
import { planOn, planRun } from '@/lib/site/plan'
import { storyRun } from '@/lib/site/fbstory'
import { storyStyle } from '@/lib/site/story'
import { sendNext, sweepStuck } from '@/lib/site/factory'
import { uploadNext, autoQueue, sagaNext } from '@/lib/site/publish'
import { autonomySweep } from '@/lib/site/autonomy'
import { postAgentRun } from '@/lib/site/postagent'
import { writeArticle, Repeat } from './write'
import { processWindows, ensureTools } from './tools'
import { meetingReminders } from '@/lib/site/meet'
import { forgetOldDetails } from '@/lib/meet/guests'
import { usageWatch } from '@/lib/meet/usage'
import { whenItMatters, changed } from '@/lib/meet/quiet'

// The quick run (every few minutes if you set up the free pinger): scheduled items and review windows only.
// Spacing between blog drafts: 3 a week or fewer keeps "at least 2 days apart"; more spreads them evenly through the week.
export const gapHours = (pace) => (pace <= 3 ? 48 : Math.max(6, Math.floor((168 / pace) * 0.8)))
// Above 3 a week the morning run alone can't keep up, so the frequent run also writes when a draft is due.
async function draftIfDue(report) {
  const s = await one('select mode, pace, paused_until from assistant_settings where id = 1')
  if (!s || s.pace <= 3 || (s.paused_until && new Date(s.paused_until) > new Date())) return
  const w = await one("select count(*)::int as n, max(at) as last from audit_log where action = 'assistant_drafted' and at > now() - interval '7 days'")
  if (!(w.n < s.pace && (!w.last || new Date(w.last) < Date.now() - gapHours(s.pace) * 3600e3))) return
  let item = await one("select id, topic, why, searches, sources from research_items where used_by is null and jsonb_array_length(sources) > 0 order by found_on desc, id limit 1")
  if (!item) {                                                        // topics used up: fresh research, at most every 6 hours
    const go = await one("update assistant_settings set research_at = now() where id = 1 and (research_at is null or research_at < now() - interval '6 hours') returning id")
    if (!go) return
    await refreshResearch(); item = await one("select id, topic, why, searches, sources from research_items where used_by is null and jsonb_array_length(sources) > 0 order by found_on desc, id limit 1")
  }
  if (item) try { report.drafted = (await writeArticle(item, { mode: s.mode })).id } catch (e) { if (e instanceof Repeat) report.repeat = e.message; else throw e }   // a repeat is dropped; the next topic is tried on the next run
}
// Install 75: part 'light' = only the on-time jobs (scheduled items, review windows, Meet reminders, guests' details, Meet
// usage), which stay on Vercel; part 'heavy' = everything else (YouTube, Facebook, LinkedIn, sales, blog, directory), which
// GitHub Actions runs (.github/workflows/autopilot.yml); 'all' = both, as before; 'meet' = only Meet's own jobs (the main
// database is left asleep).
export async function quickRun({ part = 'all' } = {}) {
  const report = { run: part === 'all' ? 'quick' : 'quick-' + part, scheduled: [], errors: [] }, t0 = Date.now()   // Install 41: Vercel stops a run at 5 minutes
  if (part !== 'heavy' && part !== 'meet') {
    try { report.scheduled = await processDue() } catch (e) { report.errors.push('scheduled: ' + e.message) }
    try { Object.assign(report, await processWindows()) } catch (e) { report.errors.push('windows: ' + e.message) }
  }
  if (part !== 'heavy') {
    // Meet's jobs run only when they can matter, so Meet's database can sleep in between (lib/meet/quiet.js)
    await whenItMatters('meet', 3, async () => {
      try { const m = await meetingReminders(); if (m.length) report.meetings = m } catch (e) { report.errors.push('meetings: ' + e.message) }   // scheduled meetings' reminders
      try { const n = await forgetOldDetails(); if (n) report.forgotGuests = n } catch (e) { report.errors.push('meet guests: ' + e.message) }   // guests' details past their keeping time
      try { const w = await usageWatch(); if (w.length) report.usageWarned = w } catch (e) { report.errors.push('meet usage: ' + e.message) }   // Meet's monthly limits
      changed()                                                              // the public pages ask again after these jobs
    }).catch(() => {})
  }
  if (part === 'light' || part === 'meet') return report
  try { if (ytReady() && await ideasDue()) report.ideas = await findIdeas() } catch (e) { if (!/already running/.test(e.message)) report.errors.push('youtube ideas: ' + e.message) }   // once a day
  // Story style (Install 13): the day's long story is the main video and its Shorts are cut from it, so picked ideas wait for
  // the long story instead of becoming Shorts one by one. Classic style: one Short per picked idea, and the old long video.
  const story = await storyStyle().catch(() => 'classic') === 'story'
  // Install 22: the long video is a real story (no websites), so picked ideas become Shorts one by one in either style
  const tale = (await one('select long_style from yt_settings where id = 1').catch(() => null) || {}).long_style === 'tale'
  // Install 23: the explainer Shorts (Poor vs Rich, You build it) replace the story Shorts and the long story while they're on
  const explain = await explainOn().catch(() => false)
  // Install 26: while the plan is on it does all of it for both channels: each time's own video, written 3 days ahead,
  // made once approved, posted at its time. The old queue, the daily explainer and the long videos stand aside.
  const plan = ytReady() && await planOn().catch(() => false)
  if (plan) try { await planRun(report, { write: false }) } catch (e) { report.errors.push('plan: ' + e.message) }   // posting and the factory now; the writing (slow) at the end
  else if (explain) { if (!report.ideas) try { if (ytReady() && await explainDue()) report.script = await (await import('@/lib/site/chain')).writeChain() /* Install 34 */ } catch (e) { report.errors.push('youtube explainer: ' + e.message) } }
  else if (!report.ideas && (!story || tale)) try { const w = await writeNextScript(); if (w) report.script = w } catch (e) { report.errors.push('youtube script: ' + e.message) }   // one picked idea at a time
  if (!plan && !explain && !report.ideas && !report.script) try {
    if (tale) { if (ytReady() && await taleDue()) report.long = await writeTale() }                   // the long story, a real one (Install 22)
    else if (story) { if (ytReady() && await sagaDue()) report.long = await writeSaga() }             // the long story, on the long-video days
    else if (ytReady() && await longDue()) report.long = await writeLong()                         // twice a week
  } catch (e) { report.errors.push((story ? 'youtube long story: ' : 'youtube long video: ') + e.message) }
  try { const p = await postAgentRun(); if (p.length) report.posting = p.map((x) => x.error ? x.platform + ': ' + x.error : x.note) } catch (e) { report.errors.push('posting agent: ' + e.message) }   // weekly: how often and when
  try { const { dropDead } = await import('@/lib/site/autonomy'); const d = await dropDead(); if (d) report.dropped = d } catch (e) { report.errors.push('drop: ' + e.message) }   // Install 41: in the plan too
  if (!plan) try {                                                      // the factory: clear a stuck render; in Autopilot, send the next approved script
    await sweepStuck()
    const m = await one('select yt_mode as mode from yt_settings where id = 1')              // YouTube's own switch (separate from the blog)
    if (m && m.mode === 'autopilot') {
      try { const a = await autonomySweep(); if (a && (a.approved || a.replaced || a.remade)) report.autonomy = a } catch (e) { report.errors.push('autopilot fixes: ' + e.message) }   // no human gate
      const f = await sendNext(); if (f) report.factory = f
      try { const l = await sagaNext(); if (l) report.uploadedLong = l } catch (e) { report.errors.push('youtube long story upload: ' + e.message) }   // the long story's own time (first, so its Shorts can queue now)
      await autoQueue(); const u = await uploadNext(); if (u) report.uploaded = u }
  } catch (e) { report.errors.push('youtube factory: ' + e.message) }
  try { await storyRun(report) } catch (e) { report.errors.push('story: ' + e.message) }   // Install 29: the daily Facebook story
  try { const { healShots } = await import('@/lib/site/portfolio'); const h = await healShots(); if (h) report.shots = h } catch (e) { report.errors.push('screenshots: ' + e.message) }   // screenshots mend themselves
  if (!plan) try { const f = await facebookNext(); if (f) report.facebook = f } catch (e) { report.errors.push('facebook: ' + e.message) }   // the day's Reel, when Facebook posting is on
  // Install 77: on GitHub (part 'heavy') there is no 5-minute limit, so LinkedIn always gets its turn there
  if (part === 'heavy' || Date.now() - t0 < 170000) try { const l = await (await import('@/lib/site/linkedin')).liTick(); if (l) report.linkedin = l } catch (e) { report.errors.push('linkedin: ' + e.message) }   // Install 42: the weekday post
  try { const s = await salesRun(); if (s) report.sales = s } catch (e) { report.errors.push('sales: ' + e.message) }   // Olex Sales: read a few sites, draft, send at most one
  try { await draftIfDue(report) } catch (e) { report.errors.push('blog draft: ' + e.message) }   // only when the pace is above 3 a week
  // the Directory (Install 16): its posts go live at their times on every run; new ones are written only when the run is idle
  try { const d = await directoryTick({ idle: !report.ideas && !report.script && !report.long && !report.drafted && Date.now() - t0 < 150000, deadlineMs: 30000 }); if (d) report.directory = d } catch (e) { report.errors.push('directory: ' + e.message) }
  // Install 41: the plan's next video is written last, only with enough time left (a realistic 3D scene takes 1 to 2 minutes
  // to write), so it can never stop the run from finishing; the next run (10 minutes later) picks it up otherwise.
  if (plan && !report.ideas && Date.now() - t0 < 120000) try { const { writeNext } = await import('@/lib/site/plan'); const w = await writeNext({ until: t0 + 255000 }); if (w) { report.planWrote = w; if (w.script) report.script = w } } catch (e) { report.errors.push('plan writing: ' + e.message) }
  return report
}

export async function dailyRun({ retry = false } = {}) {
  // retry = the afternoon run: it only redoes research or a draft that failed this morning because Gemini was busy
  const report = { run: retry ? 'afternoon retry' : 'morning', scheduled: [], paused: false, research: null, drafted: null, published: [], held: [], errors: [] }
  try { report.scheduled = await processDue() } catch (e) { report.errors.push('scheduled: ' + e.message) }
  // Install 58: Meet's money jobs also run here, so they happen even without the every-few-minutes pinger (each is safe to
  // run twice: rows are claimed before anything is charged or sent)
  try { await (await import('@/lib/meet/members')).renewals(); await (await import('@/lib/meet/payouts')).mondayPayouts() } catch (e) { report.errors.push('meet money: ' + e.message) }
  if (!retry && gscReady()) {                                         // Search Console, once a day
    try { const g = await one('select last_fetch from gsc_state where id = 1'); if (!g.last_fetch || new Date(g.last_fetch) < Date.now() - 20 * 3600e3) report.searchConsole = await fetchSearchConsole() }
    catch (e) { report.errors.push('search console: ' + e.message) }
  }   // what you scheduled happens even while paused
  if (!retry) try { const l = await (await import('./learn')).weeklyLearn(); if (l) report.learned = l } catch (e) { report.errors.push('weekly learning: ' + e.message) }   // Install 40
  if (ytReady()) try { report.youtubeRules = await youtubeHousekeeping() } catch (e) { report.errors.push('youtube housekeeping: ' + e.message) }   // YouTube's data rules, daily
  if (ytReady()) {                                                    // YouTube numbers, morning and afternoon (a few units of the daily allowance)
    try { const y = await youtubeConnected(); if (y.connected && (!y.last_sync || new Date(y.last_sync) < Date.now() - 6 * 3600e3)) report.youtube = await syncYouTube() }
    catch (e) { report.errors.push('youtube: ' + e.message) }
  }
  if (retry && ytReady()) {                                           // ideas, if the frequent run (the pinger) hasn't found them today
    try { if (await ideasDue()) report.ideas = await findIdeas() } catch (e) { if (!/already running/.test(e.message)) report.errors.push('youtube ideas: ' + e.message) }
    try { const w = await writeNextScript(); if (w) report.script = w } catch (e) { report.errors.push('youtube script: ' + e.message) }
  }
  const s = await one('select mode, pace, paused_until from assistant_settings where id = 1')
  if (s.paused_until && new Date(s.paused_until) > new Date()) {
    report.paused = true; await q('update assistant_settings set last_run = now() where id = 1'); return report
  }
  const busyToday = async (what) => !!(await one("select 1 from audit_log where action = 'assistant_busy' and detail->>'step' = $1 and at >= date_trunc('day', now() at time zone 'Africa/Lagos') at time zone 'Africa/Lagos' limit 1", [what]))
  const noteBusy = (what, e) => q("insert into audit_log (action, detail) values ('assistant_busy', $1)", [JSON.stringify({ step: what, message: e.message })])
  try {
    const haveToday = await one('select 1 from research_items where found_on = current_date limit 1')
    if (!haveToday && (!retry || (await busyToday('research')))) report.research = (await refreshResearch()).length
  } catch (e) { report.errors.push('research: ' + e.message); if (e instanceof Busy) await noteBusy('research', e) }
  try {
    const w = await one("select count(*)::int as n, max(at) as last from audit_log where action = 'assistant_drafted' and at > now() - interval '7 days'")
    const due = w.n < s.pace && (!w.last || new Date(w.last) < Date.now() - gapHours(s.pace) * 3600e3)
    if (due && (!retry || (await busyToday('draft')))) {
      const item = await one("select id, topic, why, searches, sources from research_items where used_by is null and jsonb_array_length(sources) > 0 order by found_on desc, id limit 1")
      if (item) try { report.drafted = (await writeArticle(item, { mode: s.mode })).id } catch (e) { if (e instanceof Repeat) report.repeat = e.message; else throw e }
    }
  } catch (e) { report.errors.push('draft: ' + e.message); if (e instanceof Busy) await noteBusy('draft', e) }
  try { const w = await processWindows(); report.published = w.published; report.held = w.held } catch (e) { report.errors.push('publish: ' + e.message) }   // needs no AI
  await q('update assistant_settings set last_run = now() where id = 1')
  if (report.errors.some((e) => /busy/i.test(e))) await notify('busy', retry ? 'Gemini is still busy. Olex AI will try again tomorrow morning.' : 'Gemini was busy this morning. Olex AI will try again this afternoon.', '/admin/assistant')
  else if (!retry && !report.research && !report.drafted && !report.published.length) await notify('run', 'Today’s run is done. Nothing new was due today.', '/admin/assistant')
  return report
}
