// olexweb.com/library ("My library"): sign in with Google and see every course and resource you got, with a button to
// open each. Matched by the email used when buying (lib/site/mylibrary.js). Private to each person: never cached or indexed.
import { libraryUser, itemsFor, libReady } from '@/lib/site/mylibrary'
import { mainOrigin } from '@/lib/site/meet'
import { SHOP_CSS } from '@/components/shopCss'
export const dynamic = 'force-dynamic'
export const metadata = { title: 'My library | Olexweb', description: 'Everything you got from Olaitan Adebayo, in one place.', robots: { index: false, follow: false }, alternates: { canonical: '/library' } }
export const viewport = { themeColor: '#F1F3EE', colorScheme: 'light' }
const ICON = { audio: '🎧', pdf: '📄', video: '🎬', link: '🔗', bundle: '📦' }
const LIB_CSS = `.shop .lib{display:grid;gap:14px;margin-top:28px}.shop .lib .item{display:grid;grid-template-columns:84px 1fr;gap:16px;align-items:center;padding:14px;border-radius:20px;background:#fff;border:1px solid var(--line);text-decoration:none}
.shop .lib .ph{width:84px;height:84px;border-radius:14px;overflow:hidden;background:var(--soft);display:grid;place-items:center;font-size:34px}.shop .lib .ph img{width:100%;height:100%;object-fit:cover}
.shop .lib .tx{display:grid;gap:6px}.shop .lib .tx b{font-size:18px;line-height:1.2}.shop .lib .tx small{color:var(--dim);font-size:13.5px}.shop .lib .btn{justify-self:start;padding:10px 18px;font-size:14px}
.shop .libbox{margin-top:28px;padding:clamp(20px,4vw,32px);border-radius:24px;background:#fff;border:1px solid var(--line);display:grid;gap:14px;max-width:560px}
.shop .libbox .btn{justify-self:start}.shop .libnote{color:var(--dim);font-size:15px}.shop .liberr{color:#B42318;font-weight:700}.shop .libout{background:none;border:0;padding:0;font:700 14px var(--font-mona),system-ui;color:var(--dim);text-decoration:underline;cursor:pointer}`
const day = (d) => (d ? new Date(d).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Africa/Lagos' }) : '')
export default async function Page({ searchParams }) {
  const sp = await searchParams, err = typeof sp?.err === 'string' ? sp.err.slice(0, 160) : ''
  const me = libraryUser(), items = me ? await itemsFor(me.email) : []
  return (<div className="shop">
    <style dangerouslySetInnerHTML={{ __html: SHOP_CSS + LIB_CSS }} />
    <header className="nav"><div className="wrap"><a className="brand" href="/">Olexweb</a><a className="lnk" href="/courses">All courses & resources</a></div></header>
    <main><section className="hero"><div className="wrap narrow">
      <span className="eyebrow"><i />My library</span>
      <h1 className="disp">{me && me.name ? `Hi, ${me.name.split(' ')[0]}.` : 'Everything you got, in one place'}</h1>
      {!me ? (<div className="libbox">
        <p className="libnote">Sign in with the Google account that has the email you used when you bought or claimed something. Every course and resource you got shows up here, on any phone.</p>
        {err ? <p role="alert" className="liberr">{err}</p> : null}
        {libReady() ? <a className="btn g" href={mainOrigin() + '/api/library/google'}>Sign in with Google</a> : <p className="libnote">Google sign-in is being set up. For now, open your course page and tap “Already have it?”.</p>}
        <p className="libnote">Used a different email? Open the course page and tap “Already have it?”, then enter that email and the reference on your receipt.</p>
      </div>) : (<>
        <p className="lead">Signed in as {me.email}.</p>
        {items.length ? <div className="lib">{items.map((x) => (<div key={x.key} className="item">
          <span className="ph">{x.cover ? <img src={x.cover} alt="" loading="lazy" /> : ICON[x.kind] || '📦'}</span>
          <span className="tx"><b>{x.title}</b><small>{x.free ? 'Free' : 'Bought'}{x.at ? ' · ' + day(x.at) : ''}</small>
            {x.open ? <a className="btn g" href={x.open}>Open</a> : <small>Paused for now. Message Olaitan if you need it.</small>}</span></div>))}</div>
          : <div className="libbox"><p className="libnote">Nothing here for {me.email} yet. If you used a different email when buying, sign out and use that Google account, or open the course page and tap “Already have it?”.</p><a className="btn" href="/courses">See courses & resources</a></div>}
        <form method="post" action="/api/library/signout" style={{ marginTop: 24 }}><button type="submit" className="libout">Sign out</button></form>
      </>)}
    </div></section></main>
    <footer className="foot"><div className="wrap"><a href="/">olexweb.com</a><a href="/privacy">Privacy</a><a href="/terms">Terms</a><small>© {new Date().getFullYear()} Olaitan Adebayo</small></div></footer>
  </div>)
}
