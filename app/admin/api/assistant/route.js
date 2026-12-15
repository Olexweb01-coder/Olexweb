// The Assistant tab (owner only).
import { currentUser, sameOrigin, ownerOnly, audit, clientIp } from '@/lib/admin/auth'
import { respondLong, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import { q } from '@/lib/admin/db'
import { handleMessage, confirm, cancel, chats, chatMessages, deleteChat } from '@/lib/assistant/chat'
import { refreshResearch } from '@/lib/assistant/research'
import { writeArticle, Repeat } from '@/lib/assistant/write'
import { dailyRun } from '@/lib/assistant/autopilot'
import { cancelScheduled } from '@/lib/assistant/schedule'
import { ensureTools } from '@/lib/assistant/tools'
import { rate, listLessons, saveLesson, deleteLesson, feedbackStats } from '@/lib/assistant/memory'
export const dynamic = 'force-dynamic'
// Never let Next.js cache outside requests made here (it caches fetch in some routes by default).
export const fetchCache = 'force-no-store'
export const maxDuration = 300
const TOPIC = /^[\p{L}\p{N} .,'&+\-]{2,60}$/u
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const u = await currentUser(); if (!u) return refuse('Sign in again.', 401)
  if (!ownerOnly(u)) return refuse('Only Olaitan can use Olex AI.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respondLong(async () => {
    const id = (v) => { const n = Number(v); if (!Number.isInteger(n) || n < 1) throw new Refused('Unknown item.'); return n }
    if (b.action === 'message') return handleMessage(b.chatId ? id(b.chatId) : null, b.text)
    if (b.action === 'chats') return { chats: await chats() }
    if (b.action === 'chat') return { messages: await chatMessages(id(b.chatId)) }
    if (b.action === 'confirm') return confirm(id(b.messageId), u)
    if (b.action === 'cancel') return cancel(id(b.messageId))
    if (b.action === 'delete-chat') return deleteChat(id(b.chatId))
    if (b.action === 'unschedule') return cancelScheduled(id(b.id))
    if (b.action === 'research') return { topics: await refreshResearch() }
    if (b.action === 'write') {
      const item = (await q('select id, topic, why, searches, sources from research_items where id = $1 and used_by is null', [Number(b.researchId)])).rows[0]
      if (!item) throw new Refused('That topic was already used or no longer exists.')
      const s = (await q('select mode from assistant_settings where id = 1')).rows[0]
      try { return await writeArticle(item, { mode: s.mode }) } catch (e) { if (e instanceof Repeat) throw new Refused(e.message); throw e }
    }
    if (b.action === 'rate') return rate(id(b.messageId), b.rating, b.note)
    if (b.action === 'memory') return { lessons: await listLessons(), stats: await feedbackStats() }
    if (b.action === 'memory-save') { try { return await saveLesson({ id: b.id ? id(b.id) : null, kind: b.kind, text: b.text, active: b.active }) } catch (e) { throw new Refused(e.message) } }
    if (b.action === 'memory-delete') return deleteLesson(id(b.id))
    if (b.action === 'run') return dailyRun()
    if (b.action === 'settings') {
      const mode = b.mode === 'autopilot' ? 'autopilot' : 'approval', pace = Math.min(21, Math.max(1, Math.round(Number(b.pace)) || 2)), hours = [7, 12, 24].includes(Number(b.hours)) ? Number(b.hours) : 24
      const topics = (Array.isArray(b.topics) ? b.topics : []).map((t) => String(t).trim()).filter((t) => TOPIC.test(t)).slice(0, 8)
      if (!topics.length) throw new Refused('Add at least one topic.')
      const socials = {}; for (const k of ['linkedin', 'x', 'facebook']) { const v = String((b.socials || {})[k] || '').trim(); if (v && !/^https:\/\/[^\s<>"]{4,200}$/.test(v)) throw new Refused('Social links need to start with https://'); socials[k] = v }
      await ensureTools()
      await q('update assistant_settings set mode = $1, pace = $2, topics = $3, socials = $4, review_hours = $5, updated_at = now() where id = 1', [mode, pace, JSON.stringify(topics), JSON.stringify(socials), hours])
      if (mode === 'approval') await q("update posts set auto_publish_at = null where origin = 'assistant' and status = 'waiting'")
      await audit(u.id, 'assistant_settings_changed', { mode, pace }, clientIp())
      return { ok: true }
    }
    throw new Refused('Unknown action.')
  })
}
