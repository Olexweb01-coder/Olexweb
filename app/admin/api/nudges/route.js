// Admin → Meet notifications: the notifications agent's switch, its messages and how each one is doing. Owner only.
import { NextResponse } from 'next/server'
import { currentUser, sameOrigin, ownerOnly } from '@/lib/admin/auth'
import { keepAlive } from '@/lib/keepAlive'
import { q, one } from '@/lib/meet/db'
import { ensure, cfg, sendTo, KINDS } from '@/lib/meet/push'
import { LEARNED, VARS, WHAT, PLAYBOOK, seed, check, writeNew, rate } from '@/lib/meet/nudgeAgent'
import { notifyReady } from '@/lib/assistant/notify'
export const dynamic = 'force-dynamic'
export const maxDuration = 300

const SAMPLE = { first: 'Ada', title: 'Creator Hangout', when: 'in 1 hour', host: 'Tolu', name: 'Tolu', streak: 5, days: 7 }
async function list() {
  await ensure(); await seed()
  const c = await cfg()
  const [people, week, kinds, msgs, recent] = await Promise.all([
    one('select count(distinct user_id)::int as n, count(*)::int as devices from meet_push_subs'),
    one(`select count(*)::int as sent, count(tapped_at)::int as taps, count(returned_at)::int as back from meet_nudge_sends where sent_at > now() - interval '7 days' and dedupe not like 'test:%'`),
    q(`select kind, count(*)::int as sent, count(tapped_at)::int as taps, count(returned_at)::int as back from meet_nudge_sends where sent_at > now() - interval '30 days' and dedupe not like 'test:%' group by kind`),
    q(`select id, kind, title, body, status, share, source, angle, sends, taps, returns, created_at from meet_nudge_msgs order by kind, (status = 'retired'), id desc`),
    q(`select s.kind, s.title, s.body, s.sent_at, s.tapped_at is not null as tapped, s.returned_at is not null as back from meet_nudge_sends s where s.dedupe not like 'test:%' order by s.sent_at desc limit 20`),
  ])
  const byKind = Object.fromEntries(kinds.rows.map((r) => [r.kind, r]))
  return { on: c.on_, auto: c.auto, inspiration: c.inspiration, lastWrite: c.last_write, lastTick: c.last_tick, report: c.report, keys: notifyReady(),
    people: people.n, devices: people.devices, week, playbook: PLAYBOOK,
    kinds: Object.entries(KINDS).map(([id, [name, desc]]) => ({ id, name, desc, learned: LEARNED.includes(id), what: WHAT[id] || '', vars: VARS[id] || [], ...(byKind[id] || { sent: 0, taps: 0, back: 0 }) })),
    messages: msgs.rows.map((m) => ({ ...m, id: Number(m.id), score: Math.round(rate(m) * 1000) / 10 })), recent: recent.rows }
}
async function testSend(b) {
  const owners = (await q("select id from meet_users where role = 'owner' and banned_at is null")).rows
  if (!owners.length) throw new Error('Sign in to Olexweb Meet once with your owner email first.')
  const m = b.id ? await one('select kind, title, body from meet_nudge_msgs where id = $1', [b.id]) : null
  let sent = 0
  for (const o of owners) sent += (await sendTo(o.id, { kind: m ? m.kind : 'updates', title: m ? m.title : 'Test from Olexweb Meet', body: m ? m.body : 'Notifications work on this phone. 🎉', vars: SAMPLE, url: '/', test: true })).sent
  if (!sent) throw new Error('Nothing reached a phone. Turn on notifications in Meet → Settings on your phone (signed in as you), then try again.')
  return { sent }
}

export const POST = (request) => keepAlive(() => post(request))
async function post(request) {
  if (!sameOrigin(request)) return NextResponse.json({ error: 'Request refused.' }, { status: 403 })
  const u = await currentUser(); if (!u) return NextResponse.json({ error: 'Sign in again.' }, { status: 401 })
  if (!ownerOnly(u)) return NextResponse.json({ error: 'Only Olaitan can manage Meet notifications.' }, { status: 403 })
  let b; try { b = await request.json() } catch { return NextResponse.json({ error: 'Request refused.' }, { status: 400 }) }
  const bad = (msg) => NextResponse.json({ error: msg }, { status: 400 })
  try {
    await ensure()
    if (b.action === 'list') return NextResponse.json(await list())
    if (b.action === 'cfg') {
      await q('update meet_nudge_cfg set on_ = coalesce($1, on_), auto = coalesce($2, auto), inspiration = coalesce($3, inspiration) where id = 1',
        [typeof b.on === 'boolean' ? b.on : null, typeof b.auto === 'boolean' ? b.auto : null, typeof b.inspiration === 'string' ? b.inspiration.slice(0, 3000) : null])
      return NextResponse.json(await list())
    }
    if (b.action === 'edit' || b.action === 'add') {
      const kind = b.action === 'add' ? String(b.kind) : (await one('select kind from meet_nudge_msgs where id = $1', [b.id]) || {}).kind
      const title = String(b.title || '').replace(/\s+/g, ' ').trim(), body = String(b.body || '').replace(/\s+/g, ' ').trim()
      const why = check(kind, title, body); if (why) return bad(why)
      if (b.action === 'add') await q("insert into meet_nudge_msgs (kind, title, body, source, angle, share) values ($1, $2, $3, 'admin', 'yours', 10)", [kind, title, body])
      else await q('update meet_nudge_msgs set title = $2, body = $3, updated_at = now() where id = $1', [b.id, title, body])
      return NextResponse.json(await list())
    }
    if (b.action === 'status') {
      if (!['live', 'paused', 'retired'].includes(b.status)) return bad('Unknown status.')
      await q("update meet_nudge_msgs set status = $2, share = case when $2 = 'live' and share = 0 then 10 else share end, updated_at = now() where id = $1", [b.id, b.status])
      return NextResponse.json(await list())
    }
    if (b.action === 'share') { await q('update meet_nudge_msgs set share = $2, grow_sends = 0, updated_at = now() where id = $1', [b.id, Math.min(100, Math.max(10, Math.round(Number(b.share) / 10) * 10 || 10))]); return NextResponse.json(await list()) }
    if (b.action === 'write') { const report = await writeNew({ only: LEARNED.includes(b.kind) ? b.kind : undefined }); return NextResponse.json({ ...(await list()), wrote: report }) }
    if (b.action === 'test') return NextResponse.json(await testSend(b))
    if (b.action === 'run') { await q('update meet_nudge_cfg set last_tick = null where id = 1'); const r = await (await import('@/lib/meet/nudges')).tick(); return NextResponse.json({ ...(await list()), ran: r }) }
    return bad('Unknown action.')
  } catch (e) {
    console.error('nudges failed', e)
    return NextResponse.json({ error: String(e.message || 'Something went wrong. Try again.').slice(0, 200) }, { status: 500 })
  }
}
