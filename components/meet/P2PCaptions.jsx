'use client'
// Live captions in peer-to-peer calls. These calls are always end-to-end encrypted, so speech is turned into text ONLY on
// the speaker's own device (the browser's on-device speech recognition, which sends nothing to Google or anyone). The
// text then goes to the others over the call's own encrypted link between devices. A device that can't caption on the
// device itself (older browsers, phones, Safari) still SEES everyone's captions; its own speech just isn't captioned.
// Chrome may need a one-time language download first: the speaker taps "Caption my speech" for that.
import { useEffect, useRef, useState } from 'react'
import { showWhy, whyMedia } from './why'

const Rec = () => (typeof window === 'undefined' ? null : window.SpeechRecognition || window.webkitSpeechRecognition || null)
const isPhone = () => typeof navigator !== 'undefined' && (/Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1))
const lang = () => (typeof navigator !== 'undefined' && navigator.language) || 'en-US'
const clean = (s) => String(s || '').replace(/\s+/g, ' ').trim().slice(-300)

// 'available' | 'downloadable' | 'downloading' | 'unavailable' for captioning on this device without sending sound anywhere
export async function localCaptions() {
  const R = Rec()
  if (!R || typeof R.available !== 'function' || isPhone()) return 'unavailable'
  try { return await R.available({ langs: [lang()], processLocally: true }) } catch { return 'unavailable' }
}
async function installLocal() { const R = Rec(); try { return !!(R && R.install && await R.install({ langs: [lang()], processLocally: true })) } catch { return false } }

let told = false                                                              // once per page: why this device's words aren't captioned
function captionWhy(code) {
  if (told) return; told = true
  if (code === 'not-allowed' || code === 'audio-capture') { const e = new Error(''); e.name = code === 'not-allowed' ? 'NotAllowedError' : 'NotReadableError'; whyMedia(e, 'mic').then((w) => showWhy({ ...w, title: 'Captions can’t hear you: ' + w.title.charAt(0).toLowerCase() + w.title.slice(1) })); return }
  if (code === 'service-not-allowed') showWhy({ title: 'This browser’s speech service is off', text: 'Live captions use your browser’s own speech recognition, and it’s turned off or blocked here, so your words can’t be captioned. Everyone else’s captions still work.' })
  else if (code === 'language-not-supported') showWhy({ title: 'Captions don’t support your language here', text: 'This device can’t caption your language yet, so your words won’t show as captions. Everyone else’s captions still work.' })
}

export default function P2PCaptions({ call, on, talk, hidden, myName = 'You' }) {
  const [lines, setLines] = useState([])                                     // [{ id, name, text, at }]
  const [can, setCan] = useState('')                                         // this device: on-device captioning state
  const [getting, setGetting] = useState(false)
  const sentAt = useRef(0)

  // everyone: show what others (and you) said, the last two speakers, gone after 7 seconds of quiet
  useEffect(() => {
    if (!call || !on) return
    const put = (id, name, text) => setLines((l) => [{ id, name, text, at: Date.now() }, ...l.filter((x) => x.id !== id)].slice(0, 2))
    const off = call.onCaption((d) => { const t = clean(d.text); if (t) put(d.id, d.name, t) })
    call.putMine = (t) => put(call.me, myName, t)
    const tick = setInterval(() => setLines((l) => l.filter((x) => Date.now() - x.at < 7000)), 1000)
    localCaptions().then(setCan)
    return () => { off(); call.putMine = null; clearInterval(tick); setLines([]) }
  }, [call, on, myName])

  // the speaker: only while captions are on, this device can caption on the device, and their mic is on
  useEffect(() => {
    const R = Rec()
    if (!call || !on || !talk || !R || can !== 'available') return
    let stopped = false, r = null, fails = 0
    const send = (t, final) => {
      const now = Date.now(); if (!final && now - sentAt.current < 350) return
      sentAt.current = now
      if (call.putMine) call.putMine(t)
      call.caption(t, final)
    }
    const start = () => {
      if (stopped) return
      r = new R(); r.continuous = true; r.interimResults = true; r.lang = lang(); r.processLocally = true   // never leaves the device
      r.onresult = (e) => { fails = 0; const x = e.results[e.results.length - 1]; const t = clean(x && x[0] && x[0].transcript); if (t) send(t, x.isFinal) }
      r.onerror = (e) => { if (['not-allowed', 'service-not-allowed', 'audio-capture', 'language-not-supported'].includes(e.error)) { stopped = true; captionWhy(e.error) } else fails++ }
      r.onend = () => { if (!stopped && fails < 5) setTimeout(start, 300) }     // it stops after a silence: start again
      try { r.start() } catch { /* already running */ }
    }
    start()
    return () => { stopped = true; if (r) { r.onend = null; try { r.abort() } catch {} } }
  }, [call, on, talk, can])

  const getIt = async () => { setGetting(true); await installLocal(); setCan(await localCaptions()); setGetting(false) }
  if (!on || hidden) return null
  return (<div className="mt-cc" role="log" aria-live="polite" aria-label="Live captions">
    {lines.length ? lines.slice().reverse().map((l) => <p key={l.id}><b>{l.name}</b> {l.text}</p>)
      : <p className="mt-cc-hint">Live captions are on. Speech is turned into text on each speaker’s own device, so the call stays private.</p>}
    {talk && (can === 'downloadable' || can === 'downloading') ? <p className="mt-cc-hint"><button className="mt-link" disabled={getting || can === 'downloading'} onClick={getIt}>{getting || can === 'downloading' ? 'Getting captions ready…' : 'Caption my speech'}</button> (a one-time download for this browser)</p>
      : talk && can === 'unavailable' ? <p className="mt-cc-hint">Your speech can’t be captioned on this device. Use Chrome on a computer for that. You still see everyone else’s.</p> : null}
  </div>)
}
