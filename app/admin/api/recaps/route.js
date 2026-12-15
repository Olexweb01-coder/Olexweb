// Admin → Recaps: list the recaps, build one from real records, publish it, and keep the moments that recaps may tell.
// Owner only.
import { NextResponse } from 'next/server'
import { currentUser, sameOrigin, ownerOnly } from '@/lib/admin/auth'
import { q, one } from '@/lib/admin/db'
import { ensureTables, buildRecap } from '@/lib/recaps/build'
import { periodInfo, periodsOf } from '@/lib/recaps/data'
import { keepAlive } from '@/lib/keepAlive'
export const dynamic = 'force-dynamic'
export const maxDuration = 120
const today = () => new Date(Date.now() + 3600e3).toISOString().slice(0, 10)   // Lagos date

async function list() {
  await ensureTables()
  const rows = Object.fromEntries((await q('select key, status, headline, built_at, data -> \'counts\' as counts from recaps')).rows.map((r) => [r.key, r]))
  const now = today(), last = Math.max(2027, Number(now.slice(0, 4)))
  const years = [2026]; for (let y = 2027; y <= last; y++) years.push(y)
  const out = years.map((y) => ({ year: y, periods: periodsOf(y).map((k) => {
    const p = periodInfo(k), r = rows[k]
    const state = p.fixed ? 'live' : r ? r.status : now >= p.readyOn ? 'ready' : now >= p.from ? 'running' : 'upcoming'
    return { key: k, label: p.label, months: p.months || 'July to December 2026', readyOn: p.readyOn, state, built: !!r, builtAt: r?.built_at || null, headline: r?.headline || '', counts: r?.counts || null, fixed: !!p.fixed }
  }) }))
  const moments = (await q('select id, day::text as day, text from recap_moments order by day desc, id desc limit 200')).rows
  return { years: out, moments, today: now }
}

// past Cloudflare's 100-second cut-off for long AI work (lib/keepAlive.js)
export const POST = (request) => keepAlive(() => post(request))
async function post(request) {
  if (!sameOrigin(request)) return NextResponse.json({ error: 'Request refused.' }, { status: 403 })
  const u = await currentUser(); if (!u) return NextResponse.json({ error: 'Sign in again.' }, { status: 401 })
  if (!ownerOnly(u)) return NextResponse.json({ error: 'Only Olaitan can manage recaps.' }, { status: 403 })
  let b; try { b = await request.json() } catch { return NextResponse.json({ error: 'Request refused.' }, { status: 400 }) }
  try {
    if (b.action === 'list') return NextResponse.json(await list())
    if (b.action === 'build') {
      const p = periodInfo(b.key); if (!p || p.fixed) return NextResponse.json({ error: 'That recap can’t be built.' }, { status: 400 })
      if (today() < p.from) return NextResponse.json({ error: `${p.label} hasn’t started yet.` }, { status: 400 })
      const prev = await one('select headline from recaps where key = $1', [b.key]).catch(() => null)
      const headline = String(b.headline ?? prev?.headline ?? '').trim().slice(0, 90)
      const d = await buildRecap(b.key, headline)
      return NextResponse.json({ ok: true, cards: d.cards.length, ...(await list()) })
    }
    if (b.action === 'publish') {
      const p = periodInfo(b.key); if (!p || p.fixed) return NextResponse.json({ error: 'Request refused.' }, { status: 400 })
      const r = await one('update recaps set status = $2, updated_at = now() where key = $1 returning key', [b.key, b.live ? 'live' : 'draft'])
      if (!r) return NextResponse.json({ error: 'Build it first.' }, { status: 400 })
      return NextResponse.json(await list())
    }
    if (b.action === 'moment-add') {
      const day = String(b.day || ''), text = String(b.text || '').replace(/\s+/g, ' ').trim()
      if (!/^\d{4}-\d{2}-\d{2}$/.test(day) || !text) return NextResponse.json({ error: 'Add a date and a few words.' }, { status: 400 })
      if (text.length > 160) return NextResponse.json({ error: 'Keep a moment under 160 characters so it fits on a card.' }, { status: 400 })
      await ensureTables(); await q('insert into recap_moments (day, text) values ($1, $2)', [day, text])
      return NextResponse.json(await list())
    }
    if (b.action === 'moment-delete') { await ensureTables(); await q('delete from recap_moments where id = $1', [Number(b.id) || 0]); return NextResponse.json(await list()) }
    return NextResponse.json({ error: 'Request refused.' }, { status: 400 })
  } catch (e) {
    console.error('recaps', e)
    return NextResponse.json({ error: String(e?.message || '').startsWith('GitHub') ? e.message : 'Something went wrong. Try again.' }, { status: 500 })
  }
}
