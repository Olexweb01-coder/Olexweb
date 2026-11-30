// Apps and products: Olexweb's own apps, from the database (refreshed on publish). Each links out to the app itself.
import V2Html from '@/components/V2Html'
import JsonLd from '@/components/JsonLd'
import shell from '@/v2/live/venture-shell'
import { getApps } from '@/lib/site/data'
import { renderAppsMain } from '@/lib/site/render'
import { pageMetadata, pageJsonLd, SITE } from '@/lib/seo'
export const revalidate = 3600
export const metadata = pageMetadata('apps')
export default async function Apps() {
  const apps = await getApps()
  const ld = pageJsonLd('apps', [{ '@type': 'ItemList', name: 'Apps and products by Olexweb', itemListElement: apps.map((a, i) => ({ '@type': 'ListItem', position: i + 1, url: SITE + '/apps/' + a.slug, name: a.name })) }])
  return (<><JsonLd data={ld} /><V2Html html={shell[0] + renderAppsMain(apps) + shell[1]} /></>)
}
