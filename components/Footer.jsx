import Link from 'next/link'
import { site } from '@/content/site'
import { VERIFIED_HTML } from '@/lib/site/badge'   // Install 73: the ScamAdviser badge
export default function Footer() {
  return (
    <footer className="footer">
      <span>© {new Date().getFullYear()} Olexweb. Built by <Link href="/about">Olaitan Adebayo</Link>.</span>
      <span><a href={'mailto:' + site.email}>{site.email}</a> · <a href={'tel:' + site.phone}>{site.phoneDisplay}</a> · <a href={site.whatsapp} target="_blank" rel="noopener">WhatsApp</a> · <a href="https://contra.com/olexweb01" target="_blank" rel="noopener">Hire on Contra</a></span>
      <span><a href="/tools?kind=tool">Tools</a> · <a href="/tools">Directory</a> · <a href="/updates">Updates</a> · <a href="/olex-ai">Olex AI</a> · <a href="/apps">Apps and products</a></span>
      <span style={{ flexBasis: '100%' }} dangerouslySetInnerHTML={{ __html: VERIFIED_HTML }} />
    </footer>
  )
}
