// olexweb.com/wrapped/2026 (and /wrapped/2027-q1 … /wrapped/2027): Olexweb Wrapped, a tap-through story with the
// site's music after one tap. ?view=flyers shows the same cards as 4:5 flyers to save one by one.
// 2026 is fixed; later recaps show once published in Admin → Recaps (Olaitan can preview a draft while signed in).
import { cardHtml, esc } from '@/lib/recaps/cards'
import { WRAP_2026, OWNER, periodInfo } from '@/lib/recaps/data'
import { site } from '@/content/site'
export const dynamic = 'force-dynamic'

async function recapFor(key) {
  const p = periodInfo(key); if (!p) return null
  if (p.fixed) return { p, data: WRAP_2026, live: true }
  try {
    const { ensureTables } = await import('@/lib/recaps/build'); await ensureTables()
    const { one } = await import('@/lib/admin/db')
    const r = await one('select data, status from recaps where key = $1', [key]); if (!r) return null
    if (r.status === 'live') return { p, data: r.data, live: true }
    const { currentUser, ownerOnly } = await import('@/lib/admin/auth')
    return ownerOnly(await currentUser().catch(() => null)) ? { p, data: r.data, live: false } : null
  } catch (e) { console.error('recap page', e); return null }
}

export async function GET(request, { params }) {
  const { period } = await params
  const r = await recapFor(String(period || ''))
  if (!r || !Array.isArray(r.data?.cards) || !r.data.cards.length) return new Response('Not found', { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
  const flyers = new URL(request.url).searchParams.get('view') === 'flyers'
  const cards = r.data.cards, n = cards.length, title = esc(r.data.title || 'Olexweb Wrapped')
  const url = `${(site.domain || 'https://olexweb.com').replace(/\/$/, '')}/wrapped/${r.p.key}`
  const story = `<section class="wrapband">
<div class="phone" id="phone">
<div class="bars" id="bars">${cards.map(() => '<i><b></b></i>').join('')}</div>
<div class="ctl"><button id="snd" aria-label="Sound on"><svg viewBox="0 0 24 24"><path d="M11 5 6 9H3v6h3l5 4z"/><path id="w1" d="M16 9a4 4 0 0 1 0 6"/><path id="mx" d="M22 9l-5 6M17 9l5 6" hidden/></svg></button><button id="pp" aria-label="Play"><svg viewBox="0 0 24 24"><path id="ppi" d="M7 5l12 7-12 7z"/></svg></button></div>
<div id="cards">${cards.map((c, i) => cardHtml(c, i, n, OWNER, false)).join('')}</div>
<div class="tap"><button id="prev" aria-label="Back"></button><button id="next" aria-label="Next"></button></div>
<button class="start" id="start"><span>Play my wrap</span><small>With music. Tap once to start the sound.</small></button>
</div>
<div class="under"><button class="btn" id="restart">Watch again</button><a class="btn" href="?view=flyers">See as flyers</a><button class="btn" id="share">Share</button></div>
${r.live ? '' : '<p class="note">Only you can see this draft. Publish it in Admin → Recaps to share it.</p>'}
</section>`
  const flyerPage = `<section class="flypage"><h1>${title}</h1><p class="lead">Each flyer is a 4:5 picture, the shape Instagram, WhatsApp status and LinkedIn show best. Save them one by one, or all at once.</p>
<div class="under" style="justify-content:flex-start"><a class="btn" href="?">Watch the story</a><button class="btn" id="saveall">Save all ${n}</button></div>
<div class="flyers">${cards.map((c, i) => `<div class="fly">${cardHtml(c, i, n, OWNER, true)}<button class="btn save" data-i="${i}">Save flyer ${i + 1}</button></div>`).join('')}</div></section>`
  const html = `<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title><meta name="description" content="${title}: Olaitan Adebayo’s year as a creator, in a short animated story.">
<meta property="og:title" content="${title}"><meta property="og:description" content="Olaitan Adebayo’s year as a creator, in a short animated story."><meta property="og:url" content="${esc(url)}"><meta property="og:type" content="website">
${r.live ? '' : '<meta name="robots" content="noindex">'}
<link rel="preload" href="/recaps/fonts/hubot-sans.woff2" as="font" type="font/woff2" crossorigin><link rel="stylesheet" href="/recaps/wrap.css?v=1">
</head><body data-music="${esc(site.music || '')}" data-url="${esc(url)}" data-name="${esc(r.p.key)}">
${flyers ? flyerPage : story}
<script src="/recaps/wrap.js?v=1" defer></script></body></html>`
  return new Response(html, { headers: { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': r.live ? 'public, max-age=300, s-maxage=3600' : 'private, no-store' } })
}
