// A meeting's watermark (Pro): the host's logo, a photo or a line of text, shown to everyone in the room either faintly
// behind everyone (style 'bg') or small in the top corner (style 'corner'), and drawn into the host's video recording.
// Stored on the meeting: mark = { kind: 'image' | 'text', text, style, fade, v } and mark_data = the picture (base64).
import 'server-only'
import { q, one } from './db'
import { Refused } from '@/lib/admin/content'
import { readImage, imageType } from './home'

const clean = (s, n) => String(s || '').replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim().slice(0, n)
export const publicMark = (mark, code) => {
  if (!mark || !mark.kind) return null
  return { kind: mark.kind, text: mark.kind === 'text' ? mark.text : '', style: mark.style, fade: mark.fade, ...(mark.kind === 'image' ? { src: `/api/meet/mark/${code}?v=${mark.v}` } : {}) }
}
export async function getMark(code) {
  const r = await one('select code, mark from meetings where code = $1', [String(code || '')])
  return { mark: r ? publicMark(r.mark, r.code) : null }
}
export async function setMark(code, b, meet) {
  if (b.get) return getMark(code)
  const m = await one('select code, host_user, ended_at, mark, mark_data is not null as has_img from meetings where code = $1', [String(code || '')])
  if (!m) throw new Refused('That meeting doesn’t exist.', 404)
  if (m.ended_at) throw new Refused('This meeting has ended.')
  const { proById } = await import('./plans')
  if (!(meet && meet.role === 'owner') && !(await proById(m.host_user))) throw new Refused('Watermarks are for Pro hosts. Go Pro to add your logo.', 402)
  const kind = ['image', 'text', 'off'].includes(b.kind) ? b.kind : 'off'
  if (kind === 'off') { await q('update meetings set mark = null, mark_data = null where code = $1', [m.code]); return { ok: true, mark: null } }
  const style = b.style === 'corner' ? 'corner' : 'bg'
  const fade = Math.min(100, Math.max(5, Math.round(Number(b.fade) || (style === 'bg' ? 15 : 80))))
  const text = clean(b.text, 60)
  if (kind === 'text' && !text) throw new Refused('Type the words for your watermark.')
  let data = null
  if (kind === 'image' && b.data) data = readImage(b.data, 400_000)
  if (kind === 'image' && !data && !m.has_img) throw new Refused('Choose a logo or photo.')
  const mark = { kind, text: kind === 'text' ? text : '', style, fade, v: Date.now().toString(36) }
  if (data) await q('update meetings set mark = $2, mark_data = $3 where code = $1', [m.code, JSON.stringify(mark), data])
  else await q(`update meetings set mark = $2${kind === 'text' ? ', mark_data = null' : ''} where code = $1`, [m.code, JSON.stringify(mark)])
  return { ok: true, mark: publicMark(mark, m.code) }
}
// the picture, for anyone with the meeting's code (everyone in the room sees it anyway)
export async function markImage(code) {
  const r = await one('select mark_data from meetings where code = $1', [String(code || '')])
  if (!r || !r.mark_data) return null
  const buf = Buffer.from(r.mark_data, 'base64')
  return { buf, type: imageType(buf) || 'image/png' }
}
