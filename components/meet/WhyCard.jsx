'use client'
// The card that explains why something can't work and how to fix it (see why.js: showWhy).
import { useEffect, useState } from 'react'
import { APK } from './why'

export default function WhyCard() {
  const [card, setCard] = useState(null)
  useEffect(() => {
    const on = (e) => setCard(e.detail || null)
    window.addEventListener('meet-why', on)
    // Meet was just added from Chrome's own menu on Android: that version can't do everything, so offer the real app at once
    const added = () => { const u = navigator.userAgent; if (/Android/i.test(u) && !/OlexwebMeetApp\//.test(u)) setCard({ title: 'Get the full Meet app too', text: 'What Chrome added is a lighter version of Meet. The free Meet app can also share your screen, keep calls going with the screen off and open meeting links by itself. Once it’s installed, you can remove the Chrome one.', actions: [{ label: 'Download the Meet app', href: APK, primary: true }] }) }
    window.addEventListener('appinstalled', added)
    return () => { window.removeEventListener('meet-why', on); window.removeEventListener('appinstalled', added) }
  }, [])
  useEffect(() => {
    if (!card) return
    const k = (e) => { if (e.key === 'Escape') setCard(null) }
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [card])
  if (!card) return null
  const close = () => setCard(null)
  const acts = card.actions || []
  const btn = (a, i) => {
    const style = a.primary
      ? { display: 'block', width: '100%', boxSizing: 'border-box', textAlign: 'center', background: '#8fe36a', color: '#0a0b0a', fontWeight: 700, fontSize: 16, padding: '13px 16px', borderRadius: 14, textDecoration: 'none', border: 0, fontFamily: 'inherit', cursor: 'pointer', marginTop: 8 }
      : { display: 'block', width: '100%', boxSizing: 'border-box', textAlign: 'center', background: 'none', color: '#eef3ea', fontWeight: 600, fontSize: 15, padding: '12px 16px', borderRadius: 14, border: '1px solid #2f362c', fontFamily: 'inherit', cursor: 'pointer', marginTop: 8 }
    return a.href
      ? <a key={i} href={a.href} style={style} onClick={close}>{a.label}</a>
      : <button key={i} type="button" style={style} onClick={() => { close(); try { a.run && a.run() } catch {} }}>{a.label}</button>
  }
  return (
    <div className="mt-why" role="dialog" aria-modal="true" aria-label={card.title} onClick={(e) => { if (e.target === e.currentTarget) close() }}
      style={{ position: 'fixed', inset: 0, zIndex: 2147482500, background: 'rgba(5,6,5,.72)', display: 'grid', placeItems: 'center', padding: 16, overflowY: 'auto' }}>
      <div style={{ width: '100%', maxWidth: 380, background: '#151815', border: '1px solid #2a3028', borderRadius: 18, padding: '20px 20px 12px', color: '#eef3ea', fontFamily: 'mona, system-ui, -apple-system, "Segoe UI", Roboto, sans-serif', boxShadow: '0 12px 40px rgba(0,0,0,.5)' }}>
        <b style={{ fontSize: 18, lineHeight: 1.3, display: 'block' }}>{card.title}</b>
        <p style={{ margin: '8px 0 0', color: '#b9c3b4', fontSize: 15, lineHeight: 1.45 }}>{card.text}</p>
        {card.steps && card.steps.length ? (
          <ol style={{ margin: '12px 0 0', paddingLeft: 22, color: '#eef3ea', fontSize: 14.5, lineHeight: 1.45 }}>
            {card.steps.map((s, i) => <li key={i} style={{ marginTop: i ? 6 : 0 }}>{s}</li>)}
          </ol>
        ) : null}
        <div style={{ marginTop: 14 }}>{acts.map(btn)}</div>
        <button type="button" onClick={close} style={{ display: 'block', width: '100%', marginTop: 4, fontFamily: 'inherit', background: 'none', border: 0, color: '#a9b3a4', fontSize: 15, padding: 12, cursor: 'pointer' }}>{acts.length ? 'Not now' : 'OK'}</button>
      </div>
    </div>
  )
}
