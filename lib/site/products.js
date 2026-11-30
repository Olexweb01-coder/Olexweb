// Apps and products from a link (olexweb.com/apps). Paste the address of one of your apps: the site reads it (the home page
// and a few inside pages, the same reader as projects), Olex AI fills in the name, what it is and what it does from what's
// really on it, never invented, and the app's own preview picture (or its logo) is saved as its picture. It all lands as a
// draft for you to check before it goes on the site. If the AI is busy, the page's own title and description are used.
import 'server-only'
import { randomBytes } from 'node:crypto'
import sharp from 'sharp'
import { q } from '@/lib/admin/db'
import { putImage } from '@/lib/admin/storage'
import { safeFetch, checkUrl } from '@/lib/assistant/net'
import { askJSON } from '@/lib/assistant/llm'
import { run as contentRun, Refused } from '@/lib/admin/content'
import { readSite } from './portfolio'

const clean = (s, n) => String(s == null ? '' : s).replace(/\s+/g, ' ').trim().slice(0, n)
const decode = (s) => String(s || '').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>')
const attr = (tag, name) => { const m = tag.match(new RegExp('\\b' + name + '\\s*=\\s*("([^"]*)"|\'([^\']*)\')', 'i')); return m ? decode(m[2] ?? m[3]) : '' }

// ---------- what the page says about itself ----------
export function pageFacts(html, base) {
  const metas = [...String(html).matchAll(/<meta\b[^>]*>/gi)].map((m) => m[0]), links = [...String(html).matchAll(/<link\b[^>]*>/gi)].map((m) => m[0])
  const meta = (k) => { const t = metas.find((x) => [attr(x, 'property'), attr(x, 'name')].some((v) => v.toLowerCase() === k)); return t ? attr(t, 'content') : '' }
  const abs = (u) => { try { return u ? new URL(u, base).toString() : '' } catch { return '' } }
  const icon = (re) => { const t = links.find((x) => re.test(attr(x, 'rel'))); return t ? abs(attr(t, 'href')) : '' }
  return {
    name: clean(meta('og:site_name') || meta('application-name'), 80), title: clean(meta('og:title') || ((String(html).match(/<title[^>]*>([\s\S]*?)<\/title>/i) || [])[1] || ''), 140),
    description: clean(meta('og:description') || meta('description'), 300),
    picture: abs(meta('og:image') || meta('og:image:url') || meta('twitter:image')), logo: icon(/apple-touch-icon/i) || icon(/^(shortcut )?icon$/i),
  }
}

// ---------- the picture: downloaded safely, re-encoded as WebP, stored like any upload ----------
async function fetchImage(raw) {
  let url = raw
  for (let hop = 0; hop < 4; hop++) {
    const u = await checkUrl(url, { allowHttp: true }); if (!u) return null
    const r = await fetch(u, { cache: 'no-store', redirect: 'manual', signal: AbortSignal.timeout(12000), headers: { 'User-Agent': 'OlexwebAssistant/1.0 (+https://olexweb.com)', Accept: 'image/*' } })
    if (r.status >= 300 && r.status < 400 && r.headers.get('location')) { url = new URL(r.headers.get('location'), u).toString(); continue }
    if (!r.ok || !r.body) return null
    const reader = r.body.getReader(), chunks = []; let size = 0
    for (;;) { const { done, value } = await reader.read(); if (done) break; size += value.length; if (size > 5_000_000) { reader.cancel(); return null } chunks.push(value) }
    return Buffer.concat(chunks.map((c) => Buffer.from(c)))
  }
  return null
}
// a big preview picture is used as it is; a small logo is set in the middle of a dark card the same shape (1200 × 630)
export async function savePicture(u, buf) {
  const img = sharp(buf, { limitInputPixels: 60_000_000, failOn: 'error' }), meta = await img.metadata()
  if (!['jpeg', 'png', 'webp', 'gif', 'avif'].includes(meta.format)) return ''
  let out
  if ((meta.width || 0) >= 600) out = await img.rotate().resize({ width: 1600, height: 1600, fit: 'inside', withoutEnlargement: true }).webp({ quality: 80 }).toBuffer({ resolveWithObject: true })
  else {
    const logo = await img.resize({ width: 240, height: 240, fit: 'inside' }).png().toBuffer()
    out = await sharp({ create: { width: 1200, height: 630, channels: 3, background: '#151715' } }).composite([{ input: logo, gravity: 'center' }]).webp({ quality: 82 }).toBuffer({ resolveWithObject: true })
  }
  const key = 'img/' + randomBytes(12).toString('hex') + '.webp'
  await putImage(key, out.data)
  await q('insert into media (key, mime, bytes, width, height, created_by) values ($1, $2, $3, $4, $5, $6)', [key, 'image/webp', out.data.length, out.info.width, out.info.height, u.id])
  return '/media/' + key
}

