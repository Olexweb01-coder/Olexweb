// Courses & resources (olexweb.com/courses): things Olaitan sells or gives away (audio courses, PDFs, videos, links), each
// with its own sales page at /courses/<slug>. Paid ones go through Paystack (naira; the same account and webhook as Meet,
// references start shp_). After paying (or claiming a free one) the person gets an access key kept on their phone; the
// files, the link and the WhatsApp group only ever reach someone with a key. Files sit in private storage (lib/site/r2.js).
// Anatomy of Creation keeps its own page (/aoc, lib/site/aoc.js) and is only listed here.
import 'server-only'
import { createHash, randomBytes } from 'node:crypto'
import { q, one } from '@/lib/admin/db'
import { revalidatePath } from 'next/cache'

export class ShopError extends Error {}
const clean = (s, n) => String(s ?? '').replace(/<[^>]*>/g, '').replace(/[\u0000-\u001F\u007F<>]/g, '').replace(/\s+/g, ' ').trim().slice(0, n)
const para = (s, n) => String(s ?? '').replace(/<[^>]*>/g, '').replace(/[\u0000-\u0009\u000B-\u001F\u007F<>]/g, '').replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim().slice(0, n)
const lines = (v, n, each) => (Array.isArray(v) ? v : String(v || '').split('\n')).map((x) => clean(x, each)).filter(Boolean).slice(0, n)
const naira = (n) => '₦' + Number(n || 0).toLocaleString('en-NG')
const refresh = (slug) => { try { revalidatePath('/courses'); if (slug) revalidatePath('/courses/' + slug) } catch {} }
export const KINDS = { audio: 'Audio course', pdf: 'PDF guide', video: 'Video', link: 'Resource', bundle: 'Bundle' }
const URL_OK = /^https:\/\/[^\s"'<>]{4,500}$/
const FILE_OK = /^(r2:shop\/[a-z0-9\-/]+\.[a-z0-9]{2,4}|https:\/\/[^\s"'<>]{4,500})$/

// ---------- one-time database additions (also in db/schema.sql) ----------
let ready = false
export async function ensure() {
  if (ready) return
  await q(`create table if not exists shop_items (id serial primary key, slug text not null unique, kind text not null default 'audio', title text not null, tagline text not null default '',
    price_ngn int not null default 0, price_label text not null default '', status text not null default 'draft', cover text, page jsonb not null default '{}', files jsonb not null default '[]',
    link text, whatsapp text, notes text not null default '', sort int not null default 0, created_at timestamptz not null default now(), updated_at timestamptz not null default now())`)
  await q(`create table if not exists shop_coupons (id serial primary key, code text not null unique, item_id int references shop_items(id) on delete cascade, percent int not null,
    max_uses int, used int not null default 0, expires_at timestamptz, active boolean not null default true, created_at timestamptz not null default now())`)
  await q(`create table if not exists shop_orders (id serial primary key, reference text not null unique, item_id int not null references shop_items(id) on delete cascade, token text not null unique,
    name text not null, email text not null, amount int not null, coupon text, status text not null default 'pending', ip_hash text, created_at timestamptz not null default now(), paid_at timestamptz)`)
  await q('create index if not exists shop_orders_item on shop_orders (item_id, status)')
  await q('alter table shop_items add column if not exists views int not null default 0')
  await q('create table if not exists shop_daily (item_id int not null references shop_items(id) on delete cascade, day date not null, views int not null default 0, primary key (item_id, day))')
  ready = true
}

// ---------- what visitors see ----------
const priceText = (it) => (it.price_ngn > 0 ? (it.price_label || naira(it.price_ngn)) : 'Free')
const card = (it) => ({ slug: it.slug, kind: it.kind, kindLabel: KINDS[it.kind] || 'Resource', title: it.title, tagline: it.tagline, cover: it.cover || null, price: priceText(it), href: '/courses/' + it.slug })
export async function listLive() {
  let items = [], aoc = null
  try { await ensure(); items = (await q("select * from shop_items where status = 'live' order by sort, created_at desc")).rows } catch (e) { console.error('shop list', e.message) }
  try {                                                                           // Anatomy of Creation, from its own page
    const { publicCourse } = await import('./aoc'), d = await publicCourse()
    if (d.stage !== 'closed') aoc = { slug: 'aoc', kind: 'audio', kindLabel: 'Audio course', title: d.content.title, tagline: `${d.content.tagline} ${d.content.taglineBold}`, cover: d.sell ? '/aoc/card-paid-900.webp' : '/aoc/card-900.webp', price: d.sell ? d.sell.label : 'Free', href: '/aoc' }
  } catch {}
  return [...(aoc ? [aoc] : []), ...items.map(card)]
}
export async function publicItem(slug) {                 // the sales page: never the files, the link or the WhatsApp group
  await ensure()
  const it = await one("select * from shop_items where slug = $1 and status = 'live'", [String(slug || '').slice(0, 80)])
  if (!it) return null
  const files = (it.files || []).map((f) => ({ title: f.title, type: fileType(f.file) }))
  return { ...card(it), id: it.id, priceNgn: it.price_ngn, page: it.page || {}, files, hasLink: !!it.link, hasGroup: !!it.whatsapp, coupons: !!(await one('select 1 from shop_coupons where active and (item_id is null or item_id = $1) limit 1', [it.id])) }
}
const fileType = (f) => { const e = (String(f).split('?')[0].match(/\.([a-z0-9]{2,4})$/i) || [])[1]; return /^(m4a|mp3|wav|aac|ogg|opus)$/i.test(e || '') ? 'audio' : /^pdf$/i.test(e || '') ? 'pdf' : /^mp4$/i.test(e || '') ? 'video' : 'file' }

// ---------- coupons ----------
async function couponFor(item, code) {
  const c = String(code || '').trim().toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 30); if (!c) return null
  const k = await one('select * from shop_coupons where code = $1 and active and (item_id is null or item_id = $2)', [c, item.id])
  if (!k || (k.expires_at && k.expires_at < new Date()) || (k.max_uses != null && k.used >= k.max_uses)) throw new ShopError('That code isn’t valid for this.')
  return k
}
const afterCoupon = (ngn, k) => (k ? Math.max(0, Math.round((ngn * (100 - k.percent)) / 100)) : ngn)
export async function checkCoupon({ slug, code }) {
  await ensure(); const it = await one("select * from shop_items where slug = $1 and status = 'live'", [String(slug || '')]); if (!it) throw new ShopError('This isn’t available any more.')
  const k = await couponFor(it, code); if (!k) throw new ShopError('Enter a code.')
  const n = afterCoupon(it.price_ngn, k)
  return { percent: k.percent, ngn: n, text: n === 0 ? 'Free with this code' : `${naira(n)} with this code (${k.percent}% off)` }
}

// ---------- getting it ----------
const EMAIL = /^[^\s@<>()",;:]{1,64}@[a-z0-9-]+(\.[a-z0-9-]+)+$/i
const ipHashOf = (ip) => createHash('sha256').update('shop:' + ip + ':' + (process.env.AUTH_SECRET || '')).digest('hex')
export async function buy({ slug, name, email, coupon }, ip) {
  await ensure()
  const it = await one("select * from shop_items where slug = $1 and status = 'live'", [String(slug || '').slice(0, 80)])
  if (!it) throw new ShopError('This isn’t available any more.')
  const nm = clean(name, 60), em = String(email || '').trim().toLowerCase().slice(0, 120)
  if (nm.length < 2) throw new ShopError('Please enter your name.')
  if (!EMAIL.test(em)) throw new ShopError('Please enter a real email.')
  const ipHash = ipHashOf(ip)
  const r = await one("select count(*)::int h from shop_orders where ip_hash = $1 and created_at > now() - interval '1 hour'", [ipHash])
  if (r && r.h >= 20) throw new ShopError('Too many tries from this connection. Try again in an hour.')
  const k = await couponFor(it, coupon), amount = afterCoupon(it.price_ngn, k)
  const reference = 'shp_' + randomBytes(9).toString('hex'), token = randomBytes(18).toString('base64url')
  if (amount === 0) {                                                             // free, or free with a code: no Paystack
    await q("insert into shop_orders (reference, item_id, token, name, email, amount, coupon, status, ip_hash, paid_at) values ($1, $2, $3, $4, $5, 0, $6, 'paid', $7, now())", [reference, it.id, token, nm, em, k ? k.code : null, ipHash])
    if (k) await q('update shop_coupons set used = used + 1 where id = $1', [k.id])
    return { token, reference }
  }
  const { ps, paystackReady } = await import('@/lib/meet/plans')
  if (!paystackReady()) throw new ShopError('Payments aren’t set up yet. Message Olaitan.')
  await q('insert into shop_orders (reference, item_id, token, name, email, amount, coupon, ip_hash) values ($1, $2, $3, $4, $5, $6, $7, $8)', [reference, it.id, token, nm, em, amount, k ? k.code : null, ipHash])
  const { mainOrigin } = await import('./meet')
  const d = await ps('/transaction/initialize', { email: em, amount: amount * 100, currency: 'NGN', reference, callback_url: `${mainOrigin()}/api/shop/paid?reference=${reference}`, metadata: { kind: 'shop', item: it.slug, name: nm } })
  return { url: d.authorization_url }
}
// checks the payment with Paystack itself (never trusts the browser) and gives access exactly once
export async function confirmOrder(reference) {
  await ensure()
  const o = await one('select o.*, i.slug, i.title from shop_orders o join shop_items i on i.id = o.item_id where o.reference = $1', [String(reference || '').slice(0, 40)])
  if (!o) return { ok: false }
  if (o.status !== 'paid') {
    const { ps } = await import('@/lib/meet/plans')
    const d = await ps('/transaction/verify/' + encodeURIComponent(o.reference)).catch(() => null)
    if (!d || d.status !== 'success' || Number(d.amount) !== o.amount * 100 || d.currency !== 'NGN' || d.reference !== o.reference) return { ok: false, slug: o.slug }
    const won = await one("update shop_orders set status = 'paid', paid_at = now() where id = $1 and status <> 'paid' returning id", [o.id])
    if (won) {
      if (o.coupon) await q('update shop_coupons set used = used + 1 where code = $1', [o.coupon])
      const { notify } = await import('@/lib/assistant/notify')
      await notify('sales', `${o.name} bought “${o.title}” (${naira(o.amount)}).`, '/admin/shop').catch(() => {})
    }
  }
  return { ok: true, token: o.token, slug: o.slug }
}
// on a new phone: the email they used + the reference (Paystack receipt, or shown after a free claim)
export async function restore({ slug, email, reference }) {
  await ensure()
  const em = String(email || '').trim().toLowerCase().slice(0, 120), ref = 'shp_' + String(reference || '').toLowerCase().replace(/^shp_/, '').replace(/[^a-f0-9]/g, '').slice(0, 18)
  if (!EMAIL.test(em) || ref.length !== 22) throw new ShopError('Enter the email you used and your reference (it starts with shp_).')
  const o = await one('select o.reference from shop_orders o join shop_items i on i.id = o.item_id where o.reference = $1 and lower(o.email) = $2 and i.slug = $3', [ref, em, String(slug || '')])
  if (!o) throw new ShopError('Nothing matches that email and reference. Check both and try again.')
  const r = await confirmOrder(o.reference)
  if (!r.ok) throw new ShopError('That payment hasn’t gone through yet. If you were charged, wait a minute and try again.')
  return { token: r.token }
}
// what someone with a key gets: signed file links (a few hours), the link, the WhatsApp group
export async function access({ slug, token }) {
  await ensure()
  const o = await one("select o.name, o.reference, i.* from shop_orders o join shop_items i on i.id = o.item_id where o.token = $1 and o.status = 'paid' and i.slug = $2", [String(token || '').slice(0, 64), String(slug || '')])
  if (!o) throw new ShopError('Your access wasn’t found. Get it again, or use “Already have it?”.')
  const { signedLink } = await import('./r2'), out = []
  for (const f of o.files || []) {
    if (!String(f.file).startsWith('r2:')) { out.push({ title: f.title, type: fileType(f.file), play: f.file, download: f.file }); continue }
    const key = f.file.slice(3), ext = (key.match(/\.[a-z0-9]+$/) || [''])[0], name = clean(f.title, 80).replace(/[^\w\- ]+/g, '') + ext
    out.push({ title: f.title, type: fileType(key), play: await signedLink(key), download: await signedLink(key, { downloadAs: name }) })
  }
  return { name: o.name, reference: o.reference, files: out, link: o.link || null, whatsapp: o.whatsapp || null }
}

// a visit to an item's page (for its numbers in the admin)
export async function countView(slug) {
  await ensure()
  const r = await one("update shop_items set views = views + 1 where slug = $1 and status = 'live' returning id", [String(slug || '').slice(0, 80)]); if (!r) return { ok: true }
  await q("insert into shop_daily (item_id, day, views) values ($1, (now() at time zone 'Africa/Lagos')::date, 1) on conflict (item_id, day) do update set views = shop_daily.views + 1", [r.id])
  return { ok: true }
}

// ---------- the admin ----------
export async function adminData() {
  await ensure()
  const days = (await q("select item_id, to_char(day, 'YYYY-MM-DD') as day, views from shop_daily where day > (now() at time zone 'Africa/Lagos')::date - 30 order by day")).rows
  let aoc = null
  try {                                                                           // Anatomy of Creation's card on the list
    const a = await one(`select s.sell, s.price_label, s.accepting, (select count(*)::int from aoc_listeners) as people,
      (select count(*)::int from aoc_buyers where status = 'paid') as paid, (select coalesce(sum(amount), 0)::int from aoc_buyers where status = 'paid') as money from aoc_settings s where id = 1`)
    if (a) aoc = { sell: a.sell, label: a.price_label, accepting: a.accepting, people: a.people, paid: a.paid, money: a.money }
  } catch {}
  const items = (await q('select * from shop_items order by sort, created_at desc')).rows
  const orders = (await q('select o.id, o.reference, o.item_id, o.name, o.email, o.amount, o.coupon, o.status, o.created_at, o.paid_at from shop_orders o order by o.created_at desc limit 2000')).rows
  const coupons = (await q('select * from shop_coupons order by created_at desc')).rows
  const { r2Ready } = await import('./r2'), { paystackReady } = await import('@/lib/meet/plans')
  const iso = (d) => (d ? new Date(d).toISOString() : null)
  return { aoc, days, items: items.map((i) => ({ ...i, created_at: iso(i.created_at), updated_at: iso(i.updated_at) })), orders: orders.map((o) => ({ ...o, created_at: iso(o.created_at), paid_at: iso(o.paid_at) })),
    coupons: coupons.map((c) => ({ ...c, expires_at: iso(c.expires_at), created_at: iso(c.created_at) })), r2: r2Ready(), paystack: paystackReady(), kinds: KINDS }
}
export async function saveItem(b) {
  await ensure()
  const title = clean(b.title, 120); if (title.length < 2) throw new ShopError('Give it a title.')
  const slug = clean(b.slug || title, 60).toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60)
  if (slug.length < 2 || slug === 'aoc') throw new ShopError('Choose a different link name.')
  const ngn = Math.round(Number(b.price_ngn) || 0); if (ngn < 0 || ngn > 5000000 || (ngn > 0 && ngn < 100)) throw new ShopError('The price is in naira: 0 for free, or 100 and up.')
  const p = b.page || {}
  const page = { about: para(p.about, 3000), gets: lines(p.gets, 10, 160), forWho: lines(p.forWho, 10, 120), faq: (Array.isArray(p.faq) ? p.faq : []).map((x) => ({ q: clean(x && x.q, 160), a: para(x && x.a, 600) })).filter((x) => x.q && x.a).slice(0, 8), button: clean(p.button, 40) }
  const files = (Array.isArray(b.files) ? b.files : []).map((f) => ({ title: clean(f && f.title, 100), file: clean(f && f.file, 520) })).filter((f) => f.title && f.file).slice(0, 40)
  const bad = files.find((f) => !FILE_OK.test(f.file)); if (bad) throw new ShopError(`“${bad.title}”: upload the file, or use a full https:// address.`)
  const link = clean(b.link, 500) || null, wa = clean(b.whatsapp, 500) || null
  if (link && !URL_OK.test(link)) throw new ShopError('The link must start with https://')
  if (wa && !/^https:\/\/(chat\.whatsapp\.com|wa\.me|whatsapp\.com)\/\S+$/.test(wa)) throw new ShopError('The WhatsApp link should look like https://chat.whatsapp.com/…')
  const cover = b.cover && /^\/media\/img\/[a-f0-9]{24}(-full)?\.webp$/.test(b.cover) ? b.cover : null
  const status = b.status === 'live' ? 'live' : 'draft'
  if (status === 'live' && !files.length && !link && !wa) throw new ShopError('Add what people get (a file, a link or a WhatsApp group) before putting it live.')
  if (status === 'live' && ngn > 0 && files.some((f) => !f.file.startsWith('r2:'))) throw new ShopError('Paid files must be uploaded here (private storage), not linked from elsewhere.')
  const vals = [slug, KINDS[b.kind] ? b.kind : 'audio', title, clean(b.tagline, 200), ngn, clean(b.price_label, 20), status, cover, JSON.stringify(page), JSON.stringify(files), link, wa, para(b.notes, 4000)]
  let row
  try {
    if (b.id) row = await one('update shop_items set slug = $1, kind = $2, title = $3, tagline = $4, price_ngn = $5, price_label = $6, status = $7, cover = $8, page = $9, files = $10, link = $11, whatsapp = $12, notes = $13, updated_at = now() where id = $14 returning id, slug', [...vals, Number(b.id)])
    else row = await one('insert into shop_items (slug, kind, title, tagline, price_ngn, price_label, status, cover, page, files, link, whatsapp, notes) values ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13) returning id, slug', vals)
  } catch (e) { if (e.code === '23505') throw new ShopError('Another item already uses that link name.'); throw e }
  if (!row) throw new ShopError('That item no longer exists.')
  refresh(row.slug); if (b.oldSlug && b.oldSlug !== row.slug) refresh(b.oldSlug)
  return { id: row.id, slug: row.slug }
}
export async function deleteItem(id) {
  await ensure()
  const paid = await one("select count(*)::int n from shop_orders where item_id = $1 and status = 'paid' and amount > 0", [Number(id)])
  if (paid && paid.n) throw new ShopError('People have paid for this, so it can’t be deleted (they’d lose access). Set it to Draft to hide it instead.')
  const r = await one('delete from shop_items where id = $1 returning slug', [Number(id)]); if (r) refresh(r.slug); return { ok: true }
}
const TYPES = { m4a: 'audio/mp4', mp3: 'audio/mpeg', wav: 'audio/wav', aac: 'audio/aac', ogg: 'audio/ogg', opus: 'audio/ogg', pdf: 'application/pdf', mp4: 'video/mp4', zip: 'application/zip', epub: 'application/epub+zip' }
export async function uploadLink({ name }) {
  const r2 = await import('./r2'); if (!r2.r2Ready()) throw new ShopError('Private storage isn’t connected yet. Add the 4 R2 settings in Vercel and redeploy.')
  const e = (String(name || '').toLowerCase().match(/\.([a-z0-9]{2,4})$/) || [])[1]
  if (!e || !TYPES[e]) throw new ShopError('Choose an audio file (m4a, mp3, wav), a PDF, an mp4 or a zip.')
  const base = String(name).toLowerCase().replace(/\.[a-z0-9]+$/, '').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60) || 'file'
  const key = `shop/${base}-${randomBytes(3).toString('hex')}.${e}`
  return { key, file: 'r2:' + key, type: TYPES[e], url: await r2.signedLink(key, { method: 'PUT', seconds: 3600, type: TYPES[e] }) }
}
export async function uploadDone({ key }) {
  const r2 = await import('./r2'), k = String(key || '')
  if (!/^shop\//.test(k) || !r2.KEY_OK.test(k)) throw new ShopError('Request refused.')
  if (!(await r2.exists(k))) throw new ShopError('The upload didn’t arrive in private storage. Try again.')
  return { file: 'r2:' + k }
}
export async function saveCoupon(b) {
  await ensure()
  const code = String(b.code || '').trim().toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 30), pct = Math.round(Number(b.percent))
  if (code.length < 3) throw new ShopError('The code needs at least 3 letters or numbers.')
  if (!(pct >= 1 && pct <= 100)) throw new ShopError('The discount is a percent from 1 to 100.')
  const max = b.max_uses === '' || b.max_uses == null ? null : Math.max(1, Math.round(Number(b.max_uses)) || 1)
  const exp = b.expires ? new Date(b.expires + 'T23:59:59+01:00') : null; if (exp && isNaN(exp)) throw new ShopError('Check the end date.')
  try { await q('insert into shop_coupons (code, item_id, percent, max_uses, expires_at) values ($1, $2, $3, $4, $5)', [code, b.item_id ? Number(b.item_id) : null, pct, max, exp]) }
  catch (e) { if (e.code === '23505') throw new ShopError('That code already exists.'); throw e }
  refresh(); return { ok: true }
}
export async function setCoupon(id, active) { await ensure(); await q('update shop_coupons set active = $2 where id = $1', [Number(id), active === true]); refresh(); return { ok: true } }
export async function deleteCoupon(id) { await ensure(); await q('delete from shop_coupons where id = $1', [Number(id)]); refresh(); return { ok: true } }

// ---------- AI: the sales page, written from what Olaitan says about it ----------
const SYSTEM = `You write the sales page for a course or resource sold by Olaitan Adebayo (Olexweb), a creative ideator, builder and web developer.
Write so a stranger who just landed on the page understands quickly what it is, what they get, who it is for, and wants to buy it now.
Rules, all strict:
- Use ONLY the facts given (title, kind, price, what is inside, the owner's notes). Never invent results, numbers, durations, timelines, student counts, testimonials, reviews, awards, guarantees, refunds or bonuses.
- Never invent stories or personal anecdotes. No fake urgency or scarcity ("only today", "few left") unless the notes say so.
- Plain, warm, confident English for a global audience. Short sentences. No hype words like "revolutionary", "game-changer", "unlock", "skyrocket". No emojis.
- Never say anything is sent by email. Access opens on the page right after paying.
- "gets": concrete things the buyer walks away with, each starting with a verb or a noun, max 14 words each.
- "forWho": short descriptions of people it suits, max 8 words each.
- "faq": real questions a careful buyer asks (what format, how to access, on phone, how long they keep it), answered only from the facts.`
const SCHEMA = { type: 'object', required: ['tagline', 'about', 'gets', 'forWho', 'faq', 'button'], properties: {
  tagline: { type: 'string', description: 'one line under the title, max 14 words' },
  about: { type: 'string', description: '2 or 3 short paragraphs separated by a blank line' },
  gets: { type: 'array', items: { type: 'string' }, minItems: 3, maxItems: 7 },
  forWho: { type: 'array', items: { type: 'string' }, minItems: 3, maxItems: 8 },
  faq: { type: 'array', items: { type: 'object', required: ['q', 'a'], properties: { q: { type: 'string' }, a: { type: 'string' } } }, minItems: 2, maxItems: 5 },
  button: { type: 'string', description: 'the buy button, max 4 words, e.g. "Get the course"' } } }
const BANNED = /\b(testimonial|students? (have|already)|thousands|guarantee|money[- ]back|refund|emailed|by email|in your inbox|limited time|only today|game[- ]changer|revolutionary|skyrocket)\b/i
export async function aiWrite(b) {
  const title = clean(b.title, 120); if (title.length < 2) throw new ShopError('Give it a title first.')
  const notes = para(b.notes, 4000); if (notes.length < 20) throw new ShopError('Write a few lines in “What it is, in your words” first. The AI only uses what you tell it.')
  const files = (Array.isArray(b.files) ? b.files : []).map((f) => clean(f && f.title, 100)).filter(Boolean)
  const ngn = Math.round(Number(b.price_ngn) || 0)
  const prompt = `Title: ${title}\nKind: ${KINDS[b.kind] || 'Resource'}\nPrice: ${ngn > 0 ? (clean(b.price_label, 20) || naira(ngn)) + ` (charged as ${naira(ngn)})` : 'Free'}\n` +
    `What is inside: ${files.length ? files.join('; ') : 'not listed'}${b.link ? '; a private link' : ''}${b.whatsapp ? '; access to a private WhatsApp group' : ''}\n\nThe owner's notes:\n${notes}`
  const { askJSON } = await import('@/lib/assistant/llm')
  let out = null
  for (let i = 0; i < 2 && !out; i++) {
    const j = await askJSON({ kind: 'write', temperature: 0.6, system: SYSTEM, schema: SCHEMA, prompt: i ? prompt + '\n\nYour last answer broke a rule (an invented claim, a banned word or email). Write it again within the rules.' : prompt }).catch((e) => { throw new ShopError(e.message || 'The AI didn’t answer. Try again.') })
    const page = { about: para(j.about, 3000), gets: lines(j.gets, 7, 160), forWho: lines(j.forWho, 8, 120), faq: (Array.isArray(j.faq) ? j.faq : []).map((x) => ({ q: clean(x && x.q, 160), a: para(x && x.a, 600) })).filter((x) => x.q && x.a).slice(0, 5), button: clean(j.button, 40) }
    const text = [j.tagline, page.about, ...page.gets, ...page.forWho, ...page.faq.flatMap((x) => [x.q, x.a])].join('\n')
    if (page.about && page.gets.length >= 3 && !BANNED.test(text)) out = { tagline: clean(j.tagline, 200), page }
  }
  if (!out) throw new ShopError('The AI’s draft broke the rules twice. Try again, or add more detail to your notes.')
  return out
}
