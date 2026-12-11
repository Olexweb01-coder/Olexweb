// Every page, plus every live article, venture and app from the database (refreshed on publish).
import { getPosts, getVentures, getApps } from '@/lib/site/data'
import { SITE, PAGES } from '@/lib/seo'
import { liveEntries } from '@/lib/site/directory'
import { listLive } from '@/lib/site/shop'
// Install 78: built once an hour (it was built on every request); publishing refreshes it at once
export const revalidate = 3600
const PRIORITY = { home: 1, about: 0.9, portfolio: 0.9, workWithMe: 0.9, blog: 0.8, ventures: 0.8, apps: 0.8, studio: 0.6, privacy: 0.2, terms: 0.2, cookies: 0.2 }
const KP = { tool: 'tools', update: 'updates', guide: 'guides', alert: 'alerts', story: 'stories' }   // Install 16: every kind of Directory post
const VENTURE_KEYS = ['elvanex', 'needar', 'aviirel']
export default async function sitemap() {
  const now = new Date()
  const pages = Object.entries(PAGES).filter(([k]) => !VENTURE_KEYS.includes(k)).map(([k, p]) => ({ url: SITE + p.path, lastModified: now, changeFrequency: k === 'blog' ? 'weekly' : 'monthly', priority: PRIORITY[k] ?? 0.5 }))
  const [posts, ventures, tools, apps, shop] = await Promise.all([getPosts(), getVentures(), liveEntries().catch(() => []), getApps(), listLive().catch(() => [])])
  return [...pages,
    ...ventures.map((v) => ({ url: SITE + '/ventures/' + v.slug, lastModified: now, changeFrequency: 'monthly', priority: 0.7 })),
    ...apps.map((a) => ({ url: SITE + '/apps/' + a.slug, lastModified: new Date(a.updated_at || now), changeFrequency: 'monthly', priority: 0.8 })),
    ...posts.map((a) => ({ url: SITE + '/insights/' + a.slug, lastModified: new Date(a.updated_at || a.published_on), changeFrequency: 'yearly', priority: 0.7 })),
    { url: SITE + '/courses', lastModified: now, changeFrequency: 'weekly', priority: 0.8 },
    ...shop.filter((x) => x.href.startsWith('/courses/')).map((x) => ({ url: SITE + x.href, lastModified: now, changeFrequency: 'monthly', priority: 0.7 })),
    { url: SITE + '/tools', lastModified: now, changeFrequency: 'daily', priority: 0.9 },
    { url: SITE + '/tools/graceville-fast-bible', lastModified: now, changeFrequency: 'monthly', priority: 0.6 },
    ...['updates', 'guides', 'alerts', 'stories'].map((p) => ({ url: SITE + '/' + p, lastModified: now, changeFrequency: 'daily', priority: 0.8 })),
    ...tools.map((t) => ({ url: SITE + '/' + (KP[t.kind] || 'tools') + '/' + t.slug, lastModified: new Date(t.published_at || now), changeFrequency: t.kind === 'tool' ? 'monthly' : 'weekly', priority: t.kind === 'update' || t.kind === 'alert' ? 0.7 : 0.8 }))]
}
