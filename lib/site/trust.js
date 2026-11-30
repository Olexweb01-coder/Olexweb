// Install 46: two honest trust rows.
//  "Our global ecosystem": a sliding strip of the platforms Olexweb's work runs on and connects to (true: the site and its
//   systems use them). Under the home page's first screen, and on the services and start pages.
//  "Trusted by": real, earned badges only (ScamAdviser now; more as they're earned). In every page's footer.
import { LOGOS } from './logos'
const esc = (s) => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;')
const item = ([n, d, c]) => `<li><svg viewBox="0 0 24 24" aria-hidden="true"><path fill="${/^#(000000|181717)$/i.test(c) ? '#ffffff' : c}" d="${d}"/></svg><span>${esc(n)}</span></li>`   // each brand in its own colour (black ones in their official white for dark backgrounds)
export const INTEGRATED_CSS = `.ig{padding:64px 0 44px;overflow:hidden}.ig h2{margin:0 0 26px;text-align:center;font:600 14px/1 system-ui,sans-serif;letter-spacing:.2em;text-transform:uppercase;opacity:.65}
.ig-track{display:flex;width:max-content;animation:ig-slide 55s linear infinite}.ig:hover .ig-track{animation-play-state:paused}
.ig ul{display:flex;gap:56px;margin:0;padding:0 28px;list-style:none}.ig li{display:flex;align-items:center;gap:13px;white-space:nowrap;font:600 21px/1 system-ui,sans-serif;color:#f2efe9}
.ig svg{width:34px;height:34px;flex:none}.ig-mask{-webkit-mask-image:linear-gradient(90deg,transparent,#000 8%,#000 92%,transparent);mask-image:linear-gradient(90deg,transparent,#000 8%,#000 92%,transparent)}
@keyframes ig-slide{to{transform:translateX(-50%)}}@media (max-width:700px){.ig{padding:48px 0 34px}.ig li{font-size:17px}.ig svg{width:28px;height:28px}.ig ul{gap:40px}}@media (prefers-reduced-motion:reduce){.ig-track{animation:none;flex-wrap:wrap;width:auto;justify-content:center}.ig-track ul+ul{display:none}}`
export function integratedHtml() {
  const list = `<ul>${LOGOS.map(item).join('')}</ul>`
  return `<style>${INTEGRATED_CSS}</style><section class="ig" aria-label="Our global ecosystem"><h2>Our global ecosystem</h2><div class="ig-mask"><div class="ig-track">${list}<ul aria-hidden="true">${LOGOS.map(item).join('')}</ul></div></div></section>`
}
import { SCAMADVISER_BADGE, VERIFIED_HTML, PREFERRED_HTML, PREFERRED_BADGE } from './badge'   // Install 73: the badge now lives in badge.js
export { SCAMADVISER_BADGE, VERIFIED_HTML, PREFERRED_HTML, PREFERRED_BADGE }
// every page's footer gets the "Verified by" row (all pages' HTML passes through here)
// Apps and products: a link in every page's Explore menu (with its own preview) and footer, added here once instead of
// in each page's HTML. Only where the menu or footer is found, and never twice.
const APPS_IX = '<li><a href="/apps" data-p="apps"><span class="ix-t">Apps and products<svg class="ix-sign" viewBox="0 0 100 10" preserveAspectRatio="none" aria-hidden="true"><path d="M1 6 C 25 1, 50 10, 75 5 S 95 3, 99 4"/></svg></span><span class="ix-d">Olexweb Meet and more, made by Olexweb.</span></a></li>'
const APPS_PK = '<div class="pk" data-p="apps"><div class="pk-img" style="left:0;right:0;top:20%;bottom:20%;background:none;box-shadow:none;border:0"><img src="/v2/sites/olexweb-meet.webp" loading="lazy" decoding="async" alt="" style="object-fit:contain;background:none"></div></div>'
export function withAppsLinks(html) {
  let s = String(html || '')
  if (!s.includes('data-p="apps"')) {
    s = s.replace(/(<li><a href="[^"]*" data-p="ventures"[^>]*>[\s\S]*?<\/a><\/li>)/, '$1' + APPS_IX)
    s = s.replace('<div class="ix-peek" id="ixPeek" aria-hidden="true">', (m) => m + APPS_PK)
  }
  const f = s.indexOf('<footer class="foot"')
  if (f >= 0 && !s.includes('<li><a href="/apps">Apps and products</a></li>')) s = s.slice(0, f) + s.slice(f).replace(/(<li><a href="[^"]*">Ventures<\/a><\/li>)/, '$1<li><a href="/apps">Apps and products</a></li>')
  return s
}
export function withVerified(html) {
  const s = String(html || '')
  return s.includes('</footer>') && !s.includes('foot-verified') ? s.replace('</footer>', VERIFIED_HTML + '</footer>') : s
}
// Install 74: the Google preferred source button in a footer (blog pages pass it in), just above the Trusted by row, never twice
export function withPreferred(html) {
  const s = String(html || '')
  return s.includes('</footer>') && !s.includes('foot-preferred') ? s.replace('</footer>', PREFERRED_HTML + '</footer>') : s
}
