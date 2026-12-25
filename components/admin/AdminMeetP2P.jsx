'use client'
// Admin → Meetings → Usage: peer-to-peer calls. Shows whether the free meeting point on Cloudflare is set up and
// answering, today's use of Cloudflare's free daily budget, where a new meeting would go and why, the test group, and
// (stage 1) the switch: Off = every meeting uses LiveKit; Test group = meetings STARTED by someone in the test group run
// peer to peer (up to 5,000 people) while the guard allows. The guard itself: lib/meet/p2p.js.
import { useEffect, useState } from 'react'
import { toast } from './ui'

const num = (n) => String(Math.round(n)).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
const lagosTime = (iso) => { const d = new Date(new Date(iso).getTime() + 3600e3); return `${d.getUTCHours() % 12 || 12}${d.getUTCHours() < 12 ? ' AM' : ' PM'} Lagos` }
const WHY = {
  'not-set-up': 'the meeting point isn’t set up yet (MEET_SIGNAL_URL and MEET_SIGNAL_SECRET on the server)',
  'not-answering': 'Cloudflare’s meeting point isn’t answering right now, so Meet’s own second meeting point introduces people',
  'not-answering-only': 'every call does; Cloudflare’s meeting point isn’t answering right now, so new people may wait until it does',
  'free-budget': 'today’s free Cloudflare budget is over 80% used, so Meet’s own second meeting point introduces people',
  ok: 'the meeting point is answering and the free budget has room',
}