// ---------- the words: only what the site says ----------
const SHAPE = { type: 'object', properties: { name: { type: 'string' }, line: { type: 'string' }, kind: { type: 'string' }, summary: { type: 'string' }, text: { type: 'array', items: { type: 'string' } } },
  required: ['name', 'line', 'kind', 'summary', 'text'] }
async function describe(site, facts) {
  const text = site.pages.map((p, i) => `--- PAGE ${i + 1}: ${p.url}\nTITLE: ${p.title}\n${p.text.slice(0, i ? 2500 : 5000)}`).join('\n\n').slice(0, 14000)
  const out = await askJSON({ kind: 'quick', temperature: 0.3, maxTokens: 1200, schema: SHAPE,
    system: 'You write the entry for an app or product on olexweb.com, the website of Olexweb (Olaitan Adebayo), which made it. Plain, confident British English. You only state what the app\u2019s own site shows. Never invent features, prices, numbers, users or results.',
    prompt: `This is the app's website. Write its entry from what is on it.

${text}

Return:
- "name": the app or product name, as its site writes it.
- "line": one short line (under 70 characters) saying what it is, e.g. "Free online meetings, built for weak networks."
- "kind": what sort of thing it is, 1 to 3 words, e.g. "Web app", "Mobile app", "SaaS", "Online service".
- "summary": 1 or 2 sentences (under 280 characters) for its card: what it does and who it is for. Mention it is free only if the site says so.
- "text": 2 or 3 short paragraphs for its own page: what it does, how people use it, and what it costs only if the site says. No hype words (no "stunning", "cutting-edge", "seamless", "revolutionary").` })
  return { name: clean(out.name, 80), line: clean(out.line, 140), kind: clean(out.kind, 80), summary: clean(out.summary, 300), text: (out.text || []).map((p) => clean(p, 1500)).filter(Boolean).slice(0, 4) }
}

export async function appFromLink(u, ip, raw) {
  let url = clean(raw, 300); if (!/^https?:\/\//i.test(url)) url = 'https://' + url
  try { new URL(url) } catch { throw new Refused('That doesn\u2019t look like a web address.') }
  let site; try { site = await readSite(url) } catch (e) { if (e instanceof Refused) throw e; throw new Refused('The site couldn\u2019t be opened (' + clean(e.message, 80) + '). Check the address.') }
  const home = await safeFetch(site.url, { timeoutMs: 12000, allowHttp: true }).catch(() => null)
  const facts = pageFacts(home ? home.text : '', site.url)
  let d = null, note = ''
  try { d = await describe(site, facts) } catch (e) { console.error('app from link: AI', e.message); note = 'Olex AI was busy, so the site\u2019s own title and description were used. Check the words before you publish.' }
  const host = new URL(site.url).hostname.replace(/^www\./, '')
  const name = (d && d.name) || facts.name || clean(facts.title.split(/\s[|\u2013\u2014:-]\s/)[0], 80) || host
  const data = { name, line: (d && d.line) || '', kind: (d && d.kind) || 'Web app', summary: (d && d.summary) || facts.description, text: d && d.text.length ? d.text : (facts.description ? [facts.description] : []), url: site.url, image: '' }
  for (const pic of [facts.picture, facts.logo].filter(Boolean)) {
    try { const buf = await fetchImage(pic); if (buf) { data.image = await savePicture(u, buf); if (data.image) break } } catch (e) { console.error('app from link: picture', e.message) }
  }
  if (!data.image) note = (note ? note + ' ' : '') + 'No picture was found on the site, so add one yourself.'
  const { id } = await contentRun(u, ip, { action: 'save', type: 'app', data })
  return { id, data, note }
}
