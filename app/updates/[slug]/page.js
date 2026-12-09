// olexweb.com/updates/<slug>: one Directory post (Install 16)
import { postMeta, postPage } from '../../_dir/kindPages'
export const revalidate = 86400   // Install 78: once a day (publishing and edits refresh it at once)
export const dynamicParams = true
export async function generateStaticParams() { return [] }
export const generateMetadata = postMeta('update')
export default postPage('update')
