'use client'
// Peer-to-peer Meet (stage 1, test group only): the call screen. Same look as the LiveKit room (MeetRoom.jsx shares its
// icons, chat and helpers through `ui`), driven by the call engine in p2p/engine.js. Up to 5,000 people (hubs and a tree above 8: p2p/hub.js; cells and bridges above 400: p2p/bridge.js).
// Also here: noise cancellation and background blur (effects.js), the mini window (pip.js), WhatsApp invite, report.
// Step 2: recording and AI notes on the host's device (recorder.js, fed this call's sound), live captions made on each
// speaker's own device (P2PCaptions.jsx). Step 3: polls and quizzes, questions (Live.jsx), co-hosts, camera requests in
// audio-first calls (at most 5 cameras), switch to video, the watermark (Pro). Step 4: breakout rooms (each small room is
// its own meeting point room with its own key; moving = this screen again, for the other room). Not yet: the quiet-meeting timer.
import { useCallback, useEffect, useRef, useState } from 'react'
import { P2PCall, FREE_CAMERAS } from './p2p/engine'
import DataMeter from './DataMeter'
import { waText, waOpen } from './waInvite'
import { MiniWindow, canMini, callControls, callState } from './pip'
import { MeetRecorder, canRecord, canMp3, resumable } from './recorder'
import { holdRecording, takeHeld } from './recHold'
import { HOST_HOLD_MS } from './p2p/engine'
import P2PCaptions from './P2PCaptions'
import { useLive, PollCard, PollMaker, QAPanel } from './Live'
import ProSheet from './ProSheet'
import { useFiles, FilesBox } from './FileShare'
import { MusicBox } from './Music'                                                  // background music (Pro): songs from the host's device under the meeting
import { useSlideHint, SlideHint, hintOff } from './SlideHint'                   // sharing slides on a free plan: suggest Present slides (Pro), once
import { browserCanShare, appCanShare, startAppScreen } from './appScreen'   // screen sharing on every device
import { useShareZoom, ZoomBar } from './ShareZoom'                     // zoom into a shared screen
import { showWhy, sayErr, isOurs, whyMedia, whyNoShare, whyShareFailed, warnMicForRecording, whyRecordFailed } from './why'   // what went wrong, in plain words, with the way out
import { startSlides, SlideBar } from './Slides'                               // presentation mode (Pro): a PDF as slides, phones too                                // files in chat (Pro): straight from the sender's device                                                // a locked Pro feature: what it is and how to unlock it
import { MarkLayer } from './Mark'
import { keepAlive, onPhone, backGuard, app as meetApp } from './keepalive'
import { saved as savedFx, remember as rememberFx, canCleanNoise, canBlur, voiceChain, blurChain } from './effects'

// the mini window, fed from this call instead of a LiveKit room
const wrapped = new WeakMap()
const asTrack = (t) => { if (!t) return null; if (!wrapped.has(t)) wrapped.set(t, { attach: (el) => { el.srcObject = new MediaStream([t]); el.play && el.play().catch(() => {}) }, detach: (el) => { if (el) el.srcObject = null } }); return wrapped.get(t) }
class P2PMini extends MiniWindow {
  constructor({ call, actions }) { super({ room: null, lk: null, actions }); this.call = call }
  speaker() {
    const c = this.call, all = c.list(), others = all.slice(1)
    const talking = others.filter((p) => c.isSpeaking(p.id))[0]
    const p = talking || others.find((x) => x.screen || x.cam) || others[0] || all[0]
    return { p, track: asTrack((p && (p.screen || p.cam)) || null), name: p && p.me ? 'You' : (p && p.name) || 'Guest' }
  }
}

const MAX_TILES = 20, PHONE_TILES = 8

function Vid({ track, mirror = false }) {
  const ref = useRef(null)
  useEffect(() => { const el = ref.current; if (!el) return; el.srcObject = track ? new MediaStream([track]) : null; if (track) el.play().catch(() => {}) }, [track])
  return <video ref={ref} muted playsInline autoPlay className={mirror ? 'mt-mirror' : ''} />
}

// the shared screen; people watching it can zoom in and move around (ShareZoom.jsx)
function SharedView({ me, name, children }) {
  const zoom = useShareZoom()
  return (<div className={'mt-share' + (me ? '' : ' mt-zoomable')} ref={me ? null : zoom.box}>{children}
    <span className="mt-name">{me ? 'You are sharing your screen' : `${name || 'Someone'} is sharing`}</span>{me ? null : <ZoomBar zoom={zoom} />}</div>)
}

function Tile({ p, speaking, saver, ui }) {
  const { I, tone, initials } = ui
  return (<div data-id={p.id} className={'mt-tile' + (speaking ? ' mt-speaking' : '') + (p.cam ? ' mt-has-video' : '')} data-host={p.host ? '1' : undefined} data-name={(p.name || 'Guest') + (p.me ? ' (you)' : '')} data-tone={tone(p.id)} data-initials={initials(p.name)}>
    {p.cam ? <Vid track={p.cam} mirror={p.me} /> : p.pic ? <img className="mt-av mt-pic" src={p.pic} alt="" referrerPolicy="no-referrer" /> : <span className="mt-av" style={{ background: tone(p.id) }}>{initials(p.name)}</span>}
    {!p.cam && p.camOn && saver && !p.me ? <span className="mt-saved">Video paused (Data saver)</span> : null}
    <span className="mt-name">{!p.st.mic ? <i className="mt-mute" aria-label="Muted">{I.micOff}</i> : null}<span className="mt-nm">{p.name || 'Guest'}{p.me ? ' (you)' : ''}</span>{p.host ? <em>Host</em> : p.co ? <em>Co-host</em> : null}</span>
    {p.st.hand ? <span className="mt-hand" aria-label="Hand raised">{I.hand}</span> : null}
    {p.link === 'joining' ? <span className="mt-away">Connecting…</span> : p.link === 'weak' ? <span className="mt-weak" title="Weak connection" aria-label="Weak connection">{I.weak}</span> : null}
  </div>)
}

