// Admin → Analytics: every section's numbers in one place. Each section keeps its own numbers too; this page only
// reads them again. One tab loads at a time (?show=…), so opening this page never runs every section's queries at once.
import Link from 'next/link'
import { redirect } from 'next/navigation'
import { requireUser, ownerOnly } from '@/lib/admin/auth'
import { one } from '@/lib/admin/db'
import AnalyticsMeet from '@/components/admin/AnalyticsMeet'
export const metadata = { title: 'Analytics' }
export const dynamic = 'force-dynamic'

const TABS = [['website', 'Website'], ['meet', 'Olexweb Meet'], ['courses', 'Courses & links'], ['youtube', 'YouTube'], ['linkedin', 'LinkedIn'],
  ['directory', 'Directory'], ['sales', 'Sales'], ['leads', 'Leads'], ['reviews', 'Reviews']]
const OPEN = { website: '/admin/blog?view=analytics', meet: '/admin/meetings', courses: '/admin/shop', youtube: '/admin/youtube', linkedin: '/admin/linkedin',
  directory: '/admin/directory', sales: '/admin/sales', leads: '/admin/leads', reviews: '/admin/reviews' }

const fmt = (n) => Number(n || 0).toLocaleString('en-GB')
const naira = (n) => '₦' + Math.round(Number(n) || 0).toLocaleString('en-NG')
const card = { padding: 18, borderRadius: 20, background: 'var(--raise)', border: '1px solid var(--line)' }
const h2 = { margin: '0 0 12px', fontFamily: 'var(--display)', fontWeight: 800, fontStretch: '88%', fontSize: 20 }
const dim = { color: 'var(--dim)' }
const pct = (now, then) => (then ? Math.round(((now - then) / then) * 100) : null)
const vs = (now, then, days) => { const c = pct(now, then); return c === null ? '' : `${c >= 0 ? c + '% more' : -c + '% fewer'} than the ${days} days before` }

function Tiles({ items }) {
  return (<div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(190px, 42%), 1fr))', gap: 10 }}>
    {items.filter(Boolean).map(([k, v, n]) => (<div key={k} style={{ ...card, display: 'flex', flexDirection: 'column', gap: 6 }}>
      <span style={{ fontSize: 13.5, fontWeight: 600, ...dim }}>{k}</span>
      <strong className="d" style={{ fontSize: 30, lineHeight: 1, fontWeight: 800 }}>{v}</strong>{n ? <span style={{ fontSize: 12.5, ...dim }}>{n}</span> : null}</div>))}
  </div>)
}
function Table({ title, head, rows, empty }) {
  return (<section style={card}><h2 style={h2}>{title}</h2>
    {rows.length ? <div style={{ overflowX: 'auto' }}><table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 14 }}>
      <thead><tr>{head.map((h, i) => <th key={h} style={{ textAlign: i ? 'right' : 'left', padding: '0 8px 8px 0', fontSize: 12.5, ...dim }}>{h}</th>)}</tr></thead>
      <tbody>{rows.map((r, j) => <tr key={j} style={{ borderTop: '1px solid var(--line)' }}>{r.map((c, i) => <td key={i} style={{ textAlign: i ? 'right' : 'left', padding: '10px 8px 10px 0', fontWeight: i ? 400 : 600, wordBreak: i ? 'normal' : 'break-word' }}>{c}</td>)}</tr>)}</tbody>
    </table></div> : <p style={{ margin: 0, ...dim }}>{empty}</p>}
  </section>)
}
const Note = ({ children }) => <section style={card}><p style={{ margin: 0, lineHeight: 1.6, ...dim }}>{children}</p></section>
const grid = { display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(340px, 100%), 1fr))', gap: 12 }

