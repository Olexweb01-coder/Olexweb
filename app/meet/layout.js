// Olexweb Meet's pages (meet.olexweb.com). The install files (manifest, worker) are offered only on the Meet address.
import { meetBase } from '@/lib/site/meet'
import PhotoZoom from '@/components/meet/PhotoZoom'
import AppUpdate from '@/components/meet/AppUpdate'
import './meet.css'
import './pub.css'
import './app.css'
import './site.css'
// Install 74: the manifest link is the Meet address's own full link instead of being decided by reading the visit's
// address, so pages under /meet can be cached. Browsers only use a manifest from the page's own address, so it still
// works only on meet.olexweb.com, as before.
export function generateMetadata() {
  const m = meetBase()
  return { title: { default: 'Olexweb Meet', template: '%s | Olexweb Meet' }, description: 'Free audio-first meetings with no time limit. Up to 5 cameras and screen sharing. Join with a link, no account needed.',
    applicationName: 'Olexweb Meet', ...(m ? { manifest: m + '/manifest.webmanifest' } : {}),
    appleWebApp: { capable: true, title: 'Meet', statusBarStyle: 'black-translucent' }, other: { 'mobile-web-app-capable': 'yes' } }
}
export const viewport = { themeColor: '#0a0b0a', colorScheme: 'dark', viewportFit: 'cover' }
export default function MeetLayout({ children }) { return <>{children}<PhotoZoom /><AppUpdate /></> }   // tap a profile photo to see it large; older Android apps: update note
