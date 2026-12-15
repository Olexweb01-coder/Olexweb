// YouTube actions (owner only): fetch the numbers now, disconnect, find ideas, pick or skip an idea, write / edit / approve / drop a script.
import { q, one } from '@/lib/admin/db'
import { currentUser, sameOrigin, ownerOnly, clientIp } from '@/lib/admin/auth'
import { respondLong, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { syncYouTube, disconnect, YtError, researchPostingTimes, timeResearch, checkUploads } from '@/lib/site/youtube'
import { findIdeas, decideIdea, addOwnIdea } from '@/lib/site/ideas'
import { setChannel } from '@/lib/site/library'
import { writeScript, saveScript, approveScript, dropScript } from '@/lib/site/scripts'
import { progressOf } from '@/lib/site/progress'
import { sendToFactory } from '@/lib/site/factory'
import { savePublishSettings, savePostingTimes, queueAdd, queueRemove, queueMove, postNow, setSagaTime } from '@/lib/site/publish'
import { writeSaga } from '@/lib/site/saga'
import { writeLong } from '@/lib/site/longform'
import { makeMore, setYoutubeMode } from '@/lib/site/automation'
import { setAgent, review as agentReview } from '@/lib/site/postagent'
import { setStoryStyle } from '@/lib/site/story'
import { approveSlot, approveAll, swapSlot, skipSlot, retitleSlot, setPlanOn, writeNext, fillSlots } from '@/lib/site/plan'
import { rewriteStory, stopStory, setStories } from '@/lib/site/fbstory'
export const dynamic = 'force-dynamic'
export const fetchCache = 'force-no-store'
export const maxDuration = 300
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const u = await currentUser(); if (!u) return refuse('Sign in again.', 401)
  if (!ownerOnly(u)) return refuse('Only Olaitan can do this.', 403)
  const body = await readJson(request); if (!body) return refuse('Request refused.', 400)
  return respondLong(async () => {
    if (String(body.action || '').startsWith('plan-')) {                   // Install 26: the plan
      try {
        if (body.action === 'plan-on') return await setPlanOn(body.on === true)
        if (body.action === 'plan-story-rewrite') return await rewriteStory(body.id)
        if (body.action === 'plan-story-stop') return await stopStory(body.id)
        if (body.action === 'plan-stories') return await setStories({ on: body.on, time: body.time })
        if (body.action === 'plan-approve-all') return await approveAll()
        if (body.action === 'plan-write-now') { await fillSlots(); return (await writeNext()) || { ok: true, note: 'Every time in the plan already has its video.' } }
        if (!Number.isInteger(body.id)) throw new Error('Request refused.')
        if (body.action === 'plan-approve') return await approveSlot(body.id)
        if (body.action === 'plan-swap') return await swapSlot(body.id)
        if (body.action === 'plan-skip') return await skipSlot(body.id)
        if (body.action === 'plan-title') return await retitleSlot(body.id, body.title)
      } catch (e) { throw new Refused(e.message) }
      throw new Refused('Request refused.')
    }
    if (body.action === 'sync') { try { return await syncYouTube() } catch (e) { if (e instanceof YtError) throw new Refused(e.message); throw e } }
    if (body.action === 'disconnect') { if (body.confirm !== 'DISCONNECT') throw new Refused('Type DISCONNECT to confirm.'); await disconnect(u.id, clientIp()); return { ok: true } }
    if (body.action === 'find-ideas') { try { return await findIdeas() } catch (e) { throw new Refused(/already running|busy|limit|AI key/i.test(e.message) ? e.message : 'The search for ideas failed: ' + e.message) } }
    if (body.action === 'decide') {
      if (!['picked', 'skipped', 'new'].includes(body.status) || !Number.isInteger(body.id)) throw new Refused('Request refused.')
      const r = await decideIdea(body.id, body.status); if (!r) throw new Refused('That idea is no longer there.'); return r
    }
    if (['queue-add', 'queue-remove', 'queue-move', 'post-now'].includes(body.action)) {
      if (!Number.isInteger(body.id)) throw new Refused('Request refused.')
      try {
        if (body.action === 'queue-add') return await queueAdd(body.id)
        if (body.action === 'queue-remove') return await queueRemove(body.id)
        if (body.action === 'queue-move') return await queueMove(body.id, body.dir === -1 ? -1 : 1)
        if (body.confirm !== true) throw new Error('Confirm to post this video now.')
        return await postNow(body.id)
      } catch (e) { throw new Refused(e.message) }
    }
    if (body.action === 'library-channel') {
      if (!Number.isInteger(body.id)) throw new Refused('Request refused.')
      try { return await setChannel(body.id, body.channel, body.on === true) } catch (e) { throw new Refused(e.message) }
    }
    if (body.action === 'own-idea') { try { return await addOwnIdea({ url: body.url, name: body.name, note: body.note, channels: body.channels, next: body.next === true }) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'write-long') { try { return await writeLong() } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'yt-mode') return await setYoutubeMode(body.mode)   // lib/site/automation.js
    if (body.action === 'write-saga') { try { const t = await import('@/lib/site/tale'); const st = await (await import('@/lib/admin/db')).one('select long_style from yt_settings where id = 1'); return st && st.long_style === 'tale' ? await t.writeTale() : await writeSaga() } catch (e) { throw new Refused(e.message) } }   // Install 22: a real story       // today's long story, now
    if (body.action === 'saga-time') { try { return await setSagaTime(String(body.time || '')) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'explain-style') { await q('update yt_settings set explain_style = true where id = 1'); return { ok: true } }   // Install 23: Poor vs Rich and You build it
    if (body.action === 'write-explain') { try { if (!['versus', 'build'].includes(body.format)) { const { writeChain } = await import('@/lib/site/chain'); return await writeChain() } const { writeExplain } = await import('@/lib/site/explain'); return await writeExplain({ format: body.format }) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'short-style') { try { return await setStoryStyle(body.style) } catch (e) { throw new Refused(e.message) } }   // new Shorts: story | classic
    if (body.action === 'write-story') {                                     // write one story now (also while new Shorts are classic: a test)
      if (body.id != null && !Number.isInteger(body.id)) throw new Refused('Request refused.')
      const i = body.id != null
        ? await one("select i.id from yt_ideas i left join yt_scripts s on s.idea_id = i.id where i.id = $1 and i.status in ('picked', 'made') and (s.id is null or s.status in ('draft', 'needs_review', 'approved', 'failed'))", [body.id])
        : await one("select i.id from yt_ideas i left join yt_scripts s on s.idea_id = i.id where i.status = 'picked' and s.id is null order by i.first desc, i.decided_at nulls last limit 1")
      if (!i) throw new Refused(body.id != null ? 'That idea’s video is already made or on its way.' : 'There’s no picked idea waiting for a script. Pick one on the Ideas tab first.')
      await q('update yt_ideas set script_tried_at = now() where id = $1', [i.id])
      try { const row = await writeScript(i.id, { story: true }); return row && row.status === 'replaced' ? { ok: true, status: 'replaced', message: 'The story didn’t pass its checks, so Autopilot will write it again.' } : row } catch (e) { throw new Refused(e.message) }
    }
    if (body.action === 'post-agent' || body.action === 'post-agent-review') {      // the posting agent: on/off, or review now
      if (!['youtube', 'facebook'].includes(body.platform)) throw new Refused('Request refused.')
      try { const r = body.action === 'post-agent' ? await setAgent(body.platform, body.on === true) : await agentReview(body.platform, { force: true })
        if (!r && body.action === 'post-agent-review') throw new Error('The agent is off for this platform. Switch it on first.')
        return { ok: true, note: (r && r.note) || null } } catch (e) { throw new Refused(e.message) }
    }
    if (body.action === 'make-more') { try { return await makeMore() } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'research-times') {
      const r = await timeResearch(); if (r && r.researched_at && Date.now() - new Date(r.researched_at).getTime() < 3600e3) throw new Refused('Researched less than an hour ago. Try again later.')
      try { return await researchPostingTimes() } catch (e) { throw new Refused(e.message) }
    }
    if (body.action === 'check-status') { try { return await checkUploads(true) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'posting-times') { try { return await savePostingTimes(body) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'publish-settings') { try { return await savePublishSettings(body) } catch (e) { throw new Refused(e.message) } }
    if (body.action === 'send-to-factory') {
      if (!Number.isInteger(body.id)) throw new Refused('Request refused.')
      try { return await sendToFactory(body.id) } catch (e) { throw new Refused(e.message) }
    }
    if (['write-script', 'save-script', 'approve-script', 'drop-script'].includes(body.action)) {
      if (!Number.isInteger(body.id)) throw new Refused('Request refused.')
      if (body.action === 'write-script') { try { return await writeScript(body.id) } catch (e) { throw new Refused(e.message) } }
      if (body.action === 'save-script') {
        if (!body.edit || typeof body.edit !== 'object' || JSON.stringify(body.edit).length > 20000) throw new Refused('Request refused.')
        try { return await saveScript(body.id, body.edit) } catch (e) { throw new Refused(e.message) }
      }
      const r = body.action === 'approve-script' ? await approveScript(body.id, body.force === true) : await dropScript(body.id)
      if (!r) throw new Refused(body.action === 'approve-script' ? 'Only a script that passed every check can be approved.' : 'That script can no longer be removed.')
      return r
    }
    throw new Refused('Unknown action.')
  })
}

// Live progress of a long job (ideas or script), read about once a second by the admin.
export async function GET(request) {
  const u = await currentUser(); if (!u) return refuse('Sign in again.', 401)
  if (!ownerOnly(u)) return refuse('Only Olaitan can do this.', 403)
  const kind = new URL(request.url).searchParams.get('progress')
  if (!['ideas', 'script', 'render', 'upload'].includes(kind)) return refuse('Request refused.', 400)
  return respondLong(async () => ({ progress: await progressOf(kind) }))
}