async function Website() {
  const { analytics } = await import('@/lib/site/engage'), { searchData } = await import('@/lib/site/gsc'), { gaSummary, gaReady } = await import('@/lib/site/ga')
  const [blog, search, ga] = await Promise.all([analytics(30).catch(() => null), searchData(10).catch(() => null), gaReady() ? gaSummary().then((x) => ({ x }), (e) => ({ err: e.message })) : null])
  const t = blog ? blog.totals : null
  return (<>
    <h2 style={{ ...h2, marginTop: 4 }}>Google Analytics <span style={{ fontSize: 14, fontWeight: 600, ...dim }}>(last 28 days)</span></h2>
    {!ga ? <Note>Google Analytics isn’t connected on this server right now (GA_PROPERTY_ID, GA_SA_EMAIL and GA_SA_KEY). Its numbers show here once those settings are back.</Note>
      : ga.err ? <Note>Google Analytics didn’t answer: {ga.err}</Note>
      : <div style={grid}>
        <Table title="Most read pages" head={['Page', 'Views', 'Avg time', 'Engaged']} rows={ga.x.pages.map((p) => [p.path, fmt(p.views), p.secs + ' s', p.engaged + '%'])} empty="No visits counted yet." />
        <Table title="Where visitors come from" head={['Source', 'Visits', 'Engaged']} rows={ga.x.sources.map((s) => [s.source, fmt(s.sessions), s.engaged + '%'])} empty="No visits counted yet." />
      </div>}
    <h2 style={{ ...h2, marginTop: 18 }}>Google Search <span style={{ fontSize: 14, fontWeight: 600, ...dim }}>(Search Console)</span></h2>
    {!search || !search.ready ? <Note>Search Console isn’t connected yet.</Note> : <div style={grid}>
      <Table title="What people searched" head={['Search', 'Clicks', 'Shown']} rows={search.queries.map((r) => [r.key, fmt(r.clicks), fmt(r.impressions)])} empty="No searches fetched yet. Use Fetch in Blog → Analytics." />
      <Table title="Pages Google showed" head={['Page', 'Clicks', 'Shown']} rows={search.pages.map((r) => [String(r.key).replace(/^https?:\/\/[^/]+/, '') || '/', fmt(r.clicks), fmt(r.impressions)])} empty="No pages fetched yet." />
    </div>}
    <h2 style={{ ...h2, marginTop: 18 }}>Blog readers <span style={{ fontSize: 14, fontWeight: 600, ...dim }}>(last 30 days)</span></h2>
    {t ? <Tiles items={[['Views', fmt(t.view), vs(t.view, t.viewsBefore, 30)], ['Readers', fmt(t.reader)], ['Read to the end', fmt(t.read)], ['Likes', fmt(t.likes)], ['Saves', fmt(t.saves)], ['Shares', fmt(t.share)]]} /> : <Note>Blog numbers couldn’t load.</Note>}
  </>)
}

async function Courses() {
  const { adminData } = await import('@/lib/site/shop')
  const d = await adminData(), a = d.aoc
  const views = {}; for (const r of d.days) views[r.item_id] = (views[r.item_id] || 0) + Number(r.views || 0)
  const paid = d.orders.filter((o) => o.status === 'paid'), by = {}
  for (const o of paid) { const x = by[o.item_id] || (by[o.item_id] = { n: 0, money: 0 }); x.n++; x.money += Number(o.amount) || 0 }
  const money = paid.reduce((s, o) => s + (Number(o.amount) || 0), 0) + (a ? a.money : 0)
  const link = await one("select clicks from site_links where slug = 'me'").catch(() => null)
  return (<>
    <Tiles items={[['Money from courses', naira(money), 'All paid orders, Anatomy of Creation included'], ['Paid orders', fmt(paid.length + (a ? a.paid : 0))],
      a && ['Anatomy of Creation', fmt(a.people), `listeners · ${fmt(a.paid)} paid · ${naira(a.money)}`], link && ['Link clicks', fmt(link.clicks), 'Your link (all time)']]} />
    <div style={{ marginTop: 12 }}><Table title="Each course and resource" head={['Item', 'Views (30 days)', 'Paid', 'Money']}
      rows={d.items.map((i) => [i.title + (i.status === 'live' ? '' : ' (draft)'), fmt(views[i.id]), fmt(by[i.id] ? by[i.id].n : 0), naira(by[i.id] ? by[i.id].money : 0)])} empty="No courses or resources yet." /></div>
  </>)
}

async function YouTubeNums() {
  const { youtubeData } = await import('@/lib/site/youtube')
  const d = await youtubeData(28), a = d.account, t = d.totals || {}, b = d.before || {}
  if (!a || !a.channel_id) return <Note>YouTube isn’t connected yet. Connect it in YouTube.</Note>
  return (<>
    <Tiles items={[['Subscribers', a.subscribers == null ? 'Hidden' : fmt(a.subscribers), `${fmt(a.videos)} uploads · ${fmt(a.views)} views all time`],
      ['Views (28 days)', fmt(t.views), vs(t.views, b.views, 28)], ['Watch time', (Math.round((t.minutes || 0) / 6) / 10) + ' h', '28 days'],
      ['New subscribers', ((t.gained || 0) - (t.lost || 0) >= 0 ? '+' : '') + fmt((t.gained || 0) - (t.lost || 0)), `${fmt(t.gained)} gained, ${fmt(t.lost)} lost`],
      ['Likes', fmt(Math.max(0, t.likes || 0))], ['Shares', fmt(t.shares)]]} />
    <div style={{ marginTop: 12 }}><Table title="Top videos (all time)" head={['Video', 'Views']} rows={[...(d.videos || [])].sort((x, y) => y.views - x.views).slice(0, 8).map((v) => [v.title, fmt(v.views)])} empty="No videos yet." /></div>
  </>)
}

