// olexweb.com/updates: every live post of this kind (Install 16)
import { listMeta, listPage } from '../_dir/kindPages'
export const revalidate = 3600   // Install 78: once an hour (new posts refresh it at once)
export const metadata = listMeta('update')
export default listPage('update')
