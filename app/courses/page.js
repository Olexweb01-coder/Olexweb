// olexweb.com/courses: everything Olaitan sells or gives away, each linking to its own page. Rebuilt hourly and
// whenever something is saved in Admin → Courses & resources.
import { listLive } from '@/lib/site/shop'
import { SHOP_CSS } from '@/components/shopCss'
export const revalidate = 3600
const D = 'Audio courses, guides and resources by Olaitan Adebayo. Get one and it opens right away, on your phone.'
export const metadata = { title: 'Courses & resources | Olexweb', description: D, alternates: { canonical: '/courses' }, openGraph: { title: 'Courses & resources by Olaitan Adebayo', description: D, url: '/courses', type: 'website' } }
export const viewport = { themeColor: '#F1F3EE', colorScheme: 'light' }
const ICON = { audio: '🎧', pdf: '📄', video: '🎬', link: '🔗', bundle: '📦' }
export default async function Page() {
  const items = await listLive()
  return (<div className="shop">
    <style dangerouslySetInnerHTML={{ __html: SHOP_CSS }} />
    <header className="nav"><div className="wrap"><a className="brand" href="/">Olexweb</a><a className="lnk" href="/about">About Olaitan</a><a className="btn" href="/library">My library</a></div></header>
    <main><section className="hero"><div className="wrap">
      <span className="eyebrow"><i />Learn from what I build</span>
      <h1 className="disp">Courses & resources</h1>
      <p className="lead">{D}</p>
      {items.length ? <div className="grid">{items.map((x) => <a key={x.href} className="item" href={x.href}>
        <span className="ph">{x.cover ? <img src={x.cover} alt="" loading="lazy" /> : ICON[x.kind] || '📦'}</span>
        <span className="tx"><span className="ki">{x.kindLabel}</span><b>{x.title}</b>{x.tagline ? <p>{x.tagline}</p> : null}<span className="pr">{x.price}</span></span></a>)}</div>
        : <p className="body">New courses and resources are on the way.</p>}
    </div></section></main>
    <footer className="foot"><div className="wrap"><a href="/">olexweb.com</a><a href="/privacy">Privacy</a><a href="/terms">Terms</a><small>© {new Date().getFullYear()} Olaitan Adebayo</small></div></footer>
  </div>)
}