async function LinkedInNums() {
  const { liStatus } = await import('@/lib/site/linkedin')
  const d = await liStatus(), posts = d.posts || []
  const left = d.expires_at ? Math.max(0, Math.round((new Date(d.expires_at).getTime() - Date.now()) / 864e5)) : null
  return (<>
    <Tiles items={[['Posts so far', fmt(d.days), 'Daily posts that went out'], ['Waiting', fmt(posts.filter((p) => p.status !== 'posted').length), 'Written, not posted yet'],
      ['Unused notes', fmt(d.notes), 'Real moments for future posts'], ['Sign-in', d.connected ? (left == null ? 'On' : left + ' days') : 'Off', d.paused_reason ? 'Paused: ' + d.paused_reason : d.connected ? 'left before it needs connecting again' : 'Connect again in LinkedIn']]} />
    <div style={{ marginTop: 12 }}><Table title="Latest posts" head={['Post', 'When']} rows={posts.filter((p) => p.status === 'posted').slice(0, 8).map((p) => [String(p.text || '').slice(0, 90) + (String(p.text || '').length > 90 ? '…' : ''), p.posted_at ? new Date(p.posted_at).toLocaleDateString('en-GB', { day: 'numeric', month: 'short' }) : ''])} empty="Nothing posted yet." /></div>
  </>)
}

async function DirectoryNums() {
  const { directoryToday } = await import('@/lib/site/directory')
  const d = await directoryToday(), live = Object.values(d.counts || {}).reduce((s, n) => s + n, 0)
  return (<>
    <Tiles items={[['Visits (7 days)', fmt(d.week.views)], ['Leads (7 days)', fmt(d.week.leads)], ['Live pages', fmt(live)]]} />
    <div style={{ marginTop: 12 }}><Table title="Most visited this week" head={['Page', 'Visits']} rows={(d.top || []).map((r) => [r.name, fmt(r.views)])} empty="No visits this week yet." /></div>
  </>)
}

async function SalesNums() {
  const { simpleData } = await import('@/lib/sales')
  const d = await simpleData()
  return (<>
    <Tiles items={[['Emails sent (24 h)', fmt(d.sentToday), `limit today: ${fmt(d.capToday)}`], ['Replies to handle', fmt(d.replies)], ['Drafts waiting', fmt(d.waiting)],
      ['Previews', fmt(d.previews.made), `${fmt(d.previews.sent)} sent · ${fmt(d.previews.opened)} opened`], ['Contact forms', fmt(d.forms.total), `${fmt(d.forms.today)} today`]]} />
    <div style={{ marginTop: 12 }}><Table title="Pipeline" head={['Stage', 'Companies']} rows={d.stages.map((s) => [s.label, fmt(s.n)])} empty="No companies yet." /></div>
  </>)
}

async function LeadsNums() {
  const { leadSummary } = await import('@/lib/site/leads')
  const s = await leadSummary()
  return (<>
    <Tiles items={[['New', fmt(s.new), 'Not answered yet'], ['Last 30 days', fmt(s.month)], ['Won', fmt(s.won)], ['All leads', fmt(s.total)]]} />
    <div style={{ marginTop: 12 }}><Table title="Contact button taps (30 days)" head={['Page', 'Taps']} rows={(s.taps || []).map((r) => [r.page, fmt(r.n)])} empty="No taps counted yet." /></div>
  </>)
}

async function ReviewsNums() {
  const r = await one("select count(*) filter (where status = 'published')::int as live, count(*) filter (where status = 'waiting')::int as waiting, count(*) filter (where created_at > now() - interval '30 days')::int as month, round(avg(stars) filter (where status = 'published'), 1)::float as stars from testimonials")
  return <Tiles items={[['Published', fmt(r.live)], ['Waiting for you', fmt(r.waiting)], ['Last 30 days', fmt(r.month)], ['Average stars', r.stars ? '★ ' + r.stars : '–']]} />
}

const LOAD = { website: Website, courses: Courses, youtube: YouTubeNums, linkedin: LinkedInNums, directory: DirectoryNums, sales: SalesNums, leads: LeadsNums, reviews: ReviewsNums }

export default async function Analytics({ searchParams }) {
  const u = await requireUser(); if (!ownerOnly(u)) redirect('/admin/overview')
  const show = TABS.some(([k]) => k === (searchParams && searchParams.show)) ? searchParams.show : 'website'
  let body
  if (show === 'meet') body = <AnalyticsMeet />
  else {
    const Part = LOAD[show]
    try { body = await Part() } catch (e) { console.error('analytics ' + show, e); body = <Note>These numbers couldn’t load right now. The section itself still works.</Note> }
  }
  return (<>
    <div className="top"><h1 className="d">Analytics</h1></div>
    <p style={{ margin: '-6px 0 14px', ...dim }}>Every section’s numbers in one place. Pick one below.</p>
    <div className="seg" role="tablist" aria-label="Analytics" style={{ marginBottom: 16, flexWrap: 'wrap' }}>
      {TABS.map(([k, l]) => <Link key={k} href={'/admin/analytics?show=' + k} role="tab" aria-selected={show === k} aria-pressed={show === k} className="segl">{l}</Link>)}
    </div>
    {body}
    <p style={{ marginTop: 16 }}><Link href={OPEN[show]} className="btn btn-line">Open {TABS.find(([k]) => k === show)[1]}</Link></p>
  </>)
}
