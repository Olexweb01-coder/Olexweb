// Olexweb Meet reviews (meet.olexweb.com/reviews). Two ways in:
// 1. Olaitan types them in from Admin → Olexweb Meet → Reviews, with the person's permission.
// 2. After a meeting: a guest who writes a review and ticks "Show my review on the Olexweb Meet reviews page" (fromMeeting).
//    5 stars with no links appear by themselves; anything else waits in the admin for Olaitan to show or leave off.
// Only shown ones appear on the page. Kept in Meet's own table (meet_reviews), made here once, so the website's client
// reviews (Admin → Reviews) are never touched.
import 'server-only'
import { revalidatePath } from 'next/cache'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'

const clean = (v, max) => String(v ?? '').replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '').replace(/\s+/g, ' ').trim().slice(0, max)
async function ensure() {
  if (globalThis.__meetReviewsTable) return
  await q(`create table if not exists meet_reviews (
    id serial primary key, name text not null, role text not null default '', text text not null,
    stars int check (stars between 1 and 5), shown boolean not null default true, waiting boolean not null default false,
    source text not null default 'typed', code text, identity text unique, user_id bigint,
    created_at timestamptz not null default now(), updated_at timestamptz not null default now())`)
  globalThis.__meetReviewsTable = true
}
const refresh = () => { try { revalidatePath('/meet/reviews') } catch (e) { console.error('could not refresh /meet/reviews', e) } }
const iso = (r) => ({ ...r, created_at: r.created_at.toISOString(), updated_at: r.updated_at.toISOString() })

// the public page: shown reviews, newest first (an empty list until the first one, or if the table isn't made yet)
export async function shownReviews() {
  return (await q('select id, name, role, text, stars from meet_reviews where shown order by created_at desc limit 300')
    .catch((e) => { if (e.code === '42P01') return { rows: [] }; throw e })).rows   // 42P01: the table isn't made yet
}
// the admin tab
export async function listReviews() {
  await ensure()
  return { reviews: (await q('select id, name, role, text, stars, shown, waiting, source, created_at, updated_at from meet_reviews order by created_at desc limit 500')).rows.map(iso) }
}
function fields(d) {
  const name = clean(d.name, 81), role = clean(d.role, 121), text = clean(d.text, 801), stars = d.stars ? Number(d.stars) : null
  if (name.length < 2 || name.length > 80) throw new Refused('Add the person’s name.')
  if (role.length > 120) throw new Refused('Keep “who they are” short.')
  if (text.length < 10 || text.length > 800) throw new Refused('Add what they said (10 to 800 characters).')
  if (stars !== null && (!Number.isInteger(stars) || stars < 1 || stars > 5)) throw new Refused('Choose a rating from 1 to 5, or none.')
  return { name, role, text, stars }
}
export async function addReview(d) {
  if (d.consent !== true) throw new Refused('Confirm you have their permission to show this.')
  const f = fields(d); await ensure()
  const r = await one('insert into meet_reviews (name, role, text, stars) values ($1, $2, $3, $4) returning id', [f.name, f.role, f.text, f.stars])
  refresh(); return { ok: true, id: r.id }
}
export async function editReview(d) {
  const id = Number(d.id); if (!Number.isInteger(id)) throw new Refused('Unknown review.')
  const f = fields(d); await ensure()
  const r = await one("update meet_reviews set name = $2, role = $3, text = $4, stars = $5, updated_at = now() where id = $1 and source = 'typed' returning id", [id, f.name, f.role, f.text, f.stars])   // a guest's own words are never edited
  if (!r) throw new Refused('That review no longer exists.', 404)
  refresh(); return { ok: true }
}
export async function showReview(id, shown) {
  id = Number(id); if (!Number.isInteger(id)) throw new Refused('Unknown review.')
  await ensure()
  const r = await one('update meet_reviews set shown = $2, waiting = false, updated_at = now() where id = $1 returning id', [id, !!shown])
  if (!r) throw new Refused('That review no longer exists.', 404)
  refresh(); return { ok: true }
}
export async function deleteReview(id) {
  id = Number(id); if (!Number.isInteger(id)) throw new Refused('Unknown review.')
  await ensure(); await q('delete from meet_reviews where id = $1', [id])
  refresh(); return { ok: true }
}

// ---------- after a meeting (app/api/meet/rate, once the rating itself is saved) ----------
const LINKISH = /(https?:\/\/|www\.|\b[a-z0-9-]+\.(com|ng|net|org|io|co|app|me|link|xyz)\b|@[a-z0-9_]{3,}|\+?\d[\d\s-]{7,}\d)/i
// "Amaka Okafor" → "Amaka O." (only the first name and an initial go public)
const shortName = (n) => { const w = clean(n, 80).replace(/[^\p{L}\p{M}' -]/gu, '').split(/\s+/).filter(Boolean); return w.length ? w[0].slice(0, 30) + (w[1] ? ' ' + [...w[1]][0].toUpperCase() + '.' : '') : '' }
export async function fromMeeting({ code, identity, stars, review, share }, rater = null) {
  if (share !== true) return { shared: false }
  const id = String(identity || ''), text = clean(review, 600), n = Math.round(Number(stars))
  if (!/^g_[a-z0-9]{10}$/.test(id)) return { shared: false }                 // guests only: a host can't review their own meeting here
  if (text.length < 20 || !(n >= 1 && n <= 5)) return { shared: false }       // a few real words, not just stars
  await ensure()
  const who = await one('select name from meet_usage where identity = $1', [id]).catch(() => null)
  const name = shortName(who && who.name) || 'A guest'
  const auto = n === 5 && !LINKISH.test(text)                                  // 5 stars only (Olaitan's choice), no links or numbers: straight onto the page
  await q(`insert into meet_reviews (name, role, text, stars, shown, waiting, source, code, identity, user_id) values ($1, 'After an Olexweb Meet meeting', $2, $3, $4, $5, 'meeting', $6, $7, $8)
    on conflict (identity) do update set text = excluded.text, stars = excluded.stars, shown = excluded.shown, waiting = excluded.waiting, updated_at = now()`,
    [name, text, n, auto, !auto, String(code || ''), id, rater ? Number(rater.id) : null])
  if (auto) refresh()
  return { shared: true, shown: auto }
}
// a deleted Meet account takes its reviews (and reviews of its meetings) with it
export async function forgetUser(uid) {
  await q('delete from meet_reviews where user_id = $1 or code in (select code from meetings where host_user = $1)', [Number(uid)])
    .catch((e) => { if (e.code !== '42P01') throw e })
  refresh()
}
