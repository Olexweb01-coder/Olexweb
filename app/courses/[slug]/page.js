// olexweb.com/courses/<slug>: one course or resource's sales page. Built once, then rebuilt only when it's saved in the admin
// (and at most daily otherwise), so visits cost no server work. What buyers get is fetched separately, only with a key.
import { notFound } from 'next/navigation'
import ShopItem from '@/components/ShopItem'
import { publicItem } from '@/lib/site/shop'
export const revalidate = 86400
export async function generateMetadata({ params }) {
  const { slug } = await params, it = await publicItem(slug).catch(() => null)
  if (!it) return { title: 'Not found | Olexweb' }
  const d = it.tagline || (it.page.about || '').slice(0, 160)
  return { title: `${it.title} | Olexweb`, description: d, alternates: { canonical: '/courses/' + it.slug },
    openGraph: { title: it.title, description: d, url: '/courses/' + it.slug, type: 'website', ...(it.cover ? { images: [{ url: it.cover }] } : {}) }, twitter: { card: it.cover ? 'summary_large_image' : 'summary', title: it.title, description: d } }
}
export const viewport = { themeColor: '#F1F3EE', colorScheme: 'light' }
export default async function Page({ params }) {
  const { slug } = await params
  const it = await publicItem(slug).catch((e) => { console.error('shop item', e.message); return null })
  if (!it) notFound()
  return <ShopItem item={JSON.parse(JSON.stringify(it))} />
}
