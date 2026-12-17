// The notifications agent for Olexweb Meet: writes the messages, picks which one each person gets, and learns.
// How it learns: every message counts how many people it was sent to, how many tapped it, and how many came back to Meet
// within 24 hours ("came back"). Each send picks a message by Thompson sampling on that came-back rate, so winners are sent
// more and new messages still get a fair try. A new message starts with 10% of people; every time it holds up against the
// others it grows by 10 points (20%, 30%… up to everyone); one that keeps losing shrinks and retires.
// Once a week (or when the owner taps "Write new ones now") the AI writes new messages in the direction of the winners,
// using the playbook below: the techniques that make habit apps' notifications work, never their words or characters.
import 'server-only'
import { q, one } from './db'
import { ensure } from './push'

export const LEARNED = ['reminder', 'live', 'social', 'streak', 'comeback', 'motivation']
export const VARS = { reminder: ['first', 'title', 'when'], live: ['host', 'title'], social: ['name'], streak: ['first', 'streak'], comeback: ['first', 'days'], motivation: ['first'] }
export const WHAT = {
  reminder: 'A reminder to someone with a meeting coming up ({when} is "tomorrow at 3:00 PM", "in 1 hour" or "in 10 minutes"). They may be the host or a guest who signed up.',
  live: 'Someone the reader follows ({host}) just started a public meeting ({title}).',
  social: 'Someone ({name}) just followed the reader, a host on Olexweb Meet.',
  streak: 'The reader has hosted at least one meeting every week for {streak} weeks, and hasn’t hosted one yet this week. The week ends Sunday.',
  comeback: 'The reader hasn’t opened Olexweb Meet for {days} days. Bring them back warmly, without guilt-tripping.',
  motivation: 'A short daily line for creators and hosts, sent around the time they usually open the app.',
}

// The playbook: researched techniques (how habit apps such as Duolingo make notifications people act on), rewritten
// as rules for Olexweb's own voice. Never copy another app's text, mascot or catchphrases.
export const PLAYBOOK = [
  'Loss beats gain: a streak or a habit someone could lose moves people more than a reward they could win. Name what is at stake, kindly.',
  'Personality: a warm, playful, slightly cheeky friend, never a system. One emoji at most, only if it adds feeling.',
  'Personal: use their first name and their own numbers (streak weeks, days away) where the message allows it.',
  'Curiosity: hint at what is waiting instead of explaining everything.',
  'Belonging and social proof: other people, followers and guests are waiting or watching.',
  'Timing: sent at the hour each person usually opens Meet (the app does this).',
  'Short: title up to 45 characters, body up to 110. One idea, one clear action.',
  'Novelty: the same person never sees the same message twice within 14 days; fresh wording keeps working, repeats fade.',
  'Back off: if comebacks are ignored, step back and say so honestly, then go quiet (the app does this).',
  'Honest: never invent numbers, people, events, prizes or deadlines that the placeholders don’t give. No fake urgency.',
  'Olexweb voice: encouraging, creator-first, global audience with Nigerian warmth; plain English, no slang the world won’t get.',
  'Never mention email, SMS or anything Meet doesn’t do. Never name Duolingo, owls or other apps.',
]

export const SEEDS = {
  reminder: [['⏰ “{title}” is {when}', 'Your room is ready when you are. Tap to open it.'],
    ['{first}, your people are coming', '“{title}” starts {when}. Check your mic and say hi first.'],
    ['Showtime {when} 🎙️', '“{title}” is close. Open the room early and greet people as they arrive.']],
  live: [['🔴 {host} is live now', '“{title}” just started. Jump in while it’s fresh.'],
    ['{host} just opened the room', '“{title}” is happening right now. Tap to join.'],
    ['Don’t miss this one 👀', '{host} is live with “{title}”. Pull up a seat.']],
  social: [['{name} just followed you 🙌', 'They’ll know when you go live. Give them something to join this week.'],
    ['New fan: {name}', '{name} wants to hear from you. Schedule your next meeting.'],
    ['Your circle grew by one', '{name} followed you on Olexweb Meet.']],
  streak: [['🔥 {streak} weeks strong. Keep it warm', 'Host one meeting before Sunday ends to keep your streak alive.'],
    ['{first}, your streak is on the line', '{streak} weeks in a row. Even a 10-minute call this week keeps it going.'],
    ['Your {streak}-week streak is almost gone 😬', 'One quick meeting saves it. Your room is ready.']],
  comeback: [['Your room misses you 👀', 'It’s been {days} days, {first}. Your people are one link away.'],
    ['{first}, the mic is still warm', 'Pop in for 5 minutes and plan your next meeting while you’re here.'],
    ['Quick check-in 👋', 'Hosts who show up weekly grow faster. Come see what’s new on Olexweb Meet.']],
  motivation: [['Small rooms build big names', 'Host something today, even for three people. Every big community started small.'],
    ['{first}, your voice is the product', 'Someone out there needs exactly what you know. Share it today.'],
    ['Consistency beats perfection ✨', 'A short meeting this week does more than a perfect one next month.'],
    ['Today’s creator tip 💡', 'Share your room link in one WhatsApp group today and see who shows up.']],
}
export async function seed() {
  await ensure()
  const have = (await q('select kind, count(*)::int as n from meet_nudge_msgs group by kind')).rows.reduce((a, r) => ({ ...a, [r.kind]: r.n }), {})
  for (const k of LEARNED) if (!have[k]) for (const [t, b] of SEEDS[k]) await q("insert into meet_nudge_msgs (kind, title, body, source, angle) values ($1, $2, $3, 'seed', 'starter')", [k, t, b])
}

