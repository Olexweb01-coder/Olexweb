'use client'
// The meeting: a short lobby (name, mic, camera, data saver), then the room: people (video or initials with a ring that
// follows their voice), chat, raised hands, screen sharing, and the host's controls. Built for weak networks: voice is
// protected first (speech audio with redundancy and silence detection), video is 360p at most and drops to smaller
// layers on its own, only the people on screen get video, and Data saver turns other people's cameras off entirely.
// LiveKit's library loads after the page appears, so the first load stays light.
import { browserCanShare, appCanShare, startAppScreen } from './appScreen'   // screen sharing on every device
import { showWhy, sayErr, isOurs, whyMedia, whyNoShare, whyShareFailed, warnMicForRecording, whyRecordFailed, whyOffline } from './why'   // what went wrong, in plain words, with the way out
import WhyCard from './WhyCard'
import { useShareZoom, ZoomBar } from './ShareZoom'                     // zoom into a shared screen
import BackButton from './BackButton'
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useLive, PollCard, PollMaker, QAPanel } from './Live'                // Install D: polls, quizzes, webinar Q&A
import ProSheet from './ProSheet'                                              // a locked Pro feature: what it is and how to unlock it
import { waText, waOpen } from './waInvite'                                  // WhatsApp invites
import Captions from './Captions'
import { MarkLayer } from './Mark'                                         // the meeting's watermark (Pro)                                           // live captions (Pro)
import { MeetRecorder, canMp3, canRecord, pendingRecordings, saveRecording, discardRecording, fileName, resumable } from './recorder'
import { heldFor, finishHeld } from './recHold'
import { HOST_HOLD_MS } from './p2p/engine'
import { keepWords, NotesPanel } from './Guests'
import { MiniWindow, canMini, callControls, callState } from './pip'
import DataMeter from './DataMeter'                                         // how much data this call has used
import P2PRoom from './P2PRoom'                                             // stage 1: peer-to-peer test calls
import { deviceKey, p2pSupported } from './p2p/engine'
import { keepAlive, onPhone, backGuard, app as meetApp } from './keepalive'
import { saved as savedFx, remember as rememberFx, setNoise, setBlur, canCleanNoise, canBlur } from './effects'

const SAVED_NAME = 'olexweb-meet-name'
// on the Meet app (meet.olexweb.com) a meeting is /abc-defg-hij; on the main site it's /meet/abc-defg-hij
// iPhone and iPad (newer iPads say "Mac" but have touch): Apple pauses a web page's microphone when you leave the browser
const onApple = () => typeof navigator !== 'undefined' && (/iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1))
const onMeetApp = () => typeof location !== 'undefined' && location.hostname.startsWith('meet.')
const hereLink = (code) => `${location.origin}${onMeetApp() ? '' : '/meet'}/${code}`
const MAX_TILES = 20, PHONE_TILES = 8, BIG_MEETING = 30                                        // Install 59: up to 4 rows of 5 on a computer, 4 rows of 2 on a phone
const I = {
  mic: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21" /></svg>,
  micOff: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 9.5V6a3 3 0 0 0-5.6-1.5M9 9v2a3 3 0 0 0 4.6 2.5M5.5 11a6.5 6.5 0 0 0 10.4 5.2M18.5 11c0 .8-.1 1.5-.4 2.2M12 17.5V21M4 4l16 16" /></svg>,
  cam: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="6.5" width="12.5" height="11" rx="2.5" /><path d="M15.5 10.5 21 7.5v9l-5.5-3" /></svg>,
  camOff: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 6.5h5a2.5 2.5 0 0 1 2.5 2.5v4.5M15.5 10.5 21 7.5v9l-3.5-2M13 17.5H5.5A2.5 2.5 0 0 1 3 15V9a2.5 2.5 0 0 1 1.5-2.3M3 3l18 18" /></svg>,
  share: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4.5" width="18" height="12.5" rx="2" /><path d="M8.5 20.5h7M12 17v3.5M12 13.5v-6M9.2 10 12 7.3l2.8 2.7" /></svg>,
  hand: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 12.5V5.8a1.6 1.6 0 0 1 3.2 0V11M11.2 10.5V4.6a1.6 1.6 0 0 1 3.2 0v6M14.4 10.6V6.2a1.6 1.6 0 0 1 3.2 0v7.6a7 7 0 0 1-7 7h-.6a6.5 6.5 0 0 1-5.3-2.8l-2.4-3.5a1.5 1.5 0 0 1 2.3-1.9L8 15" /></svg>,
  chat: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20.5 12a7.8 7.8 0 0 1-11.3 7L4 20l1.1-4.6A8.5 8.5 0 1 1 20.5 12z" /></svg>,
  people: <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="9" cy="8.5" r="3.5" /><path d="M2.5 20a6.5 6.5 0 0 1 13 0M15.5 5.2a3.5 3.5 0 0 1 0 6.6M18 14.3a6.5 6.5 0 0 1 3.5 5.7" /></svg>,
  leaf: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 19c0-8 5.5-13.5 15-14-.4 9.6-6 15-14 15M5 19l7-7" /></svg>,
  leave: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3.5 13.5c4.7-4 12.3-4 17 0l-1.8 2.6-3.3-1.2V12a12 12 0 0 0-6.8 0v2.9l-3.3 1.2z" /></svg>,
  link: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10 14a4.5 4.5 0 0 0 6.4 0l3-3a4.5 4.5 0 0 0-6.4-6.4l-1 1M14 10a4.5 4.5 0 0 0-6.4 0l-3 3a4.5 4.5 0 0 0 6.4 6.4l1-1" /></svg>,
  close: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18" /></svg>,
  weak: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 18v-1M9 18v-4M14 18v-7M19 18V7" /></svg>,
  send: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 12 20 4l-5.5 16-3-6.5z" /><path d="M11.5 13.5 20 4" /></svg>,
  rec: <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8.5" /><circle cx="12" cy="12" r="4" className="mt-fill" /></svg>,
  stop: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="6.5" y="6.5" width="11" height="11" rx="2" className="mt-fill" /></svg>,
  smile: <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8.5" /><path d="M8.5 14.2a4.2 4.2 0 0 0 7 0" /><path d="M9.3 9.6h.01M14.7 9.6h.01" strokeWidth="2.6" /></svg>,
  tools: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3.5" y="3.5" width="7" height="7" rx="2" /><rect x="13.5" y="3.5" width="7" height="7" rx="2" /><rect x="3.5" y="13.5" width="7" height="7" rx="2" /><path d="M17 13.2l1 2.3 2.3 1-2.3 1-1 2.3-1-2.3-2.3-1 2.3-1z" className="mt-fill mt-gold" /></svg>,
  dots: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5.5 12h.01M12 12h.01M18.5 12h.01" strokeWidth="3" /></svg>,
  notes: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 3.5h9l3.5 3.5v13.5H6z" /><path d="M9 10h6M9 13.5h6M9 17h4" /><path d="M18 3l.7 1.6 1.6.7-1.6.7L18 7.6l-.7-1.6-1.6-.7 1.6-.7z" className="mt-fill" /></svg>,
  mini: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="5" width="18" height="14" rx="2.5" /><rect x="12" y="11.5" width="7" height="5" rx="1.2" className="mt-fill" /></svg>,
  wave: <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 12h2M8 8v8M12 5v14M16 8v8M20 11v2" /></svg>,
  blur: <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="9" r="3.5" /><path d="M5.5 20a6.5 6.5 0 0 1 13 0" /><path d="M3 5.5h.01M3 12h.01M3 18.5h.01M21 5.5h.01M21 12h.01M21 18.5h.01" strokeWidth="2.6" /></svg>,
  pause: <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="7" y="5.5" width="3.5" height="13" rx="1" className="mt-fill" /><rect x="13.5" y="5.5" width="3.5" height="13" rx="1" className="mt-fill" /></svg>,
  clock: <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8.5" /><path d="M12 7.5V12l3 2" /></svg>,
}
// quick reactions float up on everyone's screen; the picker's set covers everyday chat
export const REACTIONS = ['👍', '👏', '😂', '❤️', '🎉', '😮']
const EMOJI = ['😀', '😂', '🤣', '😊', '😍', '🥰', '😎', '🤩', '😉', '🙂', '🤔', '😮', '😅', '😢', '😭', '😡', '🥳', '😴', '🙏', '👍', '👎', '👏', '🙌', '👋',
  '💪', '🤝', '✌️', '👌', '❤️', '🔥', '✨', '🎉', '💯', '✅', '❌', '⭐', '💡', '📌', '⏰', '📎', '☕', '🍕', '🎂', '🌍', '🚀', '📈', '💰', '🇳🇬']
