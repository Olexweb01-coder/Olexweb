// An article page, from the database. New articles get a page automatically the first time someone opens them.
import { notFound, permanentRedirect } from 'next/navigation'
import { mergedPost } from '@/lib/site/repeats'
import { getPosts, getPost, getSocials, getTestimonials, getBlogSettings } from '@/lib/site/data'
import ArticleSocial from '@/components/site/ArticleSocial'
import { fmtDate } from '@/lib/site/render'
import { pageMetadata, pageJsonLd, SITE, OG_IMAGE } from '@/lib/seo'
import JsonLd from '@/components/JsonLd'
import V2Shell from '@/components/V2Shell'
import { PREFERRED_BADGE } from '@/lib/site/badge'

export const revalidate = 86400   // Install 78: once a day (publishing and edits refresh it at once)
export const dynamicParams = true
export async function generateStaticParams() { return (await getPosts().catch(() => [])).map((a) => ({ slug: a.slug })) }   // database unreachable while building: none pre-built, each page is made on its first visit
const cap = (s, n) => (s.length <= n ? s : s.slice(0, s.lastIndexOf(' ', n - 1)) + '\u2026')
// Text may contain [words](address). Only the site's own pages and this article's sources become links; anything else stays plain words.
const LINK = /\[([^\]]{1,120})\]\(([^)\s]{1,400})\)/g
function rich(text, okUrls) {
  const out = []; let last = 0
  for (const m of text.matchAll(LINK)) {
    out.push(text.slice(last, m.index)); last = m.index + m[0].length
    const [, label, href] = m, internal = /^\/[a-z0-9\-\/]{0,120}$/.test(href)
    out.push(internal ? <a key={m.index} href={href}>{label}</a> : okUrls.has(href) ? <a key={m.index} href={href} target="_blank" rel="noopener">{label}</a> : label)
  }
  out.push(text.slice(last)); return out
}
// Picture and button blocks (Admin → Blog keeps them as they are): a picture is "address | description | caption" with an
// address from this site's own pictures; a button row is "Label | address" pairs joined by " || ", to this site or Meet.
const IMG_OK = /^\/(?:v2\/sites|v2\/photos|media\/img|meet)\/[a-z0-9-]+\.(?:webp|png|jpg)$/
const HREF_OK = /^(?:\/[a-z0-9\-\/.]{0,120}|https:\/\/(?:meet\.)?olexweb\.com(?:\/[a-z0-9\-\/.?=#]{0,200})?)$/
function Block({ b, okUrls }) {
  if (b.type === 'h') return <h2>{b.text.replace(LINK, '$1')}</h2>
  if (b.type === 'img') {
    const [src, alt = '', cap = ''] = b.text.split('|').map((x) => x.trim())
    if (!IMG_OK.test(src)) return null
    return <figure style={{ margin: '28px 0' }}><img src={src} alt={alt} loading="lazy" decoding="async" style={{ width: '100%', height: 'auto', borderRadius: 18, display: 'block', border: '1px solid rgba(242,239,233,.1)' }} />{cap ? <figcaption style={{ fontSize: 14, opacity: 0.7, marginTop: 10, textAlign: 'center' }}>{cap}</figcaption> : null}</figure>
  }
  if (b.type === 'cta') {
    const links = b.text.split('||').map((x) => x.split('|').map((y) => y.trim())).filter(([l, h]) => l && HREF_OK.test(h || ''))
    if (!links.length) return null
    return <p style={{ display: 'flex', flexWrap: 'wrap', gap: 12, margin: '24px 0' }}>{links.map(([l, h], i) => <a key={i} className={i ? 'btn btn-line' : 'btn btn-green'} href={h} {...(/\.apk$/.test(h) ? { download: 'olexweb-meet.apk' } : {})}>{l}</a>)}</p>
  }
  return <p>{rich(b.text, okUrls)}</p>
}
const WA = 'https://wa.me/2347011726321?text=' + encodeURIComponent("Hi Olexweb, I have a project in mind and I'd like to talk about it.").replace(/'/g, '%27')

export async function generateMetadata({ params }) {
  const a = await getPost(params.slug); if (!a) return {}
  const seo = a.seo || {}
  return pageMetadata('blog', { path: '/insights/' + a.slug, ogType: 'article', publishedTime: a.published_on,
    title: seo.title ? seo.title : cap(a.title, 50) + ' | Olexweb', description: cap(seo.description || a.summary || a.title, 158),
    keywords: [seo.keyword, 'Olaitan Adebayo', 'Olexweb blog'].filter(Boolean) })
}

export default async function Article({ params }) {
  const a = await getPost(params.slug)
  if (!a) { const to = await mergedPost(params.slug); if (to) permanentRedirect(to); notFound() }     // a repeat that was merged sends people to the article that was kept
  const [settings, quotes] = await Promise.all([getBlogSettings(), getTestimonials()])
  const quote = settings.testimonials && quotes.length ? quotes[a.slug.length % quotes.length] : null   // one of the approved testimonials, steady per article
  const SOCIAL = await getSocials(), okUrls = new Set((Array.isArray(a.sources) ? a.sources : []).map((s) => s && s.url))
  const all = await getPosts(), i = all.findIndex((x) => x.slug === a.slug), next = all.length > 1 ? all[(i + 1) % all.length] : null
  const url = SITE + '/insights/' + a.slug, seo = a.seo || {}
  const ld = pageJsonLd('blog', [{ '@type': 'BlogPosting', headline: a.title, description: seo.description || a.summary, datePublished: a.published_on, dateModified: (a.updated_at || a.published_on || '').slice(0, 10) || undefined,
    url, mainEntityOfPage: url, author: { '@id': SITE + '/#olaitan' }, publisher: { '@id': SITE + '/#org' }, image: SITE + OG_IMAGE.url, timeRequired: 'PT' + a.minutes + 'M', inLanguage: 'en', keywords: seo.keyword || undefined }],
    { path: '/insights/' + a.slug, title: a.title, description: a.summary })
  const sources = Array.isArray(a.sources) ? a.sources.filter((s) => s && /^https?:\/\//.test(s.url || '')) : []
  return (
    <V2Shell kind="blog">
      <JsonLd data={ld} />
      <article className="art-page"><div className="art">
        <p className="art-back"><a href="/insights">Back to the Blog</a></p>
        <h1>{a.title}</h1>
        <p className="art-meta">By <a href="/about" className="art-by">Olaitan Adebayo</a>. {fmtDate(a.published_on)}. A {a.minutes}-minute read.</p>
        <ArticleSocial part="top" {...{ slug: a.slug, title: a.title, url, summary: a.summary, minutes: a.minutes }} />
        {(a.body || []).map((b, k) => <Block key={k} b={b} okUrls={okUrls} />)}
        {sources.length ? <div className="art-sources"><h2>Sources</h2><ol>{sources.map((s, k) => <li key={k}><a href={s.url} target="_blank" rel="noopener nofollow">{s.title || s.url}</a></li>)}</ol></div> : null}
        <ArticleSocial part="end" {...{ slug: a.slug, title: a.title, url, summary: a.summary, minutes: a.minutes }} />
        <div style={{ margin: '28px 0 0' }} dangerouslySetInnerHTML={{ __html: PREFERRED_BADGE }} />
        <aside className="art-author" aria-label="About the author">
          <img src="/v2/photos/p2.webp" alt="Olaitan Adebayo" width="72" height="72" />
          <div><b>Olaitan Adebayo</b><p>Founder of Olexweb. A web developer who builds websites, products and the systems behind them, and writes about what makes them work.</p>
            <p className="art-follow">Follow Olaitan: {[['LinkedIn', SOCIAL.linkedin], ['X', SOCIAL.x], ['Facebook', SOCIAL.facebook]].filter(([, h]) => /^https:\/\//.test(h || '')).map(([n, h]) => <a key={n} href={h} target="_blank" rel="noopener me">{n}</a>)}</p></div>
        </aside>
        {quote ? <figure className="art-quote">{quote.stars ? <div className="art-stars" aria-label={quote.stars + ' out of 5'}>{'\u2605'.repeat(quote.stars)}</div> : null}<blockquote>{'\u201c'}{quote.text}{'\u201d'}</blockquote><figcaption><b>{quote.name}</b>{quote.role ? <span>, {quote.role}</span> : null}</figcaption></figure> : null}
        <a className="art-work" href="/portfolio"><span><b>See the websites Olaitan has built</b><span>Real projects, live today</span></span><span aria-hidden="true">{'\u2192'}</span></a>
        <div className="art-cta"><p>Need a website that brings in work?</p><a className="btn btn-green" href={WA}>Start my project</a></div>
        {next ? <div className="art-next"><small>Next article</small><a href={'/insights/' + next.slug}>{next.title}</a></div> : null}
      </div></article>
    </V2Shell>
  )
}
