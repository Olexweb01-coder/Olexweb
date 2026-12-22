// Complaints about faults on Meet's own side. Someone hits a problem that is ours (not their device or a permission),
// sees a calm message, and taps "Lodge a complaint". Only the technical details of that problem come here (where it
// happened, the error, the app or browser version), never anything from their chat or call. Every complaint is kept;
// the owner hears at once in the Meet app (a notice, which also goes to their phone when notifications are on), and by
// email. The same fault from many people is grouped: one email per fault every 6 hours and at most 12 emails a day,
// so the shared daily email allowance is never used up. Uses only Meet's own database and Resend directly.
import 'server-only'
import { createHash } from 'node:crypto'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'
import { PIPES } from '@/lib/mail/pipes'

const EMAIL_EVERY_H = 6, EMAILS_A_DAY = 12
let ready = null
const setup = () => (ready ||= q(`create table if not exists meet_complaints (id bigserial primary key, sig text not null, at timestamptz not null default now(),
  area text, detail text, page text, agent text, code text, user_id bigint, ip_hash text, emailed boolean not null default false);
  create index if not exists meet_complaints_sig on meet_complaints (sig, at)`).catch((e) => { ready = null; throw e }))

const clip = (s, n) => String(s || '').replace(/[\u0000-\u001f\u007f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, n)
const hash = (s) => createHash('sha256').update(s).digest('hex')
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]))

export async function lodge(b, ip, user) {
  await setup()
  const area = clip(b.area, 80) || 'Meet', detail = clip(b.detail, 600), page = clip(b.page, 200), agent = clip(b.agent, 200)
  const code = /^[a-z]{3}-[a-z]{4}-[a-z]{3}$/.test(String(b.code || '')) ? b.code : null
  const ipHash = hash('meet-complaint:' + String(ip || '')).slice(0, 32)
  const recent = await one("select count(*)::int as n from meet_complaints where ip_hash = $1 and at > now() - interval '1 hour'", [ipHash])
  if (recent.n >= 10) throw new Refused('Thanks: your complaints have reached us. We’re looking into it.', 429)
  const sig = hash(area + '|' + detail.replace(/\d+/g, '#')).slice(0, 24)                 // the same fault, whatever numbers are in it
  const row = await one('insert into meet_complaints (sig, area, detail, page, agent, code, user_id, ip_hash) values ($1, $2, $3, $4, $5, $6, $7, $8) returning id',
    [sig, area, detail, page, agent, code, user && user.id ? user.id : null, ipHash])
  const g = await one(`select count(*)::int as all_, count(*) filter (where at > now() - interval '1 hour')::int as hour,
      bool_or(emailed and at > now() - interval '${EMAIL_EVERY_H} hours') as mailed_lately from meet_complaints where sig = $1`, [sig])
  const owner = await one("select id, email from meet_users where role = 'owner' and banned_at is null order by id limit 1").catch(() => null)
  const who = user && user.id ? `${user.name || 'A signed-in user'}${user.email ? ' (' + user.email + ')' : ''}` : 'A guest'
  const lines = [`Where: ${area}`, `Problem: ${detail || '(no details)'}`, code ? `Meeting: ${code}` : '', page ? `Page: ${page}` : '', `Device: ${agent || 'unknown'}`, `From: ${who}`,
    `Same problem: ${g.hour} in the last hour, ${g.all_} in all`].filter(Boolean)
  if (owner && g.hour <= 3) {                                                     // the Meet app (and phone, through the notifications agent); grouped past 3 an hour
    await q('insert into meet_notices (user_id, title, body, link) values ($1, $2, $3, $4)', [owner.id, `Complaint: ${area}`.slice(0, 200), lines.slice(1).join(' · ').slice(0, 1000), null]).catch(() => {})
  }
  const today = await one("select count(*)::int as n from meet_complaints where emailed and at > now() - interval '1 day'")
  const to = (owner && owner.email) || process.env.MEET_COMPLAINTS_TO || ''
  if (to && !g.mailed_lately && today.n < EMAILS_A_DAY && PIPES.resend.ready()) {
    const from = process.env.EMAIL_FROM || 'Olexweb <hello@olexweb.com>'
    const subject = `Meet complaint: ${area}`.slice(0, 120)
    const text = lines.join('\n') + `\n\nComplaint #${row.id}. More reports of this same problem in the next ${EMAIL_EVERY_H} hours are kept but not emailed.`
    try {
      await PIPES.resend.send({ from, to, subject, text, html: `<div style="font-family:system-ui,sans-serif;font-size:15px;line-height:1.5">${lines.map((l) => esc(l)).join('<br>')}<p style="color:#666">Complaint #${row.id}. More reports of this same problem in the next ${EMAIL_EVERY_H} hours are kept but not emailed.</p></div>` })
      await q('update meet_complaints set emailed = true where id = $1', [row.id])
    } catch (e) { console.error('complaint email failed', e && e.message) }
  }
  return { ok: true }
}