const ONLY_EMOJI = /^(?:\p{Extended_Pictographic}|\p{Regional_Indicator}|\u200d|\ufe0f|\s)+$/u
const initials = (n) => { const w = String(n || '?').trim().split(/\s+/).filter(Boolean); return ((w[0] || '?')[0] + (w.length > 1 ? w[w.length - 1][0] : '')).toUpperCase() }
const TONES = ['#8fe36a', '#6cc4ff', '#ff9b7a', '#b9a3ff', '#ffc85c', '#ff9fd0', '#5fe0c4']   // Install 59: brighter, around Meet green (dark letters on them)
const tone = (id) => TONES[[...String(id)].reduce((a, c) => a + c.charCodeAt(0), 0) % TONES.length]
const isHostId = (id) => String(id).startsWith('h_')
// Install 59: a profile photo, only from the sign-in services or Meet's own photos (anyone can set their own attributes,
// so any other address is ignored and nobody's browser is sent to a stranger's server)
const PIC_OK = /^(\/api\/meet\/pic\/\d{1,12}(\?v=[a-z0-9]{1,16})?|https:\/\/([a-z0-9-]+\.)*(googleusercontent\.com|licdn\.com|githubusercontent\.com|fbcdn\.net|fbsbx\.com)\/[^\s"'<>]{1,400})$/i
const picOf = (p) => { const u = p && p.attributes && p.attributes.pic; return u && PIC_OK.test(u) ? u : null }
const isCoId = (p) => !!(p && p.attributes && p.attributes.cohost === '1' && p.permissions && p.permissions.canSubscribeMetrics)   // a co-host: only the server sets this mark
const isBoss = (p) => !!p && (isHostId(p.identity) || isCoId(p))
// Install 67, audio first: may this person use a camera? Only the server sets the list (empty = everything; 1 = camera)
const camAllowed = (perms) => { const s = (perms && perms.canPublishSources) || []; return !s.length || s.includes(1) }
const clock = (ms) => { const s = Math.max(0, Math.floor(ms / 1000)), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = s % 60; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(x).padStart(2, '0') }

async function post(path, body) {
  const r = await fetch(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify(body) }).catch(() => { throw new Error(whyOffline()) })
  const j = await r.json().catch(() => ({}))
  if (!r.ok) throw Object.assign(new Error(j.error || (r.status >= 500 ? 'Something went wrong on our side. Try again in a minute.' : 'That didn’t work. Try again.')), { status: r.status })
  return j
}

export default function MeetRoom(props) { return <><MeetRoomCall {...props} /><WhyCard /></> }
function MeetRoomCall({ code, title, speakers, price = 0, mode = 'video', videoOn = true, initialState, startsAt, minutes, host: hostAtLoad, hostName, canNotes = false, form = null, kind = 'meeting', regRequired = false, myPic = null }) {
  const [host, setHost] = useState(hostAtLoad)
  const toggleMicRef = useRef(() => {}), toggleCamRef = useRef(() => {})
  const idleRef = useRef({ endAt: 0, sent: 0, ending: 0 }), [idleLeft, setIdleLeft] = useState(null)   // Install 61: the quiet-meeting clock
  const [picBroken, setPicBroken] = useState(false)   // Install 60: their photo in the lobby (letters if it won't load)
  const [p2p, setP2P] = useState(null)                                       // a peer-to-peer test call (lib/meet/p2p.js decides)
  const takeOverRef = useRef(false)                                          // one account, one device: "Switch to this device"
  const [rejoin, setRejoin] = useState(0), rejoinRef = useRef(false)        // a peer-to-peer call that moved to LiveKit: join again, mic and camera as they were (no new-meeting prompts)
  const [phase, setPhase] = useState(initialState === 'ended' ? 'ended' : initialState === 'unavailable' ? 'unavailable' : 'lobby')
  const [name, setName] = useState(hostName || ''), [micOn, setMicOn] = useState(false), [camOn, setCamOn] = useState(false), [saver, setSaver] = useState(false)
  const [error, setError] = useState(''), [notice, setNotice] = useState(''), [toasts, setToasts] = useState([])
  const [, setTick] = useState(0), bump = useCallback(() => setTick((t) => t + 1), [])
  const [panel, setPanel] = useState(null), [messages, setMessages] = useState([]), [unread, setUnread] = useState(0)
  const [conn, setConn] = useState({ reconnecting: false, weak: false, audioBlocked: false }), [startedAt, setStartedAt] = useState(0), [leaving, setLeaving] = useState(false)
  const roomRef = useRef(null), lkRef = useRef(null), previewRef = useRef(null), previewTrack = useRef(null), joinInfo = useRef(null)
  const [rec, setRec] = useState(null), [askRec, setAskRec] = useState(false), [recAudio, setRecAudio] = useState(false), [pending, setPending] = useState([])
  const [floats, setFloats] = useState([]), [pop, setPop] = useState(null), [notesReady, setNotesReady] = useState(false)
  const [toolsNew, setToolsNew] = useState(false)                           // the Tools button's gold dot, until it's opened once on this device
  useEffect(() => { try { setToolsNew(localStorage.getItem('meet-tools-seen') !== '1') } catch {} }, [])
  const seeTools = () => { if (!toolsNew) return; setToolsNew(false); try { localStorage.setItem('meet-tools-seen', '1') } catch {} }
  const [det, setDet] = useState({ phone: '', email: '', org: '', answer: '', consent: false }), [reporting, setReporting] = useState(false)
  const asks = !!(form && !host)                                            // the host's details form (never for the host)
  const awayOff = useRef(() => {}), controlsOff = useRef(() => {}), prevRec = useRef(''), recRef = useRef(null), notesRef = useRef(null), stageRef = useRef(null)
  const [noting, setNoting] = useState(false), [showNotes, setShowNotes] = useState(false)
  const [cohost, setCohost] = useState(false), cohostRef = useRef(false)          // made a co-host by the host: the host's controls, except ending and co-hosts
  const boss = host || cohost
  const seat = () => (joinInfo.current && joinInfo.current.seat ? { as: joinInfo.current.identity, seat: joinInfo.current.seat } : {})
  const [recHigh, setRecHigh] = useState(false)
  const miniRef = useRef(null), actRef = useRef({}), [miniOk, setMiniOk] = useState(false)   // the floating mini window
  useEffect(() => setMiniOk(canMini()), [])
  const [fxLive, setFxLive] = useState({ noise: false, blur: false })   // what's actually running (data-noise / data-blur)
  const [fx, setFx] = useState({ noise: true, blur: false }), [blurOk, setBlurOk] = useState(false), fxRef = useRef(fx)   // noise cancellation and background blur
  const [iosTip, setIosTip] = useState(false)
  // paid meetings (Install D): a ticket's key comes back from Paystack in the link (?pass=) and is kept on this device
  const [copied, setCopied] = useState(false)
  const [membersOf, setMembersOf] = useState(null)
  const [needTicket, setNeedTicket] = useState(false), [buyer, setBuyer] = useState(''), [buying, setBuying] = useState(false)
  const passKey = 'meet-pass:' + code
  // Install 58l: registration and entry codes. A typed code is kept on this device like a ticket's key.
  const [needReg, setNeedReg] = useState(false), [entryIn, setEntryIn] = useState(''), [myEntry, setMyEntry] = useState('')
  useEffect(() => { try { const p = localStorage.getItem(passKey); if (p && p.length === 22) post('/api/meet/earn', { action: 'my-entry', code, pass: p }).then((r) => r.entry && setMyEntry(r.entry)).catch(() => {}); else if (p) setMyEntry(p) } catch {} }, []) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { try { const p = new URLSearchParams(location.search).get('pass'); if (p) { localStorage.setItem(passKey, p); history.replaceState(null, '', location.pathname) } } catch {} }, []) // eslint-disable-line react-hooks/exhaustive-deps
  async function buyTicket() {
    setBuying(true); setError('')
    try { const r = await post('/api/meet/earn', { action: 'ticket', code, name, email: buyer }); location.assign(r.url) } catch (e) { setError(sayErr(e) || 'Something went wrong on our side.'); setBuying(false) }
  }
  // audio call or video meeting (chosen before it started). An audio call can switch to video, but records sound only.
  const [videoOk, setVideoOk] = useState(videoOn !== false), audioStart = mode === 'audio'
  // the calm stage: everyone keeps their seat (see the stage effect below), so tiles never reshuffle
  const layout = useRef({ up: new Map(), start: new Map(), order: [], gone: new Map(), names: new Map(), shown: new Set(), vis: 0 }), gridRef = useRef(null), rects = useRef(new Map()), flipTo = useRef(new Map())
  const poorAt = useRef(0), autoSaver = useRef(0), saverByHand = useRef(false)
  const [proNow, setProNow] = useState(true), [extraOk, setExtraOk] = useState(false), [paying, setPaying] = useState('')   // Install B (pricing on only)
  const [proAsk, setProAsk] = useState(''), warned = useRef(0)                 // the Pro sheet; 80 and 90 people told once
  const [ccHide, setCcHide] = useState(false)                               // live captions hidden on this device only
  useEffect(() => setIosTip(onApple()), [])
  useEffect(() => { if (onMeetApp() && 'serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch(() => {}) }, [])   // meeting links can install the app too
  const [noiseOk, setNoiseOk] = useState(false)                             // decided in the browser (the server can't know), so the page matches
  useEffect(() => { const v = savedFx(); setFx(v); fxRef.current = v; setNoiseOk(canCleanNoise()); canBlur().then(setBlurOk) }, [])
  const lastReact = useRef(0), closing = useRef(false)
  const selfMic = useRef(0)                                      // when this person last switched their own mic (so a host mute is told apart)
  const saverRef = useRef(false), endedRef = useRef(false), panelRef = useRef(null), spoke = useRef(new Map()), levelEls = useRef(new Map())

  useEffect(() => { saverRef.current = saver }, [saver])
  useEffect(() => { panelRef.current = panel; if (panel === 'chat') setUnread(0) }, [panel])
  useEffect(() => { if (!hostName) { try { const n = localStorage.getItem(SAVED_NAME); if (n) setName(n) } catch {} } }, [hostName])
  useEffect(() => {                                            // opened from another app (WhatsApp), the first load can't see your sign-in: ask again
    if (hostAtLoad || initialState === 'ended') return
    fetch('/api/meet?code=' + encodeURIComponent(code), { cache: 'no-store', credentials: 'same-origin' }).then((r) => r.json()).then((j) => {
      if (j && j.host) { setHost(true); setName((n) => n || j.hostName || '') }
    }).catch(() => {})
  }, []) // eslint-disable-line react-hooks/exhaustive-deps
  const [goesOn, setGoesOn] = useState(null)                             // a recording of this meeting that carries on when the host joins again
  useEffect(() => { if (canRecord()) Promise.all([pendingRecordings(), resumable(code, HOST_HOLD_MS)]).then(([all, c]) => { setGoesOn(c ? c.id : null); setPending(c ? all.filter((x) => x.id !== c.id) : all) }) }, [phase === 'lobby']) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { if (phase === 'ended') finishHeld(code).then((f) => { if (f) toast('Recording saved to this device: ' + f.name) }) }, [phase]) // eslint-disable-line react-hooks/exhaustive-deps
  const [, setHeldTick] = useState(0)
  useEffect(() => { if (phase !== 'left') return; const t = setInterval(() => setHeldTick((n) => n + 1), 15_000); return () => clearInterval(t) }, [phase])
  const saveHeld = async () => { const f = await finishHeld(code); toast(f ? 'Recording saved to this device: ' + f.name : 'Nothing was recorded.'); if (f && f.notes && boss) setNotesReady(true); setHeldTick((n) => n + 1) }
  useEffect(() => { if (!pop) return; const k = (e) => { if (e.key === 'Escape') setPop(null) }; window.addEventListener('keydown', k); return () => window.removeEventListener('keydown', k) }, [pop])
  useEffect(() => { import('livekit-client').then((m) => { lkRef.current = m }).catch(() => {}) }, [])   // ready by the time Join is pressed
  const float = useCallback((e, who) => { const id = Math.random(); setFloats((f) => [...f.slice(-11), { id, e, who, x: 8 + Math.random() * 30 }]); setTimeout(() => setFloats((f) => f.filter((x) => x.id !== id)), 3200) }, [])
  // tells the attendance list this guest left (the key is the server's own, so it can only speak for this guest)
  const saidLeft = () => { const j = joinInfo.current; if (j && j.leaveKey && navigator.sendBeacon) navigator.sendBeacon('/api/meet/left', new Blob([JSON.stringify({ identity: j.identity, key: j.leaveKey })], { type: 'application/json' })) }
  async function sendReport(reason, note) {
    try { await post('/api/meet/report', { code, reason, note, name }); setReporting(false); toast('Thanks. Your report was sent to Olexweb.') } catch (e) { toast(sayErr(e)) }
  }
  const toast = useCallback((text) => { if (!text) return; const id = Math.random(); setToasts((t) => [...t.slice(-1), { id, text }]); setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 5000) }, [])
  const live = useLive({ roomRef, boss, toast }), liveRef = useRef(live), [pollMake, setPollMake] = useState(false)
  const pollNew = live.poll && !live.poll.own && !live.poll.closed ? live.poll.id : null   // a new poll shows in chat: it counts as unread there
  useEffect(() => { if (pollNew && panelRef.current !== 'chat') setUnread((n) => n + 1) }, [pollNew])
  liveRef.current = live
  // breakout rooms (Install D): which small room I'm in (0 = the main room), and the rooms' plan from the host
  const [br, setBr] = useState(null), [inRoom, setInRoom] = useState(0), [brMake, setBrMake] = useState(false), movingRef = useRef(false), metaRef = useRef(null)

  // ---------- lobby camera preview ----------
  async function previewOn(on) {
    setCamOn(on); setError('')
    if (previewTrack.current) { previewTrack.current.stop(); previewTrack.current = null }
    if (!on) return
    try {
      const lk = lkRef.current || (lkRef.current = await import('livekit-client'))
      const t = await lk.createLocalVideoTrack({ resolution: lk.VideoPresets.h360.resolution })
      previewTrack.current = t; if (previewRef.current) t.attach(previewRef.current)
    } catch (e) { setCamOn(false); const w = await whyMedia(e, 'cam', () => previewOn(true)); setError(w.title + '.'); showWhy(w) }
  }
  useEffect(() => () => { if (previewTrack.current) previewTrack.current.stop() }, [])

  // ---------- joining ----------
  async function join(e) {
    if (e) e.preventDefault()
    const n = name.replace(/\s+/g, ' ').trim()
    if (!n) { setError('Type your name to join.'); return }
    setError(''); setPhase('joining')
    try { localStorage.setItem(SAVED_NAME, n) } catch {}
    try {
      let pass = null; try { if (entryIn.trim()) localStorage.setItem(passKey, entryIn.trim().toUpperCase()); pass = localStorage.getItem(passKey) } catch { pass = entryIn.trim() || null }
      const dev = p2pSupported() ? await deviceKey().catch(() => null) : null   // only used if this meeting runs peer to peer
      const againKey = 'olex-meet-again:' + code                            // this device's place in this meeting, to come back as the same person
      let again = null, hold = null; try { const a = JSON.parse(localStorage.getItem(againKey) || 'null'); if (a && Date.now() - a.t < 12 * 3600_000) { again = { as: a.as, seat: a.seat }; hold = a.hold || null } } catch {}
      const takeOver = takeOverRef.current; takeOverRef.current = false             // "Switch to this device": the other device leaves
      const j = await post('/api/meet', { code, name: n, ...(asks ? { details: det } : {}), ...(pass ? { pass } : {}), ...(dev ? { key: dev.pub, v: 2 } : {}), ...(again ? { again } : {}), ...(hold ? { hold } : {}), ...(takeOver ? { takeOver: true } : {}) })
      if (j.state === 'elsewhere') { setPhase('twice'); return }                   // already in on another device: switch or keep
      if (j.identity && j.seat) try { localStorage.setItem(againKey, JSON.stringify({ as: j.identity, seat: j.seat, hold: j.hold || null, t: Date.now() })) } catch {}
      if (j.state === 'register') { setNeedReg(true); setPhase('lobby'); setError(entryIn.trim() ? 'That entry code isn’t right for this meeting. Check it, or register below.' : 'Register to join. You’ll get your own entry code.'); return }
      if (j.state === 'ticket') { setNeedTicket(true); setPhase('lobby'); setError('This is a paid meeting. Get your ticket to join.'); return }
      if (j.state === 'members') { setMembersOf(j); setPhase('lobby'); setError(j.signedIn ? `This meeting is for members of ${j.host || 'the host'}’s community.` : `This meeting is for members of ${j.host || 'the host'}’s community. Sign in to join.`); return }
      if (j.state === 'waiting') { setPhase('waiting'); return }
      if (j.state === 'ended') { setPhase('ended'); return }
      if (j.state === 'unavailable') { setPhase('unavailable'); return }
      if (j.engine === 'p2p') {                                              // a peer-to-peer test call: its own screen
        if (previewTrack.current) { previewTrack.current.stop(); previewTrack.current = null }
        joinInfo.current = j; setHost(!!j.host); setStartedAt(Date.now()); setP2P({ info: j, dev, name: n, mic: micOn, cam: camOn }); setPhase('p2p'); return
      }
      if (rejoinRef.current) { j.moved = true; rejoinRef.current = false }
      joinInfo.current = j; setHost(!!j.host); setVideoOk(j.video !== false); setProNow(j.pro !== false); setExtraOk(!!j.extraOk); await connect(j)
    } catch (err) { setPhase('lobby'); setError(err && err.name === 'Error' && !isOurs(err) ? err.message : (sayErr(err, '', 'Joining a meeting'), 'Couldn’t join just now. Try again.')) }
  }
  useEffect(() => { if (rejoin) { toast('Someone couldn’t connect directly, so this call moved to Olexweb’s servers. Reconnecting…'); join() } }, [rejoin]) // eslint-disable-line react-hooks/exhaustive-deps
  // the waiting screen asks every 10 seconds whether the host has started (Install 75: was 5; skipped while the tab is hidden)
  useEffect(() => {
    if (phase !== 'waiting') return
    let stop = false
    const t = setInterval(async () => {
      if (document.visibilityState === 'hidden') return
      const r = await fetch('/api/meet?code=' + encodeURIComponent(code), { cache: 'no-store' }).then((x) => x.json()).catch(() => null)
      if (stop || !r) return
      if (r.state === 'open') { clearInterval(t); join() } else if (r.state === 'ended') { clearInterval(t); setPhase('ended') }
    }, 10000)
    return () => { stop = true; clearInterval(t) }
  }, [phase]) // eslint-disable-line react-hooks/exhaustive-deps

  async function connect(info) {
    const lk = lkRef.current || (lkRef.current = await import('livekit-client'))
    // end-to-end encrypted meetings: voices, video and screens are locked on each device with the meeting's key, so the
    // video servers only ever pass on scrambled data. Browsers that can't do this are told before they try.
    let e2ee
    if (info.e2eeKey) {
      if (!lk.isE2EESupported()) throw new Error('This meeting is end-to-end encrypted. Open it in an up-to-date Chrome, Edge, Safari or Firefox to join.')
      const keyProvider = new lk.ExternalE2EEKeyProvider()
      await keyProvider.setKey(info.e2eeKey)
      e2ee = { keyProvider, worker: new Worker(new URL('livekit-client/e2ee-worker', import.meta.url), { type: 'module' }) }
    }
    const room = new lk.Room({
      ...(e2ee ? { e2ee } : {}),
      adaptiveStream: true, dynacast: true,                       // small tiles get small video; nobody sends layers nobody watches
      videoCaptureDefaults: { resolution: lk.VideoPresets.h360.resolution },
      audioCaptureDefaults: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      publishDefaults: { simulcast: true, videoSimulcastLayers: [lk.VideoPresets.h90, lk.VideoPresets.h180], videoEncoding: { maxBitrate: 400_000, maxFramerate: 24 },
        audioPreset: { maxBitrate: 32_000 }, red: true, dtx: false },   // voice first (32 kbps: fuller than the 24 kbps speech preset): redundancy against lost packets; no DTX (it made voices choppy on shaky networks)
    })
    roomRef.current = room
    if (e2ee) await room.setE2EEEnabled(true)
    const E = lk.RoomEvent, cam = lk.Track.Source.Camera
    // when this person's mic or camera starts, their chosen effects go on it (on their own device)
    room.on(E.LocalTrackPublished, (pub) => {
      if (pub.source === lk.Track.Source.Microphone && canCleanNoise()) { const n = fxRef.current.noise; setNoise(pub.track, n).then(() => setFxLive((v) => ({ ...v, noise: n }))).catch(() => { if (n) toast('Noise cancellation couldn’t start here. Your voice still works.') }) }   // the voice leveller always, RNNoise when chosen
      if (pub.source === cam && fxRef.current.blur) setBlur(pub.track, true).then(() => setFxLive((v) => ({ ...v, blur: true }))).catch((e) => { toast(sayErr(e, 'Blur couldn’t start.')); const v = { ...fxRef.current, blur: false }; fxRef.current = v; setFx(v); rememberFx({ blur: false }) })
    })
    const checkCo = (p) => {                                                      // am I a co-host? (the attribute and the server-only mark arrive together)
      if (info.host) return
      const on = isCoId(p); if (on === cohostRef.current) return
      cohostRef.current = on; setCohost(on)
      toast(on ? 'The host made you a co-host. You can now mute, remove, record and take AI notes.' : 'You’re no longer a co-host.')
    }
    const holdVideo = (pub) => { if (saverRef.current && pub && pub.source === cam && pub.kind === 'video') pub.setSubscribed(false) }
    room
      .on(E.ParticipantConnected, (p) => { setTimeout(() => liveRef.current.onJoin(p), 1500); bump() }).on(E.ParticipantDisconnected, bump).on(E.TrackSubscribed, (t, pub) => { holdVideo(pub); if (t.kind === 'audio') try { t.receiver.jitterBufferTarget = 120 } catch {} bump() })   // voices: a small cushion against late packets (smooth on shaky networks).on(E.TrackUnsubscribed, bump)
      .on(E.TrackPublished, (pub, p) => {
        holdVideo(pub)
        if (pub.source === lk.Track.Source.ScreenShare) toast(isHostId(p.identity) ? 'The host is now sharing their screen.' : `${p.name || 'Someone'}${isCoId(p) ? ' (co-host)' : ''} is now sharing their screen.`)   // Install 67
        bump()
      }).on(E.TrackUnpublished, bump).on(E.TrackUnmuted, bump)
      .on(E.TrackMuted, (pub, p) => {                                     // muted by the host (not by their own tap): the mic button turns off and they're told
        if (p === room.localParticipant && pub && pub.source === lk.Track.Source.Microphone && Date.now() - selfMic.current > 2000) { setMicOn(false); toast('The host muted your microphone. Tap the mic to speak again.') }
        if (p === room.localParticipant && pub && pub.source === lk.Track.Source.ScreenShare) { room.localParticipant.setScreenShareEnabled(false).catch(() => {}); toast('The host took over screen sharing, so yours stopped.') }   // Install 67: one screen at a time
        bump()
      })
      .on(E.LocalTrackPublished, bump).on(E.LocalTrackUnpublished, bump).on(E.ParticipantNameChanged, bump)
      .on(E.RoomMetadataChanged, (md) => metaRef.current && metaRef.current(md))
      .on(E.ActiveSpeakersChanged, (list) => { const now = Date.now(); for (const p of list) spoke.current.set(p.identity, now); bump() })
      .on(E.ParticipantAttributesChanged, (changed, p) => {
        if ((info.host || cohostRef.current || isBoss(p)) && p !== room.localParticipant && 'hand' in changed && changed.hand) toast(isHostId(p.identity) ? 'The host raised a hand.' : `${p.name || 'Someone'}${isCoId(p) ? ' (co-host)' : ''} raised a hand.`)   // the host's and co-hosts' hands: everyone is told
        if (p === room.localParticipant) checkCo(p)
        if ((info.host || cohostRef.current) && p !== room.localParticipant && 'cam' in changed && changed.cam) toast(`${p.name || 'Someone'} asks to use their camera. Open People to allow it.`)   // Install 67
        if (p === room.localParticipant && 'cam' in changed && !changed.cam) setTimeout(() => { const lp = room.localParticipant; if (lp.permissions && lp.permissions.canPublish && !camAllowed(lp.permissions)) toast('The host didn’t allow your camera this time.') }, 1500)
        if (p !== room.localParticipant && isBoss(p) && 'rec' in changed) { const w = isHostId(p.identity) ? 'The host' : `${p.name || 'A co-host'} (co-host)`; toast(changed.rec === 'paused' ? `${w} paused the recording.` : changed.rec ? (prevRec.current === 'paused' ? `${w} resumed recording.` : `${w} started recording this meeting.`) : `${w} stopped recording.`) }
        if (isBoss(p) && 'rec' in changed) prevRec.current = changed.rec
        bump()
      })
      .on(E.ParticipantPermissionsChanged, (prev, p) => {
        if (p === room.localParticipant) {
          checkCo(p)
          const now = !!(p.permissions && p.permissions.canPublish), was = !!(prev && prev.canPublish)
          if (now && !was) toast('You can speak now. Turn on your mic when you’re ready.')
          if (!now && was) toast('The host ended your turn to speak.')
          if (now && was && !isCoId(p) && camAllowed(p.permissions) !== camAllowed(prev)) toast(camAllowed(p.permissions) ? 'The host allowed your camera. Tap Start video when you’re ready.' : 'Your camera is off now. This meeting is audio first.')   // Install 67
        }
        bump()
      })
      .on(E.ConnectionQualityChanged, (q, p) => {
        if (p === room.localParticipant) {
          const bad = q === lk.ConnectionQuality.Poor || q === lk.ConnectionQuality.Lost
          setConn((c) => ({ ...c, weak: bad }))
          // weak for 10 seconds: Data saver turns on by itself so voices stay clear (unless they turned it off themselves)
          clearTimeout(autoSaver.current)
          if (bad) { poorAt.current = poorAt.current || Date.now(); autoSaver.current = setTimeout(() => {
            if (poorAt.current && !saverRef.current && !saverByHand.current && roomRef.current) { saverRef.current = true; setSaver(true); applySaver(true); toast('Your connection is weak, so Data saver turned on to keep voices clear. Tap Data saver to see videos again.') }
          }, 10_000) } else poorAt.current = 0
        }
        bump()
      })
      .on(E.Reconnecting, () => setConn((c) => ({ ...c, reconnecting: true }))).on(E.Reconnected, () => setConn((c) => ({ ...c, reconnecting: false })))
      .on(E.AudioPlaybackStatusChanged, () => setConn((c) => ({ ...c, audioBlocked: !room.canPlaybackAudio })))
      .on(E.DataReceived, (payload, p, kind, topic) => {
        if (p && (topic === 'poll' || topic === 'qa')) { let m; try { m = JSON.parse(new TextDecoder().decode(payload)) } catch { return } liveRef.current.onData(topic, m, { identity: p.identity, name: p.name, isBoss: isBoss(p) }); return }
        if (!p || (topic !== 'chat' && topic !== 'react')) return
        let m; try { m = JSON.parse(new TextDecoder().decode(payload)) } catch { return }
        if (topic === 'react') { if (m && REACTIONS.includes(m.e)) float(m.e, p.name || 'Someone'); return }
        const text = String((m && m.text) || '').slice(0, 1000).trim(); if (!text) return
        setMessages((l) => [...l.slice(-299), { id: String(m.id || Math.random()), who: p.identity, name: p.name || 'Someone', text, at: Date.now() }])
        if (panelRef.current !== 'chat') setUnread((u) => u + 1)
      })
      .on(E.Disconnected, (reason) => {
        const R = lk.DisconnectReason
        if (movingRef.current) { roomRef.current = null; levelEls.current.clear(); if (miniRef.current) miniRef.current.close(); controlsOff.current(); awayOff.current(); return }   // moving to another room, not leaving
        roomRef.current = null; levelEls.current.clear()
        if (miniRef.current) miniRef.current.close(); controlsOff.current()
        if (recRef.current && !closing.current) { const r = recRef.current; recRef.current = null; setRec(null); r.stop().then((f) => { if (f) { toast('Recording saved: ' + f.name); if (f.notes && canNotes) setNotesReady(true) } }).catch(() => toast('The recording couldn’t be saved. Reopen this page to try again.')) }
        setPhase(endedRef.current || reason === R.ROOM_DELETED ? 'ended' : reason === R.PARTICIPANT_REMOVED ? 'removed' : reason === R.DUPLICATE_IDENTITY ? 'away' : 'left')   // away: the same person joined on another device
      })
    await room.connect(info.url, info.token)
    if (info.pic) room.localParticipant.setAttributes({ pic: info.pic }).catch(() => {})   // Install 59: everyone sees their photo
    if (previewTrack.current) { previewTrack.current.stop(); previewTrack.current = null }
    miniRef.current = new MiniWindow({ room, lk, actions: { mic: () => actRef.current.toggleMic(), cam: () => actRef.current.toggleCam(), leave: () => actRef.current.leave(),
      state: () => ({ micOn: room.localParticipant.isMicrophoneEnabled, camOn: room.localParticipant.isCameraEnabled }) } })
    controlsOff.current = callControls({ title, mic: () => actRef.current.toggleMic(), cam: () => actRef.current.toggleCam(), leave: () => actRef.current.leave(),
      mini: () => { if (miniRef.current) miniRef.current.show().catch(() => {}) } })
    if (onApple()) {
      let micWasOn = false
      const seen = async () => {
        const lp = room.localParticipant
        if (document.visibilityState === 'hidden') { micWasOn = lp.isMicrophoneEnabled; lp.setAttributes({ away: '1' }).catch(() => {}); return }
        lp.setAttributes({ away: '' }).catch(() => {})
        const pub = lp.getTrackPublication(lk.Track.Source.Microphone), t = pub && pub.track && pub.track.mediaStreamTrack
        if (micWasOn && (!t || t.readyState === 'ended' || t.muted)) {             // iOS stopped it: start it again
          try { selfMic.current = Date.now(); await lp.setMicrophoneEnabled(false); await lp.setMicrophoneEnabled(true); setMicOn(true) } catch { setMicOn(false); toast('Tap the mic to turn it back on.') }
        }
      }
      document.addEventListener('visibilitychange', seen); awayOff.current = () => document.removeEventListener('visibilitychange', seen)
    }
    {                                                                            // screen off / back (keepalive.js)
      const micPub = () => { const pub = room.localParticipant.getTrackPublication(lk.Track.Source.Microphone); return pub && pub.track }
      let micWasOn = false
      const before = awayOff.current
      const stopAwake = keepAlive({
        onHide: () => {                                                         // phones: keep the voice chain (full loudness) unless the phone pauses it
          micWasOn = room.localParticipant.isMicrophoneEnabled
          if (onPhone()) setTimeout(() => { const t = micPub(), p = t && t.getProcessor && t.getProcessor(); if (document.visibilityState === 'hidden' && p && !(p.alive && p.alive())) t.stopProcessor().catch(() => {}) }, 2500)
        },
        onShow: async () => {
          room.startAudio().catch(() => {})
          const t = micPub(), mt = t && t.mediaStreamTrack
          if (!onApple() && micWasOn && (!mt || mt.readyState === 'ended' || mt.muted)) {   // the phone stopped it: start it again (Apple: above)
            try { selfMic.current = Date.now(); await room.localParticipant.setMicrophoneEnabled(false); await room.localParticipant.setMicrophoneEnabled(true); setMicOn(true) } catch { setMicOn(false); toast('Tap the mic to turn it back on.') }
            return
          }
          if (t && canCleanNoise() && !(t.getProcessor && t.getProcessor())) setNoise(t, fxRef.current.noise).catch(() => {})   // the voice chain again
        } })
      const unguard = backGuard(() => setLeaving(true))                       // the phone's Back button asks before leaving the call
      awayOff.current = () => { before(); stopAwake(); unguard() }
      room.once(lk.RoomEvent.Disconnected, () => { stopAwake(); unguard() })                          // the call ended: the screen may sleep again
    }
    setStartedAt(Date.now()); setPhase('in'); setConn({ reconnecting: false, weak: false, audioBlocked: !room.canPlaybackAudio })
    if (saverRef.current) applySaver(true)
    if (info.speaker) {
      if (micOn) await room.localParticipant.setMicrophoneEnabled(true).catch(async (e) => { setMicOn(false); showWhy(await whyMedia(e, 'mic', () => toggleMicRef.current())) })
      else if (!info.moved) toast('You’re muted. Tap Unmute to talk.')            // Install 59: nobody is heard by surprise
      if (camOn && !saverRef.current) await room.localParticipant.setCameraEnabled(true).catch(async (e) => { setCamOn(false); showWhy(await whyMedia(e, 'cam', () => toggleCamRef.current())) })
    }
    room.startAudio().catch(() => {}); bump()
    if (metaRef.current && room.metadata) metaRef.current(room.metadata, true)
    if (info.host && !info.moved && canRecord() && !recRef.current) setAskRec(true)
    if (!info.host && [...room.remoteParticipants.values()].some((p) => isBoss(p) && p.attributes && p.attributes.rec)) toast('This meeting is being recorded.')
  }
  useEffect(() => {
    // the tab is closing: leave any recording's saved pieces where they are; the lobby offers them next time
    const off = () => { closing.current = true; awayOff.current(); saidLeft(); if (miniRef.current) miniRef.current.close(); controlsOff.current(); if (roomRef.current) roomRef.current.disconnect() }
    window.addEventListener('pagehide', off)
    return () => { window.removeEventListener('pagehide', off); off() }
  }, [])

  // the voice ring: one loop for everyone on screen, reading each person's live audio level
  useEffect(() => {
    if (phase !== 'in') return
    let raf = 0, still = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    const loop = () => {
      const room = roomRef.current
      if (room) for (const [id, el] of levelEls.current) {
        const p = id === room.localParticipant.identity ? room.localParticipant : room.remoteParticipants.get(id)
        const lvl = p ? Math.min(1, (p.audioLevel || 0) * 3) : 0
        el.style.setProperty('--lvl', still ? (lvl > 0.08 ? 1 : 0) : lvl.toFixed(3))
      }
      raf = requestAnimationFrame(loop)
    }
    raf = requestAnimationFrame(loop)
    return () => cancelAnimationFrame(raf)
  }, [phase])

  // the stage, worked out once a second: everyone keeps their seat so nothing jumps. Newcomers take the next seat at the
  // end. Someone who leaves keeps their seat (fading out) for 3 seconds, so a quick reconnect comes back to the same place
  // and the grid doesn't reshape twice. Only someone who must be seen but is hidden under "more" moves: you, the host and
  // co-hosts, then people talking (after about a second, so a cough doesn't count; they stay up 8 seconds after they stop).
  // They take the seat of whoever has been quiet longest, so one tile changes and every other tile stays where it is.
  useEffect(() => {
    if (phase !== 'in') return
    const t = setInterval(() => {
      const room = roomRef.current; if (!room) return
      const L = layout.current, now = Date.now(), ps = [room.localParticipant, ...room.remoteParticipants.values()], ids = new Set(ps.map((p) => p.identity))
      for (const p of ps) {
        const id = p.identity
        if (p.isSpeaking) { if (!L.start.has(id)) L.start.set(id, now); if (now - L.start.get(id) >= 800 && !L.up.has(id)) L.up.set(id, now) }
        else { L.start.delete(id); if (L.up.has(id) && now - (spoke.current.get(id) || 0) > 8000) L.up.delete(id) }
      }
      for (const id of [...L.up.keys()]) if (!ids.has(id)) L.up.delete(id)
      const stage = ps.filter((p) => (p.permissions && p.permissions.canPublish) || isBoss(p)), on = new Set(stage.map((p) => p.identity))
      const seats = L.order.filter((id) => {
        if (on.has(id) || ids.has(id)) { L.gone.delete(id); return on.has(id) }   // still here (a listener now leaves the stage at once)
        if (!L.gone.has(id)) L.gone.set(id, now)
        if (now - L.gone.get(id) < 3000) return true
        L.gone.delete(id); return false
      })
      const first = !seats.length, hostFirst = (a, b) => first && isHostId(a.identity) !== isHostId(b.identity) ? (isHostId(a.identity) ? -1 : 1) : (a.joinedAt || 0) - (b.joinedAt || 0)
      seats.push(...stage.filter((p) => !seats.includes(p.identity)).sort(hostFirst).map((p) => p.identity))
      const vis = Math.min(L.vis, seats.length)
      if (vis > 0) {
        const must = new Set([room.localParticipant.identity, ...stage.filter(isBoss).map((p) => p.identity),
          ...[...L.up.entries()].sort((a, b) => a[1] - b[1]).map(([id]) => id)].filter((id) => on.has(id)))
        for (const id of must) {
          const i = seats.indexOf(id); if (i < vis) continue
          let j = -1, quiet = Infinity
          for (let k = 0; k < vis; k++) { const o = seats[k]; if (must.has(o)) continue; const at = L.gone.has(o) ? -1 : spoke.current.get(o) || 0; if (at < quiet) { quiet = at; j = k } }
          if (j < 0) break
          seats[i] = seats[j]; seats[j] = id
        }
      }
      if (seats.join() !== L.order.join()) { L.order = seats; bump() }
    }, 1000)
    return () => clearInterval(t)
  }, [phase, bump])
  // tiles glide (move and resize together) to their new place instead of jumping; new tiles fade in. Where each tile was
  // on screen is read just before the update (tileBoxes, in the render), so a glide that is interrupted carries on from
  // where the tile really is instead of restarting from the wrong spot. A tile whose place didn't change is left alone.
  useLayoutEffect(() => {
    const g = gridRef.current; if (!g) return
    const still = window.matchMedia('(prefers-reduced-motion: reduce)').matches, from = rects.current, to = new Map()
    for (const el of g.children) {
      const id = el.dataset && el.dataset.id; if (!id) continue
      const now = { x: el.offsetLeft, y: el.offsetTop, w: el.offsetWidth, h: el.offsetHeight }, was = flipTo.current.get(id)
      to.set(id, now)
      if (still || !el.animate || (was && was.x === now.x && was.y === now.y && was.w === now.w && was.h === now.h)) continue
      const f = from.get(id)
      if (!f) { el.animate([{ opacity: 0, transform: 'scale(.92)' }, { opacity: 1, transform: 'none' }], { duration: 350, easing: 'ease-out' }); continue }
      if (el.getAnimations) for (const a of el.getAnimations()) if (a.id === 'mt-flip') a.cancel()
      const b = el.getBoundingClientRect(); if (!b.width || !b.height) continue
      const dx = f.left - b.left, dy = f.top - b.top, sx = f.width / b.width, sy = f.height / b.height
      if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || Math.abs(f.width - b.width) > 1 || Math.abs(f.height - b.height) > 1) {
        const a = el.animate([{ transformOrigin: '0 0', transform: `translate(${dx}px, ${dy}px) scale(${sx}, ${sy})` }, { transformOrigin: '0 0', transform: 'none' }], { duration: 450, easing: 'cubic-bezier(.2,.8,.2,1)' })
        a.id = 'mt-flip'
      }
    }
    flipTo.current = to
  })

  useEffect(() => {
    if (!br) return
    const t = setInterval(() => {
      const left = br.until - Date.now()
      if (left < 0 && boss && !inRoomRef.current && host) { clearInterval(t); breakoutEnd() }
      else if (left < -20_000 && inRoomRef.current) { clearInterval(t); moveTo(0) }
      bump()
    }, 1000)
    return () => clearInterval(t)
  }, [br, boss, host]) // eslint-disable-line react-hooks/exhaustive-deps

  // ---------- controls ----------
  useEffect(() => { callState(micOn, camOn) }, [micOn, camOn])
  const peak = useRef(0)                                                       // Install 59: the most people at once, for the thank-you page
  const [narrow, setNarrow] = useState(false)                                  // a phone-sized screen (the same width as meet.css's phone layout)
  useEffect(() => { const q = window.matchMedia('(max-width:760px)'), f = () => setNarrow(q.matches); f(); q.addEventListener('change', f); return () => q.removeEventListener('change', f) }, [])
  const room = roomRef.current, me = room && room.localParticipant
  const canSpeak = !!(me && me.permissions && me.permissions.canPublish)
  const camOk = canSpeak && camAllowed(me.permissions), camAsked = !!(me && me.attributes && me.attributes.cam)   // Install 67
  async function toggleMic() {
    if (!room) return
    const on = !me.isMicrophoneEnabled
    selfMic.current = Date.now()
    try { await me.setMicrophoneEnabled(on); setMicOn(on) } catch (e) { if (on) showWhy(await whyMedia(e, 'mic', toggleMic)) } bump()
  }
  async function toggleCam() {
    if (!room) return
    const on = !me.isCameraEnabled
    if (on && !camOk) { askCam(); return }                                     // Install 67: audio first, the host decides
    if (on && saverRef.current) { toast('Turn off Data saver to use your camera.'); return }
    try { await me.setCameraEnabled(on); setCamOn(on) } catch (e) { if (on) showWhy(await whyMedia(e, 'cam', toggleCam)) } bump()
  }
  toggleMicRef.current = toggleMic; toggleCamRef.current = toggleCam
  async function askCam() {
    if (camAsked) { toast('You’ve asked the host to let you use your camera. Waiting for them.'); return }
    try { await me.setAttributes({ cam: String(Date.now()) }); toast('This meeting is audio first. You asked the host to let you use your camera.') } catch { toast('That didn’t work. Try again.') } bump()
  }
  async function toggleShare() {
    if (!room) return
    const on = !me.isScreenShareEnabled
    if (on && !browserCanShare() && !appCanShare()) { showWhy(whyNoShare()); return }
    if (on) {                                                                   // Install 67: one screen at a time; the host (or a co-host) can take over
      const Src = lkRef.current.Track.Source.ScreenShare
      const other = [...room.remoteParticipants.values()].find((p) => { const s = p.getTrackPublication(Src); return s && !s.isMuted })
      if (other) {
        if (!boss || isHostId(other.identity) || (!host && isCoId(other))) { toast(`${isHostId(other.identity) ? 'The host is' : (other.name || 'Someone') + ' is'} sharing their screen. You can share yours when they stop.`); return }
        if (!window.confirm(`${other.name || 'Someone'} is sharing their screen. Stop theirs and share yours?`)) return
        try { await post('/api/meet/host', { action: 'stop-share', code, identity: other.identity, ...seat() }) } catch (e) { toast(sayErr(e)); return }
      }
    }
    if (on && !browserCanShare()) {                                           // the Android app: Android's own screen sharing
      try { const t = await startAppScreen(); await me.publishTrack(t, { source: lkRef.current.Track.Source.ScreenShare, name: 'screen', videoEncoding: { maxBitrate: 1_500_000, maxFramerate: 15 } }); t.addEventListener('ended', () => { me.setScreenShareEnabled(false).catch(() => {}); bump() }) } catch (e) { showWhy(whyShareFailed(e, toggleShare)) } bump(); return
    }
    try { await me.setScreenShareEnabled(on, { audio: false, contentHint: 'detail', resolution: { width: 1920, height: 1080, frameRate: 15 } }, { screenShareEncoding: { maxBitrate: 1_500_000, maxFramerate: 15 } }) } /* sharp text, shown quickly; a still screen costs almost nothing */ catch (e) { if (on) showWhy(whyShareFailed(e, toggleShare)) } bump()
  }
  async function toggleHand() {
    if (!room) return
    const up = !(me.attributes && me.attributes.hand)
    try { await me.setAttributes({ hand: up ? String(Date.now()) : '' }); if (up) toast(boss ? 'Your hand is up. Everyone can see it.' : 'Your hand is up. The host can see it.') } catch { toast('That didn’t work. Try again.') } bump()
  }
  function applySaver(on) {
    const r = roomRef.current; if (!r || !lkRef.current) return
    const cam = lkRef.current.Track.Source.Camera
    for (const p of r.remoteParticipants.values()) for (const pub of p.trackPublications.values()) if (pub.source === cam) pub.setSubscribed(!on)
    if (on && r.localParticipant.isCameraEnabled) { r.localParticipant.setCameraEnabled(false).catch(() => {}); setCamOn(false) }
    bump()
  }
  function toggleSaver() { const on = !saverRef.current; saverRef.current = on; if (!on) saverByHand.current = true; setSaver(on); applySaver(on); toast(on ? 'Data saver is on: voices and shared screens only.' : 'Data saver is off.') }
  async function sendChat(text) {
    const t = String(text || '').trim().slice(0, 1000); if (!t || !room) return false
    const id = Math.random().toString(36).slice(2)
    try {
      await me.publishData(new TextEncoder().encode(JSON.stringify({ id, text: t })), { reliable: true, topic: 'chat' })
      setMessages((l) => [...l.slice(-299), { id, who: me.identity, name: me.name || 'You', text: t, at: Date.now(), mine: true }]); return true
    } catch { toast('Your message didn’t send. Try again.'); return false }
  }
  async function allowExtra() {
    const j = joinInfo.current || {}
    if (!window.confirm(`Let more than 100 people in? Each extra person costs ₦${j.extraPrice} for every 30 minutes they stay, on one invoice when the meeting ends. Up to 500 people.`)) return
    try { await post('/api/meet/host', { action: 'allow-extra', code, ...seat() }); setExtraOk(true); toast('More people can join now. Rooms show at the top.') } catch (e) { toast(sayErr(e)) }
  }
  async function getPro() {
    setPaying('go')
    try { const r = await post('/api/meet/dash', { action: 'pay', kind: 'meeting', code }); if (r.url) window.open(r.url, '_blank', 'noopener'); else { window.open((location.pathname.startsWith('/meet/') ? '/meet' : '/') + '#dashboard', '_blank', 'noopener'); toast('Bank transfer details are in your dashboard. Once Olexweb confirms it, check again here.') } setPaying('wait') } catch (e) { toast(sayErr(e)); setPaying('') }
  }
  async function checkPro() {
    try { const r = await post('/api/meet/dash', { action: 'pro-check', code }); if (r.pro) { setProNow(true); setPaying(''); toast('Pro is on for this meeting.') } else toast('Not paid yet. Finish the payment, then check again.') } catch (e) { toast(sayErr(e)) }
  }
  // Install 61: quiet meetings end by themselves. Whoever hears someone talk (or sees a shared screen) tells the server,
  // which keeps the time; 10 minutes before 30 quiet minutes everyone sees a warning, then the meeting ends for all.
  useEffect(() => {
    if (phase !== 'in') { setIdleLeft(null); return }
    const Q = idleRef.current, END = 30 * 60_000; Q.endAt = 0
    const ask = (action, extra = {}) => post('/api/meet/idle', { code, action, ...seat(), ...extra })
    const fromWait = (r) => { if (r && typeof r.wait === 'number') Q.endAt = Date.now() + r.wait * 1000 }
    ask('check').then(fromWait).catch(() => {})
    const t = setInterval(() => {
      const room = roomRef.current, now = Date.now()
      if (!room || inRoomRef.current) { setIdleLeft(null); return }
      let o = {}; try { o = JSON.parse(room.metadata || '{}') } catch {}
      if (o.talk) Q.endAt = Math.max(Q.endAt, o.talk + END)
      const people = [room.localParticipant, ...room.remoteParticipants.values()]
      const heard = people.find((p) => p.isSpeaking || (spoke.current.get(p.identity) || 0) > now - 6000 || [...p.trackPublications.values()].some((x) => x.source === 'screen_share'))
      if (heard && now - (o.talk || 0) > 55_000 && now - Q.sent > 55_000 + Math.random() * 15_000) {
        Q.sent = now; ask('talk', { who: heard.identity }).then((r) => { if (r && r.talk) Q.endAt = Math.max(Q.endAt, r.talk + END) }).catch(() => {})
      }
      if (heard) Q.endAt = Math.max(Q.endAt, now + END)                          // (what this browser hears counts at once)
      if (!Q.endAt) return
      const left = Q.endAt - now
      setIdleLeft(left <= 10 * 60_000 ? Math.max(0, left) : null)
      if (left <= 0 && now - Q.ending > 30_000) { Q.ending = now; setTimeout(() => ask('end').then((r) => { if (r && !r.ended) fromWait(r) }).catch(() => {}), Math.random() * 8000) }
    }, 5000)
    return () => clearInterval(t)
  }, [phase]) // eslint-disable-line react-hooks/exhaustive-deps
  // the room's shared settings changed: video switched on, breakout rooms opened or closed
  metaRef.current = (md, first) => {
    let o = {}; try { o = JSON.parse(md || '{}') } catch {}
    if (o.video) setVideoOk((was) => { if (!was && !first) toast('Video is on. This meeting started as an audio call, so only its sound can be recorded.'); return true })
    if (o.back) { if (inRoomRef.current) { toast('Breakout rooms are closed. Back to the main room.'); moveTo(0) } return }
    if ('breakout' in o) {
      setBr(o.breakout)
      const j = joinInfo.current, k = o.breakout && j && o.breakout.assign ? Number(o.breakout.assign[j.identity]) || 0 : 0
      if (k && !inRoomRef.current && !first) { toast(`Breakout rooms are open. Taking you to Room ${k}.`); moveTo(k) }
    }
  }
  const inRoomRef = useRef(0); inRoomRef.current = inRoom
  async function moveTo(k) {
    const j0 = joinInfo.current, r = roomRef.current
    if (!j0 || movingRef.current || (k === inRoomRef.current && r)) return
    movingRef.current = true
    try {
      const j = await post('/api/meet', { code, name: (r && r.localParticipant.name) || name, room: k, as: j0.identity, seat: j0.seat })
      if (recRef.current) await stopRec()
      if (r) await r.disconnect()
      joinInfo.current = { ...j0, url: j.url, token: j.token, speaker: j.speaker, room: k, moved: true }
      setInRoom(k); await connect(joinInfo.current)
    } catch (e) { toast(sayErr(e, 'Couldn’t move rooms. Try again.')) } finally { movingRef.current = false }
  }
  async function breakout(rooms, minutes) {
    try { const r = await post('/api/meet/host', { action: 'breakout', code, rooms, minutes, ...seat() }); setBrMake(false); toast(`${r.people} people are going into ${r.rooms} rooms.`) } catch (e) { toast(sayErr(e)) }
  }
  async function breakoutEnd() { try { await post('/api/meet/host', { action: 'breakout-end', code, ...seat() }); setBr(null); if (inRoomRef.current) moveTo(0) } catch (e) { toast(sayErr(e)) } }
  async function switchToVideo() {
    setPop(null)
    if (!(joinInfo.current && joinInfo.current.videoSwitch) && !proNow) { setProAsk('Video meetings'); return }   // video for everyone is Pro (2026-12-17)
    if (!window.confirm('Switch this call to video? Everyone can then turn on their camera. It started as an audio call, so only its sound can be recorded.')) return
    try { await post('/api/meet/host', { action: 'video-on', code, ...seat() }) } catch (e) { toast(sayErr(e)) }
  }
  async function hostDo(action, p) {
    if (action === 'remove' && !window.confirm(`Remove ${p.name || 'this person'} from the meeting?`)) return
    try { await post('/api/meet/host', { action, code, identity: p.identity, ...seat() }); toast(action === 'allow-cam' ? `${p.name || 'They'} can use their camera now.` : action === 'deny-cam' ? `You said no to ${p.name || 'their'} camera.` : action === 'stop-cam' ? `${p.name || 'Their'} camera is off.` : action === 'allow-speak' ? `${p.name} can speak now.` : action === 'stop-speak' ? `${p.name} is listening again.` : action === 'mute' ? `${p.name || 'They'} is muted.` : action === 'make-cohost' ? `${p.name || 'They'} is a co-host now.` : action === 'unmake-cohost' ? `${p.name || 'They'} is no longer a co-host.` : `${p.name} was removed.`) }
    catch (e) { toast(sayErr(e)) }
  }
  async function muteAll() {                                                    // Install 59: quiet the whole room in one tap
    try { const r = await post('/api/meet/host', { action: 'mute-all', code, ...seat() }); toast(r.muted ? 'Everyone is muted. They can unmute themselves.' : 'Everyone is already muted.') } catch (e) { toast(sayErr(e)) }
  }
  async function startRec(audioOnly) {
    setAskRec(false)
    if (!room || recRef.current) return
    try {
      const r = new MeetRecorder({ room, title, audioOnly, stage: stageRef.current, code, kbps: recHigh ? 96 : 64 })
      await r.start(); recRef.current = r; setRec({ at: Date.now(), audioOnly })
      await me.setAttributes({ rec: '1' }).catch(() => {})
      toast(audioOnly ? 'Recording audio. Everyone can see it’s on.' : 'Recording. Everyone can see it’s on.')
      warnMicForRecording('recording')
    } catch (e) { showWhy(whyRecordFailed(e)) }
  }
  async function toggleFx(kind) {
    const on = !fx[kind], v = { ...fx, [kind]: on }; setFx(v); fxRef.current = v; rememberFx({ [kind]: on })
    const r = roomRef.current; if (!r) return
    const L = lkRef.current, pub = r.localParticipant.getTrackPublication(kind === 'noise' ? L.Track.Source.Microphone : L.Track.Source.Camera)
    if (!pub || !pub.track) { toast(on ? (kind === 'noise' ? 'Noise cancellation will be on when your mic is.' : 'Your background will be blurred when your camera is on.') : 'Turned off.'); return }
    try { await (kind === 'noise' ? setNoise(pub.track, on) : setBlur(pub.track, on)); setFxLive((x) => ({ ...x, [kind]: on })); toast(kind === 'noise' ? (on ? 'Noise cancellation is on.' : 'Noise cancellation is off.') : (on ? 'Your background is blurred.' : 'Background blur is off.')) }
    catch (e) { toast(sayErr(e, 'That didn’t work here.')); const back = { ...v, [kind]: !on }; setFx(back); fxRef.current = back; rememberFx({ [kind]: !on }) }
  }
  actRef.current = { toggleMic: () => toggleMic(), toggleCam: () => toggleCam(), leave: () => leave() }
  async function openMini() {
    setPop(null)
    try { await miniRef.current.show() } catch (e) { toast(e && e.name === 'NotAllowedError' ? 'Tap Mini window again to open it.' : 'This browser can’t open a mini window.') }
  }
  async function toggleNotes() {
    if (notesRef.current) { const r = notesRef.current; notesRef.current = null; setNoting(false); me.setAttributes({ notes: '' }).catch(() => {}); try { const f = await r.stop(); if (f && f.notes) { setNotesReady(true); toast('AI notes stopped. Make the notes when you’re ready.') } } catch {} return }
    try { const r = new MeetRecorder({ room, title, code, notesOnly: true }); await r.start(); notesRef.current = r; setNoting(true); await me.setAttributes({ notes: '1' }).catch(() => {}); warnMicForRecording('notes'); toast('AI notes are on. Everyone can see it.') }
    catch (e) { showWhy(whyRecordFailed(e)) }
  }
  function toggleCaptions() {                                               // the host (or a co-host) turns live captions on for everyone
    const on = !!(me.attributes && me.attributes.cc === '1')
    if (!on && !proNow) { setProAsk('Live captions'); return }
    if (!on && joinInfo.current && joinInfo.current.e2eeKey) { toast('Captions are off in encrypted meetings, so nothing anyone says leaves the meeting.'); return }
    me.setAttributes({ cc: on ? '' : '1' }).then(() => toast(on ? 'Live captions are off.' : 'Live captions are on for everyone.'), () => toast('Captions couldn’t change. Try again.'))
  }
  async function pauseRec() {
    const r = recRef.current; if (!r) return
    if (rec.pausedAt) { r.resume(); setRec({ ...rec, pausedAt: 0, pausedTotal: (rec.pausedTotal || 0) + (Date.now() - rec.pausedAt) }); me.setAttributes({ rec: '1' }).catch(() => {}); toast('Recording again.') }
    else { r.pause(); setRec({ ...rec, pausedAt: Date.now() }); me.setAttributes({ rec: 'paused' }).catch(() => {}); toast('Recording paused. Nothing is recorded until you resume.') }
  }
  async function stopRec() {
    const r = recRef.current; if (!r) return
    recRef.current = null; setRec(null)
    if (roomRef.current) roomRef.current.localParticipant.setAttributes({ rec: '' }).catch(() => {})
    try { const f = await r.stop(); toast(f ? 'Recording saved to this device: ' + f.name : 'Nothing was recorded.'); if (f && f.notes && (canNotes || cohostRef.current)) setNotesReady(true) }
    catch { toast('The recording couldn’t be saved. Reopen this page to try again.') }
  }
  async function react(e) {
    const now = Date.now(); if (!room || now - lastReact.current < 350) return
    lastReact.current = now; float(e, 'You')
    me.publishData(new TextEncoder().encode(JSON.stringify({ e })), { reliable: true, topic: 'react' }).catch(() => {})
  }
  async function savePending(x) { try { const f = await saveRecording(x.id); if (f) toast('Saved: ' + f.name) } catch { toast('That recording couldn’t be saved.') } setPending(await pendingRecordings()) }
  async function dropPending(x) { if (!window.confirm('Delete this unsaved recording? It can’t be recovered.')) return; await discardRecording(x.id).catch(() => {}); setPending(await pendingRecordings()) }
  async function leave() { setLeaving(false); if (miniRef.current) miniRef.current.close(); controlsOff.current(); if (recRef.current) await stopRec(); if (notesRef.current) await toggleNotes(); saidLeft(); if (roomRef.current) roomRef.current.disconnect() }
  async function endForAll() {
    setLeaving(false)
    if (recRef.current) await stopRec()
    if (notesRef.current) await toggleNotes()
    try { await post('/api/meet/host', { action: 'end', code }) } catch (e) { toast(sayErr(e)); return }
    endedRef.current = true; setPhase('ended'); if (roomRef.current) roomRef.current.disconnect()
  }
  async function copyLink() {
    const url = hereLink(code)
    try { await navigator.clipboard.writeText(url); toast('Meeting link copied.') } catch { window.prompt('Copy the meeting link:', url) }
  }

  const lkPeople = phase === 'in' && roomRef.current ? roomRef.current.remoteParticipants.size + 1 : 0
  useEffect(() => {
    const j = joinInfo.current || {}, free = j.full || 100
    if (!host || !j.pricing || extraOk || j.full === 3) return                    // one-on-ones hold 3: nothing to warn about
    const at = lkPeople >= free - 10 ? free - 10 : lkPeople >= free - 20 ? free - 20 : 0
    if (at && at > warned.current) { warned.current = at; toast(`${lkPeople} people are in. Up to ${free} is free. Past ${free}, each extra person costs ₦${j.extraPrice} for every 30 minutes, only if you let them in.`) }
  }, [lkPeople, host, extraOk])   // eslint-disable-line react-hooks/exhaustive-deps

  // The Olexweb Meet Android app (version 2 and later) draws its own call screen around this page (top bar, controls,
  // chat, people), the same as in peer-to-peer calls (P2PRoom). Nothing here runs on the website.
  const [native] = useState(() => { const a = meetApp(); try { return !!(a && a.nativeCall && a.nativeCall()) } catch { return false } })
  useEffect(() => {
    if (!native || phase !== 'in') return
    const a = meetApp(), room = roomRef.current, me = room && room.localParticipant; if (!a || !me) return
    const acts = {
      mic: toggleMic, cam: () => (camOk ? toggleCam() : askCam()), ask: askCam, hand: toggleHand, react: (e) => react(e), chat: (t) => { sendChat(t) }, read: () => setUnread(0),
      leave: () => (host ? setLeaving(true) : leave()), panel: (x) => setPanel(x || null), tools: () => { seeTools(); setPop('more') }, saver: toggleSaver,
      rec: () => (rec ? stopRec() : setAskRec(true)), pause: () => pauseRec(), notes: () => toggleNotes(),
      poll: () => { if (!proNow) setProAsk('Polls and quizzes'); else setPollMake(true) }, captions: () => toggleCaptions(), video: () => switchToVideo(), share: () => toggleShare(),
    }
    window.__olexCall = (k, v) => { try { const f = acts[k]; if (f) f(v) } catch {} }
    const all = [me, ...room.remoteParticipants.values()], at = (p, k) => p.attributes && p.attributes[k]
    const snap = { v: 1, title, link: hereLink(code), code, mic: !!me.isMicrophoneEnabled, cam: !!me.isCameraEnabled, screen: !!me.isScreenShareEnabled, canShare: canSpeak, hand: !!at(me, 'hand'), canSpeak, camOk, canAsk: canSpeak && !camOk, asked: !!at(me, 'cam'),
      host, boss, saver, secured: !!(joinInfo.current && joinInfo.current.e2eeKey), keyBad: false, weak: !!conn.weak, startedAt: startedAt || Date.now(), unread, panel: panel || '', count: all.length, reactions: REACTIONS,
      recording: !!rec || all.some((p) => isBoss(p) && at(p, 'rec')), recPaused: rec ? !!rec.pausedAt : false, canRec: boss && canRecord(), myRec: !!rec, myRecPaused: !!(rec && rec.pausedAt), noting, pro: proNow,
      cc: at(me, 'cc') === '1', qa: false, videoSwitch: host && !videoOk, files: false, safety: false,
      people: all.slice(0, 300).map((p) => ({ id: p.identity, name: p.name || 'Guest', me: p === me, host: isHostId(p.identity), co: isBoss(p) && !isHostId(p.identity), mic: !!p.isMicrophoneEnabled, hand: !!at(p, 'hand'), talk: !!p.isSpeaking, link: '' })),
      chat: messages.slice(-60).map((m) => ({ id: String(m.id), name: m.name || '', me: !!m.mine || m.who === me.identity, text: String(m.text || '') })) }
    try { a.callUi(JSON.stringify(snap)) } catch {}
  })

  // ---------- screens other than the room ----------
  if (phase === 'p2p' && p2p) return <P2PRoom key={p2p.n || 0} {...p2p} code={code} title={title} link={hereLink(code)} ui={{ I, Chat, Elapsed, tone, initials, REACTIONS, ReportBox, NotesPanel, RecTime, BreakoutMaker }} pro={proNow} audioStart={audioStart} canNotes={canNotes}
    onDone={(why, st) => { if (why === 'room' && st && st.next) { setP2P((x) => ({ ...x, info: st.next, mic: !!st.mic, cam: !!st.cam, inRoom: st.room, n: (x.n || 0) + 1 })); if (st.notes && boss) setNotesReady(true); return }   // breakout rooms: the same screen, another room
      setP2P(null); if (st && st.notes && boss) setNotesReady(true); if (why === 'moved') { setMicOn(!!(st && st.mic)); setCamOn(!!(st && st.cam)); setPhase('joining'); rejoinRef.current = true; setRejoin((n) => n + 1); return } if (why === 'full') { setPhase('lobby'); setError('This call is full (5,000 people).') } else setPhase(why === 'ended' ? 'ended' : why === 'removed' ? 'removed' : why === 'elsewhere' ? 'away' : 'left') }} />
  if (phase !== 'in') return (<div className="mt mt-solo">{showNotes ? <NotesPanel code={code} title={title} make who={seat()} onClose={() => setShowNotes(false)} /> : null}
    <header className="mt-top2"><BackButton home="/meet" className="mt-back" /><a className="mt-brand2" href="/meet"><img src="/meet/logo-96.png" alt="" width="30" height="30" /><span>Olexweb <b>Meet</b></span></a>
      <span className="mt-sp" />{code ? <button type="button" className="mt-code2" onClick={() => { try { navigator.clipboard.writeText(location.href.split('?')[0]) } catch {} setCopied(true); setTimeout(() => setCopied(false), 1800) }} title="Copy the meeting link">{I.link || null}<span>{copied ? 'Link copied' : code}</span></button> : null}</header>
    <main className={'mt-card' + (!['ended', 'removed', 'unavailable', 'left', 'waiting'].includes(phase) ? ' mt-lob2' : '')}>
      {phase === 'ended' ? <><WrapHead title={title} from={startedAt} peak={peak.current} eyebrow="That’s a wrap" /><h1 className="mt-h mt-wrap-h">This meeting has ended</h1><p className="mt-p mt-wrap-p">{boss && notesReady ? 'Your recording is saved. Olex AI can turn it into notes: a summary, decisions and action items.' : 'Thanks for being here. We hope it was a good one.'}</p>
          {boss && notesReady ? <div className="mt-row"><button className="mt-btn mt-go" onClick={() => setShowNotes(true)}>Make AI notes</button></div> : null}</>
        : phase === 'removed' ? <><h1 className="mt-h">You were removed from the meeting</h1><p className="mt-p">The host removed you. If that was a mistake, ask them for the link again.</p></>
        : phase === 'twice' ? <><h1 className="mt-h">You’re already in this meeting on another device</h1><p className="mt-p">Use this device instead, or keep the call where it is. You can’t be in on both at once.</p>
          <button type="button" className="mt-btn mt-go" onClick={() => { takeOverRef.current = true; join() }}>Switch to this device</button>
          <a className="mt-btn" href="/meet" style={{ marginTop: 10, display: 'block', textAlign: 'center' }}>Keep the other device</a></>
        : phase === 'away' ? <><h1 className="mt-h">This call moved to your other device</h1><p className="mt-p">You joined from another device, so this one left the call. Anything you were recording here was saved on this device.</p>
          <button type="button" className="mt-btn mt-go" onClick={() => { takeOverRef.current = true; join() }}>Switch back to this device</button></>
        : phase === 'unavailable' ? <><h1 className="mt-h">Meetings aren’t available right now</h1><p className="mt-p">Try again in a little while.</p></>
        : phase === 'left' ? <><WrapHead title={title} from={startedAt} peak={peak.current} eyebrow="See you soon" /><h1 className="mt-h mt-wrap-h">You left the meeting</h1>{heldFor(code) ? <p className="mt-p mt-wrap-p">Your recording is paused, not stopped. Join again before {new Date(heldFor(code).until).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })} and it carries on in the same file. After that it stops and saves to this device. <button type="button" className="mt-link" onClick={saveHeld}>Stop and save it now</button></p> : null}{boss && notesReady ? <p className="mt-p mt-wrap-p">Your recording is saved. Olex AI can turn it into notes: a summary, decisions and action items.</p> : null}<div className="mt-row">{boss && notesReady ? <button className="mt-btn mt-go" onClick={() => setShowNotes(true)}>Make AI notes</button> : null}<button className={'mt-btn' + (boss && notesReady ? '' : ' mt-go')} onClick={() => { setPhase('lobby'); setMessages([]) }}>Join again</button></div></>
        : phase === 'waiting' ? <><h1 className="mt-h">{title}</h1>{startsAt ? <When at={startsAt} minutes={minutes} code={code} title={title} /> : null}{regRequired && !host ? (myEntry ? <p className="mt-p mt-thanks">You’re registered. Your entry code: <b className="mt-code">{myEntry.length === 8 ? myEntry.slice(0, 4) + '-' + myEntry.slice(4) : myEntry}</b></p> : <RegisterBox code={code} required onEntry={(e) => { try { localStorage.setItem(passKey, e.replace('-', '')) } catch {} setMyEntry(e) }} />) : startsAt && new Date(startsAt) > new Date() ? <RegisterBox code={code} /> : null}<p className="mt-p mt-wait"><span className="mt-pulse" aria-hidden="true" />Waiting for the host to start the meeting. You’ll go in by yourself when they do.</p>
          <div className="mt-row"><button className="mt-btn" onClick={() => setPhase('lobby')}>Back</button></div></>
        : <form onSubmit={join} className="mt-lobby">
          <div className="mt-gl">
          <div className={'mt-preview' + (camOn ? ' on' : '')}>
            <video ref={previewRef} muted playsInline autoPlay className="mt-mirror" />
            {!camOn ? (myPic && PIC_OK.test(myPic) && !picBroken ? <img className="mt-av mt-av-lg mt-pic" src={myPic} alt="" referrerPolicy="no-referrer" onError={() => setPicBroken(true)} /> : <span className="mt-av mt-av-lg" style={{ background: tone(name || 'x') }}>{initials(name || '?')}</span>) : null}
          </div>
          {host || speakers === 'everyone' ? <div className="mt-toggles" role="group" aria-label="Before you join">
            <button type="button" className="mt-chip" aria-pressed={micOn} onClick={() => setMicOn((m) => !m)}>{micOn ? I.mic : I.micOff}{micOn ? 'Mic on' : 'Mic off'}</button>
            {videoOk || host ? <button type="button" className="mt-chip" aria-pressed={camOn} disabled={saver} onClick={() => previewOn(!camOn)}>{camOn ? I.cam : I.camOff}{camOn ? 'Camera on' : 'Camera off'}</button> : <span className="mt-chip mt-audiochip">{I.mic}Audio call</span>}
            <button type="button" className="mt-chip" aria-pressed={saver} onClick={() => { const on = !saver; setSaver(on); if (on && camOn) previewOn(false) }}>{I.leaf}Data saver</button>
            {noiseOk ? <button type="button" className="mt-chip" aria-pressed={fx.noise} onClick={() => { const v = { ...fx, noise: !fx.noise }; setFx(v); fxRef.current = v; rememberFx({ noise: v.noise }) }}>{I.wave}Noise cancellation</button> : null}
            {blurOk ? <button type="button" className="mt-chip" aria-pressed={fx.blur} onClick={() => { const v = { ...fx, blur: !fx.blur }; setFx(v); fxRef.current = v; rememberFx({ blur: v.blur }) }}>{I.blur}Blur background</button> : null}
          </div> : <div className="mt-toggles"><button type="button" className="mt-chip" aria-pressed={saver} onClick={() => setSaver((s) => !s)}>{I.leaf}Data saver</button></div>}
          {saver ? <p className="mt-hint">Data saver: you’ll hear everyone and see shared screens, but not cameras. Best on a weak or costly connection.</p> : null}
          </div>
          <div className="mt-gr">
          {host && goesOn ? <p className="mt-hint" role="status">Your recording of this meeting is paused. Start again within 10 minutes of leaving and it carries on in the same file.</p> : null}
          {pending.length ? <div className="mt-pending" role="status">
            <b>{pending.length === 1 ? 'A recording wasn’t saved' : `${pending.length} recordings weren’t saved`}</b>
            {pending.map((x) => <div key={x.id} className="mt-pending-row"><span>{fileName(x)}</span>
              <button type="button" className="mt-btn mt-xs mt-go" onClick={() => savePending(x)}>Save</button>
              <button type="button" className="mt-btn mt-xs mt-ghost" onClick={() => dropPending(x)}>Delete</button></div>)}
          </div> : null}
          <span className="mt-eyebrow">{host ? 'You’re the host' : 'You’re invited'}</span>
          <h1 className="mt-h">{title}</h1>

          {startsAt ? <When at={startsAt} minutes={minutes} code={code} title={title} host={host} /> : null}
          <p className="mt-p">{host ? 'You’re the host. Joining starts the meeting for everyone with the link.' : speakers === 'invited' ? 'You’ll join as a listener. Raise your hand to ask to speak, and use the chat anytime.' : asks ? 'The host asks for a few details before you join. Then check your mic and camera.' : 'Check your name, mic and camera, then join.'}</p>
          <label className="mt-lab" htmlFor="mt-name">Your name</label>
          <input id="mt-name" className="mt-in" value={name} maxLength={40} autoComplete="name" onChange={(e) => setName(e.target.value)} placeholder="How others will see you" />
          {iosTip ? <p className="mt-iostip">On iPhone, keep this page open while you talk. If you switch apps, your mic pauses until you come back (Apple’s rule for websites).</p> : null}
          {asks ? <div className="mt-asks">
            {form.phone !== 'off' ? <><label className="mt-lab" htmlFor="mt-phone">Phone number{form.phone === 'optional' ? ' (optional)' : ''}</label>
              <input id="mt-phone" className="mt-in" type="tel" inputMode="tel" autoComplete="tel" maxLength={30} value={det.phone} onChange={(e) => setDet({ ...det, phone: e.target.value })} placeholder="+234 801 234 5678" /></> : null}
            {form.email !== 'off' ? <><label className="mt-lab" htmlFor="mt-email">Email{form.email === 'optional' ? ' (optional)' : ''}</label>
              <input id="mt-email" className="mt-in" type="email" inputMode="email" autoComplete="email" maxLength={200} value={det.email} onChange={(e) => setDet({ ...det, email: e.target.value })} placeholder="you@example.com" /></> : null}
            {form.org ? <><label className="mt-lab" htmlFor="mt-org">Organisation or role (optional)</label>
              <input id="mt-org" className="mt-in" maxLength={100} autoComplete="organization" value={det.org} onChange={(e) => setDet({ ...det, org: e.target.value })} /></> : null}
            {form.question ? <><label className="mt-lab" htmlFor="mt-ans">{form.question} (optional)</label>
              <input id="mt-ans" className="mt-in" maxLength={500} value={det.answer} onChange={(e) => setDet({ ...det, answer: e.target.value })} /></> : null}
            <label className="mt-consent"><input type="checkbox" checked={det.consent} onChange={(e) => setDet({ ...det, consent: e.target.checked })} />
              <span>Share these details with the host of this meeting. Only the host sees them. They’re kept {keepWords(form.keep)}{form.keep ? ' after the meeting' : ''}, then deleted.</span></label>
          </div> : null}
          {error ? <p className="mt-err" role="alert">{error}</p> : null}
          {membersOf ? <div className="mt-asks">{membersOf.handle ? <a className="mt-btn" href={`/meet/h/${membersOf.handle}/join`}>See the membership</a> : null}{!membersOf.signedIn ? <a className="mt-btn" href={`/meet?next=${encodeURIComponent('/meet/' + code)}#signin`}>Sign in</a> : null}</div> : null}
          {!host && (regRequired || price > 0 || needReg) ? <div className="mt-asks"><label className="mt-lab" htmlFor="mt-entry">{myEntry ? `Your entry code: ${myEntry.length === 8 ? myEntry.slice(0, 4) + '-' + myEntry.slice(4) : myEntry}` : 'Have an entry code? (from your email)'}</label>
            {!myEntry ? <input id="mt-entry" className="mt-in" value={entryIn} maxLength={12} autoCapitalize="characters" autoComplete="off" spellCheck="false" onChange={(e) => setEntryIn(e.target.value)} placeholder="ABCD-2345" /> : null}</div> : null}
          {!host && (regRequired || needReg) && !myEntry ? <RegisterBox code={code} required name={name} onEntry={(e) => { try { localStorage.setItem(passKey, e.replace('-', '')) } catch {} setMyEntry(e); setError('') }} /> : null}
          {(needTicket || (price > 0 && !host)) ? <div className="mt-asks"><p className="mt-lab">Ticket: ₦{Number(price).toLocaleString('en-NG')}{needTicket ? '' : ' (if you already have one, just join)'}</p>
            <input className="mt-in" type="email" maxLength={200} value={buyer} onChange={(e) => setBuyer(e.target.value)} placeholder="Your email (for your ticket)" autoComplete="email" />
            <button type="button" className="mt-btn" disabled={buying || !name.trim() || !buyer.trim()} onClick={buyTicket}>{buying ? 'Opening Paystack…' : `Buy a ticket (₦${Number(price).toLocaleString('en-NG')})`}</button></div> : null}
          {host && kind !== 'one' ? <p className="mt-hint">Up to 100 people join free. If more come, you choose whether to let them in: each extra person is billed for every 30 minutes they stay, on one invoice after the meeting. You’ll be told at 80 and 90 people.</p> : null}
          <button type="submit" className="mt-btn mt-go" disabled={phase === 'joining'}>{phase === 'joining' ? 'Joining…' : host ? 'Start the meeting' : 'Join the meeting'}</button>
          <p className="mt-trust">No account needed to join · encrypted in transit · works on mobile data</p>
          </div>
        </form>}
      {phase === 'ended' || phase === 'left' ? <AfterMeeting code={code} info={joinInfo.current} boss={boss} /> : null}
    </main>
  </div>)

  // ---------- the room ----------
  const lk = lkRef.current, S = lk.Track.Source
  const all = [me, ...room.remoteParticipants.values()]
  const speaksNow = (p) => !!(p.permissions && p.permissions.canPublish)
  const share = all.map((p) => ({ p, pub: p.getTrackPublication(S.ScreenShare) })).find((x) => x.pub && x.pub.track && !x.pub.isMuted)
  const L = layout.current, order = L.order, rank = (p) => { const i = order.indexOf(p.identity); return i < 0 ? (isHostId(p.identity) && !order.length ? -1 : 1e15 + (+p.joinedAt || 0)) : i }
  const onStage = all.filter((p) => speaksNow(p) || isBoss(p)).sort((a, b) => rank(a) - rank(b))
  const limit = share ? 4 : all.length > BIG_MEETING ? (narrow ? 4 : 9) : narrow ? PHONE_TILES : MAX_TILES   // Install 67: big meetings show fewer tiles, so each person downloads fewer videos
  const listeners = all.filter((p) => !onStage.includes(p))
  if (all.length > peak.current) peak.current = all.length
  const seated = new Set(order), byId = new Map(onStage.map((p) => [p.identity, p]))   // seats in order; someone who just left holds theirs for 3 seconds
  const seq = [...order.filter((id) => byId.has(id) || L.shown.has(id)).map((id) => byId.get(id) || { ghost: id }), ...onStage.filter((p) => !seated.has(p.identity))]
  const tiles = seq.slice(0, seq.length > limit || listeners.length ? limit - 1 : limit)   // the "more" tile takes the last place, so the grid never overflows
  if (me && !tiles.includes(me) && onStage.includes(me)) tiles[tiles.length - 1] = me        // you always see yourself
  const hidden = onStage.length - tiles.filter((x) => !x.ghost).length
  L.vis = tiles.length; L.shown = new Set(tiles.map((x) => x.ghost || x.identity)); for (const p of tiles) if (!p.ghost) L.names.set(p.identity, p.name)
  rects.current = tileBoxes(gridRef.current)                                     // where each tile is on screen right now, for the glide
  const hands = all.filter((p) => p.attributes && p.attributes.hand).sort((a, b) => Number(a.attributes.hand) - Number(b.attributes.hand))
  const camsUsed = boss && !videoOk ? all.filter((p) => isBoss(p) || (speaksNow(p) && camAllowed(p.permissions))).length : 0   // Install 67: at most 5
  const camAsks = boss ? all.filter((p) => p !== me && p.attributes && p.attributes.cam && !(p.attributes && p.attributes.hand)) : []   // Install 67: asking to use a camera
  const audioPubs = [...room.remoteParticipants.values()].flatMap((p) => [...p.audioTrackPublications.values()].filter((x) => x.track))
  const canShare = canSpeak   // every device shows the button (appScreen.js): browser sharing, the Android app's own, or a plain message
  const recording = !!rec || all.some((p) => isBoss(p) && p.attributes && p.attributes.rec)
  const notesOn = noting || all.some((p) => isBoss(p) && p.attributes && p.attributes.notes)
  const recPaused = rec ? !!rec.pausedAt : all.some((p) => isBoss(p) && p.attributes && p.attributes.rec === 'paused')
  const hand = !!(me.attributes && me.attributes.hand)
  const ccOn = proNow && !(joinInfo.current && joinInfo.current.e2eeKey) && all.some((p) => isBoss(p) && p.attributes && p.attributes.cc === '1')

  return (<div className={'mt mt-in-room' + (panel ? ' mt-panel-on' : '') + (native ? ' mt-native' + (pop ? ' mt-native-pop' : '') : '')} data-noise={fxLive.noise ? 'on' : 'off'} data-blur={fxLive.blur ? 'on' : 'off'} onPointerDown={(e) => { if (pop && !e.target.closest('.mt-popwrap')) setPop(null) }}>
    <header className="mt-top">
      <div className="mt-title"><span className="mt-brand3" aria-label="Olexweb Meet"><img src="/meet/logo-96.png" alt="" width="28" height="28" /><span>Olexweb <b>Meet</b></span></span><b>{title}</b><Elapsed from={startedAt} /><DataMeter roomRef={roomRef} />{recording ? <span className={'mt-recbadge' + (recPaused ? ' mt-paused' : '')} role="status"><i aria-hidden="true" />{recPaused ? <><span className="mt-tl">Recording paused</span><span className="mt-ts">Paused</span></> : <><span className="mt-tl">Recording</span><span className="mt-ts">REC</span></>}</span> : null}{notesOn ? <span className="mt-recbadge mt-notesbadge" role="status" title="AI notes are on" aria-label="AI notes are on"><i aria-hidden="true" /><span className="mt-tl">AI notes</span><span className="mt-ts">AI</span></span> : null}{joinInfo.current && joinInfo.current.e2eeKey ? <span className="mt-recbadge mt-notesbadge" title="Only people in this meeting can see and hear it" role="status">🔒 Encrypted</span> : null}</div>
      <div className="mt-top-end">
        {meetApp() ? <button className="mt-btn mt-sm mt-apphome" onClick={() => { try { meetApp().openHome() } catch {} }} title="Open Meet while the call carries on" aria-label="Meet home (the call carries on)"><svg className="i" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 11.5 12 5l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5h-5v5H5a1 1 0 0 1-1-1z" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" /></svg></button> : null}
        <span className="mt-count" title="People in the meeting">{I.people}{all.length}</span>
        <button className="mt-btn mt-sm" onClick={copyLink}>{I.link}<span>Copy link</span></button>
      </div>
    </header>

    {conn.reconnecting ? <p className="mt-banner" role="status">Reconnecting… Your audio comes back on its own.</p>
      : conn.weak ? <p className="mt-banner mt-warn" role="status">{I.weak}Your connection is weak.{!saver ? <> <button className="mt-link" onClick={toggleSaver}>Turn on Data saver</button> to keep voices clear.</> : ' Voices come first.'}</p> : null}
    {boss && !extraOk && all.length >= ((joinInfo.current && joinInfo.current.full) || 100) ? <p className="mt-banner mt-warn" role="status">Your meeting is full ({all.length} people), so new people can’t get in.
      {joinInfo.current && joinInfo.current.pricing ? <> <button className="mt-link" onClick={allowExtra}>Let more people in</button> ({'₦' + joinInfo.current.extraPrice} per extra person for every 30 minutes, one invoice after the meeting), or</> : null} <a className="mt-link" href={location.pathname.startsWith('/meet/') ? '/meet' : '/'} target="_blank" rel="noopener">start a new meeting</a> and share its link with them.</p> : null}
    {boss && all.length > 100 ? <p className="mt-banner" role="status">{Array.from({ length: Math.ceil(all.length / 100) }, (_, i) => `Room ${i + 1}: ${Math.min(100, all.length - i * 100)}`).join(' · ')}{extraOk ? ' · extra people are billed after the meeting' : ''}</p> : null}
    {br || inRoom ? <div className="mt-banner mt-brbar" role="status">
      <span>{inRoom ? <b>Room {inRoom}</b> : <b>Breakout rooms are open</b>}{br ? ` · ${Math.max(0, Math.floor((br.until - Date.now()) / 60000))}:${String(Math.max(0, Math.floor((br.until - Date.now()) / 1000) % 60)).padStart(2, '0')} left` : ''}</span>
      {boss && br ? <span className="mt-brrooms">{inRoom ? <button className="mt-link" onClick={() => moveTo(0)}>Main room</button> : null}{Array.from({ length: br.n }, (_, i) => i + 1).filter((k) => k !== inRoom).map((k) => <button key={k} className="mt-link" onClick={() => moveTo(k)}>Room {k}</button>)}
        {host ? <button className="mt-link" onClick={breakoutEnd}>Bring everyone back</button> : null}</span> : null}</div> : null}
    {camsUsed >= 5 ? <p className="mt-banner mt-warn" role="status">{I.cam}{camsUsed} people can use their camera, the most a meeting allows for now. To allow someone else, stop a camera in People.</p> : null}
    {boss && notesReady ? <p className="mt-banner" role="status">Your recording is ready for AI notes. <button className="mt-link" onClick={() => setShowNotes(true)}>Make AI notes</button><button className="mt-x mt-x-sm" onClick={() => setNotesReady(false)} aria-label="Hide">{I.close}</button></p> : null}
    {idleLeft != null ? <p className="mt-banner mt-warn mt-idle" role="alert">{I.clock}{idleLeft > 0 ? `Nobody has spoken for a while. This meeting ends in ${Math.max(1, Math.ceil(idleLeft / 60_000))} minute${Math.ceil(idleLeft / 60_000) > 1 ? 's' : ''} unless someone talks or shares their screen.` : 'Ending this meeting: nobody has spoken for 30 minutes.'}</p> : null}
    {conn.audioBlocked ? <p className="mt-banner" role="status">Sound is off in this browser. <button className="mt-link" onClick={() => room.startAudio().then(() => setConn((c) => ({ ...c, audioBlocked: false }))).catch(() => {})}>Turn on sound</button></p> : null}

    <div className="mt-body">
      <main ref={stageRef} className={'mt-stage' + (share ? ' mt-sharing' : '')} aria-label="People in the meeting">
        <div className="mt-floats" aria-hidden="true">{floats.map((f) => <span key={f.id} className="mt-float" style={{ left: f.x + '%' }}><b>{f.e}</b><small>{f.who}</small></span>)}</div>
        {share ? <Shared pub={share.pub} who={share.p} local={share.p === me} /> : null}
        {panel !== 'chat' ? <PollCard live={live} boss={boss} /> : null}
        <MarkLayer mark={joinInfo.current && joinInfo.current.mark} />
        <Captions room={room} lk={lk} on={ccOn} talk={canSpeak && me.isMicrophoneEnabled} hidden={ccHide} />
        <div ref={gridRef} className="mt-grid" data-n={Math.min(tiles.length + (hidden > 0 || listeners.length ? 1 : 0), limit)}>
          {tiles.map((p) => p.ghost ? <div key={p.ghost} data-id={p.ghost} className="mt-tile mt-gone" aria-hidden="true"><span className="mt-av" style={{ background: tone(p.ghost) }}>{initials(L.names.get(p.ghost))}</span></div>
            : <Tile key={p.identity} p={p} me={p === me} lk={lk} saver={saver} levelEls={levelEls} />)}
          {hidden > 0 || listeners.length ? <button data-id="more" className="mt-tile mt-more" onClick={() => setPanel('people')}>
            {hidden > 0 ? <b>{hidden} more on stage</b> : null}{listeners.length ? <span>{listeners.length} listening</span> : null}</button> : null}
        </div>
      </main>
      {panel ? <aside className="mt-panel" aria-label={panel === 'chat' ? 'Chat' : 'People'}>
        <div className="mt-panel-h"><h2>{panel === 'chat' ? 'Chat' : panel === 'qa' ? 'Questions' : `People (${all.length})`}</h2><button className="mt-x" onClick={() => setPanel(null)} aria-label="Close">{I.close}</button></div>
        {panel === 'qa' ? <QAPanel live={live} boss={boss} myId={me.identity} /> : panel === 'chat' ? <><PollCard live={live} boss={boss} inChat /><Chat messages={messages} send={sendChat} myId={me.identity} /></>
          : <><People all={all} me={me} host={host} boss={boss} hands={[...hands, ...camAsks]} speaksNow={speaksNow} hostDo={hostDo} muteAll={muteAll} lk={lk} audioFirst={!videoOk} />{!host ? <button className="mt-report-link" onClick={() => setReporting(true)}>Report this meeting</button> : null}</>}
      </aside> : null}
    </div>

    <nav className="mt-bar" aria-label="Meeting controls">
      {canSpeak ? <>
        <button className={'mt-c' + (me.isMicrophoneEnabled ? '' : ' mt-off')} aria-pressed={me.isMicrophoneEnabled} onClick={toggleMic}>{me.isMicrophoneEnabled ? I.mic : I.micOff}<span>{me.isMicrophoneEnabled ? 'Mute' : 'Unmute'}</span></button>
        {camOk ? <button className={'mt-c' + (me.isCameraEnabled ? '' : ' mt-off')} aria-pressed={me.isCameraEnabled} onClick={toggleCam}>{me.isCameraEnabled ? I.cam : I.camOff}<span>{me.isCameraEnabled ? 'Stop video' : 'Start video'}</span></button>
          : <button className={'mt-c mt-off mt-locked' + (camAsked ? ' mt-on' : '')} aria-pressed={camAsked} onClick={askCam} title="Audio first: ask the host to use your camera">{I.camOff}<span>{camAsked ? 'Asked' : 'Ask for video'}</span></button>}
        {canShare ? <button className={'mt-c mt-wide' + (me.isScreenShareEnabled ? ' mt-on' : '')} aria-pressed={me.isScreenShareEnabled} onClick={toggleShare}>{I.share}<span>{me.isScreenShareEnabled ? 'Stop sharing' : 'Share screen'}</span></button> : null}
      </> : null}
      <button className={'mt-c' + (boss ? ' mt-wide' : '') + (hand ? ' mt-on' : '')} aria-pressed={hand} onClick={toggleHand}>{I.hand}<span>{hand ? 'Lower hand' : 'Raise hand'}</span></button>
      <span className="mt-popwrap">
        <button className={'mt-c' + (pop === 'react' ? ' mt-on' : '')} aria-expanded={pop === 'react'} onClick={() => setPop((x) => (x === 'react' ? null : 'react'))}>{I.smile}<span>React</span></button>
        {pop === 'react' ? <span className="mt-pop mt-reacts" role="group" aria-label="Send a reaction">{REACTIONS.map((e) => <button key={e} onClick={() => react(e)} aria-label={'Send ' + e}>{e}</button>)}</span> : null}
      </span>
      {boss && canRecord() ? <button className={'mt-c' + (rec ? ' mt-recording' : '')} aria-pressed={!!rec} onClick={() => (rec ? stopRec() : setAskRec(true))}>{rec ? I.stop : I.rec}<span>{rec ? <RecTime from={rec.at} paused={rec.pausedAt} pausedTotal={rec.pausedTotal} /> : 'Record'}</span></button> : null}
      {boss && canRecord() ? <button className={'mt-c mt-wide' + (noting ? ' mt-on' : '')} aria-pressed={noting} onClick={toggleNotes}>{I.notes}<span>{noting ? 'Stop notes' : 'AI notes'}</span></button> : null}
      {boss && rec ? <button className={'mt-c' + (rec.pausedAt ? ' mt-on' : '')} aria-pressed={!!rec.pausedAt} onClick={pauseRec}>{rec.pausedAt ? I.rec : I.pause}<span>{rec.pausedAt ? 'Resume' : 'Pause'}</span></button> : null}
      <button className={'mt-c' + (panel === 'chat' ? ' mt-on' : '')} aria-pressed={panel === 'chat'} onClick={() => setPanel((x) => (x === 'chat' ? null : 'chat'))}>{I.chat}<span>Chat</span>{unread ? <i className="mt-badge" aria-label={unread + ' new'}>{unread > 9 ? '9+' : unread}</i> : null}</button>
      <button className={'mt-c' + (panel === 'people' ? ' mt-on' : '')} aria-pressed={panel === 'people'} onClick={() => setPanel((x) => (x === 'people' ? null : 'people'))}>{I.people}<span>People</span>{boss && hands.length + camAsks.length ? <i className="mt-badge">{hands.length + camAsks.length}</i> : null}</button>
      <button className={'mt-c mt-wide' + (saver ? ' mt-on' : '')} aria-pressed={saver} onClick={toggleSaver}>{I.leaf}<span>Data saver</span></button>
      <span className="mt-popwrap">
        <button className={'mt-c mt-tools' + (pop === 'more' ? ' mt-on' : '')} aria-expanded={pop === 'more'} aria-label="Meeting tools" onClick={() => { seeTools(); setPop((x) => (x === 'more' ? null : 'more')) }}>{I.tools}<span>Tools</span>{toolsNew ? <i className="mt-spark" aria-hidden="true" /> : null}</button>
        {pop === 'more' ? <span className="mt-pop mt-menu" role="menu"><span className="mt-mhead" aria-hidden="true">Meeting tools</span>
          {canShare ? <button className="mt-narrow" role="menuitem" onClick={() => { setPop(null); toggleShare() }}>{I.share}{me.isScreenShareEnabled ? 'Stop sharing' : 'Share screen'}</button> : null}
          <button className="mt-narrow" role="menuitemcheckbox" aria-checked={saver} onClick={() => { setPop(null); toggleSaver() }}>{I.leaf}Data saver{saver ? ': on' : ''}</button>
          <button role="menuitem" onClick={() => { setPop(null); waOpen(waText({ title, link: hereLink(code), live: true })) }}>{I.link}Invite on WhatsApp</button>
          {miniOk ? <button role="menuitem" onClick={openMini}>{I.mini}Mini window</button> : null}
          {noiseOk ? <button role="menuitemcheckbox" aria-checked={fx.noise} onClick={() => { setPop(null); toggleFx('noise') }}>{I.wave}Noise cancellation{fx.noise ? ': on' : ''}</button> : null}
          {blurOk ? <button role="menuitemcheckbox" aria-checked={fx.blur} onClick={() => { setPop(null); toggleFx('blur') }}>{I.blur}Blur background{fx.blur ? ': on' : ''}</button> : null}
          {boss ? <button className="mt-narrow" role="menuitemcheckbox" aria-checked={hand} onClick={() => { setPop(null); toggleHand() }}>{I.hand}{hand ? 'Lower hand' : 'Raise hand'}</button> : null}
          {boss && canRecord() ? <button className="mt-narrow" role="menuitemcheckbox" aria-checked={noting} onClick={() => { setPop(null); toggleNotes() }}>{I.notes}{noting ? 'Stop AI notes' : 'AI notes'}</button> : null}
          {boss ? <button role="menuitemcheckbox" aria-checked={!!(me.attributes && me.attributes.cc === '1')} onClick={() => { setPop(null); toggleCaptions() }}>{I.chat}Live captions{me.attributes && me.attributes.cc === '1' ? ': on' : proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {ccOn ? <button role="menuitemcheckbox" aria-checked={!ccHide} onClick={() => { setPop(null); setCcHide((x) => !x) }}>{I.chat}{ccHide ? 'Show captions' : 'Hide captions'}</button> : null}
          {boss ? <button role="menuitem" onClick={() => { setPop(null); if (!proNow) { setProAsk('Polls and quizzes'); return } setPollMake(true) }}>{I.people}Poll or quiz{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {host && !br ? <button role="menuitem" onClick={() => { setPop(null); if (!proNow) { setProAsk('Breakout rooms'); return } setBrMake(true) }}>{I.people}Breakout rooms{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {speakers === 'invited' ? <button className="mt-narrow" role="menuitem" onClick={() => { setPop(null); setPanel('qa') }}>{I.chat}Questions</button> : null}
          {boss && !videoOk ? <button role="menuitem" onClick={switchToVideo}>{I.cam}Switch to video{(joinInfo.current && joinInfo.current.videoSwitch) || proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {!host ? <button role="menuitem" onClick={() => { setPop(null); setReporting(true) }}>{I.close}Report this meeting</button> : null}
        </span> : null}
      </span>
      <button className="mt-c mt-leave" onClick={() => (host ? setLeaving(true) : leave())}>{I.leave}<span>Leave</span></button>
    </nav>

    {askRec ? <div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="mt-rec-h" onClick={(e) => { if (e.target === e.currentTarget) setAskRec(false) }}>
      <div className="mt-card mt-dialog">
        <h2 className="mt-h2" id="mt-rec-h">Record this meeting?</h2>
        <p className="mt-p">Everyone sees that it’s being recorded. When you stop, the file saves to this device. Keep this tab open while recording.</p>
        {audioStart ? <p className="mt-hint">This meeting started as an audio call, so it records sound only, as an MP3.</p> : <div className="mt-seg" role="group" aria-label="What to record">
          <button type="button" aria-pressed={!recAudio} onClick={() => setRecAudio(false)}>Video and audio{proNow ? '' : <b className="mt-pro">PRO</b>}</button>
          <button type="button" aria-pressed={recAudio} onClick={() => setRecAudio(true)}>Audio only</button>
        </div>}
        {(audioStart || recAudio) && canMp3() ? <div className="mt-recq"><span>MP3 quality</span><div className="mt-seg mt-seg-sm" role="group" aria-label="MP3 quality">
          <button type="button" aria-pressed={!recHigh} onClick={() => setRecHigh(false)}>Standard</button><button type="button" aria-pressed={recHigh} onClick={() => setRecHigh(true)}>High</button></div>
          <small>{recHigh ? '96 kbps: about 43 MB an hour' : '64 kbps: clear speech, about 29 MB an hour'}</small></div> : null}
        <p className="mt-hint">{(audioStart || recAudio) ? (canMp3() ? 'An MP3 that plays everywhere (WhatsApp, phones, computers). Best for notes later.' : 'Small file, about 30 MB an hour. Best for notes later.') : 'What you see on screen, up to about 400 MB an hour.'}</p>
        <div className="mt-col">
          {!audioStart && !recAudio && !proNow ? <>
            <p className="mt-hint">Video recording is part of Pro. MP3 (Audio only) is free.</p>
            {host ? <button className="mt-btn mt-go" disabled={paying === 'go'} onClick={paying === 'wait' ? checkPro : getPro}>{paying === 'wait' ? 'I’ve paid: check' : `Get Pro for this meeting (₦${(joinInfo.current && joinInfo.current.proPrice) || '1,000'})`}</button> : <p className="mt-hint">Ask the host to get Pro for this meeting.</p>}
          </> : <button className="mt-btn mt-rec-go" onClick={() => startRec(audioStart || recAudio)} autoFocus>{I.rec}Record</button>}
          <button className="mt-btn mt-ghost" onClick={() => setAskRec(false)}>Not now</button>
        </div>
      </div>
    </div> : null}

    {showNotes ? <NotesPanel code={code} title={title} make who={seat()} onClose={() => setShowNotes(false)} /> : null}
    {pollMake ? <PollMaker live={live} onClose={() => setPollMake(false)} /> : null}
    {proAsk ? <ProSheet feature={proAsk} host={host} code={code} proPrice={joinInfo.current && joinInfo.current.proPrice} monthPrice={joinInfo.current && joinInfo.current.monthPrice} toast={toast} onPro={() => setProNow(true)} onClose={() => setProAsk('')} /> : null}
    {brMake ? <BreakoutMaker count={all.length - 1} onStart={breakout} onClose={() => setBrMake(false)} /> : null}
    {reporting ? <ReportBox onSend={sendReport} onClose={() => setReporting(false)} /> : null}

    {leaving && host ? <div className="mt-modal" role="dialog" aria-modal="true" aria-label="Leave the meeting" onClick={(e) => { if (e.target === e.currentTarget) setLeaving(false) }}>
      <div className="mt-card mt-dialog">
        <h2 className="mt-h2">Leave or end the meeting?</h2>
        <p className="mt-p">Ending it removes everyone and closes the link.{rec ? ' Your recording is saved first.' : ''}</p>
        <div className="mt-col">
          <button className="mt-btn mt-danger" onClick={endForAll}>End for everyone</button>
          <button className="mt-btn" onClick={leave}>Leave, keep it running</button>
          <button className="mt-btn mt-ghost" onClick={() => setLeaving(false)}>Stay in the call</button>
        </div>
      </div>
    </div> : null}
    {leaving && !host ? <div className="mt-modal" role="dialog" aria-modal="true" aria-label="Leave the call" onClick={(e) => { if (e.target === e.currentTarget) setLeaving(false) }}>
      <div className="mt-card mt-dialog">
        <h2 className="mt-h2">Leave the call?</h2>
        <p className="mt-p">You pressed Back. If you stay, the call carries on.</p>
        <div className="mt-col">
          <button className="mt-btn mt-go" onClick={() => setLeaving(false)} autoFocus>Stay in the call</button>
          <button className="mt-btn mt-danger" onClick={leave}>Leave</button>
        </div>
      </div>
    </div> : null}

    <div className="mt-toasts" aria-live="polite">{toasts.map((t) => <p key={t.id} className="mt-toast">{t.text}</p>)}</div>
    {audioPubs.map((pub) => <AudioOut key={pub.trackSid} track={pub.track} />)}
  </div>)
}

// When a scheduled meeting starts: Lagos time, the guest's own time if it differs, how long until, and Add to calendar.
// Rendered only in the browser (dates format slightly differently on servers), so the page never mismatches.
function When({ at, minutes, code, title, host }) {
  const [now, setNow] = useState(null)
  useEffect(() => { setNow(Date.now()); const t = setInterval(() => setNow(Date.now()), 30_000); return () => clearInterval(t) }, [])
  if (!now) return <div className="mt-when" aria-hidden="true" />
  const t = new Date(at).getTime(), left = t - now, f = (tz) => new Date(at).toLocaleString('en-GB', { timeZone: tz, weekday: 'long', day: 'numeric', month: 'long', hour: 'numeric', minute: '2-digit', hour12: true }).replace(' at ', ', ')
  const mine = Intl.DateTimeFormat().resolvedOptions().timeZone, lagos = f('Africa/Lagos'), local = mine && mine !== 'Africa/Lagos' && f(mine) !== lagos ? f(mine) : null
  const m = Math.round(left / 60e3), d = Math.floor(m / 1440), h = Math.floor((m % 1440) / 60), mm = m % 60
  const until = left <= 0 ? (left > -minutes * 60e3 ? 'Starting now' : 'This was the planned time') : `Starts in ${[d && `${d} day${d === 1 ? '' : 's'}`, h && `${h} hour${h === 1 ? '' : 's'}`, !d && mm && `${mm} minute${mm === 1 ? '' : 's'}`].filter(Boolean).join(' ') || 'under a minute'}`
  const z = (x) => new Date(x).toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, ''), url = hereLink(code)
  const google = 'https://calendar.google.com/calendar/render?' + new URLSearchParams({ action: 'TEMPLATE', text: title, dates: `${z(t)}/${z(t + minutes * 60e3)}`, details: 'Join the meeting: ' + url, location: url })
  return (<div className="mt-when">
    <p className="mt-when-at"><b>{lagos}</b> <span>Lagos time</span>{local ? <><br /><span>{local} your time</span></> : null}</p>
    <p className="mt-when-left">{until}</p>
    {left > 0 && !host ? <div className="mt-row mt-cal"><a className="mt-btn mt-sm" href={google} target="_blank" rel="noopener">Add to Google Calendar</a><a className="mt-btn mt-sm" href={'/api/meet?calendar=1&code=' + code} download="meeting.ics">Apple or Outlook calendar</a></div> : null}
  </div>)
}
function ReportBox({ onSend, onClose }) {
  const [reason, setReason] = useState(''), [note, setNote] = useState(''), [busy, setBusy] = useState(false)
  return (<div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="mt-rep-h" onClick={(e) => { if (e.target === e.currentTarget) onClose() }}>
    <form className="mt-card mt-dialog" onSubmit={async (e) => { e.preventDefault(); if (!reason) return; setBusy(true); await onSend(reason, note); setBusy(false) }}>
      <h2 className="mt-h2" id="mt-rep-h">Report this meeting</h2>
      <p className="mt-p">Olexweb looks at every report. The host isn’t told who reported.</p>
      <div className="mt-reasons" role="radiogroup" aria-label="Reason">{[['spam', 'Spam or scam'], ['abuse', 'Abuse or harassment'], ['illegal', 'Illegal or harmful content'], ['other', 'Something else']].map(([v, l]) =>
        <label key={v}><input type="radio" name="reason" value={v} checked={reason === v} onChange={() => setReason(v)} />{l}</label>)}</div>
      <textarea className="mt-in" rows={3} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder="Anything that would help (optional)" aria-label="More details (optional)" />
      <div className="mt-col" style={{ marginTop: 14 }}><button className="mt-btn mt-danger" disabled={!reason || busy}>{busy ? 'Sending…' : 'Send report'}</button><button type="button" className="mt-btn mt-ghost" onClick={onClose}>Cancel</button></div>
    </form>
  </div>)
}
function Elapsed({ from }) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [])
  return <span className="mt-time">{from ? clock(now - from) : ''}</span>
}
function RecTime({ from, paused = 0, pausedTotal = 0 }) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [])
  return <>{clock((paused || now) - from - pausedTotal)}{paused ? ' paused' : ''}</>
}
function AudioOut({ track }) {
  const ref = useRef(null)
  useEffect(() => { const el = ref.current; if (!el || !track) return; track.attach(el); return () => { track.detach(el) } }, [track])
  return <audio ref={ref} autoPlay />
}
// where each tile is on screen, read before React updates the grid (so a tile mid-glide is read where it really is)
function tileBoxes(g) {
  const m = new Map(); if (!g) return m
  for (const el of g.children) { const id = el.dataset && el.dataset.id; if (id) m.set(id, el.getBoundingClientRect()) }
  return m
}
function Tile({ p, me, lk, saver, levelEls }) {
  const S = lk.Track.Source, cam = p.getTrackPublication(S.Camera), mic = p.getTrackPublication(S.Microphone)
  const track = cam && cam.track && !cam.isMuted ? cam.track : null
  const vref = useRef(null), ring = useRef(null)
  useEffect(() => { const el = vref.current; if (!el || !track) return; track.attach(el); return () => { track.detach(el) } }, [track])
  useEffect(() => { const el = ring.current, m = levelEls.current; if (el) m.set(p.identity, el); return () => { if (m.get(p.identity) === el) m.delete(p.identity) } }, [p.identity, levelEls])
  const muted = !mic || mic.isMuted, weak = p.connectionQuality === lk.ConnectionQuality.Poor
  const pic = picOf(p), [broken, setBroken] = useState(null)
  return (<div data-id={p.identity} className={'mt-tile' + (p.isSpeaking ? ' mt-speaking' : '') + (track ? ' mt-has-video' : '')} ref={ring}
    data-name={p.name || 'Guest'} data-initials={initials(p.name)} data-tone={tone(p.identity)} data-host={isHostId(p.identity) ? '1' : undefined}>
    {track ? <video ref={vref} muted playsInline autoPlay className={me && cam.source === S.Camera ? 'mt-mirror' : ''} />
      : pic && broken !== pic ? <img className="mt-av mt-pic" src={pic} alt="" referrerPolicy="no-referrer" onError={() => setBroken(pic)} />
      : <span className="mt-av" style={{ background: tone(p.identity) }}>{initials(p.name)}</span>}
    {!track && cam && !cam.isMuted && saver && !me ? <span className="mt-saved">Video paused (Data saver)</span> : null}
    <span className="mt-name">{muted ? <i className="mt-mute" aria-label="Muted">{I.micOff}</i> : null}<span className="mt-nm">{p.name || 'Guest'}{me ? ' (you)' : ''}</span>{isHostId(p.identity) ? <em>Host</em> : isCoId(p) ? <em>Co-host</em> : null}</span>
    {p.attributes && p.attributes.hand ? <span className="mt-hand" aria-label="Hand raised">{I.hand}</span> : null}
    {p.attributes && p.attributes.away ? <span className="mt-away">Stepped away (iPhone pauses the mic)</span> : null}
    {weak ? <span className="mt-weak" title="Weak connection" aria-label="Weak connection">{I.weak}</span> : null}
  </div>)
}
function Shared({ pub, who, local }) {
  const ref = useRef(null), t = pub.track, zoom = useShareZoom()
  useEffect(() => { const el = ref.current; if (!el || !t) return; t.attach(el); return () => { t.detach(el) } }, [t])
  return (<div className={'mt-share' + (local ? '' : ' mt-zoomable')} ref={local ? null : zoom.box}><video ref={ref} muted playsInline autoPlay /><span className="mt-name">{local ? 'You are sharing your screen' : `${who.name || 'Someone'} is sharing`}</span>{local ? null : <ZoomBar zoom={zoom} />}</div>)
}
function Chat({ messages, send, myId }) {
  const [text, setText] = useState(''), [picker, setPicker] = useState(false), list = useRef(null), box = useRef(null)
  useEffect(() => { const el = list.current; if (el) el.scrollTop = el.scrollHeight }, [messages.length])
  async function go(e) { e.preventDefault(); if (await send(text)) { setText(''); setPicker(false) } }
  function add(e) {                                                        // into the message where the cursor is
    const el = box.current, a = el ? el.selectionStart : text.length, b = el ? el.selectionEnd : text.length
    const next = (text.slice(0, a) + e + text.slice(b)).slice(0, 1000); setText(next)
    requestAnimationFrame(() => { if (el) { el.focus(); el.setSelectionRange(a + e.length, a + e.length) } })
  }
  return (<div className="mt-chat">
    <div className="mt-msgs" ref={list}>
      {messages.length ? messages.map((m, i) => { const same = i > 0 && messages[i - 1].who === m.who
        const big = m.text.length <= 12 && ONLY_EMOJI.test(m.text)
        return <div key={m.id} className={'mt-msg' + (m.who === myId ? ' mt-mine' : '') + (same ? ' mt-same' : '') + (big ? ' mt-big' : '')}>{!same ? <b>{m.who === myId ? 'You' : m.name}</b> : null}<p>{m.text}</p></div> })
        : <p className="mt-empty">Messages here go to everyone in the meeting. They disappear when it ends.</p>}
    </div>
    {picker ? <div className="mt-emoji" role="group" aria-label="Emoji">{EMOJI.map((e) => <button type="button" key={e} onClick={() => add(e)} aria-label={e}>{e}</button>)}</div> : null}
    <form className="mt-send" onSubmit={go}>
      <button type="button" className={'mt-btn mt-icon mt-ghost' + (picker ? ' mt-picked' : '')} aria-label="Emoji" aria-expanded={picker} onClick={() => setPicker((x) => !x)}>{I.smile}</button>
      <textarea ref={box} className="mt-in" rows={1} maxLength={1000} value={text} placeholder="Message everyone" aria-label="Message everyone" onChange={(e) => setText(e.target.value)}
        onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); go(e) } else if (e.key === 'Escape') setPicker(false) }} />
      <button className="mt-btn mt-go mt-icon" aria-label="Send" disabled={!text.trim()}>{I.send}</button>
    </form>
  </div>)
}
function People({ all, me, host, boss, hands, speaksNow, hostDo, muteAll, lk, audioFirst = false }) {
  const S = lk.Track.Source
  const order = [...hands, ...all.filter((p) => !hands.includes(p))]
  const micOn = (p) => { const m = p.getTrackPublication(S.Microphone); return !!(m && !m.isMuted) }
  const talking = boss ? all.filter((p) => p !== me && !isBoss(p) && micOn(p)).length : 0   // Install 59: mics the host can quiet
  return (<>{boss ? <div className="mt-muteall"><span>{talking ? `${talking} ${talking === 1 ? 'mic is' : 'mics are'} on` : 'Everyone else is muted'}</span>
    <button className="mt-btn mt-sm mt-mutebtn" onClick={muteAll} disabled={!talking}>{I.micOff}Mute everyone</button></div> : null}
  <ul className="mt-people">
    {order.map((p) => { const mic = p.getTrackPublication(S.Microphone), on = mic && !mic.isMuted, isHost = isHostId(p.identity), co = isCoId(p), speaks = isHost || co || speaksNow(p)
      return <li key={p.identity}>
        {picOf(p) ? <img className="mt-av mt-av-sm mt-pic" src={picOf(p)} alt="" referrerPolicy="no-referrer" onError={(e) => { e.currentTarget.style.visibility = 'hidden' }} /> : <span className="mt-av mt-av-sm" style={{ background: tone(p.identity) }}>{initials(p.name)}</span>}
        <span className="mt-who"><b>{p.name || 'Guest'}{p === me ? ' (you)' : ''}</b><small>{isHost ? 'Host' : co ? 'Co-host' : speaks ? 'Can speak' : 'Listening'}{p.attributes && p.attributes.hand ? ', hand raised' : ''}{p.attributes && p.attributes.cam ? ', asks to use their camera' : audioFirst && !isHost && !co && speaks && camAllowed(p.permissions) ? ', camera allowed' : ''}</small></span>
        {p.attributes && p.attributes.hand ? <span className="mt-hand-sm" aria-hidden="true">{I.hand}</span> : null}
        {speaks ? <span className={'mt-mic-sm' + (on ? '' : ' mt-off')} aria-label={on ? 'Mic on' : 'Muted'}>{on ? I.mic : I.micOff}</span> : null}
        {boss && !isHost && p !== me && (host || !co) ? <span className="mt-acts">
          {on ? <button className="mt-btn mt-xs mt-mutebtn" onClick={() => hostDo('mute', p)} aria-label={`Mute ${p.name || 'Guest'}`}>{I.micOff}Mute</button> : null}
          {audioFirst && !co && speaks && p.attributes && p.attributes.cam ? <><button className="mt-btn mt-xs mt-go" onClick={() => hostDo('allow-cam', p)}>Allow camera</button><button className="mt-btn mt-xs" onClick={() => hostDo('deny-cam', p)}>Not now</button></>
            : audioFirst && !co && speaks && camAllowed(p.permissions) ? <button className="mt-btn mt-xs" onClick={() => hostDo('stop-cam', p)}>Stop camera</button> : null}
          {speaks ? <button className="mt-btn mt-xs" onClick={() => hostDo('stop-speak', p)}>Stop speaking</button> : <button className="mt-btn mt-xs mt-go" onClick={() => hostDo('allow-speak', p)}>Let speak</button>}
          {host ? <button className="mt-btn mt-xs" onClick={() => hostDo(co ? 'unmake-cohost' : 'make-cohost', p)}>{co ? 'Remove co-host' : 'Make co-host'}</button> : null}
          <button className="mt-btn mt-xs mt-ghost" onClick={() => hostDo('remove', p)}>Remove</button>
        </span> : null}
      </li> })}
  </ul></>)
}

