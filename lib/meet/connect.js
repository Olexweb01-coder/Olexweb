// "Connect with the creator": after a meeting, each person sees once (per device) a small card saying who built Olexweb
// Meet, with a button that opens WhatsApp to Olaitan's chat with a ready message. Admin → Meetings → Setup changes the
// number, name and message, or turns it off. The host of the meeting doesn't see it.
import 'server-only'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'

const DEFAULTS = { on: true, number: '2347011726321', name: 'Olaitan Adebayo', message: 'Hi Olaitan, I just used Olexweb Meet and I’d like to connect.' }
let ready = false
async function ensure() {
  if (ready) return
  await q(`create table if not exists meet_connect (id int primary key default 1 check (id = 1), on_ boolean not null default true,
    number text not null default '', name text not null default '', message text not null default '', updated_at timestamptz not null default now())`)
  await q('insert into meet_connect (id, number, name, message) values (1, $1, $2, $3) on conflict do nothing', [DEFAULTS.number, DEFAULTS.name, DEFAULTS.message])
  ready = true
}
export async function getConnect() {
  await ensure()
  const r = await one('select on_, number, name, message from meet_connect where id = 1')
  return { on: !!r.on_, number: r.number, name: r.name, message: r.message }
}
// what the after-meeting card needs (public)
export async function connectCard() {
  const c = await getConnect()
  if (!c.on || !c.number) return { on: false }
  return { on: true, name: c.name, link: `https://wa.me/${c.number}?text=${encodeURIComponent(c.message)}` }
}
export async function saveConnect(b) {
  const number = String(b.number || '').replace(/\D/g, '')
  if (b.on && (number.length < 8 || number.length > 15)) throw new Refused('Enter the WhatsApp number with its country code, like +234 701 172 6321.')
  const name = String(b.name || '').trim().slice(0, 60), message = String(b.message || '').trim().slice(0, 300)
  if (b.on && (!name || !message)) throw new Refused('Add a name and a message.')
  await ensure()
  await q('update meet_connect set on_ = $1, number = $2, name = $3, message = $4, updated_at = now() where id = 1', [!!b.on, number, name, message])
  return { ok: true, ...(await getConnect()) }
}
