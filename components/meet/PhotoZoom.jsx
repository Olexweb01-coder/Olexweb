'use client'
// Tap a profile photo anywhere in Meet to see it large, still round. A tap outside the photo (or Esc) closes it.
// Photos that sit inside a link or button keep doing what they did (open a profile, a menu, a picker).
import { useEffect, useState } from 'react'

const PHOTO = 'img.av, img.mav, img.pf2-av, img.pb-av, img.mt-pic, .ring > img, img[data-zoom]'
const BUSY = 'a, button, label, summary, [role="button"], [role="link"], [contenteditable]'
// Google profile photos come small (=s96-c); ask for a bigger copy of the same picture.
const bigger = (src) => src.replace(/=s\d{2,3}(-c)?$/, '=s800$1')

export default function PhotoZoom() {
  const [src, setSrc] = useState(null)
  const [alt, setAlt] = useState(null)
  useEffect(() => {
    const onClick = (e) => {
      const img = e.target
      if (!(img instanceof HTMLImageElement) || !img.matches(PHOTO) || img.closest(BUSY)) return
      if (!img.currentSrc && !img.src) return
      const s = img.currentSrc || img.src
      setAlt(s); setSrc(bigger(s))
    }
    document.addEventListener('click', onClick)
    return () => document.removeEventListener('click', onClick)
  }, [])
  useEffect(() => {
    if (!src) return
    const key = (e) => { if (e.key === 'Escape') setSrc(null) }
    window.addEventListener('keydown', key)
    return () => window.removeEventListener('keydown', key)
  }, [src])
  if (!src) return null
  return (
    <div role="dialog" aria-modal="true" aria-label="Profile photo" onClick={(e) => { if (e.target === e.currentTarget) setSrc(null) }}
      style={{ position: 'fixed', inset: 0, zIndex: 2147483000, background: 'rgba(5,6,5,.82)', display: 'grid', placeItems: 'center', animation: 'pz-in .16s ease-out' }}>
      <style>{'@keyframes pz-in{from{opacity:0}to{opacity:1}}@keyframes pz-grow{from{transform:scale(.6)}to{transform:scale(1)}}'}</style>
      <img src={src} alt="" referrerPolicy="no-referrer" onError={() => { if (alt && src !== alt) setSrc(alt) }}
        style={{ width: 'min(82vw, 72vh, 520px)', height: 'min(82vw, 72vh, 520px)', borderRadius: '50%', objectFit: 'cover', boxShadow: '0 12px 48px rgba(0,0,0,.6)', border: '3px solid rgba(255,255,255,.12)', background: '#1f2a1c', animation: 'pz-grow .18s ease-out' }} />
    </div>
  )
}
