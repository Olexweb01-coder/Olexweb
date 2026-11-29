'use client'
// A meeting's watermark (Pro), Install 68: the layer everyone sees in the room (faint over everyone, or small in the top
// corner) and the host's editor with a live preview. Inline styles, so the room and the app draw it the same way.
// The host's video recording draws the same layer (recorder.js reads .mt-mark from the stage).
import { useEffect, useState } from 'react'
import { api, Sheet, Field } from './app/ui'

export function MarkLayer({ mark }) {
  if (!mark || !mark.kind) return null
  const bg = mark.style !== 'corner', op = Math.min(1, Math.max(0.05, (Number(mark.fade) || (bg ? 15 : 80)) / 100))
  const box = bg ? { position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', pointerEvents: 'none', zIndex: 4, opacity: op, padding: 16 }
    : { position: 'absolute', top: 10, right: 10, pointerEvents: 'none', zIndex: 4, opacity: op, maxWidth: '40%' }
  const body = mark.kind === 'image'
    ? <img src={mark.src} alt="" style={bg ? { maxWidth: '55%', maxHeight: '55%', objectFit: 'contain' } : { display: 'block', maxWidth: 120, maxHeight: 56, objectFit: 'contain' }} />
    : <span style={bg ? { fontSize: 'clamp(18px, 8cqw, 110px)', fontWeight: 800, color: '#fff', textAlign: 'center', lineHeight: 1.1, wordBreak: 'break-word' }
      : { display: 'block', fontSize: 15, fontWeight: 700, color: '#fff', background: 'rgba(0,0,0,.4)', padding: '4px 10px', borderRadius: 8, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{mark.text}</span>
  return <div className="mt-mark" data-style={bg ? 'bg' : 'corner'} data-kind={mark.kind} data-fade={op} aria-hidden="true" style={box}>{body}</div>
}

// a picture from the host's device, made small enough to store (at most 900 px, under 400 KB)
async function shrink(file) {
  const url = URL.createObjectURL(file)
  try {
    const img = await new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => no(new Error('That file isn’t a picture.')); i.src = url })
    let max = 900
    for (let k = 0; k < 4; k++, max = Math.round(max * 0.7)) {
      const s = Math.min(1, max / Math.max(img.width, img.height)), c = document.createElement('canvas')
      c.width = Math.max(1, Math.round(img.width * s)); c.height = Math.max(1, Math.round(img.height * s))
      c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
      let d = c.toDataURL('image/webp', 0.85); if (!d.startsWith('data:image/webp')) d = c.toDataURL('image/png')
      if (d.length * 0.75 < 390_000) return d
    }
    throw new Error('That picture is too big. Try a smaller one.')
  } finally { URL.revokeObjectURL(url) }
}

const Seg = ({ value, options, onChange, label }) => <div className="seg" role="group" aria-label={label}>{options.map(([k, l]) => <button key={k} type="button" aria-pressed={value === k} onClick={() => onChange(k)}>{l}</button>)}</div>

export function MarkSheet({ meeting, locked, onClose, toast }) {
  const [m, setM] = useState(null), [busy, setBusy] = useState(false), [err, setErr] = useState('')
  useEffect(() => { api('/api/meet/mine', { action: 'mark', code: meeting.code, get: true }).then((r) => { const x = r.mark; setM(x ? { ...x, data: null } : { kind: 'off', style: 'bg', fade: 15, text: '' }) }).catch((e) => setErr(e.message)) }, [meeting.code])
  if (!m) return <Sheet title="Watermark" onClose={onClose}>{err ? <p role="alert" style={{ color: '#ff8f8f', margin: 0 }}>{err}</p> : <p className="dim">Loading…</p>}</Sheet>
  const set = (o) => setM((x) => ({ ...x, ...o }))
  const preview = m.kind === 'off' ? null : { ...m, src: m.data || m.src, text: m.text || (m.kind === 'text' ? 'Your text' : '') }
  async function pick(e) { const f = e.target.files && e.target.files[0]; if (!f) return; setErr(''); try { const d = await shrink(f); set({ data: d, src: d }) } catch (x) { setErr(x.message) } }
  async function save() {
    setBusy(true); setErr('')
    try { await api('/api/meet/mine', { action: 'mark', code: meeting.code, kind: m.kind, text: m.text, style: m.style, fade: m.fade, ...(m.data ? { data: m.data } : {}) }); toast(m.kind === 'off' ? 'Watermark removed.' : 'Watermark saved. People who join from now on see it.'); onClose() }
    catch (x) { setErr(x.message) } finally { setBusy(false) }
  }
  return (<Sheet title={`Watermark: ${meeting.title}`} onClose={onClose} wide>
    <div className="stack">
      {locked ? <p className="dim">Watermarks are part of Pro. Go Pro to put your logo on your meetings.</p> : null}
      <Seg label="What to show" value={m.kind} onChange={(k) => set({ kind: k })} options={[['off', 'Nothing'], ['image', 'Logo or photo'], ['text', 'Text']]} />
      {m.kind === 'image' ? <Field label="Logo or photo" hint="PNG with a see-through background looks best for logos."><input className="in" type="file" accept="image/png,image/jpeg,image/webp" onChange={pick} /></Field> : null}
      {m.kind === 'text' ? <Field label="Text"><input className="in" maxLength={60} value={m.text || ''} onChange={(e) => set({ text: e.target.value })} placeholder="Grace Academy" /></Field> : null}
      {m.kind !== 'off' ? <>
        <Seg label="Where" value={m.style} onChange={(k) => set({ style: k, fade: k === 'bg' ? 15 : 80 })} options={[['bg', 'Faint, over everyone'], ['corner', 'Small, in the top corner']]} />
        <Field label={`How strong: ${m.fade}%`}><input type="range" min={5} max={100} step={5} value={m.fade} onChange={(e) => set({ fade: Number(e.target.value) })} /></Field>
      </> : null}
      <div aria-label="Preview" style={{ position: 'relative', aspectRatio: '16 / 9', borderRadius: 14, overflow: 'hidden', background: '#0a0b0a', containerType: 'size', display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6, padding: 6 }}>
        {['#8fe36a', '#6cc4ff', '#ff9b7a', '#b9a3ff'].map((c, i) => <div key={i} style={{ background: '#1d211c', borderRadius: 10, display: 'flex', alignItems: 'center', justifyContent: 'center' }}><span style={{ width: 44, height: 44, borderRadius: 22, background: c, color: '#0a0b0a', fontWeight: 800, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>{'ABCD'[i]}</span></div>)}
        <MarkLayer mark={preview} />
      </div>
      <small className="dim">Preview. Everyone in the meeting sees it, and it’s in your video recording. People already in the call see a change when they rejoin.</small>
      {err ? <p role="alert" style={{ color: '#ff8f8f', margin: 0 }}>{err}</p> : null}
      <div className="row-btns"><button className="btn go" disabled={busy || (locked && m.kind !== 'off')} onClick={save}>{busy ? 'Saving…' : 'Save'}</button><button type="button" className="btn quiet" onClick={onClose}>Cancel</button></div>
    </div>
  </Sheet>)
}
