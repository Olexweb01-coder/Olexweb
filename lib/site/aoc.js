// The free audio course (olexweb.com/aoc) and the short WhatsApp link (olexweb.com/me).
// Free mode (the default): people give their name, tick that they'll share what they learned, and the recordings appear.
// Selling mode (Admin → Course → Sales): people pay on Paystack (naira), and only then get the recordings. Either way the
// recordings reach the page only as links for someone with an access key; files in private storage (r2:…) get signed
// links that stop working after a few hours (lib/site/r2.js). Names and listening are kept for monitoring.
import 'server-only'
import { createHash, randomBytes } from 'node:crypto'
import { q, one } from '@/lib/admin/db'
import { AOC_WAVES } from './aoc-waves'
import { revalidatePath } from 'next/cache'
const refresh = () => { try { revalidatePath('/aoc'); revalidatePath('/courses') } catch {} }   // the page is cached: show changes at once
// one-time database additions (also in db/schema.sql): selling the course
let ready = false
async function ensure() {
  if (ready) return
  await q('alter table aoc_settings add column if not exists sell boolean not null default false')
  await q('alter table aoc_settings add column if not exists price_ngn int not null default 7000')
  await q("alter table aoc_settings add column if not exists price_label text not null default '$5'")
  await q(`create table if not exists aoc_buyers (id serial primary key, reference text not null unique, token text not null unique, name text not null, email text not null,
    amount int not null, status text not null default 'pending', ip_hash text, created_at timestamptz not null default now(), paid_at timestamptz)`)
  await q('create index if not exists aoc_buyers_email on aoc_buyers (lower(email))')
  ready = true
}
const priv = (f) => typeof f === 'string' && f.startsWith('r2:')               // a file in private storage
const waveKey = (f) => (priv(f) ? '/' + f.slice(3) : f)                        // the waveform is known by the public name it had

export class AocError extends Error {}
const clean = (s, n) => String(s ?? '').replace(/<[^>]*>/g, '').replace(/[\u0000-\u001F\u007F<>]/g, '').replace(/\s+/g, ' ').trim().slice(0, n)
export const DEFAULT_CONTENT = {
  title: 'Anatomy of Creation', tagline: 'Why do some people create', taglineBold: 'while others only watch?',
  intro: 'Short audios. Listen anywhere, on your phone.',
  learn: ['The hidden strategy behind every creation', 'How to spot ideas worth creating', 'How to start, even when you don’t feel ready', 'How to turn your idea into a real creation', 'How to keep your creation alive'],
  parts: [
    { key: 'part1', title: 'Part 1', covers: '00 · Why you were never meant to be a user\n01 · The Eye: where every creation begins', file: '/aoc/anatomy-of-creation-part-1.m4a' },
    { key: 'part2', title: 'Part 2', covers: '02 · The Question you can’t leave alone', file: '/aoc/anatomy-of-creation-part-2.m4a' },
    { key: 'part3', title: 'Part 3', covers: '03 · Giving your idea a body', file: '/aoc/anatomy-of-creation-part-3.m4a' },
    { key: 'part4', title: 'Part 4', covers: '04 · Keeping it alive, for good', file: '/aoc/anatomy-of-creation-part-4.m4a' }],
  full: { title: 'Full course', file: '/aoc/anatomy-of-creation-full-course.m4a', note: 'All 4 parts in one file · 37 minutes · 18 MB' },
  map: null }

// ---------- the WhatsApp link ----------
export async function linkTarget(slug) {
  const l = await one('select phone, message from site_links where slug = $1', [slug]); if (!l) return null
  await q("update site_links set clicks = clicks + 1 where slug = $1", [slug])
  await q("insert into site_link_clicks (slug, day, n) values ($1, (now() at time zone 'Africa/Lagos')::date, 1) on conflict (slug, day) do update set n = site_link_clicks.n + 1", [slug])
  return `https://wa.me/${l.phone}${l.message ? '?text=' + encodeURIComponent(l.message) : ''}`
}
export async function saveLink({ phone, message }) {
  const p = String(phone || '').replace(/[^\d]/g, '')
  if (p.length < 10 || p.length > 15) throw new AocError('Enter the number with the country code, like 2347011726321.')
  const m = String(message || '').replace(/[\u0000-\u0009\u000B-\u001F]/g, '').trim().slice(0, 600)
  return one("update site_links set phone = $1, message = $2, updated_at = now() where slug = 'me' returning phone, message", [p, m])
}

