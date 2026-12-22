// A meeting's flyer (1200 × 630): the picture WhatsApp and other apps show when any meeting's link is shared (free, with
// the Olexweb Meet logo, so every share shows Meet), and a download hosts can post anywhere. Title, time, host, a button.
import { ImageResponse } from 'next/og'
import fs from 'node:fs'
import path from 'node:path'
import { flyer, flyerFace } from '@/lib/meet/pro'
import { MARK_PNG } from '@/lib/brandMark'
export const dynamic = 'force-dynamic'
let FONTS = null
const fonts = () => (FONTS ||= [500, 800].map((w) => ({ name: 'Inter', data: fs.readFileSync(path.join(process.cwd(), 'lib/fonts', `inter-latin-${w}-normal.woff`)), weight: w, style: 'normal' })))
export async function GET(request, { params }) {
  const f = await flyer(String(params.code || '').toLowerCase()).catch(() => null)
  if (!f) return new Response('Not found', { status: 404 })
  const when = f.startsAt ? new Date(f.startsAt).toLocaleString('en-GB', { weekday: 'long', day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit', timeZone: 'Africa/Lagos' }) + ' · Lagos time' : 'Join with the link'
  const title = String(f.title).slice(0, 90), big = title.length > 42 ? 58 : 72
  const draw = (face) => new ImageResponse((<div style={{ width: 1200, height: 630, display: 'flex', flexDirection: 'column', justifyContent: 'space-between', padding: 70, background: 'radial-gradient(circle at 100% 30%, #2f5529 0%, #142114 40%, #0a0b0a 75%)', color: '#f2efe9', fontFamily: 'Inter' }}>
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 16 }}><img src={MARK_PNG} width={42} height={48} alt="" /><div style={{ display: 'flex', fontSize: 30, fontWeight: 800 }}>Olexweb<span style={{ color: '#8fe36a', marginLeft: 10 }}>Meet</span></div></div>
      <div style={{ display: 'flex', padding: '10px 22px', borderRadius: 999, border: '2px solid rgba(143,227,106,.6)', color: '#8fe36a', fontSize: 24, fontWeight: 800 }}>{f.mode === 'audio' ? 'AUDIO CALL' : 'VIDEO MEETING'}{f.locked ? ' · ENCRYPTED' : ''}</div>
    </div>
    <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <div style={{ display: 'flex', fontSize: big, fontWeight: 800, lineHeight: 1.08, letterSpacing: -1.5 }}>{title}</div>
      <div style={{ display: 'flex', fontSize: 30, color: 'rgba(242,239,233,.75)' }}>{when}</div>
    </div>
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 16 }}>{face ? <img src={face} width={64} height={64} style={{ borderRadius: 32 }} /> : <div style={{ display: 'flex', width: 64, height: 64, borderRadius: 32, background: '#1d261c', alignItems: 'center', justifyContent: 'center', fontSize: 30, fontWeight: 800, color: '#8fe36a' }}>{(f.host || 'O').slice(0, 1)}</div>}
        <div style={{ display: 'flex', flexDirection: 'column' }}><div style={{ display: 'flex', fontSize: 22, color: 'rgba(242,239,233,.6)' }}>Hosted by</div><div style={{ display: 'flex', fontSize: 30, fontWeight: 800 }}>{String(f.host).slice(0, 40)}</div></div></div>
      <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: 10 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 12, padding: '16px 34px', borderRadius: 999, background: f.cta === 'ended' ? '#3a3f39' : f.cta === 'live' ? '#e5484d' : '#8fe36a', color: f.cta === 'ended' || f.cta === 'live' ? '#fff' : '#0a0b0a', fontSize: 32, fontWeight: 800 }}>{f.cta === 'live' ? '● ENTER NOW' : f.cta === 'register' ? 'REGISTER NOW' : f.cta === 'soon' ? 'SAVE THE LINK' : f.cta === 'ended' ? 'THIS MEETING HAS ENDED' : 'JOIN NOW'}</div>
        <div style={{ display: 'flex', fontSize: 22, color: 'rgba(242,239,233,.7)' }}>{f.cta === 'live' ? 'The meeting has started · ' : ''}No account needed to join</div>
      </div>
    </div>
  </div>), { width: 1200, height: 630, fonts: fonts() })
  // a photo that can't be read never costs the whole picture: it's drawn again with the host's initial
  const face = await flyerFace(f), pic = (face && await draw(face).arrayBuffer().catch(() => null)) || await draw(null).arrayBuffer()
  const dl = new URL(request.url).searchParams.has('download')
  return new Response(pic, { headers: { 'Content-Type': 'image/png', 'Cache-Control': 'public, max-age=300', ...(dl ? { 'Content-Disposition': `attachment; filename="flyer-${params.code}.png"` } : {}) } })
}
