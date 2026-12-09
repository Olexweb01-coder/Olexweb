import { requireUser, ownerOnly } from '@/lib/admin/auth'
import { redirect } from 'next/navigation'
import RecapsBoard from '@/components/admin/Recaps'
export const metadata = { title: 'Recaps' }
export const dynamic = 'force-dynamic'
export default async function Recaps() {
  const u = await requireUser(); if (!ownerOnly(u)) redirect('/admin/overview')
  return <RecapsBoard />
}