// ---------- the course ----------
async function settings() {
  await ensure()
  const s = await one('select goal, content, accepting, sell, price_ngn, price_label from aoc_settings where id = 1')
  return { goal: s ? s.goal : 100, accepting: s ? s.accepting : true, content: s && s.content && s.content.parts ? s.content : DEFAULT_CONTENT,
    sell: !!(s && s.sell), ngn: s ? s.price_ngn : 7000, label: s ? s.price_label : '$5' }
}
// What the page says about slots: "Only 100 slots" → from 60 joins (60%) "Join fast. Few spaces left." → after 100 "Bonus spots opened".
// It never closes by itself; only the admin's Close sign-ups switch closes it.
export const fewFrom = (goal) => Math.max(1, Math.round(goal * 0.6))
export function slotStage(joined, goal, accepting) { return !accepting ? 'closed' : joined >= goal ? 'bonus' : joined >= fewFrom(goal) ? 'few' : 'open' }
export async function publicCourse() {             // the course, and whether it's closed; the count itself is shown only in the admin
  let s, n
  try { s = await settings(); n = await one('select count(*)::int n from aoc_listeners') }
  catch (e) { console.error('aoc page data', e.message); s = { content: DEFAULT_CONTENT, goal: 100, accepting: true, sell: false }; n = { n: 0 } }   // never a broken page
  const wave = (f) => AOC_WAVES[waveKey(f)] || null                              // the player draws the real waveform when it's known
  const { file: _m, ...map } = s.content.map || {}                               // file addresses never go in the page: only people with access get links
  const content = { ...s.content, parts: s.content.parts.map(({ file, ...p }) => ({ ...p, wave: wave(file) })), full: s.content.full ? (({ file, ...f }) => ({ ...f, wave: wave(file) }))(s.content.full) : null, map: s.content.map ? map : null }
  return { content, stage: slotStage(n.n, s.goal, s.accepting), goal: s.goal, sell: s.sell ? { label: s.label, ngn: s.ngn } : null }
}
export async function join({ name, consent }, ip) {
  const nm = clean(name, 60)
  if (nm.length < 2) throw new AocError('Please enter your name.')
  if (consent !== true) throw new AocError('Please tick the box to continue.')
  const s = await settings(), n = await one('select count(*)::int n from aoc_listeners')
  if (!s.accepting) throw new AocError('Sign-ups are closed for now. Message Olaitan to hear about the next one.')
  if (s.sell) throw new AocError('The course is now paid. Refresh the page and tap Pay to get it.')
  const ipHash = createHash('sha256').update('aoc:' + ip + ':' + (process.env.AUTH_SECRET || '')).digest('hex')
  const r = await one("select count(*) filter (where created_at > now() - interval '1 hour')::int h from aoc_listeners where ip_hash = $1", [ipHash])
  if (r && r.h >= 20) throw new AocError('Too many sign-ups from this connection. Try again in an hour.')
  const token = randomBytes(18).toString('base64url')
  await q('insert into aoc_listeners (token, name, ip_hash) values ($1, $2, $3)', [token, nm, ipHash])
  if (n.n + 1 === fewFrom(s.goal) || n.n + 1 === s.goal) refresh()            // the slots message changes now (few spaces left / bonus spots)
  return { token, name: nm }
}
export async function track({ token, part, event }) {
  const s = await settings()
  if (!s.content.parts.some((p) => p.key === part) && part !== 'map' && part !== 'full') throw new AocError('Unknown part.')
  if (!['play', 'finish', 'download'].includes(event)) throw new AocError('Unknown event.')
  const r = await one(`update aoc_listeners set last_seen = now(), progress = jsonb_set(progress, array[$2::text], coalesce(progress->$2, '{}'::jsonb) || jsonb_build_object($3::text, to_jsonb(now())))
                       where token = $1 returning id`, [String(token || '').slice(0, 64), part, event])
  return { ok: !!r }
}
export async function feedback({ token, text }) {
  const t = String(text || '').replace(/[\u0000-\u0009\u000B-\u001F]/g, '').trim().slice(0, 3000)
  if (t.length < 3) throw new AocError('Write a few words about what you learned.')
  const r = await one('update aoc_listeners set feedback = $2, feedback_at = now(), last_seen = now() where token = $1 returning id', [String(token || '').slice(0, 64), t])
  if (!r) throw new AocError('Open the course again from your link, then send this.')
  return { ok: true }
}