// ---------- after the meeting: a rating (everyone, the host too) and, once, how to add Meet to the home screen ----------
let installEvent = null
if (typeof window !== 'undefined') window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); installEvent = e })
// "connect with the creator" (lib/meet/connect.js): once per device, never for the meeting's host
function Connect() {
  const [c, setC] = useState(null)
  useEffect(() => {
    try { if (localStorage.getItem('olex-meet-connect')) return } catch { return }
    fetch('/api/meet/connect').then((r) => r.json()).then((j) => { if (j && j.on && /^https:\/\/wa\.me\//.test(j.link)) setC(j) }).catch(() => {})
  }, [])
  if (!c) return null
  const done = () => { try { localStorage.setItem('olex-meet-connect', String(Date.now())) } catch {} setC(null) }
  return (<div className="mt-next mt-connect"><b>{c.name} is a creator and built Olexweb Meet.</b><span>Want to connect? Say hi on WhatsApp.</span>
    <div className="mt-row"><a className="mt-btn mt-go" href={c.link} target="_blank" rel="noopener noreferrer" onClick={done}>Connect on WhatsApp</a><button className="mt-btn" onClick={done}>Not now</button></div></div>)
}
function AfterMeeting({ code, info, boss = false }) {
  const [stars, setStars] = useState(0), [text, setText] = useState(''), [sent, setSent] = useState(false), [count, setCount] = useState(null), [busy, setBusy] = useState(false), [err, setErr] = useState('')
  const [tip, setTip] = useState(null), [share, setShare] = useState(false), [pub, setPub] = useState(null)   // share: show it on meet.olexweb.com/reviews (off until ticked)
  useEffect(() => {
    let seen = false; try { seen = localStorage.getItem('olex-meet-install') === '1' } catch {}
    const installed = window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone
    if (/OlexwebMeetApp\//.test(navigator.userAgent)) return                       // inside the Meet app already
    if (!seen && (!installed || /android/i.test(navigator.userAgent))) setTip(/iphone|ipad|ipod/i.test(navigator.userAgent) ? 'ios' : /android/i.test(navigator.userAgent) ? 'android' : 'computer')
  }, [])
  const closeTip = () => { setTip(null); try { localStorage.setItem('olex-meet-install', '1') } catch {} }
  async function send(e) {
    e.preventDefault(); if (!stars) { setErr('Choose 1 to 5 stars.'); return }
    setBusy(true); setErr('')
    try { const r = await post('/api/meet/rate', { code, identity: info.identity, key: info.rateKey, stars, review: text, share: share && text.trim().length >= 20 }); setSent(r.rewarded ? 'gift' : true); setPub(r.shared ? (r.shown ? 'shown' : 'check') : null); setCount(r.reviews == null ? null : { n: r.reviews, of: r.reviewsFor || 20 }) } catch (x) { setErr(x.message) } finally { setBusy(false) }
  }
  return (<div className="mt-after">
    {info && info.rateKey ? (sent ? <p className="mt-p mt-thanks">Thank you for rating this meeting.{pub === 'shown' ? ' Your review is on the Olexweb Meet reviews page.' : pub === 'check' ? ' Your review will appear on the reviews page once it’s checked.' : ''}{sent === 'gift' ? ' That’s ' + count.n + ' reviews: you’ve earned the Learner and critic badge and a week in the spotlight.' : count && count.n < count.of ? ` You’ve reviewed ${count.n} of ${count.of} meetings towards the Learner and critic badge.` : ''}</p> : <form onSubmit={send} className="mt-rate">
      <p className="mt-lab">How was this meeting?</p><p className="mt-stars-word" aria-live="polite">{['Tap a star', 'Poor', 'Could be better', 'Good', 'Great', 'Excellent!'][stars]}</p>
      <div className="mt-stars" role="radiogroup" aria-label="Your rating">{[1, 2, 3, 4, 5].map((n) => <button key={n} type="button" role="radio" aria-checked={stars === n} aria-label={n + (n === 1 ? ' star' : ' stars')} className={n <= stars ? 'on' : ''} onClick={() => setStars(n)}>★</button>)}</div>
      {stars ? <><small className="mt-hint">Signed in to Olexweb Meet? Review 20 meetings in writing to earn the Learner and critic badge and a week in the spotlight.</small><textarea className="mt-in" rows={2} maxLength={600} value={text} onChange={(e) => setText(e.target.value)} placeholder="Anything to add? (optional)" />
        {!(info.identity || '').startsWith('h_') ? <label className="mt-hint" style={{ display: 'flex', gap: 8, alignItems: 'flex-start', cursor: 'pointer' }}><input type="checkbox" checked={share} onChange={(e) => setShare(e.target.checked)} style={{ marginTop: 3, flex: '0 0 auto' }} /><span>Show my review and first name on the Olexweb Meet reviews page{share && text.trim().length < 20 ? ' (write a sentence or two first)' : ''}</span></label> : null}
        <button className="mt-btn mt-go" disabled={busy}>{busy ? 'Sending…' : 'Send rating'}</button></> : null}
      {err ? <p className="mt-err" role="alert">{err}</p> : null}
    </form>) : null}
    {info && info.certs && info.rateKey ? <a className="mt-btn mt-go" href={`/api/meet/cert?code=${encodeURIComponent(code)}&id=${encodeURIComponent(info.identity)}&k=${encodeURIComponent(info.rateKey)}`}>Get your certificate</a> : null}
    {!boss ? <Connect /> : null}
    {!boss ? <div className="mt-next"><b>Host your own meeting</b><span>Free on Olexweb Meet: audio meetings with up to 5 cameras, chat, screen sharing and recording.</span>
      <a className="mt-btn mt-go" href={onMeetApp() ? '/' : '/meet'}>Start a meeting</a></div> : null}
    {tip ? <div className="mt-install">
      <b>{tip === 'android' ? 'Get the Olexweb Meet app' : 'Keep Olexweb Meet on your home screen'}</b>
      {tip === 'ios' ? <ol><li>Tap the Share button (the square with an arrow) at the bottom of Safari.</li><li>Scroll down and tap <b>Add to Home Screen</b>.</li><li>Tap <b>Add</b>.</li></ol>
        : tip === 'android' ? <p>Free. Calls keep going with the screen off, you can share your screen, and meeting links open straight in the app.</p>
        : (installEvent ? <p>Install it and open it like an app, straight from your desktop.</p> : <p>In Chrome or Edge, click the install icon at the right of the address bar, then <b>Install</b>.</p>)}
      <div className="mt-row">{tip === 'android' ? <a className="mt-btn mt-go" href="/app.apk" onClick={closeTip}>Download the app</a> : installEvent ? <button className="mt-btn mt-go" onClick={async () => { installEvent.prompt(); await installEvent.userChoice.catch(() => {}); installEvent = null; closeTip() }}>Add to home screen</button> : null}
        <button className="mt-btn mt-ghost" onClick={closeTip}>{installEvent || tip === 'android' ? 'Not now' : 'Got it'}</button></div>
    </div> : null}
  </div>)
}

// Install 59: the top of the thank-you page: a mark, the meeting, how long it ran and how many came
function WrapHead({ title, from, peak, eyebrow }) {
  const mins = from ? Math.max(1, Math.round((Date.now() - from) / 60000)) : 0
  const long = mins >= 60 ? `${Math.floor(mins / 60)} h ${mins % 60 ? (mins % 60) + ' min' : ''}`.trim() : `${mins} min`
  return (<div className="mt-wrap">
    <span className="mt-wrap-mark" aria-hidden="true"><i /><i /><i /><i /><i /><i /><svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5" /></svg></span>
    <p className="mt-wrap-eye">{eyebrow}</p>
    {title ? <p className="mt-wrap-title">{title}</p> : null}
    {mins || peak > 1 ? <div className="mt-wrap-stats">{mins ? <span>{I.clock}{long} together</span> : null}{peak > 1 ? <span>{I.people}{peak} people</span> : null}</div> : null}
  </div>)
}

// sign up for a scheduled meeting: reminders by email before it starts (and the notes after, if the host chose it)
function RegisterBox({ code, required = false, onEntry = null, name = '' }) {
  const [f, setF] = useState({ name, email: '' }), [done, setDone] = useState(null), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  if (done) return <div className="mt-p mt-thanks">{done.entry ? <>You’re registered. Your entry code is <b className="mt-code">{done.entry}</b>. It’s just for you and works for the whole meeting.{done.emailed ? ' We emailed it to you too.' : ' Keep it safe.'}</> : done.again ? (done.emailed ? 'You’re already registered. We’ve emailed your entry code again.' : 'You’re already registered. Use the entry code you were given.') : 'You’re signed up. We’ll email you before it starts.'}</div>
  const submit = async (e) => { e.preventDefault(); setBusy(true); setErr(''); try { const r = await post('/api/meet/register', { code, ...f }); setDone(r); if (r.entry && onEntry) onEntry(r.entry) } catch (x) { setErr(x.message) } finally { setBusy(false) } }
  if (required) return (<div className="mt-reg" role="group" aria-label="Register">
    <p className="mt-lab">Register to join</p>
    <input className="mt-in" maxLength={60} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} placeholder="Your name" autoComplete="name" />
    <input className="mt-in" type="email" maxLength={200} value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} placeholder="you@example.com" autoComplete="email" />
    {err ? <p className="mt-err" role="alert">{err}</p> : null}
    <button type="button" className="mt-btn" disabled={busy} onClick={submit}>{busy ? 'Registering…' : 'Register and get my code'}</button>
  </div>)
  return (<form className="mt-reg" onSubmit={submit}>
    <p className="mt-lab">Get a reminder by email</p>
    <input className="mt-in" maxLength={60} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} placeholder="Your name" autoComplete="name" />
    <input className="mt-in" type="email" maxLength={200} value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} placeholder="you@example.com" autoComplete="email" />
    {err ? <p className="mt-err" role="alert">{err}</p> : null}
    <button className="mt-btn" disabled={busy}>{busy ? 'Signing up…' : 'Remind me'}</button>
  </form>)
}

