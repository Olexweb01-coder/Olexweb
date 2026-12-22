// Gets a build from GitHub ready for this server: node site-pages.mjs <new version's folder> <running version's folder> <settings file>
//  1. The public settings that belong in the pages (visitor statistics) are filled in from this server's settings.
//  2. Pages made from the database: the build has none of the content, so the running version's saved copies are kept.
//     If the database answers they are marked as due, so each refreshes by itself on its next visit. If it doesn't,
//     they are marked as just refreshed: refreshing one with no database could turn it into "not found".
import { readFileSync, writeFileSync, readdirSync, existsSync, cpSync, mkdirSync, statSync, utimesSync } from 'node:fs'
import path from 'node:path'
import { createRequire } from 'node:module'
const [next, now, settings] = process.argv.slice(2).map((p) => path.resolve(p))
const walk = (d) => (existsSync(d) ? readdirSync(d, { withFileTypes: true }).flatMap((e) => (e.isDirectory() ? walk(path.join(d, e.name)) : [path.join(d, e.name)])) : [])
const env = readFileSync(settings, 'utf8'), value = (k) => { const all = [...env.matchAll(new RegExp('^\\s*' + k + '\\s*=(.*)$', 'gm'))]; const v = all.length ? all.at(-1)[1].trim().replace(/^(["'])(.*)\1.*$/, '$2') : ''; return /^[\w.:/-]*$/.test(v) ? v : '' }
let filled = 0
for (const f of walk(path.join(next, '.next'))) if (/\.(js|html|rsc|json|body)$/.test(f)) { const t = readFileSync(f, 'utf8'); if (t.includes('__SITE_NEXT_PUBLIC_')) { writeFileSync(f, t.replace(/__SITE_(NEXT_PUBLIC_\w+?)__/g, (_, k) => value(k))); filled++ } }
const manifest = JSON.parse(readFileSync(path.join(next, '.next/prerender-manifest.json'), 'utf8'))
const refreshing = new Set(Object.entries(manifest.routes).filter(([, r]) => r.initialRevalidateSeconds).map(([p]) => (p === '/' ? '/index' : p))), fixed = new Set(Object.keys(manifest.routes)), made = Object.values(manifest.dynamicRoutes).map((r) => new RegExp(r.routeRegex))
const answers = await (async () => {
  const get = (k) => { const all = [...env.matchAll(new RegExp('^\\s*' + k + '\\s*=(.*)$', 'gm'))]; return all.length ? all.at(-1)[1].trim().replace(/^["']|["']$/g, '') : '' }
  const { Client } = createRequire(path.join(path.resolve(next), 'package.json'))('pg'); let c
  try { const u = new URL(get('DATABASE_URL_POOLED') || get('DATABASE_URL')), local = ['localhost', '127.0.0.1'].includes(u.hostname); u.searchParams.delete('sslmode'); u.searchParams.delete('channel_binding')
    c = new Client({ connectionString: u.href, ssl: local ? false : { rejectUnauthorized: true }, connectionTimeoutMillis: 20000, query_timeout: 20000 }); c.on('error', () => {}); await c.connect(); await c.query('select 1 from posts limit 1'); return true } catch { return false } finally { if (c) await c.end().catch(() => {}) }
})()
const due = new Date(Date.now() - (answers ? 2 * 864e5 : 0)), kept = new Set(), keptPages = new Set()
// Each page can have several copies: made or refreshed while running (route-cache) or as it was built (app), in the running
// version and in the one before it. The newest good one is kept. While the database is paused, a copy that has lost most of
// its content (an empty list instead of a full one) or turned into "not found" gives way to an older complete one.
const older = readdirSync(path.dirname(now)).map((d) => path.join(path.dirname(now), d)).filter((d) => ![now, next].includes(d) && existsSync(path.join(d, '.next/server')))
const copies = new Map()
for (const release of [now, ...older]) for (const place of ['.next/server/route-cache', '.next/server/app']) {
  const from = path.join(release, place)
  for (const m of walk(from).filter((f) => f.endsWith('.meta'))) {
    const file = path.relative(from, m).slice(0, -5), page = '/' + (file.includes('/$/') ? file.slice(file.indexOf('/$/') + 3) : file)
    if (!refreshing.has(page) && (fixed.has(page) || !made.some((re) => re.test(page)))) continue   // pages that never use the database come from the new build
    const base = path.join(from, file), files = ['.html', '.rsc', '.body', '.prefetch.rsc'].filter((e) => existsSync(base + e)); if (!files.length) continue
    const meta = JSON.parse(readFileSync(m, 'utf8')), main = files.includes('.html') ? '.html' : '.body'; if (!files.includes(main)) continue
    const text = readFileSync(base + main, 'utf8').replace(/<script[\s\S]*?<\/script>/g, ''), links = new Set(text.match(/(?:href="|<link>|<loc>)[^"<]+/g)).size
    copies.set(page, [...(copies.get(page) || []), { release, place, file, base, files, meta, size: text.length, links, good: !meta.status || meta.status === 200 }])
  }
}
let rescued = 0
for (const [page, all] of copies) {
  const good = all.filter((c) => c.good); if (!good.length) continue   // never keep an error page
  const best = answers ? good[0] : good.find((c) => !good.some((o) => o.size > c.size * 1.5 || o.links > c.links * 1.2)) || good[0]; if (best !== all[0]) rescued++
  if (best.meta.routeCacheLastModified) best.meta.routeCacheLastModified = +due
  for (const at of new Set([best, ...all.filter((c) => c.release === now)].map((c) => path.join(next, c.place, c.file)))) {
    mkdirSync(path.dirname(at), { recursive: true }); writeFileSync(at + '.meta', JSON.stringify(best.meta)); utimesSync(at + '.meta', due, due)
    for (const e of best.files) { cpSync(best.base + e, at + e); utimesSync(at + e, due, due) }
  }
  kept.add(page); if (best.files.includes('.rsc')) keptPages.add(page)
}
// after a restart the site treats a saved page it doesn't know as already out of date, so it is told about each one
const wait = (src) => { try { return Number(/^export const revalidate = (\d+)/m.exec(readFileSync(path.join(next, 'app', src, 'page.js'), 'utf8'))[1]) || 86400 } catch { return 86400 } }
const pattern = Object.values(manifest.routes).find((r) => r.initialRevalidateSeconds && r.dataRoute && r.dataRoute.endsWith('.rsc'))
for (const page of keptPages) if (!fixed.has(page) && page !== '/index') {
  const src = Object.entries(manifest.dynamicRoutes).find(([, r]) => new RegExp(r.routeRegex).test(page))[0]
  manifest.routes[page] = { ...pattern, initialRevalidateSeconds: wait(src), srcRoute: src, dataRoute: page + '.rsc' }
}
writeFileSync(path.join(next, '.next/prerender-manifest.json'), JSON.stringify(manifest))
// the saved pages (and any page someone has open right now) still use the running version's scripts and styles. Files are
// carried from version to version for 60 days (saved pages refresh within a day once the database answers), then dropped.
const old = Date.now() - 60 * 864e5
for (const from of [now, ...older]) cpSync(path.join(from, '.next/static'), path.join(next, '.next/static'), { recursive: true, force: false, errorOnExist: false, preserveTimestamps: true, filter: (f) => { const s = statSync(f); return s.isDirectory() || s.mtimeMs > old } })
console.log(`${kept.size} saved pages kept, ${rescued} of them from an older complete copy (the database ${answers ? 'answers, so they refresh on their next visit' : 'does not answer, so they stay as they are'}), ${filled} files filled in.`)
