// One account, one device per meeting. A signed-in person who joins a meeting they're already in on another device is
// asked first: "Switch to this device" (the other device leaves, the person keeps the same place: host role, co-host,
// hand) or "Keep the other device". Coming back on the same device after a drop never asks (it holds the seat's
// "holder" mark). Guests without an account aren't tracked here (entry codes already do one device at a time).
import 'server-only'
import { randomBytes } from 'node:crypto'
import { q, one } from '@/lib/meet/db'

let ready = null
const setup = () => (ready ||= q(`create table if not exists meet_account_seats (code text not null, acct text not null,
  identity text not null, holder text not null, at timestamptz not null default now(), primary key (code, acct))`).catch((e) => { ready = null; throw e }))

export const accountOf = (user, meet) => (meet && meet.id ? 'm' + meet.id : user && user.role === 'owner' && user.id ? 'o' + user.id : null)
export const newHolder = () => randomBytes(9).toString('base64url')

export async function seatOf(code, acct) {
  if (!acct) return null
  await setup()
  return one('select identity, holder from meet_account_seats where code = $1 and acct = $2', [code, acct])
}
export async function keepSeat(code, acct, identity, holder) {
  if (!acct) return
  await setup()
  await q(`insert into meet_account_seats (code, acct, identity, holder) values ($1, $2, $3, $4)
           on conflict (code, acct) do update set identity = excluded.identity, holder = excluded.holder, at = now()`, [code, acct, identity, holder])
}
