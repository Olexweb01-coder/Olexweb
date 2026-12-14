// olexweb.com/library ("My library"): a buyer signs in with Google and sees everything they got (paid or free) on
// /courses and Anatomy of Creation, matched by the email they gave when buying. It uses Meet's Google keys
// (MEET_GOOGLE_CLIENT_ID / SECRET) but makes no Meet account: the sign-in only proves the email (Google must say it's
// verified). The proof lives in a signed, HttpOnly cookie on olexweb.com for 30 days; nothing new is stored in the database.
// Each "Open" goes to the item's own page with its access key, exactly as after paying, so files stay behind the same lock.
import 'server-only'
import { createHash, createHmac, randomBytes, timingSafeEqual } from 'node:crypto'
import { cookies } from 'next/headers'
import { q } from '@/lib/admin/db'
import { mainOrigin } from './meet'

export class LibError extends Error {}
export const LIB_COOKIE = '__Host-olx_lib'
const STATE = '__Host-olx_lib_oauth'
const DAYS = 30
const b64 = (b) => Buffer.from(b).toString('base64url')
const clean = (s, n) => String(s ?? '').replace(/[\u0000-\u001f\u007f<>]/g, '').replace(/\s+/g, ' ').trim().slice(0, n)
const T = () => String(process.env.MEET_OAUTH_TEST_BASE || '').replace(/\/$/, '')        // tests only; never set in production
const at = (real) => (T() ? `${T()}/google${new URL(real).pathname}` : real)
export const libReady = () => !!(process.env.MEET_GOOGLE_CLIENT_ID && process.env.MEET_GOOGLE_CLIENT_SECRET && String(process.env.AUTH_SECRET || '').length >= 32)
export const libCallback = () => `${mainOrigin()}/api/library/google/callback`
const sign = (v, what) => v + '.' + createHmac('sha256', process.env.AUTH_SECRET).update(what + ':' + v).digest('base64url')
function unsign(s, what) {
  const i = String(s || '').lastIndexOf('.'); if (i < 1 || !libReady()) return null
  const v = s.slice(0, i), a = Buffer.from(s.slice(i + 1)), b = Buffer.from(sign(v, what).slice(i + 1))
  if (a.length !== b.length || !timingSafeEqual(a, b)) return null
  try { return JSON.parse(Buffer.from(v, 'base64url').toString()) } catch { return null }
}
const cookieOf = (name, value, maxAge) => ({ name, value, httpOnly: true, secure: true, sameSite: 'lax', path: '/', maxAge })

// step 1: off to Google
export function startLibrary() {
  if (!libReady()) throw new LibError('Google sign-in isn’t set up yet.')
  const state = b64(randomBytes(24)), verifier = b64(randomBytes(48))
  const p = new URLSearchParams({ client_id: process.env.MEET_GOOGLE_CLIENT_ID, redirect_uri: libCallback(), response_type: 'code', scope: 'openid email profile', state, prompt: 'select_account',
    code_challenge: b64(createHash('sha256').update(verifier).digest()), code_challenge_method: 'S256' })
  return { url: at('https://accounts.google.com/o/oauth2/v2/auth') + '?' + p, cookie: cookieOf(STATE, sign(b64(JSON.stringify({ state, verifier, t: Date.now() })), 'lib-oauth'), 600) }
}
async function getJson(url, init) {
  let r
  try { r = await fetch(url, { ...init, cache: 'no-store', signal: AbortSignal.timeout(15000) }) } catch { throw new LibError('Google didn’t answer. Try again.') }
  const j = await r.json().catch(() => null)
  if (!r.ok || !j) throw new LibError('Google refused the sign-in. Try again.')
  return j
}
// step 2: back from Google. Checks the state, gets the email, and returns the library cookie.
export async function finishLibrary(query, stateCookie) {
  if (!libReady()) throw new LibError('Google sign-in isn’t set up yet.')
  const st = unsign(stateCookie, 'lib-oauth')
  if (!st || Date.now() - st.t > 600_000) throw new LibError('The sign-in took too long or was started elsewhere. Try again.')
  if (query.get('error')) throw new LibError('Sign-in was cancelled.')
  const sa = Buffer.from(String(query.get('state') || '')), sb = Buffer.from(String(st.state))
  if (sa.length !== sb.length || !timingSafeEqual(sa, sb)) throw new LibError('That sign-in didn’t match. Try again.')
  const code = query.get('code'); if (!code) throw new LibError('Sign-in was cancelled.')
  const form = new URLSearchParams({ client_id: process.env.MEET_GOOGLE_CLIENT_ID, client_secret: process.env.MEET_GOOGLE_CLIENT_SECRET, code, redirect_uri: libCallback(), grant_type: 'authorization_code', code_verifier: st.verifier })
  const tok = await getJson(at('https://oauth2.googleapis.com/token'), { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' }, body: form })
  if (!tok.access_token) throw new LibError('Google refused the sign-in. Try again.')
  const u = await getJson(at('https://openidconnect.googleapis.com/v1/userinfo'), { headers: { Authorization: 'Bearer ' + tok.access_token, Accept: 'application/json' } })
  const email = clean(u.email, 200).toLowerCase()
  if (!email || u.email_verified !== true) throw new LibError('Google didn’t confirm that email address. Try another Google account.')
  const v = b64(JSON.stringify({ e: email, n: clean(u.name, 80), x: Date.now() + DAYS * 86400_000 }))
  return cookieOf(LIB_COOKIE, sign(v, 'lib-sess'), DAYS * 86400)
}
export const clearState = () => cookieOf(STATE, '', 0)
export const clearLibrary = () => cookieOf(LIB_COOKIE, '', 0)
export const stateName = STATE

// who's signed in to the library (null if nobody, or the cookie is old or forged)
export function libraryUser() {
  const s = unsign(cookies().get(LIB_COOKIE)?.value, 'lib-sess')
  return s && s.e && s.x > Date.now() ? { email: s.e, name: s.n || '' } : null
}
// everything this email got. Each table is read on its own so one missing table never hides the rest.
export async function itemsFor(email) {
  const em = String(email || '').toLowerCase(), out = []
  try {
    const r = await q(`select o.token, o.amount, o.paid_at, i.slug, i.title, i.kind, i.cover, i.status from shop_orders o join shop_items i on i.id = o.item_id
      where lower(o.email) = $1 and o.status = 'paid' order by o.paid_at desc nulls last`, [em])
    const seen = new Set()
    for (const o of r.rows) {
      if (seen.has(o.slug)) continue; seen.add(o.slug)                              // bought twice: one card
      out.push({ key: 'shop:' + o.slug, title: o.title, kind: o.kind, cover: o.cover || null, free: o.amount === 0, at: o.paid_at, open: o.status === 'live' ? `/courses/${o.slug}?k=${encodeURIComponent(o.token)}` : null })
    }
  } catch (e) { if (!/does not exist/.test(e.message)) console.error('library shop', e.message) }
  try {
    const r = await q(`select token, paid_at from aoc_buyers where lower(email) = $1 and status = 'paid' order by paid_at desc nulls last limit 1`, [em])
    if (r.rows[0]) out.unshift({ key: 'aoc', title: 'Anatomy of Creation', kind: 'audio', cover: '/aoc/card-paid-900.webp', free: false, at: r.rows[0].paid_at, open: `/aoc?k=${encodeURIComponent(r.rows[0].token)}` })
  } catch (e) { if (!/does not exist/.test(e.message)) console.error('library aoc', e.message) }
  return out
}
