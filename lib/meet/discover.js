// The community page (Install 72): meetings their hosts chose to list publicly, the people with public profiles, and
// this month's top hosts. Search by words in a meeting's title or a host's name, with filters (live now, today, this
// week, free or paid, topic). Nothing is public unless the host ticks "List publicly"; encrypted and members-only
// meetings can't be listed. No messaging: people register, join, add to their calendar or share the link.
import 'server-only'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'
import { NICHES } from './mentors'

export const TOPICS = NICHES
export const WHENS = [['', 'Any time'], ['live', 'Live now'], ['today', 'Today'], ['week', 'This week']]
export const PRICES = [['', 'Free or paid'], ['free', 'Free'], ['paid', 'Paid']]
const clean = (s, n) => String(s || '').replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim().slice(0, n)
const like = (s) => clean(s, 60).toLowerCase().replace(/[%_\\]/g, '')
const OPEN = "m.listed and m.ended_at is null and m.e2ee_key is null and not coalesce(m.members_only, false) and u.banned_at is null"

// the host ticks "List publicly" (and picks a topic) for one of their meetings
export async function setListing(code, b) {
  const m = await one('select code, ended_at, e2ee_key is not null as locked, members_only from meetings where code = $1', [String(code || '')])
  if (!m) throw new Refused('That meeting doesn’t exist.', 404)
  if (m.ended_at) throw new Refused('This meeting has ended.')
  const listed = !!b.listed, topic = TOPICS.includes(b.topic) ? b.topic : null
  if (listed && m.locked) throw new Refused('Encrypted meetings stay private, so they can’t be listed publicly.')
  if (listed && m.members_only) throw new Refused('Members-only meetings can’t be listed publicly.')
  await q('update meetings set listed = $2, topic = $3 where code = $1', [m.code, listed, topic])
  return { ok: true, listed, topic }
}

export async function publicMeetings({ search = '', when = '', price = '', topic = '' } = {}) {
  const s = like(search), t = TOPICS.includes(topic) ? topic : null
  const w = when === 'live' ? 'm.started_at is not null'
    : when === 'today' ? "(m.started_at is not null or (m.starts_at >= now() - interval '1 hour' and (m.starts_at at time zone 'Africa/Lagos')::date = (now() at time zone 'Africa/Lagos')::date))"
    : when === 'week' ? "(m.started_at is not null or (m.starts_at >= now() - interval '1 hour' and m.starts_at < now() + interval '7 days'))"
    : "(m.started_at is not null or m.starts_at is null or m.starts_at >= now() - interval '1 hour')"
  const pr = price === 'free' ? 'coalesce(m.price, 0) = 0' : price === 'paid' ? 'coalesce(m.price, 0) > 0' : 'true'
  const rows = (await q(`select m.code, m.title, m.starts_at, m.started_at, m.minutes, m.price, m.topic, m.reg_required, m.slug, m.mode, u.name, u.handle, u.picture, u.public
    from meetings m join meet_users u on u.id = m.host_user
    where ${OPEN} and ${w} and ${pr} and ($1::text is null or m.topic = $1)
      and ($2 = '' or lower(m.title || ' ' || u.name || ' ' || coalesce(u.handle, '')) like '%' || $2 || '%')
    order by (m.started_at is not null) desc, m.starts_at asc nulls last limit 40`, [t, s])).rows
  const { meetLink, meetBase, mainOrigin } = await import('@/lib/site/meet')
  return rows.map((r) => ({ code: r.code, title: r.title, startsAt: r.starts_at && r.starts_at.toISOString(), live: !!r.started_at, minutes: r.minutes || 60, price: r.price || 0,
    topic: r.topic, reg: !!r.reg_required, mode: r.mode || 'audio', link: r.slug ? (meetBase() || mainOrigin() + '/meet/r') + '/' + r.slug : meetLink(r.code),
    host: { name: r.name, handle: r.public ? r.handle : null, picture: r.public ? r.picture : null } }))
}

// people with public profiles (the host's own choice), searchable by name, profile name or bio
export async function publicPeople({ search = '', page = 0 } = {}) {
  const s = like(search), off = Math.max(0, Math.min(Number(page) || 0, 50)) * 24
  const rows = (await q(`select u.id, u.name, u.handle, u.picture, u.bio,
      (select count(*)::int from meetings m where m.host_user = u.id and m.listed and m.ended_at is null and m.e2ee_key is null) as upcoming
    from meet_users u where u.public and u.handle is not null and u.banned_at is null
      and ($1 = '' or lower(u.name || ' ' || u.handle || ' ' || coalesce(u.bio, '')) like '%' || $1 || '%')
    order by upcoming desc, u.last_seen desc nulls last limit 24 offset $2`, [s, off])).rows
  return rows.map((r) => ({ name: r.name, handle: r.handle, picture: r.picture, bio: clean(r.bio, 140), upcoming: r.upcoming }))
}