// the host chooses how many breakout rooms and for how long
function BreakoutMaker({ count, onStart, onClose }) {
  const [n, setN] = useState(Math.min(20, Math.max(2, Math.round(count / 4) || 2))), [mins, setMins] = useState(10), [busy, setBusy] = useState(false)
  return (<div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="br-h" onClick={(e) => { if (e.target === e.currentTarget) onClose() }}>
    <form className="mt-card mt-dialog lv-make" onSubmit={async (e) => { e.preventDefault(); setBusy(true); await onStart(n, mins); setBusy(false) }}>
      <h2 className="mt-h2" id="br-h">Breakout rooms</h2>
      <p className="mt-p">Everyone except you and your co-hosts is shared out at random. They come back by themselves when time is up, or when you bring everyone back. You can visit any room.</p>
      <label className="mt-lab" htmlFor="br-n">Rooms</label><input id="br-n" className="mt-in" type="number" min={2} max={20} value={n} onChange={(e) => setN(Number(e.target.value))} />
      <small className="mt-hint">{count > 0 ? `About ${Math.max(1, Math.round(count / Math.max(2, n)))} people in each room.` : 'Nobody else is here yet.'}</small>
      <label className="mt-lab" htmlFor="br-m">For how long</label>
      <select id="br-m" className="mt-in" value={mins} onChange={(e) => setMins(Number(e.target.value))}>{[5, 10, 15, 20, 30, 45, 60].map((m) => <option key={m} value={m}>{m} minutes</option>)}</select>
      <div className="mt-col"><button className="mt-btn mt-go" disabled={busy || count < 1}>{busy ? 'Opening…' : 'Open the rooms'}</button><button type="button" className="mt-btn mt-ghost" onClick={onClose}>Cancel</button></div>
    </form></div>)
}
