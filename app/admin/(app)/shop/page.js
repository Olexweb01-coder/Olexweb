import { redirect } from 'next/navigation'
import { requireUser, ownerOnly } from '@/lib/admin/auth'
import { adminData } from '@/lib/site/shop'
import AdminShop from '@/components/admin/AdminShop'
export const metadata = { title: 'Courses & resources' }
export const dynamic = 'force-dynamic'
export default async function Page() {
  const u = await requireUser(); if (!ownerOnly(u)) redirect('/admin/more')
  return <AdminShop data={JSON.parse(JSON.stringify(await adminData()))} />
}