// ---------- the recordings, for someone with access ----------
const ext = (f) => (String(f).match(/\.[a-z0-9]{2,4}$/i) || [''])[0]
const saveName = (title, file) => String(title || 'download').replace(/[–—]/g, '-').replace(/[^\w\- ]+/g, '').replace(/\s+/g, ' ').trim() + ext(file)
async function linkFor(file, title) {
  if (!priv(file)) return { play: file, download: file }
  const { signedLink } = await import('./r2'), key = file.slice(3)
  return { play: await signedLink(key), download: await signedLink(key, { downloadAs: saveName('Anatomy of Creation - ' + title, file) }) }
}
export async function links({ token }) {
  const t = String(token || '').slice(0, 64)
  const me = t && await one('select id, name from aoc_listeners where token = $1', [t])
  if (!me) throw new AocError('Your access wasn’t found. Open the course again from your link.')
  const s = await settings(), c = s.content, out = {}
  for (const p of c.parts) out[p.key] = await linkFor(p.file, p.title)
  if (c.full && c.full.file) out.full = await linkFor(c.full.file, c.full.title)
  if (c.map && c.map.file) out.map = await linkFor(c.map.file, c.map.title)
  await q('update aoc_listeners set last_seen = now() where id = $1', [me.id])
  return { links: out, name: me.name }
}

