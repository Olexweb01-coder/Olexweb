// Signing in to the Olexweb Meet Android app with Google, LinkedIn or GitHub. Those providers don't allow sign-in inside
// an app's built-in browser, so the app opens the phone's browser for it and comes back with a one-time code:
// 1. the app makes a random secret, keeps it, and starts sign-in with only its SHA-256 (`app`, see lib/meet/auth.js);
// 2. after the provider says yes, Olexweb keeps "this person, this fingerprint" for 3 minutes under a one-time code and
//    sends the browser to olexwebmeet://signin?c=<code>, which opens the app;
// 3. the app's own browser opens /api/meet/auth/app?c=<code>&v=<secret>: the code works once, within 3 minutes, and only
//    with the secret that matches the fingerprint, so a code seen by anyone else is useless. Then the app is signed in.
// The phone's browser itself isn't signed in by this. Own table (meet_app_handoff), made on first use.
import 'server-only'
import { createHash, randomBytes, timingSafeEqual } from 'node:crypto'
import { q, one } from './db'

export const CHALLENGE_RE = /^[A-Za-z0-9_-]{43}$/
const sha = (s) => createHash('sha256').update(s).digest('hex')
let ready = null
async function ensure() {
  if (!ready) ready = q(`create table if not exists meet_app_handoff (id_hash text primary key, challenge text not null,
    user_id int not null references meet_users (id) on delete cascade, next text not null default '/', expires_at timestamptz not null, used_at timestamptz)`).catch((e) => { ready = null; throw e })
  await ready
}
export async function makeHandoff(userId, challenge, next) {
  if (!CHALLENGE_RE.test(String(challenge || ''))) throw new Error('bad challenge')
  await ensure()
  const code = randomBytes(32).toString('base64url')
  await q("insert into meet_app_handoff (id_hash, challenge, user_id, next, expires_at) values ($1, $2, $3, $4, now() + interval '3 minutes')", [sha(code), challenge, userId, next || '/'])
  q("delete from meet_app_handoff where expires_at < now() - interval '1 day'").catch(() => {})
  return code
}
// the code once, in time, with the right secret: { user_id, next } or null
export async function redeemHandoff(code, verifier) {
  if (typeof code !== 'string' || typeof verifier !== 'string' || code.length > 60 || verifier.length < 32 || verifier.length > 100) return null
  await ensure()
  const row = await one('update meet_app_handoff set used_at = now() where id_hash = $1 and used_at is null and expires_at > now() returning user_id, challenge, next', [sha(code)])
  if (!row) return null
  const a = Buffer.from(createHash('sha256').update(verifier).digest('base64url')), b = Buffer.from(row.challenge)
  return a.length === b.length && timingSafeEqual(a, b) ? { user_id: row.user_id, next: row.next } : null
}
