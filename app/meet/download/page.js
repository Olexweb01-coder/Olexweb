// Get the app (18 Dec): meet.olexweb.com/download. The Android app straight from Olexweb, and how to install Meet on
// iPhone and computers.
import Site, { Section, Head, Final, PageHero } from '@/components/meet/site/Site'
import GetApp, { GetAppButtons, WAYS } from '@/components/meet/site/GetApp'
import { cachedBase, pageMeta } from '@/lib/meet/site'
export const revalidate = 3600
export const generateMetadata = () => pageMeta('/download', 'Get the app', 'Download the Olexweb Meet app for Android, or install Meet on iPhone and computers. Calls keep going with the screen off, voices on the loudspeaker. Free.')

export default function Download() {
  const base = cachedBase()
  return (<Site base={base} active="/download">
    <PageHero pill="Free · Android, iPhone and computers" title="Get the" accent="Olexweb Meet app." text="Meetings that keep going when life happens on your phone. Download it for Android, or add it to your iPhone or computer in a few taps.">
      <GetAppButtons /></PageHero>
    <Section tight><GetApp base={base} full /></Section>
    <Section alt><Head eyebrow="Install" title="On every device." center />
      <div className="facts rv" style={{ gridTemplateColumns: 'repeat(auto-fit,minmax(240px,1fr))' }}>{WAYS.map(([w, t]) => <div key={w} className="fact" style={{ textAlign: 'left' }}><b style={{ fontSize: 20 }}>{w}</b><p style={{ color: 'var(--dim)', margin: '8px 0 0' }}>{t}</p></div>)}</div>
    </Section>
    <Final base={base} title="Start your first meeting." text="Free, no time limit, and your guests join from a link with no account." />
  </Site>)
}
