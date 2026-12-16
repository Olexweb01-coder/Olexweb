// The after-meeting "connect with the creator" card (lib/meet/connect.js): on or off, the name and the WhatsApp link.
import { NextResponse } from 'next/server'
import { connectCard } from '@/lib/meet/connect'
export const dynamic = 'force-dynamic'
export async function GET() {
  const c = await connectCard().catch(() => ({ on: false }))
  return NextResponse.json(c, { headers: { 'cache-control': 'public, max-age=300' } })
}
