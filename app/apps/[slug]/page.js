// One app's own page, from the database. New apps get a page automatically, with search tags and app details for Google.
import { notFound } from 'next/navigation'
import V2Html from '@/components/V2Html'
import JsonLd from '@/components/JsonLd'
import shell from '@/v2/live/venture-shell'
import { getApps, getApp } from '@/lib/site/data'
import { renderAppMain } from '@/lib/site/render'
import { pageMetadata, pageJsonLd, SITE } from '@/lib/seo'
export const revalidate = 86400   // Install 78: once a day (publishing and edits refresh it at once)
export const dynamicParams = true
export async function generateStaticParams() { return (await getApps().catch(() => [])).map((a) => ({ slug: a.slug })) }   // database unreachable while building: none pre-built, each page is made on its first visit
const cap = (s, n) => (s.length <= n ? s : s.slice(0, s.lastIndexOf(' ', n - 1)) + '…')
const pic = (a) => (/^\/(media\/img\/[a-f0-9]{24}|v2\/sites\/[a-z0-9-]+)\.webp$/.test(a.image || '') ? a.image : '')
export async function generateMetadata({ params }) {
  const a = await getApp((await params).slug); if (!a) return {}
  const img = pic(a)
  return pageMetadata('apps', { path: '/apps/' + a.slug, title: cap(`${a.name} | ${a.line || 'An app by Olexweb'}`, 60), description: cap((a.summary || (a.text || [])[0] || a.line || '').trim(), 158),
    keywords: [a.name, a.kind, 'Olexweb apps', 'Olexweb products', 'Olaitan Adebayo'].filter(Boolean), ...(img ? { image: { url: img, alt: a.name } } : {}) })
}
export default async function AppPage({ params }) {
  const { slug } = await params
  const all = await getApps(), a = all.find((x) => x.slug === slug); if (!a) notFound()
  const img = pic(a)
  const ld = pageJsonLd('apps', [{ '@type': 'SoftwareApplication', name: a.name, url: a.url || SITE + '/apps/' + a.slug, description: a.summary || a.line, applicationCategory: a.kind || undefined,
    operatingSystem: 'Web', image: img ? SITE + img : undefined, publisher: { '@id': SITE + '/#org' } }], { path: '/apps/' + a.slug, title: a.name, description: a.line })
  return (<><JsonLd data={ld} /><V2Html html={shell[0] + renderAppMain(a, all.filter((x) => x.slug !== a.slug).slice(0, 3)) + shell[1]} /></>)
}
