'use client'
// "Download the app" on the Meet website (Android: the app in one tap; computers: how to get it onto a phone; iPhone and
// inside the app itself: nothing). Decided on the device, so the page itself stays the same for everyone.
import { useEffect, useState } from 'react'
import { appVersion } from '@/lib/meet/appVersion'

export default function AppButton({ base = '' }) {
  const [kind, setKind] = useState(null)
  useEffect(() => {
    const ua = navigator.userAgent
    if (appVersion(ua) || /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)) return   // inside the app, or an Apple phone/tablet
    setKind(/Android/i.test(ua) ? 'android' : 'computer')
  }, [])
  if (!kind) return null
  const icon = <svg className="ico" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 3v12M7 10l5 5 5-5M5 21h14" /></svg>
  return kind === 'android'
    ? <div className="cta" style={{ marginTop: 14 }}><a className="btn" href="/app.apk" download="olexweb-meet.apk">{icon}Download the Android app</a></div>
    : <p style={{ marginTop: 14, fontSize: 15, opacity: 0.85 }}>Using Android? <a href={(base || '') + '/download'} style={{ color: '#8fe36a', fontWeight: 700 }}>Get the Meet app on your phone</a></p>
}