export default function P2PRoom({ info, dev, name, code, title, mic, cam, ui, onDone, link, pro = true, audioStart = false, canNotes = false, inRoom = 0 }) {
  const { I, Chat, Elapsed, tone, initials, REACTIONS, ReportBox, NotesPanel, RecTime, BreakoutMaker } = ui
  const [br, setBr] = useState(info.breakout || null), [brMake, setBrMake] = useState(false), movingRef = useRef(null), brSeen = useRef(info.breakout ? info.breakout.v : 0), brEnding = useRef(false), brNow = useRef(info.breakout || null)
  const [rec, setRec] = useState(null), [askRec, setAskRec] = useState(false), [recAudio, setRecAudio] = useState(false), [recHigh, setRecHigh] = useState(false)
  const toggleMicRef = useRef(() => {}), toggleCamRef = useRef(() => {})
  const [noting, setNoting] = useState(false), [notesReady, setNotesReady] = useState(false), [showNotes, setShowNotes] = useState(false), [ccHide, setCcHide] = useState(false)
  const recRef = useRef(null), notesRef = useRef(null), stageRef = useRef(null), stopAllRef = useRef(async () => false), hadNotes = useRef(false), brRef = useRef(() => {}), moveToRef = useRef(() => {}), brEndRef = useRef(() => {})
  const [fx, setFx] = useState({ noise: true, blur: false }), [noiseOk, setNoiseOk] = useState(false), [blurOk, setBlurOk] = useState(false), [miniOk, setMiniOk] = useState(false), [reporting, setReporting] = useState(false)
  const miniRef = useRef(null)
  const talkRef = useRef('')
  const callRef = useRef(null), [, setTick] = useState(0), bump = useCallback(() => setTick((t) => t + 1), [])
  const [panel, setPanel] = useState(null), [messages, setMessages] = useState([]), [unread, setUnread] = useState(0)
  const [toasts, setToasts] = useState([]), [floats, setFloats] = useState([]), [pop, setPop] = useState(null)
  const [toolsNew, setToolsNew] = useState(false)                           // the Tools button's gold dot, until it's opened once on this device
  useEffect(() => { try { setToolsNew(localStorage.getItem('meet-tools-seen') !== '1') } catch {} }, [])
  const seeTools = () => { if (!toolsNew) return; setToolsNew(false); try { localStorage.setItem('meet-tools-seen', '1') } catch {} }
  const [leaving, setLeaving] = useState(false), [saver, setSaver] = useState(false), [startedAt] = useState(Date.now()), [blocked, setBlocked] = useState(false)
  const [phone, setPhone] = useState(false), [security, setSecurity] = useState(false), [safety, setSafety] = useState(null)
  const panelRef = useRef(null), lastReact = useRef(0)
  useEffect(() => { panelRef.current = panel; if (panel === 'chat') setUnread(0) }, [panel])
  const toast = useCallback((text) => { if (!text) return; const id = Math.random(); setToasts((t) => [...t.slice(-1), { id, text }]); setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 5000) }, [])
  const liveRoom = useRef(null), [pollMake, setPollMake] = useState(false)
  const live = useLive({ roomRef: liveRoom, boss: !!(callRef.current && callRef.current.boss), toast }), liveRef = useRef(live)
  const pollNew = live.poll && !live.poll.own && !live.poll.closed ? live.poll.id : null   // a new poll shows in chat: it counts as unread there
  useEffect(() => { if (pollNew && panelRef.current !== 'chat') setUnread((n) => n + 1) }, [pollNew])
  liveRef.current = live
  const float = useCallback((e, who) => { const id = Math.random(); setFloats((f) => [...f.slice(-11), { id, e, who, x: 8 + Math.random() * 30 }]); setTimeout(() => setFloats((f) => f.filter((x) => x.id !== id)), 3200) }, [])

  useEffect(() => {
    const ph = window.matchMedia('(max-width: 700px)').matches; setPhone(ph)
    const fx0 = savedFx(); setFx(fx0); setNoiseOk(canCleanNoise()); canBlur().then(setBlurOk); setMiniOk(canMini())
    const call = new P2PCall({ info, dev, name, code, phone: ph, fx: fx0, effects: { voice: voiceChain, blur: blurChain }, onUpdate: bump, onEvent: (t, d) => {
      if (t === 'levels') { const k = [...call.people.keys(), call.me].filter((i) => call.isSpeaking(i)).join(','); if (k !== talkRef.current) { talkRef.current = k; bump() } }
      else if (t === 'chat') { setMessages((m) => [...m.slice(-199), d]); if (panelRef.current !== 'chat') setUnread((n) => n + 1) }
      else if (t === 'react') float(d.e, d.who)
      else if (t === 'muted-by-host') toast('The host muted your microphone.')
      else if (t === 'may-speak') toast('The host let you speak. Turn on your microphone when you’re ready.')
      else if (t === 'stop-speak') toast('The host stopped you speaking.')
      else if (t === 'cohost') toast(d ? 'The host made you a co-host. You can now mute, remove, record and take AI notes.' : 'You’re no longer a co-host.')
      else if (t === 'cam-allowed') toast('The host allowed your camera. Tap Start video when you’re ready.')
      else if (t === 'cam-denied') toast('The host didn’t allow your camera this time.')
      else if (t === 'cam-stopped') toast('Your camera is off now. This meeting is audio first.')
      else if (t === 'cam-ask') toast(`${d} asks to use their camera. Open People to allow it.`)
      else if (t === 'video-on') toast('Video is on. Everyone can turn on their camera now.')
      else if (t === 'key-warning') toast(`Warning: ${d}’s security key isn’t one Olexweb vouched for. Tap the lock at the top for the safety check before sharing anything private.`)
      else if (t === 'key-changed') toast(`${d}’s security key changed (they may have rejoined). Compare the safety code again.`)
      else if (t === 'peer-ready') { liveRef.current.onJoin(d); filesRef.current.onJoin(d) }
      else if (t === 'alone') toast('This network is blocking the call. Meet keeps trying. Switching between Wi-Fi and mobile data usually fixes it.')
      else if (t === 'audio-blocked') setBlocked(true)
      else if (t === 'host-back') toast(`${d} (the host) is back.`)
      else if (t === 'host-gone') toast('The host hasn’t come back yet. The meeting carries on.')
      else if (t === 'mic-lost') toast('Your phone stopped the microphone. Tap Unmute to talk again.')
      else if (t === 'error') { if (d && /NotAllowed|NotFound|NotReadable|Overconstrained|Abort|Security|PermissionDenied|DevicesNotFound|TrackStart/.test(d.name || '')) whyMedia(d, d.kind || 'mic', () => toggleMicRef.current()).then(showWhy); else toast(sayErr(d, '', 'Microphone or camera')) }
      else if (t === 'breakout') brRef.current(d)
      else if (t === 'closed' && movingRef.current) { const mv = movingRef.current; stopAllRef.current().catch(() => false).then((notes) => onDone('room', { ...call.state, mic: mv.mic, cam: mv.cam, notes: !!notes || hadNotes.current, next: mv.next, room: mv.k })) }
      else if (t === 'closed' && d === 'ended' && inRoom) moveToRef.current(0, true)   // a small room closed: back to the main room (or the ended page)
      else if (t === 'closed') { const why = d === 'moved' ? 'moved' : d === 'ended' ? 'ended' : d === 'removed' ? 'removed' : d === 'full' ? 'full' : d === 'elsewhere' ? 'elsewhere' : 'left'
        stopAllRef.current(why === 'left' || why === 'elsewhere').catch(() => false).then((notes) => onDone(why, { ...call.state, notes: !!notes || hadNotes.current })) }   // a recording is saved first
    } })
    callRef.current = call
    if (info.back) setTimeout(() => toast('You’re back in the main room.'), 300)
    // polls and questions travel over the call's own links (Live.jsx expects a LiveKit-like room: this stands in for it)
    liveRoom.current = { localParticipant: { identity: call.me, name, publishData: (bytes, o = {}) => { try { call.data(o.topic, JSON.parse(new TextDecoder().decode(bytes)), o.destinationIdentities) } catch {} return Promise.resolve() } } }
    call.onData((k, o, from) => { if (k === 'poll' || k === 'qa') liveRef.current.onData(k, o, from) })
    call.start({ mic, cam })
    const bye = () => call.leave('left')
    window.addEventListener('pagehide', bye)
    const awake = keepAlive({ onHide: () => { if (onPhone()) call.background(true) }, onShow: () => call.background(false) })   // screen off / back
    const unguard = backGuard(() => setLeaving(true))                     // the phone's Back button asks before leaving the call
    const actions = { mic: () => toggleMicRef.current(), cam: () => toggleCamRef.current(), leave: () => call.leave('left'),
      state: () => ({ micOn: call.state.mic, camOn: call.state.cam, title }) }
    miniRef.current = new P2PMini({ call, actions })
    const controlsOff = callControls({ title, ...actions, mini: () => { if (miniRef.current) miniRef.current.show().catch(() => {}) } })
    return () => { window.removeEventListener('pagehide', bye); awake(); unguard(); controlsOff(); if (miniRef.current) miniRef.current.close(); call.leave('left') }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { if (!pop) return; const k = (e) => { if (e.key === 'Escape') setPop(null) }; window.addEventListener('keydown', k); return () => window.removeEventListener('keydown', k) }, [pop])
  useEffect(() => { const c = callRef.current; if (c) callState(c.state.mic, c.state.cam) })
  const keySig = callRef.current ? [...callRef.current.people.values()].map((p) => p.id + (p.card.k || '')).sort().join() : ''
  useEffect(() => { if (security && callRef.current) { callRef.current.safetyCode().then(setSafety, () => setSafety(null)); callRef.current.checkKeys() } }, [security, keySig])
  // the speaking ring moves 4 times a second without redrawing the whole screen
  useEffect(() => { const t = setInterval(bump, 500); return () => clearInterval(t) }, [bump])
  // breakout rooms' time: the host's device closes them when time's up; anyone still in a small room 20 s later goes back
  useEffect(() => {
    if (!br) return
    const t = setInterval(() => {
      const left = br.until - Date.now()
      if (left < 0 && info.host && !inRoom && !brEnding.current) { brEnding.current = true; brEndRef.current() }
      else if (left < -20_000 && inRoom) { clearInterval(t); moveToRef.current(0) }
    }, 1000)
    return () => clearInterval(t)
  }, [br, inRoom]) // eslint-disable-line react-hooks/exhaustive-deps

  const call = callRef.current
  const bytesOf = useCallback(() => (callRef.current ? callRef.current.bytes.now || 0 : null), [])
  const [proAsk, setProAsk] = useState(''), [proPaid, setProPaid] = useState(false), [extraOk, setExtraOk] = useState(!!info.extraOk)
  const people = call ? call.list().length : 0
  const [deck, setDeck] = useState(null), slideInput = useRef(null)
  const [music, setMusic] = useState(0)                                    // 0 off, 1 the music box is open, 2 playing with the box hidden
  const screenOn = !!(call && call.state.screen)
  useEffect(() => { if (deck && !screenOn) { deck.stop(); setDeck(null) } }, [screenOn])   // stopped from elsewhere (the host took over the screen)
  const [hintDone, setHintDone] = useState(false)                           // the slides suggestion: once per call at most
  const hintOn = screenOn && !deck && !hintDone && !!call && call.boss && !(proPaid || (info.pro != null ? !!info.pro : pro)) && !hintOff()
  const slideHint = useSlideHint(hintOn && call ? call.local.screen : null, hintOn)
  const fs = useFiles({ call: callRef.current }), filesRef = useRef(fs), pickFile = useRef(null); filesRef.current = fs
  const newFiles = fs.files.filter((f) => !f.mine).length                       // a new file counts as unread in chat
  useEffect(() => { if (newFiles && panelRef.current !== 'chat') setUnread((n) => n + 1) }, [newFiles])
  const warned = useRef(0)
  useEffect(() => {
    if (!info.host || !info.free || extraOk) return
    const n = people, at = n >= info.free - 10 ? info.free - 10 : n >= info.free - 20 ? info.free - 20 : 0
    if (at && at > warned.current) { warned.current = at; toast(`${n} people are in. Up to ${info.free} is free. Past ${info.free}, each extra person costs ₦${info.extraPrice} for every 30 minutes, only if you let them in.`) }
  }, [people, extraOk])   // eslint-disable-line react-hooks/exhaustive-deps
  // the host is back within 10 minutes: their recording carries on in the same file (held on this page, or saved pieces
  // when the page had closed). Others see the recording mark again.
  useEffect(() => {
    if (!call || !info.host || !canRecord()) return                       // (a hook: stays above the early return below)
    let off = false
    const t = setTimeout(async () => {
      const call = callRef.current; if (off || !call || recRef.current) return
      const h = takeHeld(code)
      if (h) {
        const r = h.r; r.tracks = () => call.audioTracks(); r.stage = stageRef.current; r.resume()
        recRef.current = r; setRec({ ...h.rec, pausedAt: 0, pausedTotal: (h.rec.pausedTotal || 0) + (Date.now() - h.rec.pausedAt) }); call.setMarks({ rec: 'on' })
        toast('Welcome back. Your recording carries on in the same file.'); return
      }
      const c = await resumable(code, HOST_HOLD_MS); if (off || !c || recRef.current) return
      try {
        const r = new MeetRecorder({ tracks: () => call.audioTracks(), title: c.meta.title || title, audioOnly: c.audioOnly, stage: stageRef.current, code, kbps: recHigh ? 96 : 64, cont: c })
        await r.start(); recRef.current = r; setRec({ at: c.meta.startedAt, audioOnly: c.audioOnly, pausedTotal: r.meta.pausedMs || 0 }); call.setMarks({ rec: 'on' })
        toast('Welcome back. Your recording carries on in the same file.')
      } catch {}
    }, 400)
    return () => { off = true; clearTimeout(t) }
  }, [!!call]) // eslint-disable-line react-hooks/exhaustive-deps

  // The Olexweb Meet Android app (version 2 and later) draws its own call screen around this page: top bar, controls,
  // chat and people. The page then shows only the meeting itself and takes the app's button presses. Nothing here runs
  // on the website or in older versions of the app.
  const [native] = useState(() => { const a = meetApp(); try { return !!(a && a.nativeCall && a.nativeCall()) } catch { return false } })
  const actRef = useRef({})
  useEffect(() => {
    if (!native) return
    const a = meetApp(); if (!a || !callRef.current || !actRef.current.snap) return
    window.__olexCall = (k, v) => { try { const f = actRef.current[k]; if (f) f(v) } catch {} }
    try { a.callUi(JSON.stringify(actRef.current.snap())) } catch {}
  })

  if (!call) return <div className="mt mt-in-room" />
  const all = call.list(), me = all[0], st = call.state
  const host = !!info.host, boss = call.boss, canSpeak = st.speak || boss
  const audioFirst = !call.videoOn, camOk = canSpeak && call.myCamOk, canAsk = canSpeak && !camOk && audioFirst
  const proNow = proPaid || (info.pro != null ? !!info.pro : pro)
  const canShare = canSpeak   // every device shows the button: computers share with the browser, the Android app with Android's own screen sharing, others get a plain message (appScreen.js)
  const share = all.find((p) => p.screen)
  const limit = phone ? PHONE_TILES : MAX_TILES
  const speakers = all.filter((p) => p.host || p.co || p.st.speak || p.me && canSpeak)
  const listeners = all.filter((p) => !speakers.includes(p))
  const order = [...speakers].sort((a, b) => (b.me ? 1 : 0) - (a.me ? 1 : 0) || (b.host ? 1 : 0) - (a.host ? 1 : 0) || (call.speaking.get(b.id) || 0) - (call.speaking.get(a.id) || 0))
  const tiles = order.slice(0, limit), hidden = order.length - tiles.length
  const hands = all.filter((p) => !p.me && p.st.hand).sort((a, b) => a.st.hand - b.st.hand)
  const weak = all.some((p) => p.link === 'weak')
  const keyBad = all.some((p) => p.keyOk === false) || call.myKeyOk === false
  const bosses = all.filter((p) => p.host || p.co), markOf = (k) => bosses.map((p) => p.st[k]).find(Boolean)
  const recording = !!rec || !!markOf('rec'), recPaused = rec ? !!rec.pausedAt : markOf('rec') === 'paused' && !bosses.some((p) => p.st.rec === 'on'), notesOn = noting || !!markOf('notes'), ccOn = !!markOf('cc')

  const run = async (fn, msg) => { try { await fn() } catch (e) { toast(isOurs(e) ? sayErr(e) : msg || e.message || 'That didn’t work.') } }
  const toggleMic = async () => { const on = !call.state.mic; try { await call.setMic(on) } catch (e) { if (on) showWhy(await whyMedia(e, 'mic', toggleMic)) } }
  const toggleCam = async () => { const on = !call.state.cam; try { await call.setCam(on) } catch (e) { if (on) showWhy(await whyMedia(e, 'cam', toggleCam)) } }
  toggleMicRef.current = toggleMic; toggleCamRef.current = toggleCam
  const toggleShare = async () => {
    if (!st.screen && !browserCanShare() && !appCanShare()) { showWhy(whyNoShare()); return }
    try { if (deck) { deck.stop(); setDeck(null) } if (!st.screen && !browserCanShare()) await call.setScreen(true, await startAppScreen()); else await call.setScreen(!st.screen) }
    catch (e) { showWhy(whyShareFailed(e, toggleShare)) }
  }
  const pickSlides = () => { if (!proNow) { setProAsk('Presenting slides'); return } if (slideInput.current) slideInput.current.click() }
  const presentSlides = (files) => run(async () => {
    if (!files || !files.length) return
    toast('Getting your slides ready…')
    const d = await startSlides(files)
    if (deck) deck.stop()
    await call.setScreen(true, d.track); setDeck(d)
    toast(`Presenting ${d.count} slide${d.count === 1 ? '' : 's'}. Everyone sees them now.`)
  }, 'Those slides couldn’t open. Choose a PDF, or pictures of your slides.')
  const stopSlides = () => run(async () => { if (deck) deck.stop(); setDeck(null); await call.setScreen(false) })
  const toggleSaver = () => { const v = !saver; setSaver(v); call.setSaver(v); toast(v ? 'Data saver on: you get voices and shared screens, no cameras.' : 'Data saver off.') }
  const toggleHand = () => call.setHand(!st.hand)
  const react = (e) => { if (Date.now() - lastReact.current < 700) return; lastReact.current = Date.now(); call.react(e); float(e, 'You'); setPop(null) }
  const sendChat = (text) => { const ok = call.chat(text); if (ok) setMessages((m) => [...m.slice(-199), { id: Math.random(), who: me.id, name: 'You', text: String(text).trim().slice(0, 1000) }]); return ok }
  const copyLink = async () => { try { await navigator.clipboard.writeText(link); toast('Link copied.') } catch { toast(link) } }
  const leave = async () => { setLeaving(false); if (miniRef.current) miniRef.current.close(); await stopAll(true); call.leave('left') }   // a recording pauses (held 10 minutes), see recHold.js
  actRef.current = {
    mic: toggleMic, cam: toggleCam, hand: toggleHand, react, chat: (t) => { sendChat(t) }, read: () => setUnread(0),
    leave: () => (host ? setLeaving(true) : leave()), panel: (x) => setPanel(x || null), tools: () => { seeTools(); setPop('more') },
    security: () => setSecurity(true), saver: toggleSaver,
    rec: () => (rec ? stopRec() : setAskRec(true)), pause: () => pauseRec(), notes: () => toggleNotes(), ask: () => askCam(),
    poll: () => { if (!proNow) setProAsk('Polls and quizzes'); else setPollMake(true) },
    file: () => { setPanel('chat'); setTimeout(() => pickFile.current && pickFile.current(), 50) },
    captions: () => toggleCaptions(), video: () => switchToVideo(), questions: () => setPanel('qa'), share: () => toggleShare(),
    snap: () => ({ v: 1, title, link, code, mic: !!st.mic, cam: !!st.cam, screen: !!st.screen, canShare, hand: !!st.hand, canSpeak, camOk, host, boss, saver, secured: !!call.secured, keyBad, weak,
      recording, recPaused, unread, canRec: boss && canRecord(), myRec: !!rec, myRecPaused: !!(rec && rec.pausedAt), noting, canAsk, asked: !!st.ask, pro: proNow, cc: !!st.cc, qa: info.speakers === 'invited', videoSwitch: host && audioFirst, panel: panel || '', count: all.length, startedAt, reactions: REACTIONS,
      people: all.slice(0, 300).map((p) => ({ id: p.id, name: p.name || 'Guest', me: !!p.me, host: !!p.host, co: !!p.co, mic: !!p.st.mic, hand: !!p.st.hand, talk: !!call.isSpeaking(p.id), link: p.link || '' })),
      chat: messages.slice(-60).map((m) => ({ id: String(m.id), name: m.name || '', me: m.who === me.id, text: String(m.text || '') })) }),
  }


  // recording and AI notes, on the host's device: the file saves here; everyone sees the marks
  const startRec = async (audioOnly) => {
    setAskRec(false)
    if (recRef.current) return
    try {
      const r = new MeetRecorder({ tracks: () => call.audioTracks(), title, audioOnly, stage: stageRef.current, code, kbps: recHigh ? 96 : 64 })
      await r.start(); recRef.current = r; setRec({ at: Date.now(), audioOnly }); call.setMarks({ rec: 'on' })
      toast(audioOnly ? 'Recording audio. Everyone can see it’s on.' : 'Recording. Everyone can see it’s on.')
      warnMicForRecording('recording')
    } catch (e) { showWhy(whyRecordFailed(e)) }
  }
  const pauseRec = () => {
    const r = recRef.current; if (!r || !rec) return
    if (rec.pausedAt) { r.resume(); setRec({ ...rec, pausedAt: 0, pausedTotal: (rec.pausedTotal || 0) + (Date.now() - rec.pausedAt) }); call.setMarks({ rec: 'on' }); toast('Recording again.') }
    else { r.pause(); setRec({ ...rec, pausedAt: Date.now() }); call.setMarks({ rec: 'paused' }); toast('Recording paused. Nothing is recorded until you resume.') }
  }
  const stopRec = async (quiet, hold) => {
    const r = recRef.current; if (!r) return false
    recRef.current = null; setRec(null); call.setMarks({ rec: '' })
    if (hold && info.host) { holdRecording(code, r, rec || { at: Date.now() }); return false }   // the host left: paused, not stopped
    try { const f = await r.stop(); if (!quiet) toast(f ? 'Recording saved to this device: ' + f.name : 'Nothing was recorded.'); if (f && f.notes && (canNotes || call.co.has(call.me))) { (hadNotes.current = true, setNotesReady(true)); return true } }
    catch { toast('The recording couldn’t be saved. Reopen this page to try again.') }
    return false
  }
  const toggleNotes = async () => {
    if (notesRef.current) { const r = notesRef.current; notesRef.current = null; setNoting(false); call.setMarks({ notes: false }); try { const f = await r.stop(); if (f && f.notes) { (hadNotes.current = true, setNotesReady(true)); toast('AI notes stopped. Make the notes when you’re ready.'); return true } } catch {} return false }
    try { const r = new MeetRecorder({ tracks: () => call.audioTracks(), title, code, notesOnly: true }); await r.start(); notesRef.current = r; setNoting(true); call.setMarks({ notes: true }); warnMicForRecording('notes'); toast('AI notes are on. Everyone can see it.') }
    catch (e) { showWhy(whyRecordFailed(e)) }
    return false
  }
  // 100 people are free; past that each extra person is billed (Admin prices). The host hears it at 80 and 90, then chooses.
  const allowExtra = async () => {
    if (!window.confirm(`Let more than ${info.free} people in? Each extra person costs ₦${info.extraPrice} for every 30 minutes they stay, on one invoice when the meeting ends.`)) return
    try { const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: 'allow-extra' }) }); if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || 'That didn’t work. Try again.'); setExtraOk(true); toast('More people can join now.') } catch (e) { toast(sayErr(e)) }
  }
  const toggleCaptions = () => {
    const on = !st.cc
    if (on && !proNow) { setProAsk('Live captions'); return }
    call.setMarks({ cc: on }); toast(on ? 'Live captions are on for everyone. Speech is captioned on each speaker’s own device, so the call stays private.' : 'Live captions are off.')
  }
  async function stopAll(hold = false) { const a = await stopRec(true, hold); const b = notesRef.current ? await toggleNotes() : false; return a || b }
  stopAllRef.current = stopAll
  const toggleFx = (kind) => run(async () => {
    const on = !fx[kind]
    await (kind === 'noise' ? call.setNoise(on) : call.setBlur(on))
    const v = { ...fx, [kind]: on }; setFx(v); rememberFx({ [kind]: on })
    toast(kind === 'noise' ? (on ? 'Noise cancellation is on.' : 'Noise cancellation is off.') : on ? (st.cam ? 'Background blur is on.' : 'Background blur will be on when your camera starts.') : 'Background blur is off.')
  }, kind === 'blur' ? 'Blur couldn’t start here.' : 'Noise cancellation couldn’t start here. Your voice still works.')
  const openMini = async () => { setPop(null); try { await miniRef.current.show() } catch (e) { toast(e && e.name === 'NotAllowedError' ? 'Tap Mini window again to open it.' : 'This browser can’t open a mini window.') } }
  const sendReport = async (reason, note) => {
    const r = await fetch('/api/meet/report', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, reason, note, name }) }).catch(() => null)
    const j = r ? await r.json().catch(() => ({})) : {}
    if (!r || !r.ok) { toast(j.error || 'That didn’t send. Try again.'); return }
    setReporting(false); toast('Thanks. Your report was sent to Olexweb.')
  }
  const endForAll = async () => {
    setLeaving(false)
    try { const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: 'end' }) }); if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error) } catch (e) { toast(sayErr(e, 'Couldn’t end the meeting. Try again.')); return }
    await stopAll(); call.leave('ended')
  }
  const hostDo = async (what, p) => {
    if (what === 'mute') { call.hostMute(p.id); toast(`Asked ${p.name}’s device to mute.`) }
    else if (what === 'allow-speak') call.hostSpeak(p.id, true)
    else if (what === 'stop-speak') { call.hostSpeak(p.id, false); if (p.camOk && !p.co) call.bossCam(p.id, false) }
    else if (what === 'remove') { if (!window.confirm(`Remove ${p.name || 'this person'} from the meeting?`)) return; call.bossRemove(p.id); toast(`${p.name} was removed. They can’t come back to this meeting.`) }
    else if (what === 'allow-cam') toast(call.bossCam(p.id, true) ? `${p.name || 'They'} can use their camera now.` : `${FREE_CAMERAS} people can already use their camera, the most a meeting allows for now. Stop someone’s camera first.`)
    else if (what === 'deny-cam') { call.bossCam(p.id, false, true); toast(`You said no to ${p.name || 'their'} camera.`) }
    else if (what === 'stop-cam') { call.bossCam(p.id, false); toast(`${p.name || 'Their'} camera is off.`) }
    else if (what === 'make-cohost' || what === 'unmake-cohost') {
      const make = what === 'make-cohost'
      try { const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: what, identity: p.id }) }); if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error) } catch (e) { toast(sayErr(e, 'That didn’t work. Try again.')); return }
      call.setCohost(p.id, make); toast(make ? `${p.name || 'They'} is a co-host now.` : `${p.name || 'They'} is no longer a co-host.`)
    }
  }
  const switchToVideo = async () => {
    if (!info.videoSwitch && !proNow) { setProAsk('Video meetings'); return }     // video for everyone is Pro (2026-12-17)
    if (!window.confirm('Switch this call to video? Everyone can then turn on their camera. It started as an audio call, so only its sound can be recorded.')) return
    try { const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: 'video-on' }) }); if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error) } catch (e) { toast(sayErr(e, 'Video couldn’t turn on. Try again.')); return }
    call.setVideoOn(); toast('Video is on. Everyone can turn on their camera now.')
  }
  // breakout rooms: Olexweb gives a ticket for the other room; this call ends and the screen starts again in that room
  const moveTo = async (k, fromEnded = false) => {
    if (movingRef.current || (k === inRoom && !fromEnded)) return
    try {
      const r = await fetch('/api/meet', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, name, room: k, as: info.identity, seat: info.seat, key: dev && dev.pub }) })
      const j = await r.json().catch(() => ({}))
      if (!r.ok || j.engine !== 'p2p') throw new Error(j.error || 'Couldn’t move rooms. Try again.')
      movingRef.current = { k, mic: call.state.mic, cam: call.state.cam, next: { ...info, ...j, room: j.room, speaker: j.speaker || info.speaker, cohosts: [...call.co], breakout: fromEnded && !k ? null : brNow.current, back: !k && !!inRoom } }
      if (fromEnded) { const mv = movingRef.current; stopAll().catch(() => false).then((notes) => onDone('room', { ...call.state, mic: mv.mic, cam: mv.cam, notes: !!notes || hadNotes.current, next: mv.next, room: k })) }
      else call.leave('left')
    } catch (e) {
      if (fromEnded) { stopAll().catch(() => false).then((notes) => onDone('ended', { ...call.state, notes: !!notes || hadNotes.current })); return }   // the whole meeting ended
      toast(sayErr(e, 'Couldn’t move rooms. Try again.'))
    }
  }
  moveToRef.current = moveTo
  brNow.current = br
  brRef.current = (b) => {                                                  // the plan arrived (from the host's device or a check-in)
    if (!b) { brNow.current = null; if (br) setBr(null); if (inRoom && !movingRef.current) { toast('Breakout rooms are closed. Back to the main room.'); moveTo(0) } return }
    setBr(b); brNow.current = b
    if (b.v === brSeen.current) return
    brSeen.current = b.v
    const k = Number(b.assign && b.assign[info.identity]) || 0
    if (k && !inRoom) { toast(`Breakout rooms are open. Taking you to Room ${k}.`); setTimeout(() => moveTo(k), 1500) }
  }
  const breakout = async (rooms, minutes) => {
    try {
      const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: 'breakout', rooms, minutes, ...(host ? {} : { as: info.identity, seat: info.seat }) }) })
      const j = await r.json().catch(() => ({})); if (!r.ok) throw new Error(j.error)
      setBrMake(false); brSeen.current = j.breakout.v; setBr(j.breakout); brNow.current = j.breakout; call.sendBreakout(j.breakout); toast(`${j.people} people are going into ${j.rooms} rooms.`)
    } catch (e) { toast(sayErr(e, 'Breakout rooms couldn’t open. Try again.')) }
  }
  const breakoutEnd = async () => {
    try {
      const r = await fetch('/api/meet/host', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code, action: 'breakout-end', ...(host ? {} : { as: info.identity, seat: info.seat }) }) })
      if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error)
      setBr(null); brNow.current = null; call.sendBreakout(null); if (inRoom) moveTo(0)
    } catch (e) { toast(sayErr(e, 'Couldn’t bring everyone back. Try again.')) }
  }
  brEndRef.current = breakoutEnd
  const askCam = () => { const on = !st.ask; call.askCam(on); toast(on ? 'You asked to use your camera. The host will see it.' : 'You took back your camera request.') }

  return (<div className={'mt mt-in-room' + (panel ? ' mt-panel-on' : '') + (native ? ' mt-native' + (pop ? ' mt-native-pop' : '') : '')} onPointerDown={(e) => { if (pop && !e.target.closest('.mt-popwrap')) setPop(null) }}>
    <header className="mt-top">
      <div className="mt-title"><span className="mt-brand3" aria-label="Olexweb Meet"><img src="/meet/logo-96.png" alt="" width="28" height="28" /><span>Olexweb <b>Meet</b></span></span><b>{title}</b><Elapsed from={startedAt} /><DataMeter roomRef={callRef} bytesOf={bytesOf} />
        {recording ? <span className={'mt-recbadge' + (recPaused ? ' mt-paused' : '')} role="status"><i aria-hidden="true" />{recPaused ? <><span className="mt-tl">Recording paused</span><span className="mt-ts">Paused</span></> : <><span className="mt-tl">Recording</span><span className="mt-ts">REC</span></>}</span> : null}{notesOn ? <span className="mt-recbadge mt-notesbadge" role="status" title="AI notes are on" aria-label="AI notes are on"><i aria-hidden="true" /><span className="mt-tl">AI notes</span><span className="mt-ts">AI</span></span> : null}
        <button type="button" className={'mt-recbadge mt-notesbadge mt-secbtn' + (keyBad ? ' mt-keybad' : '')} onClick={() => setSecurity(true)} aria-label={keyBad ? 'Check security' : call.secured ? 'Encrypted: tap for the safety check' : 'Securing the call'} title="Voices and video go between devices (through a relay only when a network blocks a direct link), locked with a key only the devices in this call hold. Tap for the safety check.">{keyBad ? <>⚠<span className="mt-tl"> Check security</span></> : call.secured ? <>🔒<span className="mt-tl"> Encrypted</span></> : <><span className="mt-tl">Securing…</span><span className="mt-ts">…</span></>}</button></div>
      <div className="mt-top-end">
        {meetApp() ? <button className="mt-btn mt-sm mt-apphome" onClick={() => { try { meetApp().openHome() } catch {} }} title="Open Meet while the call carries on" aria-label="Meet home (the call carries on)"><svg className="i" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 11.5 12 5l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5h-5v5H5a1 1 0 0 1-1-1z" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round" /></svg></button> : null}
        <span className="mt-count" title="People in the meeting">{I.people}{all.length}</span>
        <button className="mt-btn mt-sm" onClick={copyLink}>{I.link}<span>Copy link</span></button>
      </div>
    </header>

    {!call.wsUp && Date.now() - startedAt > 3000 ? <p className="mt-banner" role="status">Reconnecting… Your call keeps going: voices travel straight between devices.</p>
      : call.hostAway ? <p className="mt-banner" role="status">{call.hostAway.name} (the host) lost their connection. Their place is held while they reconnect, and the meeting carries on.</p>
      : weak ? <p className="mt-banner mt-warn" role="status">{I.weak}Someone’s connection is weak.{!saver ? <> <button className="mt-link" onClick={toggleSaver}>Turn on Data saver</button> to keep voices clear.</> : ' Voices come first.'}</p> : null}
    {host && info.free && !extraOk && all.length >= info.free ? <p className="mt-banner mt-warn" role="status">Your meeting is full ({info.free} people), so new people can’t get in. <button className="mt-link" onClick={allowExtra}>Let more people in</button> (₦{info.extraPrice} per extra person for every 30 minutes, on one invoice after the meeting)</p> : null}
    {br || inRoom ? <div className="mt-banner mt-brbar" role="status">
      <span>{inRoom ? <b>Room {inRoom}</b> : <b>Breakout rooms are open</b>}{br ? ` · ${Math.max(0, Math.floor((br.until - Date.now()) / 60000))}:${String(Math.max(0, Math.floor((br.until - Date.now()) / 1000) % 60)).padStart(2, '0')} left` : ''}</span>
      {boss && br ? <span className="mt-brrooms">{inRoom ? <button className="mt-link" onClick={() => moveTo(0)}>Main room</button> : null}{Array.from({ length: br.n }, (_, i) => i + 1).filter((k) => k !== inRoom).map((k) => <button key={k} className="mt-link" onClick={() => moveTo(k)}>Room {k}</button>)}
        {host ? <button className="mt-link" onClick={breakoutEnd}>Bring everyone back</button> : null}</span> : null}</div> : null}
    {host && all.length >= (info.full || 5000) ? <p className="mt-banner mt-warn" role="status">This call is full ({all.length} people), so new people can’t get in.</p> : null}
    {boss && notesReady && NotesPanel ? <p className="mt-banner" role="status">Your recording is ready for AI notes. <button className="mt-link" onClick={() => setShowNotes(true)}>Make AI notes</button><button className="mt-x mt-x-sm" onClick={() => setNotesReady(false)} aria-label="Hide">{I.close}</button></p> : null}
    {blocked ? <p className="mt-banner" role="status">Sound is off in this browser. <button className="mt-link" onClick={() => { document.querySelectorAll('audio').forEach((a) => a.play().catch(() => {})); for (const p of call.people.values()) if (p.audio) p.audio.play().catch(() => {}); setBlocked(false) }}>Turn on sound</button></p> : null}

    <div className="mt-body">
      <main ref={stageRef} className={'mt-stage' + (share ? ' mt-sharing' : '')} aria-label="People in the meeting">
        <div className="mt-floats" aria-hidden="true">{floats.map((f) => <span key={f.id} className="mt-float" style={{ left: f.x + '%' }}><b>{f.e}</b><small>{f.who}</small></span>)}</div>
        {share ? <SharedView key={(share.id || share.name || '') + (share.me ? ':me' : '')} me={share.me} name={share.name}><Vid track={share.screen} /></SharedView> : null}
        <div className="mt-grid" data-n={Math.min(tiles.length + (hidden > 0 || listeners.length ? 1 : 0), limit)}>
          {tiles.map((p) => <Tile key={p.id} p={p} speaking={call.isSpeaking(p.id)} saver={saver} ui={ui} />)}
          {hidden > 0 || listeners.length ? <button data-id="more" className="mt-tile mt-more" onClick={() => setPanel('people')}>
            {hidden > 0 ? <b>{hidden} more on stage</b> : null}{listeners.length ? <span>{listeners.length} listening</span> : null}</button> : null}
        </div>
        {panel !== 'chat' ? <PollCard live={live} boss={boss} /> : null}
        <MarkLayer mark={info.mark} />
        <P2PCaptions call={call} on={ccOn} talk={canSpeak && st.mic} hidden={ccHide} />
      </main>
      {panel ? <aside className="mt-panel" aria-label={panel === 'chat' ? 'Chat' : panel === 'qa' ? 'Questions' : 'People'}>
        <div className="mt-panel-h"><h2>{panel === 'chat' ? 'Chat' : panel === 'qa' ? 'Questions' : `People (${all.length})`}</h2><button className="mt-x" onClick={() => setPanel(null)} aria-label="Close">{I.close}</button></div>
        {panel === 'qa' ? <QAPanel live={live} boss={boss} myId={me.id} /> : panel === 'chat' ? <><PollCard live={live} boss={boss} inChat /><FilesBox fs={fs} boss={boss} proNow={proNow} people={all.length} onPro={setProAsk} pickRef={pickFile} /><Chat messages={messages} send={sendChat} myId={me.id} /></>
          : <>{boss ? <div className="mt-muteall"><span>{all.filter((p) => !p.me && p.st.mic).length ? `${all.filter((p) => !p.me && p.st.mic).length} mics on` : 'Everyone else is muted'}</span>
            <button className="mt-btn mt-sm mt-mutebtn" onClick={() => { call.hostMuteAll(); toast('Everyone else was muted.') }} disabled={!all.some((p) => !p.me && p.st.mic)}>{I.micOff}Mute everyone</button></div> : null}
          <ul className="mt-people">
            {[...hands, ...all.filter((p) => !hands.includes(p))].map((p) => { const speaks = p.host || p.co || p.st.speak, canSteer = boss && !p.me && !p.host && (host || !p.co)
              return <li key={p.id}>
                <span className="mt-av mt-av-sm" style={{ background: tone(p.id) }}>{initials(p.name)}</span>
                <span className="mt-who"><b>{p.name || 'Guest'}{p.me ? ' (you)' : ''}</b><small>{p.host ? 'Host' : p.co ? 'Co-host' : speaks ? 'Can speak' : 'Listening'}{p.st.hand ? ', hand raised' : ''}{audioFirst && !p.host && !p.co ? (p.st.ask && !p.camOk ? ', asks to use their camera' : p.camOk && speaks ? ', camera allowed' : '') : ''}{p.link === 'joining' ? ', connecting' : p.link === 'weak' ? ', weak connection' : ''}</small></span>
                {p.st.hand ? <span className="mt-hand-sm" aria-hidden="true">{I.hand}</span> : null}
                {speaks ? <span className={'mt-mic-sm' + (p.st.mic ? '' : ' mt-off')} aria-label={p.st.mic ? 'Mic on' : 'Muted'}>{p.st.mic ? I.mic : I.micOff}</span> : null}
                {canSteer || (host && !p.me) ? <span className="mt-acts">
                  {canSteer && audioFirst && !p.co && speaks && p.st.ask && !p.camOk ? <><button className="mt-btn mt-xs mt-go" onClick={() => hostDo('allow-cam', p)}>Allow camera</button><button className="mt-btn mt-xs mt-ghost" onClick={() => hostDo('deny-cam', p)}>Say no</button></>
                    : canSteer && audioFirst && !p.co && speaks && p.camOk ? <button className="mt-btn mt-xs" onClick={() => hostDo('stop-cam', p)}>Stop camera</button> : null}
                  {canSteer ? <>{p.st.mic ? <button className="mt-btn mt-xs mt-mutebtn" onClick={() => hostDo('mute', p)} aria-label={`Mute ${p.name || 'Guest'}`}>{I.micOff}Mute</button> : null}
                  {speaks ? <button className="mt-btn mt-xs" onClick={() => hostDo('stop-speak', p)}>Stop speaking</button> : <button className="mt-btn mt-xs mt-go" onClick={() => hostDo('allow-speak', p)}>Let speak</button>}
                  <button className="mt-btn mt-xs mt-ghost" onClick={() => hostDo('remove', p)}>Remove</button></> : null}
                  {host && !p.me ? <button className="mt-btn mt-xs" onClick={() => hostDo(p.co ? 'unmake-cohost' : 'make-cohost', p)}>{p.co ? 'Remove co-host' : 'Make co-host'}</button> : null}
                </span> : null}
              </li> })}
          </ul></>}
      </aside> : null}
    </div>

    <nav className="mt-bar" aria-label="Meeting controls">
      {canSpeak ? <>
        <button className={'mt-c' + (st.mic ? '' : ' mt-off')} aria-pressed={st.mic} onClick={toggleMic}>{st.mic ? I.mic : I.micOff}<span>{st.mic ? 'Mute' : 'Unmute'}</span></button>
        {camOk ? <button className={'mt-c' + (st.cam ? '' : ' mt-off')} aria-pressed={st.cam} onClick={toggleCam}>{st.cam ? I.cam : I.camOff}<span>{st.cam ? 'Stop video' : 'Start video'}</span></button>
          : canAsk ? <button className={'mt-c mt-wide mt-off' + (st.ask ? ' mt-on' : '')} aria-pressed={!!st.ask} onClick={askCam}>{I.camOff}<span>{st.ask ? 'Camera asked' : 'Ask for camera'}</span></button> : null}
        {canShare ? <button className={'mt-c mt-wide' + (st.screen ? ' mt-on' : '')} aria-pressed={st.screen} onClick={toggleShare}>{I.share}<span>{st.screen ? 'Stop sharing' : 'Share screen'}</span></button> : null}
      </> : null}
      {boss && canRecord() ? <button className={'mt-c' + (rec ? ' mt-recording' : '')} aria-pressed={!!rec} onClick={() => (rec ? stopRec() : setAskRec(true))}>{rec ? I.stop : I.rec}<span>{rec && RecTime ? <RecTime from={rec.at} paused={rec.pausedAt} pausedTotal={rec.pausedTotal} /> : rec ? 'Stop' : 'Record'}</span></button> : null}
      {boss && rec ? <button className={'mt-c' + (rec.pausedAt ? ' mt-on' : '')} aria-pressed={!!rec.pausedAt} onClick={pauseRec}>{rec.pausedAt ? I.rec : I.pause}<span>{rec.pausedAt ? 'Resume' : 'Pause'}</span></button> : null}
      {boss && canRecord() ? <button className={'mt-c mt-wide' + (noting ? ' mt-on' : '')} aria-pressed={noting} onClick={toggleNotes}>{I.notes}<span>{noting ? 'Stop notes' : 'AI notes'}</span></button> : null}
      <button className={'mt-c' + (st.hand ? ' mt-on' : '')} aria-pressed={!!st.hand} onClick={toggleHand}>{I.hand}<span>{st.hand ? 'Lower hand' : 'Raise hand'}</span></button>
      <span className="mt-popwrap">
        <button className={'mt-c' + (pop === 'react' ? ' mt-on' : '')} aria-expanded={pop === 'react'} onClick={() => setPop((x) => (x === 'react' ? null : 'react'))}>{I.smile}<span>React</span></button>
        {pop === 'react' ? <span className="mt-pop mt-reacts" role="group" aria-label="Send a reaction">{REACTIONS.map((e) => <button key={e} onClick={() => react(e)} aria-label={'Send ' + e}>{e}</button>)}</span> : null}
      </span>
      <button className={'mt-c' + (panel === 'chat' ? ' mt-on' : '')} aria-pressed={panel === 'chat'} onClick={() => setPanel((x) => (x === 'chat' ? null : 'chat'))}>{I.chat}<span>Chat</span>{unread ? <i className="mt-badge" aria-label={unread + ' new'}>{unread > 9 ? '9+' : unread}</i> : null}</button>
      <button className={'mt-c' + (panel === 'people' ? ' mt-on' : '')} aria-pressed={panel === 'people'} onClick={() => setPanel((x) => (x === 'people' ? null : 'people'))}>{I.people}<span>People</span>{host && hands.length ? <i className="mt-badge">{hands.length}</i> : null}</button>
      <button className={'mt-c mt-wide' + (saver ? ' mt-on' : '')} aria-pressed={saver} onClick={toggleSaver}>{I.leaf}<span>Data saver</span></button>
      <span className="mt-popwrap">
        <button className={'mt-c mt-tools' + (pop === 'more' ? ' mt-on' : '')} aria-expanded={pop === 'more'} aria-label="Meeting tools" onClick={() => { seeTools(); setPop((x) => (x === 'more' ? null : 'more')) }}>{I.tools}<span>Tools</span>{toolsNew ? <i className="mt-spark" aria-hidden="true" /> : null}</button>
        {pop === 'more' ? <span className="mt-pop mt-menu" role="menu"><span className="mt-mhead" aria-hidden="true">Meeting tools</span>
          {canSpeak && (boss || proNow || deck) ? <button role="menuitem" onClick={() => { setPop(null); if (deck) stopSlides(); else pickSlides() }}>{I.share}{deck ? 'Stop presenting' : 'Present slides (PDF)'}{deck || proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {canShare ? <button className="mt-narrow" role="menuitem" onClick={() => { setPop(null); toggleShare() }}>{I.share}{st.screen ? 'Stop sharing' : 'Share screen'}</button> : null}
          <button className="mt-narrow" role="menuitemcheckbox" aria-checked={saver} onClick={() => { setPop(null); toggleSaver() }}>{I.leaf}Data saver{saver ? ': on' : ''}</button>
          <button role="menuitem" onClick={() => { setPop(null); waOpen(waText({ title, link, live: true })) }}>{I.link}Invite on WhatsApp</button>
          {miniOk ? <button role="menuitem" onClick={openMini}>{I.mini}Mini window</button> : null}
          {noiseOk && canSpeak ? <button role="menuitemcheckbox" aria-checked={fx.noise} onClick={() => { setPop(null); toggleFx('noise') }}>{I.wave}Noise cancellation{fx.noise ? ': on' : ''}</button> : null}
          {blurOk && camOk ? <button role="menuitemcheckbox" aria-checked={fx.blur} onClick={() => { setPop(null); toggleFx('blur') }}>{I.blur}Blur background{fx.blur ? ': on' : ''}</button> : null}
          {boss && !br && !inRoom && BreakoutMaker ? <button role="menuitem" onClick={() => { setPop(null); if (!proNow) { setProAsk('Breakout rooms'); return } setBrMake(true) }}>{I.people}Breakout rooms{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {boss ? <button role="menuitem" onClick={() => { setPop(null); if (!proNow && !music) { setProAsk('Background music'); return } setMusic(1) }}>{I.wave}Background music{music || proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {boss ? <button role="menuitem" onClick={() => { setPop(null); setPanel('chat'); setTimeout(() => pickFile.current && pickFile.current(), 50) }}>{I.chat}Share a file{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {boss ? <button role="menuitem" onClick={() => { setPop(null); if (!proNow) { setProAsk('Polls and quizzes'); return } setPollMake(true) }}>{I.people}Poll or quiz{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {info.speakers === 'invited' ? <button role="menuitem" onClick={() => { setPop(null); setPanel('qa') }}>{I.chat}Questions</button> : null}
          {host && audioFirst ? <button role="menuitem" onClick={() => { setPop(null); switchToVideo() }}>{I.cam}Switch to video{info.videoSwitch || proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {boss ? <button role="menuitemcheckbox" aria-checked={!!st.cc} onClick={() => { setPop(null); toggleCaptions() }}>{I.chat}Live captions{st.cc ? ': on' : proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
          {ccOn ? <button role="menuitemcheckbox" aria-checked={!ccHide} onClick={() => { setPop(null); setCcHide((x) => !x) }}>{I.chat}{ccHide ? 'Show captions' : 'Hide captions'}</button> : null}
          {!host ? <button role="menuitem" onClick={() => { setPop(null); setReporting(true) }}>{I.close}Report this meeting</button> : null}
        </span> : null}
      </span>
      <button className="mt-c mt-leave" onClick={() => (host ? setLeaving(true) : leave())}>{I.leave}<span>Leave</span></button>
    </nav>

    {leaving && host ? <div className="mt-modal" role="dialog" aria-modal="true" aria-label="Leave the meeting" onClick={(e) => { if (e.target === e.currentTarget) setLeaving(false) }}>
      <div className="mt-card mt-dialog">
        <h2 className="mt-h2">Leave or end the meeting?</h2>
        <p className="mt-p">Ending it removes everyone and closes the link.</p>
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
    {askRec ? <div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="mt-rec-h" onClick={(e) => { if (e.target === e.currentTarget) setAskRec(false) }}>
      <div className="mt-card mt-dialog">
        <h2 className="mt-h2" id="mt-rec-h">Record this meeting?</h2>
        <p className="mt-p">Everyone sees that it’s being recorded. When you stop, the file saves to this device and goes nowhere else. Keep this tab open while recording.</p>
        {audioStart ? <p className="mt-hint">This meeting started as an audio call, so it records sound only, as an MP3.</p> : <div className="mt-seg" role="group" aria-label="What to record">
          <button type="button" aria-pressed={!recAudio} onClick={() => setRecAudio(false)}>Video and audio{proNow ? '' : <b className="mt-pro">PRO</b>}</button>
          <button type="button" aria-pressed={recAudio} onClick={() => setRecAudio(true)}>Audio only</button>
        </div>}
        {(audioStart || recAudio) && canMp3() ? <div className="mt-recq"><span>MP3 quality</span><div className="mt-seg mt-seg-sm" role="group" aria-label="MP3 quality">
          <button type="button" aria-pressed={!recHigh} onClick={() => setRecHigh(false)}>Standard</button><button type="button" aria-pressed={recHigh} onClick={() => setRecHigh(true)}>High</button></div>
          <small>{recHigh ? '96 kbps: about 43 MB an hour' : '64 kbps: clear speech, about 29 MB an hour'}</small></div> : null}
        <p className="mt-hint">{(audioStart || recAudio) ? (canMp3() ? 'An MP3 that plays everywhere (WhatsApp, phones, computers). Best for notes later.' : 'Small file, about 30 MB an hour. Best for notes later.') : 'What you see on screen, up to about 400 MB an hour.'}</p>
        <div className="mt-col">
          {!audioStart && !recAudio && !proNow ? <><p className="mt-hint">Video recording is part of Pro. MP3 (Audio only) is free.</p><button className="mt-btn mt-go" onClick={() => setProAsk('Video recording')}>Unlock video recording</button></>
            : <button className="mt-btn mt-rec-go" onClick={() => startRec(audioStart || recAudio)} autoFocus>{I.rec}Record</button>}
          <button className="mt-btn mt-ghost" onClick={() => setAskRec(false)}>Not now</button>
        </div>
      </div>
    </div> : null}
    {brMake && BreakoutMaker ? <BreakoutMaker count={all.length - 1} onStart={breakout} onClose={() => setBrMake(false)} /> : null}
    {pollMake ? <PollMaker live={live} onClose={() => setPollMake(false)} /> : null}
    <input ref={slideInput} type="file" hidden accept="application/pdf,.pdf,image/*" multiple onChange={(e) => { const f = e.target.files; presentSlides(f && [...f]); e.target.value = '' }} />
    {deck ? <SlideBar deck={deck} onStop={stopSlides} /> : null}
    {slideHint && !hintDone && screenOn && !deck ? <SlideHint onTry={() => { setHintDone(true); pickSlides() }} onKeep={() => setHintDone(true)} onNever={() => setHintDone(true)} /> : null}
    {music && boss ? <MusicBox call={call} open={music === 1} onOpen={() => setMusic(1)} onClose={(end) => setMusic(end ? 0 : 2)} toast={toast} /> : null}
    {proAsk ? <ProSheet feature={proAsk} host={host} code={code} proPrice={info.proPrice} monthPrice={info.monthPrice} toast={toast} onPro={() => setProPaid(true)} onClose={() => setProAsk('')} /> : null}
    {showNotes && NotesPanel ? <NotesPanel code={code} title={title} make who={host ? {} : { as: info.identity, seat: info.seat }} onClose={() => setShowNotes(false)} /> : null}
    {security ? <div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="mt-sec-h" onClick={(e) => { if (e.target === e.currentTarget) setSecurity(false) }}>
      <div className="mt-card mt-dialog mt-security">
        <h2 className="mt-h2" id="mt-sec-h">Safety check</h2>
        <p className="mt-p">This call is locked with keys made on each device. Olexweb never has them.</p>
        <p className="mt-lab">Safety code{safety ? ` for the ${safety.people} people here now` : ''}</p>
        <p className="mt-safety" aria-live="polite"><b>{safety ? safety.code : '…'}</b></p>
        <p className="mt-hint">Everyone in the call sees the same code when nobody is listening in between. Read it out loud and compare. If someone’s code is different, don’t share anything private, and start a new meeting. The code changes when people join or leave.</p>
        <ul className="mt-people mt-keys">
          {all.map((p) => <li key={p.id}><span className="mt-who"><b>{p.name || 'Guest'}{p.me ? ' (you)' : ''}</b><small>{(p.me ? call.myKeyOk : p.keyOk) === false ? '⚠ Key not in Olexweb’s key log' : (p.me ? call.myKeyOk : p.keyOk) ? '✓ Key matches Olexweb’s key log' : 'Checking…'}{p.keyChanged ? ' · key changed during the call' : ''}</small></span></li>)}
        </ul>
        <div className="mt-col"><button className="mt-btn" onClick={() => setSecurity(false)}>Close</button></div>
      </div>
    </div> : null}
    {reporting && ReportBox ? <ReportBox onSend={sendReport} onClose={() => setReporting(false)} /> : null}
    <div className="mt-toasts" aria-live="polite">{toasts.map((t) => <p key={t.id} className="mt-toast">{t.text}</p>)}</div>
  </div>)
}
