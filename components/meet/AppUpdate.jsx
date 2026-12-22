'use client'
// Older Meet Android apps (from meet.olexweb.com) can't update themselves. When one of them opens a Meet page and a
// newer app exists, this shows a small note with an Update button (it downloads the new app, which installs over the
// old one, so people stay signed in). Only inside those older apps: never in a browser, never in newer apps (they
// have their own Update card), never in an app-store build, never on a meeting page, and "Later" hides it for a day.
import { useEffect, useState } from 'react'
import { appVersion } from '@/lib/meet/appVersion'

const KEY = 'olex-app-update'
const DAY = 86_400_000
const MEETING = /^\/(?:meet\/)?[a-z]{3}-[a-z]{4}-[a-z]{3}(?:\/|$)/

export default function AppUpdate() {
  const [next, setNext] = useState(null)
  useEffect(() => {
    const v = appVersion(navigator.userAgent)
    if (!v || v.kind !== 'old' || MEETING.test(location.pathname) || document.querySelector('.mt-in-room')) return
    try { if (Date.now() - Number(localStorage.getItem(KEY) || 0) < DAY) return } catch {}
    let live = true
    fetch('/api/meet/android?check=1').then((r) => r.json()).then((a) => {
      const n = a && a.ok ? Number(String(a.version || '').split('.').pop()) : 0
      if (live && n > v.code) setNext({ version: a.version, mb: a.mb })
    }).catch(() => {})
    return () => { live = false }
  }, [])
  if (!next) return null
  const later = () => { try { localStorage.setItem(KEY, String(Date.now())) } catch {} setNext(null) }
  return (
    <div role="dialog" aria-modal="true" aria-label="Update the Meet app" onClick={(e) => { if (e.target === e.currentTarget) later() }}
      style={{ position: 'fixed', inset: 0, zIndex: 2147482000, background: 'rgba(5,6,5,.7)', display: 'grid', placeItems: 'center', padding: 20 }}>
      <div style={{ width: '100%', maxWidth: 360, background: '#151815', border: '1px solid #2a3028', borderRadius: 18, padding: '20px 20px 14px', color: '#eef3ea', fontFamily: 'mona, system-ui, -apple-system, "Segoe UI", Roboto, sans-serif', boxShadow: '0 12px 40px rgba(0,0,0,.5)' }}>
        <b style={{ fontSize: 18, display: 'block' }}>A new version of the Meet app is ready</b>
        <p style={{ margin: '8px 0 16px', color: '#a9b3a4', fontSize: 15, lineHeight: 1.45 }}>Version {next.version}{next.mb ? ` · ${next.mb} MB` : ''}. Install it over this one and you stay signed in. From then on, the app tells you about updates itself.</p>
        <a href="https://meet.olexweb.com/app.apk" onClick={() => { try { localStorage.setItem(KEY, String(Date.now())) } catch {} }}
          style={{ display: 'block', textAlign: 'center', background: '#8fe36a', color: '#0a0b0a', fontWeight: 700, fontSize: 16, padding: '14px 16px', borderRadius: 14, textDecoration: 'none' }}>Update</a>
        <button type="button" onClick={later} style={{ display: 'block', width: '100%', marginTop: 6, fontFamily: 'inherit', background: 'none', border: 0, color: '#a9b3a4', fontSize: 15, padding: 12, cursor: 'pointer' }}>Later</button>
      </div>
    </div>
  )
}