// ---------- selling it (Paystack, in naira; the same Paystack account and webhook as Olexweb Meet) ----------
const EMAIL = /^[^\s@<>()",;:]{1,64}@[a-z0-9-]+(\.[a-z0-9-]+)+$/i
export async function buy({ name, email }, ip) {
  const s = await settings()
  if (!s.sell) throw new AocError('The course is free right now. Refresh the page.')
  if (!s.accepting) throw new AocError('Sales are closed for now. Message Olaitan to hear about the next one.')
  const nm = clean(name, 60), em = String(email || '').trim().toLowerCase().slice(0, 120)
  if (nm.length < 2) throw new AocError('Please enter your name.')
  if (!EMAIL.test(em)) throw new AocError('Please enter a real email. Paystack sends your receipt there.')
  const { ps, paystackReady } = await import('@/lib/meet/plans')
  if (!paystackReady()) throw new AocError('Payments aren’t set up yet. Message Olaitan.')
  const ipHash = createHash('sha256').update('aoc:' + ip + ':' + (process.env.AUTH_SECRET || '')).digest('hex')
  const r = await one("select count(*)::int h from aoc_buyers where ip_hash = $1 and created_at > now() - interval '1 hour'", [ipHash])
  if (r && r.h >= 15) throw new AocError('Too many tries from this connection. Try again in an hour.')
  const reference = 'aoc_' + randomBytes(9).toString('hex'), token = randomBytes(18).toString('base64url')
  await q('insert into aoc_buyers (reference, token, name, email, amount, ip_hash) values ($1, $2, $3, $4, $5, $6)', [reference, token, nm, em, s.ngn, ipHash])
  const { mainOrigin } = await import('./meet')
  const d = await ps('/transaction/initialize', { email: em, amount: s.ngn * 100, currency: 'NGN', reference, callback_url: `${mainOrigin()}/api/aoc/paid?reference=${reference}`, metadata: { kind: 'aoc', name: nm } })
  return { url: d.authorization_url }
}
// checks the payment with Paystack itself (never trusts the browser) and gives access exactly once
export async function confirmBuy(reference) {
  const b = await one('select * from aoc_buyers where reference = $1', [String(reference || '').slice(0, 40)])
  if (!b) return { ok: false }
  if (b.status !== 'paid') {
    const { ps } = await import('@/lib/meet/plans')
    const d = await ps('/transaction/verify/' + encodeURIComponent(b.reference)).catch(() => null)
    if (!d || d.status !== 'success' || Number(d.amount) !== b.amount * 100 || d.currency !== 'NGN' || d.reference !== b.reference) return { ok: false }
    const won = await one("update aoc_buyers set status = 'paid', paid_at = now() where id = $1 and status <> 'paid' returning id", [b.id])
    if (won) {
      await q('insert into aoc_listeners (token, name, ip_hash) values ($1, $2, $3) on conflict (token) do nothing', [b.token, b.name, b.ip_hash])
      const { notify } = await import('@/lib/assistant/notify')
      await notify('sales', `${b.name} bought Anatomy of Creation (₦${b.amount.toLocaleString('en-NG')}).`, '/admin/aoc').catch(() => {})
    }
  }
  return { ok: true, token: b.token, name: b.name }
}
// a buyer on a new phone: their email + the reference on their Paystack receipt
export async function restore({ email, reference }) {
  const em = String(email || '').trim().toLowerCase().slice(0, 120), ref = 'aoc_' + String(reference || '').toLowerCase().replace(/^aoc_/, '').replace(/[^a-f0-9]/g, '').slice(0, 18)
  if (!EMAIL.test(em) || ref.length !== 22) throw new AocError('Enter the email you paid with and the reference on your Paystack receipt (it starts with aoc_).')
  const b = await one('select reference from aoc_buyers where reference = $1 and lower(email) = $2', [ref, em])
  if (!b) throw new AocError('No payment matches that email and reference. Check both and try again.')
  const r = await confirmBuy(b.reference)
  if (!r.ok) throw new AocError('That payment hasn’t gone through yet. If you were charged, wait a minute and try again.')
  return { token: r.token, name: r.name }
}

// ---------- the admin ----------
export async function adminData() {
  const s = await settings()
  const link = await one("select phone, message, clicks, updated_at from site_links where slug = 'me'")
  const days = (await q("select to_char(day, 'YYYY-MM-DD') as day, n from site_link_clicks where slug = 'me' and day > (now() at time zone 'Africa/Lagos')::date - 14 order by day")).rows
  const people = (await q('select id, name, progress, feedback, feedback_at, created_at, last_seen from aoc_listeners order by created_at desc limit 1000')).rows
  const buyers = (await q('select id, reference, name, email, amount, status, created_at, paid_at from aoc_buyers order by created_at desc limit 1000')).rows
  const { r2Ready } = await import('./r2'), { paystackReady } = await import('@/lib/meet/plans')
  return { link, days, goal: s.goal, accepting: s.accepting, fewFrom: fewFrom(s.goal), content: s.content, people: people.map((p) => ({ ...p, created_at: p.created_at.toISOString(), last_seen: p.last_seen.toISOString(), feedback_at: p.feedback_at && p.feedback_at.toISOString() })),
    sell: { on: s.sell, ngn: s.ngn, label: s.label }, r2: r2Ready(), paystack: paystackReady(),
    buyers: buyers.map((b) => ({ ...b, created_at: b.created_at.toISOString(), paid_at: b.paid_at && b.paid_at.toISOString() })) }
}
// Sales: on/off, the naira amount Paystack charges, and the price people see (e.g. $5)
export async function saveSell({ on, ngn, label }) {
  await ensure()
  const n = Math.round(Number(ngn)), l = clean(label, 20)
  if (!(n >= 100 && n <= 5000000)) throw new AocError('Enter the naira amount, like 7000.')
  if (!l) throw new AocError('Enter the price people see, like $5.')
  if (on === true) {
    const { paystackReady } = await import('@/lib/meet/plans'); if (!paystackReady()) throw new AocError('Paystack isn’t set up on this site yet.')
    const s = await settings(), files = [...s.content.parts.map((p) => p.file), s.content.full && s.content.full.file].filter(Boolean)
    if (files.some((f) => !priv(f))) throw new AocError('Move every recording to private storage first (Course settings → Private storage), so nobody can download them without paying.')
    const { mainOrigin } = await import('./meet')                                // the old public copies must be gone too
    for (const f of files) { const r = await fetch(mainOrigin() + '/' + f.slice(3), { method: 'HEAD', cache: 'no-store' }).catch(() => null); if (r && r.ok) throw new AocError(`The old public copy /${f.slice(3)} can still be downloaded. Run step 2 of the install (it removes the public copies), then turn sales on.`) }
  }
  await q('update aoc_settings set sell = $1, price_ngn = $2, price_label = $3 where id = 1', [on === true, n, l]); refresh()
  try { for (const k of ['tools', 'guides', 'alerts', 'updates', 'stories']) revalidatePath(`/${k}/[slug]`, 'page') } catch {}   // their side card says free or the price
  return { ok: true }
}
// Private storage: which recording (a part's key, or 'full' / 'map')
function slotOf(content, which) {
  if (which === 'full' || which === 'map') { const x = content[which]; if (!x || !x.file) throw new AocError('That recording isn’t set.'); return x }
  const p = content.parts.find((x) => x.key === which); if (!p) throw new AocError('That recording isn’t in the course.'); return p
}
async function setFile(which, file) {
  const s = await settings(), content = JSON.parse(JSON.stringify(s.content)); slotOf(content, which).file = file
  await q('update aoc_settings set content = $1 where id = 1', [JSON.stringify(content)]); refresh()
}
// copy a recording that's still in the public folder into private storage, then point the course at the private copy
export async function movePrivate(which) {
  const r2 = await import('./r2'); if (!r2.r2Ready()) throw new AocError('Private storage isn’t connected yet. Add the 4 R2 settings in Vercel and redeploy.')
  const s = await settings(), x = slotOf(s.content, which)
  if (priv(x.file)) return { ok: true, already: true }
  if (!/^\/aoc\/[\w\-.]+$/.test(x.file)) throw new AocError('Only files in the site’s /aoc/ folder can be moved. Upload this one instead.')
  const key = x.file.slice(1), { mainOrigin } = await import('./meet')
  try { await r2.copyIn(key, mainOrigin() + x.file, /\.m4a$/i.test(key) ? 'audio/mp4' : undefined) } catch (e) { throw new AocError(e.message) }
  await setFile(which, 'r2:' + key); return { ok: true }
}
// upload a new file from the admin straight to private storage (the browser sends it; the site only signs the link)
const TYPES = { m4a: 'audio/mp4', mp3: 'audio/mpeg', wav: 'audio/wav', aac: 'audio/aac', ogg: 'audio/ogg', opus: 'audio/ogg', pdf: 'application/pdf', mp4: 'video/mp4', zip: 'application/zip' }
export async function uploadLink({ which, name }) {
  const r2 = await import('./r2'); if (!r2.r2Ready()) throw new AocError('Private storage isn’t connected yet. Add the 4 R2 settings in Vercel and redeploy.')
  const s = await settings(); slotOf(s.content, which)
  const e = (String(name || '').toLowerCase().match(/\.([a-z0-9]{2,4})$/) || [])[1]
  if (!e || !TYPES[e]) throw new AocError('Choose an audio file (m4a, mp3, wav), a PDF, an mp4 or a zip.')
  const base = String(name).toLowerCase().replace(/\.[a-z0-9]+$/, '').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60) || 'file'
  const key = `aoc/${base}-${randomBytes(3).toString('hex')}.${e}`
  return { key, type: TYPES[e], url: await r2.signedLink(key, { method: 'PUT', seconds: 3600, type: TYPES[e] }) }
}
export async function uploadDone({ which, key }) {
  const r2 = await import('./r2'), k = String(key || '')
  if (!/^aoc\//.test(k) || !r2.KEY_OK.test(k)) throw new AocError('Request refused.')
  if (!(await r2.exists(k))) throw new AocError('The upload didn’t arrive in private storage. Try again.')
  await setFile(which, 'r2:' + k); return { ok: true }
}
export async function saveContent(c) {
  const parts = (Array.isArray(c.parts) ? c.parts : []).slice(0, 20).map((p, i) => ({ key: clean(p.key, 20).replace(/[^a-z0-9-]/gi, '') || 'p' + i, title: clean(p.title, 90), file: clean(p.file, 300),
    covers: String(p.covers || '').split('\n').map((x) => clean(x, 120)).filter(Boolean).slice(0, 6).join('\n') })).filter((p) => p.title && p.file)
  if (!parts.length) throw new AocError('Add at least one recording.')
  if (new Set(parts.map((p) => p.key)).size !== parts.length) throw new AocError('Each recording needs its own key.')
  const bad = [...parts.map((p) => p.file), c.map && c.map.file, c.full && c.full.file].filter(Boolean).find((f) => !/^(\/[\w\-./]+|https:\/\/[^\s"'<>]+|r2:aoc\/[a-z0-9\-/]+\.[a-z0-9]{2,4})$/.test(f))
  if (bad) throw new AocError(`“${bad}” isn’t a valid file address. Use /aoc/file-name.m4a or a full https:// address.`)
  const learn = (Array.isArray(c.learn) ? c.learn : String(c.learn || '').split('\n')).map((x) => clean(x, 90)).filter(Boolean).slice(0, 12)
  const content = { title: clean(c.title, 80) || 'Anatomy of Creation', tagline: clean(c.tagline, 140), taglineBold: clean(c.taglineBold, 80), intro: clean(c.intro, 300), learn, parts,
    full: c.full && clean(c.full.file, 300) ? { title: clean(c.full.title, 80) || 'Full course', file: clean(c.full.file, 300), note: clean(c.full.note, 120) } : null,
    map: c.map && clean(c.map.file, 300) ? { title: clean(c.map.title, 80) || 'Download', file: clean(c.map.file, 300) } : null }
  const goal = Math.max(1, Math.min(100000, Number(c.goal) || 100))
  await q('update aoc_settings set content = $1, goal = $2 where id = 1', [JSON.stringify(content), goal])
  refresh(); return { ok: true }
}
export async function setAccepting(on) {
  await q('update aoc_settings set accepting = $1 where id = 1', [on === true]); refresh(); return { accepting: on === true }
}
export async function removeListener(id) { await q('delete from aoc_listeners where id = $1', [Number(id)]); refresh(); return { ok: true } }
