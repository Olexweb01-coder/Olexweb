// My library: sign out (POST from the library page's button).
import { NextResponse } from 'next/server'
import { clearLibrary } from '@/lib/site/mylibrary'
import { mainOrigin } from '@/lib/site/meet'
export const dynamic = 'force-dynamic'
export async function POST() { const res = NextResponse.redirect(mainOrigin() + '/library', 303); res.cookies.set(clearLibrary()); return res }