// ---------- picking (Thompson sampling, with a 14-day "no repeats" rule per person) ----------
function gauss() { let u = 0, v = 0; while (!u) u = Math.random(); while (!v) v = Math.random(); return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v) }
function gamma(k) {                                                      // Marsaglia–Tsang
  if (k < 1) return gamma(k + 1) * Math.pow(Math.random(), 1 / k)
  const d = k - 1 / 3, c = 1 / Math.sqrt(9 * d)
  for (;;) { let x, v; do { x = gauss(); v = 1 + c * x } while (v <= 0); v = v * v * v; const u = Math.random(); if (u < 1 - 0.0331 * x ** 4 || Math.log(u) < 0.5 * x * x + d * (1 - v + Math.log(v))) return d * v }
}
const beta = (a, b) => { const x = gamma(a), y = gamma(b); return x / (x + y) }
export const rate = (m) => (1 + Number(m.returns)) / (2 + Number(m.sends))            // the expected came-back rate
const inShare = (userId, id, share) => ((Number(userId) * 2654435761 + Number(id) * 40503) >>> 0) % 100 < share
export async function pick(kind, userId) {
  await ensure()
  const all = (await q("select id, kind, title, body, sends, returns, share from meet_nudge_msgs where kind = $1 and status = 'live'", [kind])).rows
  if (!all.length) return null
  const seen = new Set((await q("select msg_id from meet_nudge_sends where user_id = $1 and msg_id is not null and sent_at > now() - interval '14 days'", [userId])).rows.map((r) => Number(r.msg_id)))
  let pool = all.filter((m) => inShare(userId, m.id, m.share) && !seen.has(Number(m.id)))
  if (!pool.length) pool = all.filter((m) => !seen.has(Number(m.id)))
  if (!pool.length) pool = all
  let best = null, bestScore = -1
  for (const m of pool) { const s = beta(1 + Number(m.returns), 1 + Math.max(0, Number(m.sends) - Number(m.returns))); if (s > bestScore) { best = m; bestScore = s } }
  return best
}

// ---------- growing winners, shrinking losers (once an hour) ----------
export async function grow() {
  await ensure()
  const out = []
  for (const k of LEARNED) {
    const ms = (await q("select id, sends, returns, share, grow_sends from meet_nudge_msgs where kind = $1 and status = 'live'", [k])).rows
    const settled = ms.filter((m) => Number(m.sends) >= 20)
    if (!settled.length) continue
    const rates = settled.map(rate).sort((a, b) => a - b), median = rates[Math.floor(rates.length / 2)], top = rates[rates.length - 1]
    for (const m of ms) {
      if (Number(m.grow_sends) < 20) continue                                   // judged again after every 20 more sends
      const r = rate(m)
      if (r >= median && m.share < 100) { await q('update meet_nudge_msgs set share = least(100, share + 10), grow_sends = 0, updated_at = now() where id = $1', [m.id]); out.push(`#${m.id} grew to ${Math.min(100, m.share + 10)}%`) }
      else if (r < top * 0.6 && Number(m.sends) >= 40 && ms.length > 2) {
        const share = Math.max(0, m.share - 10)
        await q(`update meet_nudge_msgs set share = $2, grow_sends = 0, status = case when $2 = 0 then 'retired' else status end, updated_at = now() where id = $1`, [m.id, share])
        out.push(share ? `#${m.id} shrank to ${share}%` : `#${m.id} retired`)
      } else await q('update meet_nudge_msgs set grow_sends = 0 where id = $1', [m.id])
    }
  }
  return out
}

