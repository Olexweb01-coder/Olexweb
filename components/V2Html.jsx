// Renders a block of the new site's server HTML (generated from the tested templates in v2/).
// display: contents keeps the wrapper out of the layout.
import { withVerified, withAppsLinks } from '@/lib/site/trust'
export default function V2Html({ html }) {
  return <div className="v2" style={{ display: 'contents' }} suppressHydrationWarning dangerouslySetInnerHTML={{ __html: withAppsLinks(withVerified(html)) }} />   /* Install 46: the Verified by row in every footer; Apps and products in every menu and footer */
}
