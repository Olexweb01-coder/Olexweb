'use client'
// Live captions (Pro). The host turns them on for the meeting; then each speaker's own browser turns their speech into
// text (the browser's speech recognition, no Olexweb server) and sends it to everyone as small messages (topic 'cc').
// Honest limits, also said in the FAQ: speech is captioned only from Chrome or Edge on a computer (Chrome and Edge send
// the sound to Google or Microsoft to do this), never while the speaker is muted, and never in encrypted meetings.
// Phones and Safari still SEE captions; they're just not captioned when they speak (on phones the browser's speech
// recognition fights the call for the microphone).
import { useEffect, useRef, useState } from 'react'
import { showWhy, whyMedia } from './why'

const Rec = () => (typeof window === 'undefined' ? null : window.SpeechRecognition || window.webkitSpeechRecognition || null)
const isPhone = () => typeof navigator !== 'undefined' && (/Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1))
const isChromeOrEdge = () => typeof navigator !== 'undefined' && /Chrome\/|Edg\//.test(navigator.userAgent) && !/OPR\/|Brave|SamsungBrowser/.test(navigator.userAgent) && !(navigator.brave)
export const canCaption = () => !!Rec() && !isPhone() && isChromeOrEdge()
const clean = (s) => String(s || '').replace(/\s+/g, ' ').trim().slice(-300)

let told = false                                                              // once per page: why this device's words aren't captioned
function captionWhy(code) {
  if (told) return; told = true
  if (code === 'not-allowed' || code === 'audio-capture') { const e = new Error(''); e.name = code === 'not-allowed' ? 'NotAllowedError' : 'NotReadableError'; whyMedia(e, 'mic').then((w) => showWhy({ ...w, title: 'Captions can’t hear you: ' + w.title.charAt(0).toLowerCase() + w.title.slice(1) })); return }
  if (code === 'service-not-allowed') showWhy({ title: 'This browser’s speech service is off', text: 'Live captions use your browser’s own speech recognition, and it’s turned off or blocked here, so your words can’t be captioned. Everyone else’s captions still work.' })
  else if (code === 'language-not-supported') showWhy({ title: 'Captions don’t support your language here', text: 'This device can’t caption your language yet, so your words won’t show as captions. Everyone else’s captions still work.' })
}

export default function Captions({ room, lk, on, talk, hidden }) {
  const [lines, setLines] = useState([])                                     // [{ id, name, text, at }]
  const [hint, setHint] = useState(true)
  const sentAt = useRef(0), putRef = useRef(null)

  // everyone: show what others (and you) said, the last two speakers, gone after 7 seconds of quiet
  useEffect(() => {
    if (!room || !lk || !on) return
    const put = (id, name, text) => setLines((l) => [{ id, name, text, at: Date.now() }, ...l.filter((x) => x.id !== id)].slice(0, 2))
    const onData = (payload, p, kind, topic) => {
      if (topic !== 'cc' || !p) return
      let m; try { m = JSON.parse(new TextDecoder().decode(payload)) } catch { return }
      const t = clean(m && m.t); if (t) put(p.identity, p.name || 'Someone', t)
    }
    room.on(lk.RoomEvent.DataReceived, onData)
    putRef.current = put
    const tick = setInterval(() => setLines((l) => l.filter((x) => Date.now() - x.at < 7000)), 1000)
    const h = setTimeout(() => setHint(false), 10_000)
    return () => { room.off(lk.RoomEvent.DataReceived, onData); putRef.current = null; clearInterval(tick); clearTimeout(h); setLines([]) }
  }, [room, lk, on])

  // the speaker: only while captions are on, this device can caption, and their mic is on
  useEffect(() => {
    const R = Rec()
    if (!room || !on || !talk || !R || !canCaption()) return
    let stopped = false, r = null, fails = 0
    const me = room.localParticipant
    const send = (t, final) => {
      const now = Date.now(); if (!final && now - sentAt.current < 350) return
      sentAt.current = now
      if (putRef.current) putRef.current(me.identity, me.name || 'You', t)
      me.publishData(new TextEncoder().encode(JSON.stringify({ t, f: final ? 1 : 0 })), { reliable: !!final, topic: 'cc' }).catch(() => {})
    }
    const start = () => {
      if (stopped) return
      r = new R(); r.continuous = true; r.interimResults = true; r.lang = navigator.language || 'en-US'
      r.onresult = (e) => { fails = 0; const x = e.results[e.results.length - 1]; const t = clean(x && x[0] && x[0].transcript); if (t) send(t, x.isFinal) }
      r.onerror = (e) => { if (e.error === 'not-allowed' || e.error === 'service-not-allowed' || e.error === 'audio-capture') { stopped = true; captionWhy(e.error) } else fails++ }
      r.onend = () => { if (!stopped && fails < 5) setTimeout(start, 300) }     // Chrome stops after a silence: start again
      try { r.start() } catch { /* already running */ }
    }
    start()
    return () => { stopped = true; if (r) { r.onend = null; try { r.abort() } catch {} } }
  }, [room, on, talk])

  if (!on || hidden) return null
  return (<div className="mt-cc" role="log" aria-live="polite" aria-label="Live captions">
    {lines.length ? lines.slice().reverse().map((l) => <p key={l.id}><b>{l.name}</b> {l.text}</p>)
      : hint ? <p className="mt-cc-hint">Live captions are on. Speech is captioned from Chrome or Edge on a computer.</p> : null}
  </div>)
}
