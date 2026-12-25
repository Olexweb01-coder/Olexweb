// Community (Install 72): public meetings to register for or join, this month's top hosts, and people with public
// profiles. Search by words in a meeting's title or a host's name, with filters. Only what hosts chose to make public.
// No messaging: register, join, add to your calendar, or share the link with friends.
import { publicMeetings, publicPeople, TOPICS, WHENS, PRICES } from '@/lib/meet/discover'
import { leaderboard } from '@/lib/meet/community'
import { kept } from '@/lib/meet/quiet'
import Site, { Section, PageHero, Final, at } from '@/components/meet/site/Site'
import { I } from '@/components/meet/app/icons'
import { siteBase, pageMeta } from '@/lib/meet/site'
export const dynamic = 'force-dynamic'
export const generateMetadata = () => pageMeta('/community', 'Community: find a meeting', 'Find free and paid public meetings on Olexweb Meet by topic, title or host. Register, join or add them to your calendar. Top hosts and public profiles, counted from real meetings.')
const N = (n) => '₦' + Number(n).toLocaleString('en-NG')
const when = (iso) => new Date(iso).toLocaleString('en-GB', { weekday: 'short', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit', hour12: true, timeZone: 'Africa/Lagos' }) + ' Lagos time'
const z = (x) => new Date(x).toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '')
const google = (m) => 'https://calendar.google.com/calendar/render?' + new URLSearchParams({ action: 'TEMPLATE', text: m.title, dates: `${z(m.startsAt)}/${z(new Date(m.startsAt).getTime() + m.minutes * 60e3)}`, details: 'Join: ' + m.link, location: m.link })
const wa = (m) => 'https://api.whatsapp.com/send?' + new URLSearchParams({ text: m.live ? `🔴 *We’ve started:* ${m.title}\n\n👉 *ENTER NOW:* ${m.link}` : `📅 *${m.title}*${m.startsAt ? '\n' + when(m.startsAt) : ''}\n\n👉 *${m.reg ? 'REGISTER NOW' : 'JOIN HERE'}:* ${m.link}` })
const pick = (v, list) => (list.some(([k]) => k === v) ? v : '')

export default async function Community({ searchParams }) {
  const base = siteBase('/community'), sp = searchParams || {}
  const search = typeof sp.q === 'string' ? sp.q.slice(0, 60) : '', topic = TOPICS.includes(sp.topic) ? sp.topic : ''
  const w = pick(sp.when, WHENS), price = pick(sp.price, PRICES)
  // remembered between visits unless it's a search; a meeting nobody started leaves the list an hour after its time, so the answer is good until then
  const listed = () => publicMeetings({ search, when: w, price, topic }), gone = (l) => Math.min(...l.filter((m) => !m.live && m.startsAt).map((m) => Date.parse(m.startsAt) + 3600e3)) + 1000
  const [meetings, people, lb] = await Promise.all([(search ? listed() : kept(`meetings:${w}:${price}:${topic}`, 1, listed, gone)).catch(() => []), (search ? publicPeople({ search }) : kept('people', 3, publicPeople)).catch(() => []), search ? null : kept('leaders:5', 3, () => leaderboard(undefined, 5)).catch(() => null)])
  const here = at(base, '/community'), filtered = !!(search || topic || w || price)
  const href = (o) => { const p = new URLSearchParams(Object.entries({ q: search, topic, when: w, price, ...o }).filter(([, v]) => v)); const s = p.toString(); return here + (s ? '?' + s : '') }
  const prof = (h) => at(base, '/h/' + h)
  return (<Site base={base} active="/community">
    <PageHero pill="Community" title="Find a meeting," accent="get involved." text="Public meetings hosts chose to share. Search by title, host or topic, then register, join or add it to your calendar.">
      <form className="msearch" action={here} role="search">{topic ? <input type="hidden" name="topic" value={topic} /> : null}{w ? <input type="hidden" name="when" value={w} /> : null}{price ? <input type="hidden" name="price" value={price} /> : null}
        <I n="search" className="ico" /><input name="q" defaultValue={search} placeholder="Search meetings or hosts" maxLength={60} aria-label="Search meetings or hosts" /><button className="btn go">Search</button></form>
      <nav className="jump" aria-label="When">{WHENS.map(([k, l]) => <a key={k || 'any'} href={href({ when: k })} aria-current={w === k ? 'page' : undefined}>{l}</a>)}{PRICES.slice(1).map(([k, l]) => <a key={k} href={href({ price: price === k ? '' : k })} aria-current={price === k ? 'page' : undefined}>{l}</a>)}</nav>
      <nav className="jump" aria-label="Topics"><a href={href({ topic: '' })} aria-current={!topic ? 'page' : undefined}>All topics</a>{TOPICS.map((t) => <a key={t} href={href({ topic: t })} aria-current={topic === t ? 'page' : undefined}>{t}</a>)}</nav>
    </PageHero>
    <Section tight>
      <h2 style={{ margin: '0 0 14px' }}>{filtered ? `Meetings (${meetings.length})` : 'Live and coming up'}</h2>
      {meetings.length ? <div className="mgrid">{meetings.map((m) => (<article key={m.code} className="mcard">
        <div className="mtags">{m.live ? <span style={{ background: 'rgba(229,72,77,.15)', color: '#ff8f8f' }}>● Live now</span> : null}{m.topic ? <span>{m.topic}</span> : null}<span>{m.mode === 'video' ? 'Video' : 'Audio first'}</span></div>
        <div><h2><a href={m.link}>{m.title}</a></h2><p>{m.live ? 'Happening now' : m.startsAt ? when(m.startsAt) : 'Open now'}</p></div>
        <div className="mtop">{m.host.picture ? <img className="mav" style={{ width: 36, height: 36, fontSize: 15 }} src={m.host.picture} alt="" referrerPolicy="no-referrer" /> : <span className="mav" style={{ width: 36, height: 36, fontSize: 15 }}>{m.host.name.slice(0, 1)}</span>}
          <p style={{ margin: 0 }}>Hosted by {m.host.handle ? <a href={prof(m.host.handle)}><b>{m.host.name}</b></a> : <b>{m.host.name}</b>}</p></div>
        <div className="mfoot"><b>{m.price ? N(m.price) : 'Free'}</b><a className="btn go" href={m.link}>{m.live ? 'Enter now' : m.reg ? 'Register' : 'Join'}</a></div>
        <div className="mtags">{!m.live && m.startsAt ? <><a href={google(m)} target="_blank" rel="noopener"><span>Add to Google Calendar</span></a><a href={'/api/meet?calendar=1&code=' + m.code} download="meeting.ics"><span>Apple or Outlook</span></a></> : null}<a href={wa(m)} target="_blank" rel="noopener"><span>Invite on WhatsApp</span></a></div>
      </article>))}</div> : <div className="soon">{filtered ? 'No public meetings match that yet. Try another search or filter.' : 'No public meetings right now. Hosts can list theirs when they schedule a meeting.'}</div>}
    </Section>
    {lb && lb.hours && lb.hours.length ? <Section tight><h2 style={{ margin: '0 0 14px' }}>Top hosts this month</h2>
      <div className="mgrid"><div className="lbcard"><h3>Most hours hosted</h3><ol>{lb.hours.map((x, i) => <li key={x.handle}><span className={'n' + (i < 3 ? ' top' : '')}>{i + 1}</span><a href={prof(x.handle)}>{x.name}</a><small>{x.value} h</small></li>)}</ol></div>
        {lb.biggest && lb.biggest.length ? <div className="lbcard"><h3>Biggest meetings</h3><ol>{lb.biggest.map((x, i) => <li key={x.handle}><span className={'n' + (i < 3 ? ' top' : '')}>{i + 1}</span><a href={prof(x.handle)}>{x.name}</a><small>{x.value} people</small></li>)}</ol></div> : null}</div>
      <p style={{ marginTop: 12 }}><a href={at(base, '/leaders')}>See the full leaderboard</a></p></Section> : null}
    <Section tight><h2 style={{ margin: '0 0 14px' }}>{search ? `People (${people.length})` : 'People'}</h2>
      {people.length ? <div className="mgrid">{people.map((p) => (<article key={p.handle} className="mcard">
        <div className="mtop">{p.picture ? <img className="mav" src={p.picture} alt="" referrerPolicy="no-referrer" /> : <span className="mav">{p.name.slice(0, 1)}</span>}
          <div style={{ minWidth: 0 }}><h2><a href={prof(p.handle)}>{p.name}</a></h2><p>{p.bio || '@' + p.handle}</p></div></div>
        <div className="mfoot"><span className="mstat">{p.upcoming ? `${p.upcoming} public meeting${p.upcoming === 1 ? '' : 's'}` : 'No public meetings yet'}</span><a className="btn" href={prof(p.handle)}>View</a></div>
      </article>))}</div> : <div className="soon">{search ? 'Nobody matches that yet.' : 'No public profiles yet.'}</div>}
      <p style={{ color: 'var(--faint)', fontSize: 14, marginTop: 22 }}>Only meetings and profiles their owners chose to make public appear here. There’s no messaging on Olexweb Meet: register, join or share.</p>
    </Section>
    <Final base={base} title="Host your own meeting." text="Schedule it, tick List publicly, and people can find it here." />
    <div style={{ height: 60 }} />
  </Site>)
}