export default function AdminMeetP2P() {
  const [d, setD] = useState(null), [err, setErr] = useState(''), [list, setList] = useState(''), [busy, setBusy] = useState(false)
  const call = (body) => fetch('/admin/api/meetings', { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
  const load = async () => {
    const r = await call({ action: 'p2p' }).catch(() => null), j = r ? await r.json().catch(() => null) : null
    if (!r || !r.ok || !j) { setErr((j && j.error) || 'Couldn’t load.'); return }
    setErr(''); setD(j); setList((j.testers || []).join('\n'))
  }
  useEffect(() => { load() }, [])
  async function setEngine(engine) {
    setBusy(true)
    const r = await call({ action: 'p2p-engine', engine }).catch(() => null), j = r ? await r.json().catch(() => ({})) : {}
    setBusy(false)
    if (!r || !r.ok) { toast(j.error || 'That didn’t save.'); return }
    toast(engine === 'off' ? 'Peer to peer is off. New meetings use LiveKit.' : engine === 'everyone' ? 'Peer to peer is on for everyone. New meetings of every size use it.' : 'Peer to peer is on for the test group.'); load()
  }
  async function saveDay(day) {
    setBusy(true)
    const r = await call({ action: 'p2p-billday', day: String(day || '').trim() }).catch(() => null), j = r ? await r.json().catch(() => ({})) : {}
    setBusy(false)
    if (!r || !r.ok) { toast(j.error || 'That didn’t save.'); return }
    toast('Billing day saved.'); load()
  }
  async function save() {
    setBusy(true)
    const r = await call({ action: 'p2p-testers', testers: list }).catch(() => null), j = r ? await r.json().catch(() => ({})) : {}
    setBusy(false)
    if (!r || !r.ok) { toast(j.error || 'That didn’t save.'); return }
    toast('Test group saved.'); load()
  }
  const b = d && d.budget, lvl = !b ? 'ok' : b.pct >= 80 ? 'stop' : b.pct >= 50 ? 'warn' : 'ok'
  return (<section className={'mg-box p2'} id="p2p">
    <h2>Peer-to-peer calls <span className="p2-tag">{d && d.engine === 'everyone' ? 'On for everyone' : 'Test group'}, up to 5,000 people</span></h2>
    <p className="p2-dim">Calls run between people’s own devices, encrypted on the devices, with a free meeting point on Cloudflare introducing them. In bigger calls, devices with good networks pass voices on to the others. {d && d.engine === 'testers' ? <>Only meetings <b>started by someone in the test group</b> use it.</> : null}</p>
    {err ? <p className="p2-dim">{err}</p> : !d ? <p className="p2-dim">Loading…</p> : <>
      <p className="p2-line"><span className={'p2-dot ' + (d.answering ? 'p2-ok' : d.configured ? 'p2-down' : '')} />Meeting point: <b>{d.answering ? 'Working' : d.configured ? 'Not answering' : 'Not set up yet'}</b>{d.version ? <span className="p2-dim"> · version {d.version}</span> : null}</p>
      <div className={'p2-stat p2-' + lvl}>
        <span>Cloudflare free budget today</span>
        <b>{b.pct}% <small>used</small></b>
        <div className="p2-bar" role="meter" aria-valuemin={0} aria-valuemax={100} aria-valuenow={b.pct} aria-label="Free budget used today"><i style={{ width: Math.min(100, b.pct) + '%' }} /><em style={{ left: d.guard * 100 + '%' }} /></div>
        <small>{num(b.joins)} joins today · about {num(b.joinsLeft)} more before the 80% line, where new meetings use Meet’s own second meeting point. Resets {lagosTime(b.resetsAt)}. {b.real ? 'Uses Cloudflare’s own count.' : 'Estimated (Cloudflare’s own count shows once its optional read-only token is added).'} Free plan: it never bills, it only refuses.</small>
      </div>
      {d.relay ? (() => { const r = d.relay, gb = (x) => (x < 1e10 ? (x / 1e9).toFixed(2) : num(x / 1e9)), rl = r.pct >= 100 ? 'stop' : r.pct >= 70 ? 'warn' : 'ok'
        const day = (iso) => new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' })
        const per = r.period || {}, how = per.from === 'cloudflare' ? 'your Cloudflare billing month (read from Cloudflare)' : per.from === 'admin' ? 'your Cloudflare billing month (the day set below)' : 'your Cloudflare billing month (from the day Realtime was turned on; Cloudflare shows the date once there is usage)'
        return <div className={'p2-stat p2-' + rl}>
          <span>Relay (for networks that block direct links)</span>
          {r.configured ? <><b>{gb(r.bytes)} GB <small>of {gb(r.stop)} GB</small></b>
            <div className="p2-bar" role="meter" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.min(100, r.pct)} aria-label="Relay used this billing month"><i style={{ width: Math.min(100, r.pct) + '%' }} /></div>
            <small>{per.start ? <>Counting {day(per.start)}{per.end ? <> to {day(per.end)}</> : <> to now</>}: {how}. </> : null}
              {r.reads ? <>Cloudflare’s relay count: <b>{r.cloudflare == null ? 'not readable right now' : gb(r.cloudflare) + ' GB'}</b> · Cloudflare’s bill (all Realtime): <b>{r.billed == null ? 'not readable right now' : gb(r.billed) + ' GB'}</b> · </> : <>Cloudflare’s own counts: <b>not connected (read-only key not added)</b> · </>}devices’ count: <b>{gb(r.ours)} GB</b>. The highest is used.{r.cloudflareError ? <> ({r.cloudflareError})</> : null}{' '}
              {r.open ? 'On.' : 'Stopped until the next billing month: passes are cancelled and calls connect directly only.'} Free allowance {gb(r.free)} GB a month, shared by the relay, SFU and MoQ (Olexweb uses only the relay); Olexweb stops at {gb(r.stop)} GB. {num(r.passes)} passes this period.</small>
            <form className="p2-bill" onSubmit={(e) => { e.preventDefault(); saveDay(e.currentTarget.day.value) }}>
              <label>Cloudflare billing day <small>(only if Cloudflare’s date is different: Manage Account → Billing; leave empty to use Cloudflare’s)</small>
                <input className="input" name="day" type="number" min={1} max={31} inputMode="numeric" defaultValue={per.from === 'admin' ? per.day : ''} placeholder={per.day ? String(per.day) : '—'} /></label>
              <button className="btn" disabled={busy}>Save</button>
            </form></>
            : <small>Not set up yet. Calls still work on most networks; anyone who can’t link directly is reached through someone else in the call when that is possible.</small>}
        </div> })() : null}
      <div className="p2-switch" role="group" aria-label="Peer-to-peer calls">
        <button className={'btn' + (d.engine === 'off' ? ' btn-green' : '')} aria-pressed={d.engine === 'off'} disabled={busy} onClick={() => setEngine('off')}>Off</button>
        <button className={'btn' + (d.engine === 'testers' ? ' btn-green' : '')} aria-pressed={d.engine === 'testers'} disabled={busy || !(d.testers || []).length} onClick={() => setEngine('testers')}>On for the test group</button>
        <button className={'btn' + (d.engine === 'everyone' ? ' btn-green' : '')} aria-pressed={d.engine === 'everyone'} disabled={busy} onClick={() => setEngine('everyone')}>On for everyone</button>
      </div>
      {d.engine === 'everyone' ? <p className="p2-dim">On for everyone: every meeting starting now, of any size, uses peer to peer and stays on it. Switching off sends new meetings back to LiveKit at once; calls already running finish as they are.</p> : d.engine === 'testers' ? <p className="p2-dim">On: meetings started by the test group use peer to peer. Switching off sends new meetings back to LiveKit at once; calls already running finish as they are.</p> : !(d.testers || []).length ? <p className="p2-dim">Add the test group below first.</p> : null}
      <p className="p2-line">{d.engine === 'everyone' ? 'A meeting' : 'A test group meeting'} starting now would use: <b>{d.verdict.use === 'p2p' ? 'peer to peer' : 'LiveKit'}</b>, because {WHY[d.verdict.why] || d.verdict.why}.</p>
      <details className="p2-test">
        <summary>Test group ({(d.testers || []).length})</summary>
        <p className="p2-dim">Meet account emails, one per line. These people try each stage first. Aim for 5 to 10 on different networks (MTN, Airtel, Glo, home Wi‑Fi), with at least one iPhone.</p>
        <textarea className="input" rows={5} value={list} onChange={(e) => setList(e.target.value)} aria-label="Test group emails" />
        <button className="btn btn-green" disabled={busy} onClick={save}>{busy ? 'Saving…' : 'Save test group'}</button>
      </details>
    </>}
    <style dangerouslySetInnerHTML={{ __html: `.p2 h2{display:flex;flex-wrap:wrap;align-items:center;gap:8px}.p2-tag{font-size:12px;font-weight:600;padding:3px 9px;border-radius:999px;border:1px solid var(--line);color:var(--dim)}
.p2-dim{color:var(--dim);font-size:14px;line-height:1.55}.p2-line{margin:10px 0;font-size:14.5px}.p2-dot{display:inline-block;width:9px;height:9px;border-radius:50%;margin-right:6px;background:#888}.p2-dot.p2-ok{background:var(--green)}.p2-dot.p2-down{background:#e5484d}
.p2-stat{display:grid;gap:4px;padding:14px;border-radius:14px;border:1px solid var(--line);margin:10px 0}.p2-stat>span{font-size:13px;font-weight:600;color:var(--dim)}.p2-stat b{font-size:24px;font-weight:800}.p2-stat b small{font-size:14px;color:var(--dim)}.p2-stat>small{font-size:13px;color:var(--dim);line-height:1.5}.p2-stat small b{font-size:inherit;font-weight:700;color:var(--text,inherit)}
.p2-bar{position:relative;height:10px;border-radius:999px;background:rgba(242,239,233,.08);overflow:hidden;margin:4px 0}.p2-bar i{display:block;height:100%;border-radius:999px;background:var(--green)}.p2-bar em{position:absolute;top:0;bottom:0;width:2px;background:#ef7a6a}
.p2-warn .p2-bar i{background:#f0b35e}.p2-stop .p2-bar i{background:#ef7a6a}.p2-switch{display:flex;gap:8px;flex-wrap:wrap;margin:12px 0 4px}.p2-switch .btn{min-height:44px}.p2-test{margin-top:10px}.p2-test summary{cursor:pointer;font-weight:600;min-height:44px;display:flex;align-items:center}.p2-test textarea{width:100%;font-size:16px;margin:8px 0}.p2-bill{display:flex;flex-wrap:wrap;align-items:flex-end;gap:8px;margin-top:8px}.p2-bill label{display:grid;gap:4px;font-size:13px;font-weight:600}.p2-bill input{width:90px;font-size:16px;min-height:44px}.p2-bill .btn{min-height:44px}` }} />
  </section>)
}