// ---------- writing new messages (the AI) ----------
const words = (s) => new Set(String(s).toLowerCase().replace(/\{\w+\}/g, ' ').match(/[a-z']+/g) || [])
const similar = (a, b) => { const x = words(a), y = words(b); if (!x.size || !y.size) return 0; let n = 0; for (const w of x) if (y.has(w)) n++; return n / Math.min(x.size, y.size) }
const BANNED = /\b(e-?mail|inbox|sms|duolingo|duo|owl|guarantee[ds]?|free money|click here)\b/i
export function check(kind, title, body) {
  const t = String(title || '').replace(/\s+/g, ' ').trim(), b = String(body || '').replace(/\s+/g, ' ').trim()
  if (!VARS[kind]) return 'That type can’t have written messages.'
  if (t.length < 3 || t.length > 60) return 'The title must be 3 to 60 characters.'
  if (b.length < 3 || b.length > 140) return 'The text must be 3 to 140 characters.'
  const used = [...(t + ' ' + b).matchAll(/\{(\w+)\}/g)].map((m) => m[1]), bad = used.filter((v) => !VARS[kind].includes(v))
  if (bad.length) return `Only these blanks work here: ${VARS[kind].map((v) => '{' + v + '}').join(', ')}.`
  if (/[{}]/.test((t + b).replace(/\{\w+\}/g, ''))) return 'A { or } is left over.'
  if (BANNED.test(t + ' ' + b)) return 'It mentions something Meet doesn’t do (email, SMS) or another app.'
  if ((t + b).match(/\p{Extended_Pictographic}/gu)?.length > 2) return 'Use at most one or two emoji.'
  return ''
}
export async function writeNew({ only } = {}) {
  await ensure(); await seed()
  const { askJSON } = await import('@/lib/assistant/llm')
  const c = await one('select inspiration from meet_nudge_cfg where id = 1')
  const report = []
  for (const k of LEARNED) {
    if (only && only !== k) continue
    const all = (await q('select id, title, body, status, sends, returns, angle from meet_nudge_msgs where kind = $1', [k])).rows
    const live = all.filter((m) => m.status === 'live'), tried = live.filter((m) => Number(m.sends) >= 10).sort((a, b) => rate(b) - rate(a))
    const winners = (tried.length ? tried : live).slice(0, 3), losers = tried.length > 3 ? tried.slice(-2) : []
    const pct = (m) => (Number(m.sends) ? `${Math.round((Number(m.returns) / Number(m.sends)) * 100)}% came back of ${m.sends} sent` : 'not sent yet')
    const system = 'You write short phone notifications for Olexweb Meet, a meeting app for creators, coaches and communities (made in Nigeria, used worldwide). ' +
      'You follow this playbook:\n- ' + PLAYBOOK.join('\n- ') +
      `\n\nBlanks you may use: ${VARS[k].map((v) => '{' + v + '}').join(', ')} (the app fills them in). No other blanks.` +
      '\nWrite NEW messages in the same direction as the winners (the same feeling and technique) but never copy or lightly reword them. Each new one must differ from the others too.'
    const prompt = `Type: ${k}. ${WHAT[k]}\n\nBest so far:\n${winners.map((m) => `- "${m.title}" / "${m.body}" (${pct(m)}${m.angle ? ', angle: ' + m.angle : ''})`).join('\n')}` +
      (losers.length ? `\n\nWorking worst (avoid their approach):\n${losers.map((m) => `- "${m.title}" / "${m.body}" (${pct(m)})`).join('\n')}` : '') +
      (c && c.inspiration ? `\n\nIdeas from Olaitan to draw on (techniques only, never copy text):\n${String(c.inspiration).slice(0, 1500)}` : '') +
      '\n\nWrite 3 new messages. For each, give a title (max 45 characters), a body (max 110 characters) and the angle in 2–5 words (e.g. "streak loss", "curiosity", "social proof").'
    let out
    try { out = await askJSON({ system, prompt, kind: 'quick', temperature: 0.9, maxTokens: 900, schema: { type: 'object', properties: { messages: { type: 'array', items: { type: 'object', properties: { title: { type: 'string' }, body: { type: 'string' }, angle: { type: 'string' } }, required: ['title', 'body'] } } }, required: ['messages'] } }) }
    catch (e) { report.push(`${k}: the AI was busy (${String(e.message).slice(0, 80)})`); continue }
    let added = 0
    const pool = (await q('select title, body from meet_nudge_msgs')).rows.map((m) => m.title + ' ' + m.body)   // never close to any message, of any type
    for (const m of (out && Array.isArray(out.messages) ? out.messages : []).slice(0, 3)) {
      const title = String(m.title || '').replace(/\s+/g, ' ').trim(), body = String(m.body || '').replace(/\s+/g, ' ').trim()
      if (check(k, title, body)) continue
      if (pool.some((p) => similar(p, title + ' ' + body) > 0.6)) continue          // too close to one we have
      await q("insert into meet_nudge_msgs (kind, title, body, source, parent, angle, share) values ($1, $2, $3, 'ai', $4, $5, 10)", [k, title, body, winners[0] ? winners[0].id : null, String(m.angle || '').slice(0, 40)])
      pool.push(title + ' ' + body); added++
    }
    // keep each type's list focused: at most 12 live, the weakest well-tried ones retire first
    const extra = (await q("select id, sends, returns from meet_nudge_msgs where kind = $1 and status = 'live' and sends >= 20", [k])).rows.sort((a, b) => rate(a) - rate(b))
    const liveN = (await one("select count(*)::int as n from meet_nudge_msgs where kind = $1 and status = 'live'", [k])).n
    for (const m of extra.slice(0, Math.max(0, liveN - 12))) await q("update meet_nudge_msgs set status = 'retired', updated_at = now() where id = $1", [m.id])
    report.push(`${k}: ${added} new`)
  }
  await q('update meet_nudge_cfg set last_write = now() where id = 1')
  return report
}
