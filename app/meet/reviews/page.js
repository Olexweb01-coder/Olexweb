// Reviews (meet.olexweb.com/reviews): what people say about Olexweb Meet, typed in by Olaitan from
// Admin → Olexweb Meet → Reviews with each person's permission. Phone first: one column, two or three on wider screens.
import Site, { Section, Final, PageHero, at } from '@/components/meet/site/Site'
import { cachedBase, pageMeta } from '@/lib/meet/site'
import { shownReviews } from '@/lib/meet/reviews'
import { kept } from '@/lib/meet/quiet'
export const revalidate = 3600   // built once, kept in the cache; adding, editing or hiding a review refreshes it at once
export const generateMetadata = () => pageMeta('/reviews', 'Reviews', 'What people say about Olexweb Meet: real reviews from people who meet, teach and host events on it, shared with their permission.')

const CSS = `.ms .rvw-score{display:inline-flex;align-items:center;flex-wrap:wrap;gap:6px 12px;margin-top:22px;padding:12px 18px;border-radius:18px;border:1px solid var(--line2);background:var(--card)}
.ms .rvw-score b{font:850 34px/1 var(--font-mona),sans-serif;font-variant-numeric:tabular-nums}
.ms .rvw-score span{color:#f5c542;letter-spacing:2px}.ms .rvw-score small{color:var(--dim);font-size:14px}
.ms .rvw-list{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,300px),1fr));gap:14px;align-items:start}
.ms .rvw{margin:0;display:flex;flex-direction:column;gap:14px;padding:22px;border-radius:20px;border:1px solid var(--line);background:var(--card);min-width:0}
.ms .rvw-stars{color:#f5c542;letter-spacing:3px;font-size:15px}.ms .rvw-stars i{font-style:normal;color:var(--line2)}
.ms .rvw blockquote{margin:0;font-size:16.5px;line-height:1.6;color:var(--fg);overflow-wrap:anywhere}
.ms .rvw figcaption{display:flex;align-items:center;gap:12px;min-width:0}
.ms .rvw-av{flex:0 0 40px;width:40px;height:40px;border-radius:50%;display:grid;place-items:center;font-weight:800;font-size:14.5px;color:#0e1a0b;background:#8fe36a}
.ms .rvw-who{display:grid;gap:2px;min-width:0;font-size:14.5px}.ms .rvw-who b{overflow-wrap:anywhere}.ms .rvw-who span{color:var(--dim);overflow-wrap:anywhere}
.ms .rvw-empty{padding:26px;border-radius:20px;border:1px dashed var(--line2);color:var(--dim);max-width:36em;margin:0}`
const initials = (n) => String(n || '').trim().split(/\s+/).slice(0, 2).map((w) => [...w][0] || '').join('').toUpperCase()

export default async function Reviews() {
  const base = cachedBase()
  const list = await kept('reviews', 6, shownReviews).catch(() => [])
  const rated = list.filter((r) => r.stars), avg = rated.length ? rated.reduce((s, r) => s + Number(r.stars), 0) / rated.length : 0
  return (<Site base={base} active="/reviews">
    <style>{CSS}</style>
    <PageHero pill="Reviews" title="What people say about" accent="Olexweb Meet." text="Real reviews from people who meet, teach and host events on Olexweb Meet, shared with their permission.">
      {rated.length ? <div className="rvw-score"><b>{avg.toFixed(1)}</b><span aria-hidden="true">★★★★★</span><small>out of 5 · {list.length} {list.length === 1 ? 'review' : 'reviews'}</small></div> : null}
    </PageHero>
    <Section tight>
      {list.length ? <div className="rvw-list">{list.map((r) => <figure key={r.id} className="rvw rv">
        {r.stars ? <div className="rvw-stars" aria-label={r.stars + ' out of 5'}>{'★'.repeat(r.stars)}<i aria-hidden="true">{'★'.repeat(5 - r.stars)}</i></div> : null}
        <blockquote>“{r.text}”</blockquote>
        <figcaption><span className="rvw-av" aria-hidden="true">{initials(r.name)}</span><span className="rvw-who"><b>{r.name}</b>{r.role ? <span>{r.role}</span> : null}</span></figcaption>
      </figure>)}</div> : <p className="rvw-empty">The first reviews are on their way. Used Olexweb Meet? Tell us how it went from <a href={at(base, '/help')} style={{ textDecoration: 'underline' }}>Help</a>.</p>}
    </Section>
    <Final base={base} title="Your next meeting, free." text="Built for weak networks. Your guests join from a link, with nothing to install." second={<a className="btn" href={at(base, '/features')}>See the features</a>} />
    <div style={{ height: 60 }} />
  </Site>)
}
