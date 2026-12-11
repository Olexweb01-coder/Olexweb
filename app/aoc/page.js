// olexweb.com/aoc: the Anatomy of Creation landing page and its access. Pre-built and refreshed every minute, so it
// loads instantly; the 300-slot limit is still checked exactly when someone joins (lib/site/aoc.js, join()).
// When the course is being sold (Admin → Course → Sales) the words and pictures say the price instead of "free".
import AocCourse from '@/components/AocCourse'
import { publicCourse } from '@/lib/site/aoc'
export const revalidate = 60
const FREE = 'How everything that exists was actually made, and how to make yours. A free audio course in 4 short parts by Olaitan Adebayo.'
export async function generateMetadata() {
  const d = await publicCourse().catch(() => ({ sell: null })), s = d.sell
  const D = s ? `How everything that exists was actually made, and how to make yours. An audio course in 4 short parts by Olaitan Adebayo. ${s.label}, yours to keep.` : FREE
  const title = s ? 'Anatomy of Creation: an audio course' : 'Anatomy of Creation: a free audio course', img = s ? '/aoc/og-paid.jpg' : '/aoc/og.jpg'
  return {
    title: s ? 'Anatomy of Creation | Audio course by Olaitan Adebayo' : 'Anatomy of Creation | Free audio course by Olaitan Adebayo', description: D, robots: { index: false, follow: false },
    openGraph: { title, description: D, url: '/aoc', type: 'website', images: [{ url: img, width: 1200, height: 630, alt: s ? 'Anatomy of Creation, an audio course by Olaitan Adebayo' : 'Anatomy of Creation, a free audio course by Olaitan Adebayo' }] },
    twitter: { card: 'summary_large_image', title, description: D, images: [img] },
  }
}
export const viewport = { themeColor: '#F1F3EE', colorScheme: 'light' }
export default async function Page() {
  return <AocCourse data={JSON.parse(JSON.stringify(await publicCourse()))} />
}
