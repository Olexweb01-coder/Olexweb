import { requireUser, ownerOnly } from '@/lib/admin/auth'
import { redirect } from 'next/navigation'
import Nudges from '@/components/admin/Nudges'
export const metadata = { title: 'Meet notifications' }
export const dynamic = 'force-dynamic'
export default async function NudgesPage() {
  const u = await requireUser(); if (!ownerOnly(u)) redirect('/admin/overview')
  return <Nudges />
}
