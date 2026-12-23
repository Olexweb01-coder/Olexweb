// Peer-to-peer Meet (stage 1): the call itself, in the browser. Up to 50 people, each device linked straight to every
// other one. Voices first: every link carries sound (silence costs almost nothing, Opus DTX). Pictures only go where
// someone is actually watching them, and only from the few people shown, so a 50-person call doesn't flood anyone.
//
// The meeting point (meet-signal/) only introduces devices and passes short notes; voice and video never go there.
// Everything is sealed on the device (e2ee.worker.js, SFrame) with a meeting key the devices make themselves (keys.js).
//
// Who starts each link: the person who arrived later (their join time `j` from the meeting point is newer), so two
// devices never both start one. Each link has three lanes made at the start (voice, camera, screen) plus a small
// control channel (who's muted, who's watching whose camera, chat, hands, reactions, host requests). Turning a camera or
// screen on or off just fills or empties a lane, with no renegotiation, so it's instant.
//
// Staying connected: the meeting point connection comes back on its own (the call keeps going without it, since voices
// flow device to device). A link that falters restarts its route (ICE restart) within about a second and a half; if a
// link can't recover in 20 s it is rebuilt from scratch. When the phone changes network, every link restarts at once.
import { deviceKey, sealFor, openFrom, keeper, kidFor, epochOf, newMeetingKey } from './keys.js'
import { roles, linked, slotted, nextHop, isCore, place, electBridge, MESH_MAX, FWD_AUDIO, FWD_VIDEO } from './hub.js'

const ICE = [{ urls: 'stun:stun.cloudflare.com:3478' }, { urls: 'stun:stun.l.google.com:19302' }]
// The relay (Cloudflare TURN) is added only when Olexweb hands out a pass. The browser still tries direct routes first and
// uses the relay only for a link that can't go direct; what comes in through the relay is counted and reported.
const MAX_WATCH = { computer: 6, phone: 4 }
const NOTE_KINDS = new Set(['offer', 'answer', 'cands', 'restart', 'rebuild', 'key', 'need-key', 'moved', 'cmd', 'fx'])   // fx: shared files (FileShare.jsx)
// hubs (hub.js): what a hub passes on between people who aren't linked, and what only a sealed note may carry
const RELAYED = new Set(['state', 'chat', 'react', 'cc', 'd', 'bye', 'scmd'])
const AUTH = new Set(['state', 'd', 'br', 'cam', 'drop', 'mute', 'speak', 'stop-share'])
const now = () => Date.now()
export const HOST_HOLD_MS = 10 * 60_000               // the host's place (and their recording) is held this long when they drop
const unb64 = (x) => Uint8Array.from(atob(String(x).replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((String(x).length + 3) % 4)), (c) => c.charCodeAt(0))
export const FREE_CAMERAS = 5                           // audio-first calls: at most 5 cameras (the host and co-hosts count), as on LiveKit

export function p2pSupported() {
  if (typeof window === 'undefined' || !window.RTCPeerConnection || !window.crypto || !crypto.subtle || !window.Worker) return false
  return !!(window.RTCRtpScriptTransform || (window.RTCRtpSender && 'createEncodedStreams' in RTCRtpSender.prototype))
}
export { deviceKey }
// a key's fingerprint, as Olexweb's key log writes it (lib/meet/p2p.js fingerprint)
export async function fpOf(key) { const b = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(String(key)))); let x = ''; for (const c of b) x += String.fromCharCode(c); return btoa(x).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '').slice(0, 22) }

// Opus for speech: in-band error recovery, mono, a bitrate that suits the call size. Silence is sent as quiet sound
// (no DTX) except in big calls: switching sound off and on between words made voices choppy on shaky networks.
// Voices are played with at least this much sound held back (ms). With none held back, any late packet on Wi-Fi or
// mobile data made the voice speed up, stretch or break up; a small cushion keeps it smooth for a tiny delay.
const VOICE_BUFFER_MS = 120
// a new meeting key is used this long after it is handed out (ms), so slow phones have it before anyone seals with it
// (before, a phone that got the key late lost everyone's voice for a moment whenever someone left)
const KEY_SWITCH_MS = 4000
function tuneOpus(sdp, kbps) {
  const m = sdp.match(/a=rtpmap:(\d+) opus\/48000/i)
  if (!m) return sdp
  const pt = m[1], want = `useinbandfec=1;usedtx=${kbps <= 16 ? 1 : 0};stereo=0;sprop-stereo=0;maxaveragebitrate=${kbps * 1000}`
  const re = new RegExp(`a=fmtp:${pt} ([^\\r\\n]*)`)
  if (re.test(sdp)) return sdp.replace(re, (_, p) => `a=fmtp:${pt} ` + [...p.split(';').filter((x) => !/^(useinbandfec|usedtx|stereo|sprop-stereo|maxaveragebitrate)=/.test(x.trim())), want].filter(Boolean).join(';'))
  return sdp.replace(`a=rtpmap:${pt} opus/48000/2`, `a=rtpmap:${pt} opus/48000/2\r\na=fmtp:${pt} ${want}`)
}
// a connection offer with a hub's extra lanes is ~20 KB, over the meeting point's 16 KB note limit: big ones go squeezed
// (deflate, ~2 KB). Small ones go as they are, as before.
const b64 = (u8) => { let x = ''; for (let i = 0; i < u8.length; i += 8192) x += String.fromCharCode(...u8.subarray(i, i + 8192)); return btoa(x) }
async function packSdp(sdp) {
  if (sdp.length < 9000 || typeof CompressionStream === 'undefined') return { sdp }
  return { z: b64(new Uint8Array(await new Response(new Blob([sdp]).stream().pipeThrough(new CompressionStream('deflate-raw'))).arrayBuffer())) }
}
async function unpackSdp(d) {
  if (typeof d.sdp === 'string') return d.sdp
  if (typeof d.z !== 'string' || d.z.length > 16_000) return null
  const bytes = Uint8Array.from(atob(d.z), (c) => c.charCodeAt(0))
  const text = await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'))).text()
  return text.length < 200_000 ? text : null
}
const vp8First = (kind) => {
  try { const c = RTCRtpReceiver.getCapabilities(kind).codecs; return kind === 'video' ? [...c.filter((x) => /vp8/i.test(x.mimeType)), ...c.filter((x) => !/vp8/i.test(x.mimeType))] : null } catch { return null }
}

// Shared screens go as VP9 where both ends have it: scrolling text and page changes take a fraction of the data VP8
// needs, so they arrive in about 0.2 s instead of 1 to 4 s. Cameras stay VP8 (lighter for phones). (AV1 can't be used:
// browsers can't pack it once it's sealed.)
const isVp9 = (x) => /vp9/i.test(x.mimeType) && !/profile-id=[1-9]/.test(x.sdpFmtpLine || '')
const vp9First = (list) => list && [...list.filter(isVp9), ...list.filter((x) => !isVp9(x))]
// how much a shared screen may use on each link, by how many links it goes out on: a still screen costs almost nothing,
// and on a weak line the browser sends less by itself (voices keep their place)
const screenRate = (n) => n <= 2 ? [2_500_000, 30] : n <= 4 ? [1_500_000, 20] : n <= 8 ? [1_000_000, 15] : [600_000, 10]
const SCREEN = { width: { max: 1920 }, height: { max: 1080 }, frameRate: { ideal: 30, max: 30 } }   // bigger screens are made to fit: full HD stays readable when zoomed

export class P2PCall {
  // info: the join answer (signal, room, ticket, identity, seat, host, speaker…); dev: this device's key pair
  // effects (optional): { voice(track, clean), blur(track) } from ../effects (voice leveller, noise cancellation, blur);
  // fx: { noise, blur } as this person last chose
  // quiet: a big event's bridge room (bridge.js): no check-ins, never moves the meeting; lanes: always the extra lanes
  constructor({ info, dev, name, code, onUpdate, onEvent, phone = false, effects = null, fx = {}, quiet = false, lanes = false }) {
    Object.assign(this, { info, dev, name, code, onUpdate, onEvent, phone, effects, quiet, lanes })
    this.fx = { noise: fx.noise !== false, blur: !!fx.blur }
    this.chain = { mic: null, cam: null }                // processed tracks (voice chain, blur), when running
    this.me = info.identity
    this.people = new Map()                // id → person (card, link, state)
    this.local = { mic: null, cam: null, screen: null }
    this.state = { mic: false, cam: false, screen: false, hand: 0, speak: !!info.speaker, rec: '', notes: false, cc: false, ask: false }
    this.co = new Set(Array.isArray(info.cohosts) ? info.cohosts.slice(0, 5) : [])   // co-hosts (the host says who)
    this.camSet = new Set(); this.videoOn = info.video !== false; this.banned = new Set(); this.dataFns = new Set(); this.fxFns = new Set()   // audio first: cameras the host or a co-host allowed
    this.keys = { cur: null, have: new Map(), maxEpoch: 0, rotateTimer: null, seenKeeper: null }
    this.saver = false; this.pinned = null
    this.ws = null; this.wsUp = false; this.tries = 0; this.closed = false; this.endedWhy = null
    this.bytes = { now: 0, closed: 0 }
    this.relay = { ok: !!(info.relay && info.relay.ice), until: (info.relay && info.relay.until) || 0, unsent: 0, total: 0, links: 0, asking: false }
    this.ice = this.relay.ok ? [...ICE, ...info.relay.ice.filter((x) => [].concat(x.urls).some((u) => /^turns?:/.test(u)))] : ICE
    this.timers = []
    this.myJ = 0
    this.speaking = new Map()              // id → last time heard
    this.R = roles([]); this.metas = new Map(); this.fwd = new Map(); this.cmdAt = new Map()   // hubs: roles, people's details, what comes passed on
    // big events (bridge.js): people in other cells ("remote", reached through this cell's bridge), voices and pictures
    // the bridge hands in (ext), what the bridge hands out (onOut), signed host commands already seen
    this.ext = new Map(); this.onOut = null; this.bridgeId = null; this.seenSig = new Set()
  }

  // ---------- start and stop ----------
  async start({ mic = false, cam = false } = {}) {
    this.worker = new Worker(new URL('./e2ee.worker.js', import.meta.url), { type: 'module' })
    this.worker.postMessage({ t: 'me', id: this.me })
    if (mic && this.state.speak) await this.setMic(true).catch((e) => this.emit('error', e))
    if (cam && this.state.speak) await this.setCam(true).catch((e) => this.emit('error', e))
    this.startedAt = now()
    if (this.info.event && !this.quiet) import('./bridge.js').then((b) => { if (!this.closed) this.bridge = new b.Bridge(this) }).catch(() => {})   // big events: cells and bridges
    this.connectSignal()
    this.every(250, () => this.levels())
    this.every(1000, () => this.watchLinks())
    this.every(30_000, () => this.checkIn())
    this.every(120_000, () => this.checkKeys())
    this.every(4000, () => this.measure())
    this.onOnline = () => this.restartAll('network')
    window.addEventListener('online', this.onOnline)
    try { navigator.connection && navigator.connection.addEventListener('change', this.onOnline) } catch {}
  }
  every(ms, fn) { this.timers.push(setInterval(fn, ms)) }
  emit(type, data) { try { this.onEvent && this.onEvent(type, data) } catch {} }
  changed() { if (this.closed) return; if (!this.pend) { this.pend = true; requestAnimationFrame(() => { this.pend = false; this.onUpdate && this.onUpdate() }) } }

  async leave(why = 'left') {
    if (this.closed) return
    this.closed = true; this.endedWhy = why
    if (this.bridge) try { this.bridge.stop() } catch {}
    this.ctlAll({ t: 'bye' })                                        // straight to everyone, so they let go at once
    try { if (this.ws && this.ws.readyState === 1) this.ws.send(JSON.stringify({ t: 'bye' })) } catch {}
    this.checkIn(true)
    for (const t of this.timers) clearInterval(t)
    const links = [...this.people.values()]
    setTimeout(() => { for (const p of links) this.dropLink(p) }, 300)   // a moment for the goodbyes to go out
    for (const k of ['mic', 'cam', 'screen']) if (this.local[k]) this.local[k].stop()
    this.stopChain('mic'); this.stopChain('cam')
    if (this.analyser) try { this.analyser.ctx.close() } catch {}
    try { this.ws && this.ws.close(1000, 'Bye') } catch {}          // 1000 = left on purpose (others let go at once)
    window.removeEventListener('online', this.onOnline)
    try { navigator.connection && navigator.connection.removeEventListener('change', this.onOnline) } catch {}
    setTimeout(() => { try { this.worker.terminate() } catch {} }, 500)
    this.emit('closed', why)
  }

  // ---------- the meeting point ----------
  connectSignal() {
    if (this.closed) return
    const ws = this.ws = new WebSocket(`${this.info.signal}/room/${this.info.room}?t=${encodeURIComponent(this.info.ticket)}`)
    let opened = false, ping = null
    ws.onopen = () => { opened = true; this.tries = 0; this.sendMeta(ws); ping = setInterval(() => { try { ws.send('ping') } catch {} }, 25_000) }
    ws.onmessage = (e) => { if (e.data === 'pong') { this.pongAt = Date.now(); return } let m; try { m = JSON.parse(e.data) } catch { return } this.signal(m) }
    ws.onclose = (e) => {
      clearInterval(ping); if (this.ws === ws) this.wsUp = false
      this.changed()
      if (this.closed || this.ws !== ws) return
      if (e.code === 4001) return this.leave('elsewhere')          // joined again on another tab or device
      if (e.code === 4003) return this.leave('removed')
      if (e.code === 4004) return this.leave('ended')
      if (e.code === 4009) return this.leave('full')
      this.tries++
      if (!opened && this.tries >= 4) this.askOlexweb()               // refused several times: ended, removed or full?
      setTimeout(() => this.connectSignal(), Math.min(8000, 300 * 2 ** Math.min(this.tries, 5)))
    }
  }
  async askOlexweb() {
    const r = await fetch('/api/meet?code=' + encodeURIComponent(this.code), { cache: 'no-store' }).then((x) => x.json()).catch(() => null)
    if (r && r.state === 'ended') this.leave('ended')
  }
  note(to, d) { if (this.ws && this.ws.readyState === 1) this.ws.send(JSON.stringify({ t: 'to', to, d })) }
  // my small public details: can this device carry phones (a computer, not on Data saver)?
  get cls() { return this.phone || this.saver ? 's' : 'h' }
  sendMeta(ws = this.ws) { try { if (ws && ws.readyState === 1) ws.send(JSON.stringify({ t: 'meta', d: { c: this.cls } })) } catch {} }

  signal(m) {
    if (m.t === 'hello') {
      this.wsUp = true; this.myJ = m.j || this.myJ || m.now
      const seen = new Set(m.peers.map((p) => p.i))
      for (const c of m.peers) if (c.i !== this.me) this.arrive(c, true)
      for (const p of [...this.people.values()]) if (!seen.has(p.id)) this.missing(p)     // not at the meeting point (yet)
      this.reroute(); this.keysChanged(); this.changed()
    } else if (m.t === 'roster') {
      for (const c of m.add) if (c.i !== this.me) this.arrive(c, false)
      const gone = new Set(m.gone || [])                               // left on purpose or removed by the host: let go at once
      for (const id of m.del) if (id !== this.me && this.people.has(id)) { if (gone.has(id)) this.depart(id, 'gone'); else this.missing(this.people.get(id)) }
      this.reroute(); this.keysChanged(); this.changed()
    } else if (m.t === 'meta' && typeof m.i === 'string' && m.i !== this.me) {
      const d = m.d && typeof m.d === 'object' ? m.d : null
      this.metas.set(m.i, d); const p = this.people.get(m.i); if (p) p.card = { ...p.card, m: d }
      this.reroute(); this.changed()
    } else if (m.t === 'from' && m.d && NOTE_KINDS.has(m.d.kind)) {
      this.onNote(m.f, m.d)
    } else if (m.t === 'err') {
      if (m.c === 'removed') this.leave('removed')
    } else if (m.t === 'ended') this.leave('ended')
  }

  // someone is here. On hello (they were here first) this device starts the link; on a roster add they start it.
  arrive(card, iStart) {
    if (this.banned.has(card.i)) return                  // removed by the host or a co-host: this device won't link with them again
    let p = this.people.get(card.i)
    if (card.m) this.metas.set(card.i, card.m); else if (this.metas.has(card.i)) card = { ...card, m: this.metas.get(card.i) }   // a re-join's card comes before their details
    if (!p) { p = { id: card.i, card, link: null, st: {}, stream: new MediaStream(), audio: null, wantsMyCam: false, wantsMyScreen: true, iWatch: false, since: now(), need: true, fwdWant: [] }; this.people.set(card.i, p) }
    else { if (p.card.k && card.k && p.card.k !== card.k) { p.keyChanged = true; p.keyOk = null; this.emit('key-changed', card.n || 'Someone') } p.card = { ...card, j: Math.min(card.j, p.card.j || card.j) }; p.away = 0 }   // back: keep their first join time (the key keeper doesn't change)
    p.iStart = iStart
    if (card.h && this.hostAway) { this.hostAway = null; this.emit('host-back', card.n || 'The host') }
    this.checkKeysSoon()
    const held = this.early && this.early.get(card.i)
    if (held) { this.early.delete(card.i); for (const x of held) if (now() - x.at < 10_000) this.onNote(card.i, x.d) }
  }
  // someone dropped off the meeting point. If our link to them is still working, they're most likely still in the call
  // (only their line to the meeting point blinked, or the meeting point restarted): keep them for up to 30 s. A person
  // who really leaves says goodbye on the link itself, so they go at once.
  missing(p) {
    const L = p.link, up = L && L.pc.connectionState === 'connected' && L.dc && L.dc.readyState === 'open'   // their control line closing = their page closed
    if (up || (!p.need && !L)) { if (!p.away) p.away = now() } else this.depart(p.id)   // someone reached through a hub: their goodbye comes through it
  }
  // why: 'gone' = left on purpose (or removed). The host dropping any other way (network, phone, app closed) leaves a
  // held place: everyone sees "the host is reconnecting" for up to 10 minutes; their return (the same identity, see
  // lib/site/meet.js joinMeeting `again`) clears it. this.hostAway = { name, at } or null.
  depart(id, why = 'drop') {
    const p = this.people.get(id); if (!p) return
    if (p.card && p.card.h && !p.remote) this.hostAway = why === 'gone' ? null : { name: p.card.n || 'The host', at: now() }
    this.dropLink(p); this.people.delete(id); this.speaking.delete(id); this.fwd.delete(id)
    if (this.pinned === id) this.pinned = null
    if (this.state.screen) for (const x of this.people.values()) this.tuneVideo(x)   // fewer watching: each may get more
    this.emit('left', p); this.keysChanged(); this.changed()
  }

  // ---------- hubs (9 to 50 people; hub.js) ----------
  // who links with whom, worked out again whenever someone comes, goes or changes device details
  reroute() {
    if (this.closed) return
    const was = this.R
    this.R = roles(this.view(), this.hubLimits)
    if (was.on !== this.R.on) this.emit('debug', 'hubs ' + (this.R.on ? 'on' : 'off'))
    const t = now()
    this.bridgeId = this.info.event ? electBridge(this.view()) : null
    for (const p of this.people.values()) {
      p.need = !p.remote && linked(this.R, this.me, p.id)
      const L = p.link
      if (p.need) {
        if (L) L.unneeded = 0
        if (p.iStart && (!L || L.dead)) this.makeLink(p, true)
        else if (L && L.offerer && !L.slots && (slotted(this.R, this.me, p.id) || (this.info.event && (this.bridgeId === this.me || this.bridgeId === p.id)))) this.addSlots(p)
      } else {
        if (L && !L.unneeded) L.unneeded = t                         // let go once the new route is working (watchLinks)
        if (this.boss && !p.authSent && !p.remote) { p.authSent = true; this.sendState(p) }   // my host marks reach them as a sealed note
      }
    }
    this.pickWatch(true); this.forward(); this.mapFwd()
  }
  // the next device towards someone this device isn't linked to (the hub, or the computers on the way in a tree)
  hop(id) {
    const p = this.people.get(id)
    if (p && p.remote) return this.amBridge ? null : this.people.get(this.bridgeId) && this.bridgeId !== id ? (this.linkUp(this.people.get(this.bridgeId)) ? this.people.get(this.bridgeId) : this.hop(this.bridgeId)) : null   // someone in another cell: towards the bridge
    const h = nextHop(this.R, this.me, id); return h && h !== id ? this.people.get(h) || null : null
  }
  get amBridge() { return !!this.bridgeId && this.bridgeId === this.me }
  // which of my links someone's voice and messages come to me through (themselves, when we're linked)
  cameFrom(O) { if (this.linkUp(O)) return O.id; if (O.remote && this.ext.has(O.id)) return 'x'; const f = this.fwd.get(O.id); if (f && f.via) return f.via; const h = this.hop(O.id); return h ? h.id : null }
  // do I pass what comes from X on to my link T? Never back where it came from; and between the computers at the top
  // (linked to each other anyway) only what came up from below me
  passTo(T, X) { if (!X || X === T) return false; if (X === 'x') return true; if (isCore(this.R, this.me) && isCore(this.R, T)) return this.R.parent.get(X) === this.me; return true }
  linkUp(p) { const L = p && p.link; return !!(L && !L.dead && L.dc && L.dc.readyState === 'open') }
  // the extra lanes for passed-on voices and pictures, added to a working link (only whoever started it offers)
  addSlots(p) {
    const L = p.link; if (!L || !L.offerer || L.slots || L.dead) return
    L.slots = true
    for (let k = 0; k < FWD_AUDIO + FWD_VIDEO; k++) { const kind = k < FWD_AUDIO ? 'audio' : 'video'; L.tx.push(this.prepTx(L.pc.addTransceiver(kind, { direction: 'sendrecv' }), kind, p.id)) }
    this.offer(p); this.forward()
  }
  // what goes into the extra lanes of each of my links, when this device is a hub
  forward() {
    if (this.closed) return
    const hub = this.R.on || this.lanes || this.ext.size > 0
    const t = now()
    for (const T of this.people.values()) {
      const L = T.link; if (!L || L.dead || !L.tx || L.tx.length < 3 + FWD_AUDIO + FWD_VIDEO) continue
      let voices = [], pics = []
      if (hub) {
        const from = [...this.people.values()].filter((O) => O.id !== T.id && this.passTo(T.id, this.cameFrom(O)))
        voices = from.filter((O) => O.st.mic && this.srcAudio(O)).sort((a, b) => (this.speaking.get(b.id) || 0) - (this.speaking.get(a.id) || 0) || (a.card.j || 0) - (b.card.j || 0)).map((O) => O.id)
        const ok = new Set(from.map((O) => O.id))
        pics = (T.fwdWant || []).filter((x) => ok.has(x.split(':')[0]) && this.srcVideo(x)).sort((a, b) => (b.endsWith(':s') ? 1 : 0) - (a.endsWith(':s') ? 1 : 0))
      }
      const old = L.fmap || { a: [], v: [] }
      const a = place(old.a, voices, FWD_AUDIO), v = place(old.v, pics, FWD_VIDEO)
      for (let k = 0; k < FWD_AUDIO; k++) { const tr = a[k] ? this.srcAudio(this.people.get(a[k])) : null; const tx = L.tx[3 + k]; if (tx.sender.track !== tr) tx.sender.replaceTrack(tr).catch(() => {}) }
      for (let k = 0; k < FWD_VIDEO; k++) {
        const tr = v[k] ? this.srcVideo(v[k]) : null, tx = L.tx[3 + FWD_AUDIO + k]
        if (tx.sender.track !== tr) { tx.sender.replaceTrack(tr).catch(() => {}); this.tuneFwd(tx, !!v[k] && v[k].endsWith(':s')) }
      }
      if (String(a) !== String(old.a) || String(v) !== String(old.v) || !L.fsent || t - L.fsent > 10_000) { L.fmap = { a, v }; L.fsent = t; this.ctl(T, { t: 'slots', a, v }) }
    }
  }
  // a lane that passes on a shared screen: sharp, quick, and VP9 where this browser can choose it lane by lane
  tuneFwd(tx, screen) {
    const go = (codec) => {
      const q = tx.sender.getParameters(), e = q.encodings && q.encodings[0]; if (!e) return Promise.resolve()
      e.maxBitrate = screen ? 1_000_000 : 220_000; e.maxFramerate = screen ? 15 : 20
      if (codec) e.codec = codec; else delete e.codec
      return tx.sender.setParameters(q)
    }
    try { const t = tx.sender.track; if (screen && t && t.contentHint !== 'detail') t.contentHint = 'detail' } catch {}
    try { const c = screen && (tx.sender.getParameters().codecs || []).find(isVp9); go(c).catch(() => { try { go(null).catch(() => {}) } catch {} }) } catch {}
  }
  // a voice or picture this device has (straight from the person, or passed on to it)
  srcAudio(O) { if (!O) return null; const e = O.remote && this.ext.get(O.id); if (e) return e.mic && e.mic.readyState === 'live' ? e.mic : null; if (this.linkUp(O) && O.link.tx && O.link.tx[0]) { const tr = O.link.tx[0].receiver.track; return tr && tr.readyState === 'live' ? tr : null } const f = this.fwd.get(O.id); return f && f.mic || null }
  srcVideo(item) {
    const [id, s] = item.split(':'), O = this.people.get(id); if (!O) return null
    const e = O.remote && this.ext.get(id); if (e) { const tr = s ? e.screen : e.cam; return tr && tr.readyState === 'live' ? tr : null }
    if (this.linkUp(O)) { const tr = s ? O.screen : O.cam; return tr && tr.readyState === 'live' ? tr : null }
    const f = this.fwd.get(id); return (f && (s ? f.screen : f.cam)) || null
  }
  // what comes passed on to this device, by person (from the lane maps the hubs send)
  mapFwd() {
    const m = new Map()
    for (const X of this.people.values()) {
      const L = X.link; if (!L || L.dead || !L.rmap || !L.tx) continue
      L.rmap.a.forEach((id, k) => { const tx = L.tx[3 + k]; if (!id || !tx) return; const e = m.get(id) || {}; e.mic = tx.receiver.track; e.recv = tx.receiver; e.via = X.id; m.set(id, e) })
      L.rmap.v.forEach((it, k) => { const tx = L.tx[3 + FWD_AUDIO + k]; if (!it || !tx) return; const [id, s] = it.split(':'); const e = m.get(id) || {}; e[s ? 'screen' : 'cam'] = tx.receiver.track; e.via = e.via || X.id; m.set(id, e) })
    }
    this.fwd = m
    for (const p of this.people.values()) {
      if (p.link && !p.link.dead) continue                            // linked: their own lanes
      const f = (p.remote && this.ext.get(p.id)) || m.get(p.id) || {}
      p.mic = f.mic || null; p.cam = f.cam || null; p.screen = f.screen || null
    }
    // a voice heard straight from the person is never played a second time through a hub
    for (const X of this.people.values()) { const L = X.link; if (!L || !L.slotAudio) continue; L.slotAudio.forEach((el, k) => { const id = L.rmap && L.rmap.a[k - 3]; if (el) el.muted = !id || this.linkUp(this.people.get(id)) }) }
    this.changed()
  }
  // the cameras and screens this device wants from someone it isn't linked to go to whoever passes them on
  askForward(keep) {
    const per = new Map()
    const add = (fw, x) => { if (!fw) return; const l = per.get(fw) || []; if (!l.includes(x)) l.push(x); per.set(fw, l) }
    const need = new Set(this.extNeed || [])
    for (const T of this.people.values()) for (const x of T.fwdWant || []) need.add(x)       // a hub also asks for what its links asked for
    for (const p of this.people.values()) {
      if (this.linkUp(p)) continue
      const h = this.hop(p.id), fw = h && h.id
      if (p.st.cam && (keep.has(p.id) || need.has(p.id))) add(fw, p.id)
      if (p.st.screen && (!this.saver || need.has(p.id + ':s'))) add(fw, p.id + ':s')
    }
    for (const X of this.people.values()) {
      if (!this.linkUp(X)) continue
      const w = (per.get(X.id) || []).slice(0, 12)
      if (String(w) !== String(X.wantSent || '')) { X.wantSent = w; this.ctl(X, { t: 'want-fwd', w }) }
    }
  }
  // a host's (or co-host's) word to someone this device isn't linked to: a sealed note, so a hub can't make one up
  async sealCmd(p, o) {
    if (!p.card.k) return
    try { this.note(p.id, { kind: 'cmd', sealed: await sealFor(this.dev, p.card.k, { room: this.info.room, from: this.me, to: p.id }, { cmd: o, at: now() }) }) } catch {}
  }
  async gotCmd(from, d) {
    const p = this.people.get(from); if (!p || !p.card.k) return
    const got = await openFrom(this.dev, p.card.k, { room: this.info.room, from, to: this.me }, d.sealed)
    if (!got || !got.cmd || typeof got.cmd !== 'object' || !(got.at > (this.cmdAt.get(from) || 0))) return   // never the same one twice
    this.cmdAt.set(from, got.at)
    this.onCtl(p, JSON.stringify(got.cmd), { sealed: true })
  }

  // ---------- links between two devices ----------
  makeLink(p, offerer, s = Math.random().toString(36).slice(2, 10)) {
    if (p.link) this.dropLink(p)
    p.sentWant = undefined; p.iWatchScreen = undefined; p.wantSent = undefined     // a new link: say again what I watch
    const pc = new RTCPeerConnection({ iceServers: this.ice, bundlePolicy: 'max-bundle', ...(window.RTCRtpScriptTransform ? {} : { encodedInsertableStreams: true }) })
    const L = p.link = { pc, s, offerer, cands: [], out: [], outTimer: null, badSince: 0, made: now(), restarts: 0, dead: false, tx: null, dc: null, dcq: [] }
    pc.onicecandidate = (e) => { if (e.candidate) { L.out.push(e.candidate.toJSON()); if (!L.outTimer) L.outTimer = setTimeout(() => { L.outTimer = null; if (L.out.length && !L.dead) this.note(p.id, { kind: 'cands', s: L.s, c: L.out.splice(0) }) }, 80) } }
    pc.onconnectionstatechange = () => this.changed()
    pc.ontrack = (e) => this.gotTrack(p, e)
    const dc = pc.createDataChannel('ctl', { negotiated: true, id: 0 })
    L.dc = dc
    dc.onopen = () => { this.sendState(p); this.replay(p); this.pickWatch(true); this.forward(); for (const x of L.dcq.splice(0)) this.ctl(p, x); this.changed(); this.emit('peer-ready', { identity: p.id }) }
    dc.onmessage = (e) => this.onCtl(p, e.data)
    dc.onclose = () => { if (p.link === L && p.away) this.depart(p.id) }
    if (offerer) {
      L.slots = this.lanes || slotted(this.R, this.me, p.id) || (!!this.info.event && (this.bridgeId === this.me || this.bridgeId === p.id))   // a link with a hub (or a big event's bridge): extra lanes for what it passes on
      const kinds = ['audio', 'video', 'video', ...(L.slots ? [...Array(FWD_AUDIO).fill('audio'), ...Array(FWD_VIDEO).fill('video')] : [])]
      L.tx = kinds.map((kind, i) => this.prepTx(pc.addTransceiver(kind, { direction: 'sendrecv' }), kind, p.id, i === 2))
      this.fillLanes(p)
      this.offer(p)
    }
    this.changed()
    return L
  }
  prepTx(tx, kind, peer, screen = false) {
    const codecs = screen ? vp9First(vp8First(kind)) : vp8First(kind)
    if (codecs && tx.setCodecPreferences) try { tx.setCodecPreferences(codecs) } catch {}
    this.secure(tx.sender, 'send', kind)
    this.secure(tx.receiver, 'recv', kind, peer)                       // before anything can arrive
    return tx
  }
  // every lane goes through the encryption worker
  secure(rtp, side, kind, peer) {
    if (rtp._sealed) return; rtp._sealed = true
    if (window.RTCRtpScriptTransform) { rtp.transform = new RTCRtpScriptTransform(this.worker, { side, kind, peer }); return }
    const { readable, writable } = rtp.createEncodedStreams()
    this.worker.postMessage({ t: 'stream', readable, writable, side, kind, peer }, [readable, writable])
  }
  async offer(p, restart = false) {
    const L = p.link; if (!L || L.dead) return
    try {
      const o = await L.pc.createOffer(restart ? { iceRestart: true } : {})
      o.sdp = tuneOpus(o.sdp, this.voiceKbps())
      await L.pc.setLocalDescription(o)
      this.note(p.id, { kind: 'offer', s: L.s, ...(await packSdp(L.pc.localDescription.sdp)) })
    } catch (e) { this.emit('debug', 'offer ' + e) }
  }
  async onNote(from, d) {
    if (d.kind === 'key') return this.gotKey(from, d)
    if (d.kind === 'need-key') return this.giveKey(from, true)
    if (d.kind === 'moved') return this.checkIn()                     // someone says the call moved to LiveKit: Olexweb confirms it
    if (d.kind === 'fx') { if (!this.banned.has(from)) for (const f of this.fxFns) try { f(from, d) } catch {} return }   // a shared file's own link (FileShare.jsx)
    let p = this.people.get(from)
    if (!p) {                                                          // their note beat the news that they arrived (lists are grouped every 250 ms): hold it
      const q = this.early || (this.early = new Map()), list = q.get(from) || []
      if (list.length < 40) list.push({ d, at: now() }); q.set(from, list); return
    }
    if (d.kind === 'cmd') return this.gotCmd(from, d)
    if (d.kind === 'offer') {
      if (!p.link || p.link.s !== d.s || p.link.dead) this.makeLink(p, false, d.s)   // a new link from them (or after they rebuilt it)
      const L = p.link
      if (L.offerer) return                                            // never happens: only the later person offers
      try {
        await L.pc.setRemoteDescription({ type: 'offer', sdp: await unpackSdp(d) })
        const all = L.pc.getTransceivers(), had = L.tx ? L.tx.length : 0
        if (all.length > had) {                                        // the first offer, or extra lanes added for a hub
          L.tx = (L.tx || []).concat(all.slice(had).map((tx, k) => { const i = had + k; tx.direction = 'sendrecv'; return this.prepTx(tx, i === 0 || (i >= 3 && i < 3 + FWD_AUDIO) ? 'audio' : 'video', p.id, i === 2) }))
          L.slots = L.tx.length >= 3 + FWD_AUDIO + FWD_VIDEO
          if (!had) this.fillLanes(p); else this.forward()
        }
        for (const c of L.cands.splice(0)) await L.pc.addIceCandidate(c).catch(() => {})
        const a = await L.pc.createAnswer(); a.sdp = tuneOpus(a.sdp, this.voiceKbps())
        await L.pc.setLocalDescription(a)
        this.note(p.id, { kind: 'answer', s: L.s, ...(await packSdp(L.pc.localDescription.sdp)) })
      } catch (e) { this.emit('debug', 'answer ' + e) }
    } else if (d.kind === 'answer') {
      const L = p.link; if (!L || L.s !== d.s || !L.offerer || L.pc.signalingState !== 'have-local-offer') return
      try { await L.pc.setRemoteDescription({ type: 'answer', sdp: await unpackSdp(d) }); for (const c of L.cands.splice(0)) await L.pc.addIceCandidate(c).catch(() => {}) } catch (e) { this.emit('debug', 'set answer ' + e) }
    } else if (d.kind === 'cands') {
      const L = p.link; if (!L || L.s !== d.s) return
      for (const c of d.c || []) { if (L.pc.remoteDescription) await L.pc.addIceCandidate(c).catch(() => {}); else L.cands.push(c) }
    } else if (d.kind === 'restart') {
      const L = p.link; if (L && L.offerer && L.s === d.s) this.restart(p)
    } else if (d.kind === 'rebuild') {                                 // they must stop using the relay: a fresh link, direct only
      const L = p.link; if (L && L.offerer && L.s === d.s) this.makeLink(p, true)
    }
  }
  restart(p) {
    const L = p.link; if (!L || L.dead) return
    if (!L.offerer) { this.note(p.id, { kind: 'restart', s: L.s }); return }   // the other side starts restarts
    if (L.pc.signalingState !== 'stable') return
    L.restarts++; this.offer(p, true)
  }
  restartAll() { for (const p of this.people.values()) if (p.link) { p.link.badSince = p.link.badSince || now(); this.restart(p) } }
  dropLink(p) {
    const L = p.link; if (!L) return
    L.dead = true; clearTimeout(L.outTimer); this.bytes.closed = (this.bytes.closed || 0) + (L.bytes || 0)
    try { L.dc && L.dc.close() } catch {}
    try { L.pc.close() } catch {}
    p.link = null
    for (const t of p.stream.getTracks()) p.stream.removeTrack(t)
    p.cam = null; p.screen = null
    if (L.slotAudio) for (const a of L.slotAudio) if (a) try { a.srcObject = null } catch {}
    if (!this.closed) this.mapFwd()
  }
  // every second: links that falter get a route restart quickly; ones that can't recover are rebuilt by whoever started them
  watchLinks() {
    const t = now()
    if (this.hostAway && t - this.hostAway.at > HOST_HOLD_MS) { this.hostAway = null; this.emit('host-gone') }
    const vc = this.chain.mic   // hidden on a phone and the voice chain paused: send the plain microphone (see background)
    if (this.hidden && !this.bg && vc && t - (this.hiddenAt || 0) > 2500 && !(vc.alive && vc.alive())) { this.bg = true; this.fillAll() }
    for (const p of [...this.people.values()]) {
      const L = p.link
      if (p.remote) { if (t - (p.seen || 0) > 120_000 && !p.st.mic) this.dropRemote(p.id); continue }
      if (p.away && (t - p.away > 30_000 || (L && L.badSince && t - L.badSince > 4000) || (!L && p.need))) { this.depart(p.id); continue }
      if (!L) continue
      if (!p.need) { if (L.unneeded && t - L.unneeded > 4000) { this.dropLink(p); this.pickWatch(true) } continue }   // reached through a hub now
      const st = L.pc.connectionState, ice = L.pc.iceConnectionState
      const ok = st === 'connected' || ice === 'connected' || ice === 'completed'
      if (p.card.h && !p.remote) {                                     // the host's line went quiet (their phone lost signal): say so, keep trying
        if (ok && this.hostAway && this.hostAway.soft) { this.hostAway = null; this.emit('host-back', p.card.n || 'The host') }
        else if (!ok && L.everUp && L.badSince && t - L.badSince > 8000 && t - L.badSince < HOST_HOLD_MS && !this.hostAway) this.hostAway = { name: p.card.n || 'The host', at: L.badSince, soft: true }
      }
      if (ok) { L.badSince = 0; continue }
      if (t - L.made < 12_000 && !L.everUp) continue                  // still setting up
      if (!L.badSince) L.badSince = t
      const bad = t - L.badSince
      if (bad > 1500 && (bad - 1500) % 4000 < 1000) this.restart(p)   // at 1.5 s, then every 4 s
      if (L.offerer && bad > 20_000) this.makeLink(p, true)           // rebuild from scratch
    }
    for (const p of this.people.values()) if (p.link && (p.link.pc.connectionState === 'connected')) { p.link.everUp = true; p.everUp = true }
    if (this.R.on) this.forward()
    this.checkStuck(t)
    this.changed()
  }
  // Someone this device can't reach at all (e.g. a network that blocks direct links, and no relay): while both are in
  // the call and the meeting point is working, never linked within 25 s, or a link down for 45 s. Then the whole call
  // moves to LiveKit (Olexweb decides; one meeting can't be split) and everyone follows.
  checkStuck(t) {
    if (this.quiet) return
    if (this.R.stuck && this.wsUp && !this.moving && !this.closed && t - (this.startedAt || t) > 3000) return this.moveCall()   // a big call nobody here can carry (all phones): LiveKit
    if (this.moving || this.closed || !this.wsUp || (typeof navigator !== 'undefined' && navigator.onLine === false)) { this.stuckOk = t; return }
    const okSince = this.stuckOk || this.startedAt || t
    if (t - okSince < 10_000) return                                   // our own connection only just came back: give it a moment
    const bad = [...this.people.values()].find((p) => {
      if (p.away || !p.need) return false                              // someone reached through a hub: the hub's link is the one that counts
      const L = p.link, up = L && (L.pc.connectionState === 'connected' || L.pc.iceConnectionState === 'connected' || L.pc.iceConnectionState === 'completed')
      if (up) return false
      if (!p.everUp) return t - Math.max(p.since || t, okSince) > 25_000
      return L && L.badSince && t - Math.max(L.badSince, okSince) > 45_000
    })
    if (bad) this.moveCall()
  }
  async moveCall() {
    if (this.moving || this.closed) return
    this.moving = true
    this.emit('moving')
    try {
      const r = await fetch('/api/meet/p2p', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code: this.code, as: this.me, seat: this.info.seat, move: true }) })
      const j = await r.json().catch(() => null)
      if (j && j.ended) return this.leave('ended')
      if (j && j.moved) return this.movedOut(true)
    } catch {}
    setTimeout(() => { this.moving = false; this.stuckOk = now() }, 15_000)   // LiveKit couldn't take it: try again a little later
  }
  // the call is now on LiveKit: tell everyone through the meeting point (they each confirm with Olexweb), then go
  movedOut(tell) {
    if (this.closed) return
    if (tell) for (const id of this.people.keys()) this.note(id, { kind: 'moved' })
    setTimeout(() => this.leave('moved'), tell ? 150 : 0)
  }

  // ---------- lanes: voice, camera, screen ----------
  fillLanes(p) {
    const L = p.link; if (!L || !L.tx) return
    const [a, c, s] = L.tx
    a.sender.replaceTrack(this.music ? this.music.track : this.state.mic ? this.out('mic') : null).catch(() => {})   // music (Music.jsx): my voice and the music, mixed
    c.sender.replaceTrack(this.state.cam && p.wantsMyCam && !this.saver ? this.out('cam') : null).catch(() => {})
    s.sender.replaceTrack(this.state.screen && p.wantsMyScreen ? this.local.screen : null).catch(() => {})
    this.tuneVideo(p)
  }
  fillAll() { if (this.music) this.music.mic(this.state.mic ? this.out('mic') : null); for (const p of this.people.values()) this.fillLanes(p) }
  // background music (host, Pro): mix = { track, mic(t) } from Music.jsx; null puts the plain voice back
  setMusic(mix) { this.music = mix || null; this.fillAll(); this.sendStateAll(); this.changed() }   // others treat the music as my sound being on (hubs forward it)
  // how much picture to send: less when more people watch, so the upload stays small on a phone
  tuneVideo(p) {
    const L = p.link; if (!L || !L.tx) return
    const watchers = [...this.people.values()].filter((x) => x.wantsMyCam).length || 1
    const cam = watchers <= 2 ? 350_000 : watchers <= 5 ? 220_000 : 140_000
    const set = (tx, bps, fps, down) => { try { const q = tx.sender.getParameters(); if (!q.encodings || !q.encodings.length) return; q.encodings[0].maxBitrate = bps; q.encodings[0].maxFramerate = fps; q.encodings[0].scaleResolutionDownBy = down; tx.sender.setParameters(q).catch(() => {}) } catch {} }
    set(L.tx[1], cam, watchers <= 5 ? 24 : 15, watchers <= 2 ? 1 : 1.5)
    const [bps, fps] = screenRate([...this.people.values()].filter((x) => x.link && !x.link.dead && x.wantsMyScreen).length)
    set(L.tx[2], bps, fps, L.small ? 1.5 : 1)
  }
  // a very weak line to someone (under 450 kbps, seen twice, ~8 s): my shared screen goes to them a step smaller (1280 wide,
  // still readable), so page changes aren't seconds late. Full size again once the line has clearly had room for ~12 s.
  fitScreen(p, room) {
    const L = p.link; if (!L || !room) return
    const flip = L.small ? room > 800_000 : room < 450_000
    L.fits = flip ? (L.fits || 0) + 1 : 0
    if (L.fits >= (L.small ? 3 : 2)) { L.small = !L.small; L.fits = 0; this.tuneVideo(p) }
  }
  voiceKbps() { return this.people.size + 1 <= 10 ? 28 : this.people.size + 1 <= 25 ? 20 : 16 }
  gotTrack(p, e) {
    const L = p.link; if (!L) return
    const idx = L.pc.getTransceivers().indexOf(e.transceiver)
    const kind = idx === 0 || (idx >= 3 && idx < 3 + FWD_AUDIO) ? 'audio' : 'video'
    this.secure(e.receiver, 'recv', kind, p.id)
    if (idx >= 3) {                                                      // a lane a hub passes voices or pictures on
      if (kind === 'audio') { const a = (L.slotAudio = L.slotAudio || [])[idx] || (L.slotAudio[idx] = new Audio()); a.autoplay = true; a.srcObject = new MediaStream([e.track]); a.play().catch(() => this.emit('audio-blocked')) }
      try { e.receiver.jitterBufferTarget = kind === 'audio' ? VOICE_BUFFER_MS : 0 } catch {}
      this.mapFwd(); return
    }
    if (idx === 0) { p.mic = e.track; if (!p.audio) { p.audio = new Audio(); p.audio.autoplay = true } p.audio.srcObject = new MediaStream([e.track]); p.audio.play().catch(() => this.emit('audio-blocked')) }
    else if (idx === 1) p.cam = e.track
    else if (idx === 2) p.screen = e.track
    try { e.receiver.jitterBufferTarget = idx === 0 ? VOICE_BUFFER_MS : idx === 2 ? 0 : null } catch {}
    this.changed()
  }

  // ---------- my microphone, camera, screen ----------
  async setMic(on) {
    if (on && !this.state.speak) return
    if (on && !this.local.mic) {
      const s = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 } })
      this.local.mic = s.getAudioTracks()[0]; this.listenToMe()
      if (this.effects && this.effects.voice) this.chain.mic = await this.effects.voice(this.local.mic, this.fx.noise).catch(() => null)   // the plain mic if it can't run
    }
    this.state.mic = !!on
    if (!on && this.local.mic) { this.local.mic.stop(); this.local.mic = null; this.stopChain('mic') }
    this.fillAll(); this.sendStateAll(); this.changed()
  }
  async setCam(on) {
    if (on && !this.local.cam) {
      const s = await navigator.mediaDevices.getUserMedia({ video: { width: { ideal: 640 }, height: { ideal: 360 }, frameRate: { ideal: 24, max: 24 }, facingMode: 'user' } })
      this.local.cam = s.getVideoTracks()[0]; try { this.local.cam.contentHint = 'motion' } catch {}
      if (this.fx.blur && this.effects && this.effects.blur) this.chain.cam = await this.effects.blur(this.local.cam).catch((e) => { this.fx.blur = false; this.emit('error', e); return null })
    }
    this.state.cam = !!on
    if (!on && this.local.cam) { this.local.cam.stop(); this.local.cam = null; this.stopChain('cam') }
    this.fillAll(); this.sendStateAll(); this.changed()
  }
  // what goes out: the processed track when an effect runs, else the plain one
  out(kind) { return (!(kind === 'mic' && this.bg) && this.chain[kind] && this.chain[kind].track) || this.local[kind] }
  // the screen went off / came back (keepalive.js). Phones: the voice chain keeps running while hidden (so the voice stays
  // as loud as on screen); only if the phone pauses it (no "still running" sign for ~2.5 s, see watchLinks) does the voice
  // go out as the plain microphone, so it never goes silent. Back: everything is checked and the chain is used again.
  background(on) {
    if (this.closed) return
    this.hidden = !!on
    if (on) { this.hiddenAt = now(); return }
    if (this.bg) { this.bg = false; if (this.chain.mic) this.fillAll() }
    if (this.chain.mic && this.chain.mic.wake) this.chain.mic.wake()
    if (this.analyser && this.analyser.ctx.state !== 'running') this.analyser.ctx.resume().catch(() => {})
    const replay = (a) => { if (a && a.srcObject && a.paused) a.play().catch(() => this.emit('audio-blocked')) }
    for (const p of this.people.values()) { replay(p.audio); const L = p.link; if (L && L.slotAudio) L.slotAudio.forEach(replay) }
    const m = this.local.mic
    if (this.state.mic && (!m || m.readyState === 'ended' || m.muted)) {     // the phone stopped the microphone: start it again
      if (m) { m.stop(); this.local.mic = null; this.stopChain('mic') }
      this.setMic(true).catch(() => { this.state.mic = false; this.sendStateAll(); this.changed(); this.emit('mic-lost') })
    }
    const ws = this.ws                                                        // a link to the meeting point that died quietly while asleep
    if (ws && ws.readyState === 1) { const asked = Date.now(); try { ws.send('ping') } catch {} setTimeout(() => { if (this.ws === ws && ws.readyState === 1 && !(this.pongAt > asked)) try { ws.close(4000, 'Asleep') } catch {} }, 6000) }
  }
  stopChain(kind) { const c = this.chain[kind]; this.chain[kind] = null; if (c) Promise.resolve(c.stop()).catch(() => {}) }
  async setNoise(on) {
    this.fx.noise = !!on
    if (this.chain.mic) await this.chain.mic.setClean(!!on)
    else if (on && this.local.mic && this.effects && this.effects.voice) { this.chain.mic = await this.effects.voice(this.local.mic, true); this.fillAll() }
    this.changed(); return this.fx.noise
  }
  async setBlur(on) {
    if (on && !(this.effects && this.effects.blur)) throw new Error('This browser can’t blur backgrounds.')
    if (on && this.local.cam && !this.chain.cam) this.chain.cam = await this.effects.blur(this.local.cam)
    if (!on) this.stopChain('cam')
    this.fx.blur = !!on; this.fillAll(); this.changed(); return this.fx.blur
  }
  async setScreen(on, track = null) {                                  // track: slides (Slides.jsx) instead of the screen
    if (on && track && this.local.screen && this.local.screen !== track) { this.local.screen.stop(); this.local.screen = null }
    if (on && !this.local.screen) {
      const s = track ? null : await navigator.mediaDevices.getDisplayMedia({ video: SCREEN, audio: false })
      this.local.screen = track || s.getVideoTracks()[0]; try { this.local.screen.contentHint = 'detail' } catch {}
      this.local.screen.onended = () => this.setScreen(false)
    }
    this.state.screen = !!on
    if (!on && this.local.screen) { this.local.screen.stop(); this.local.screen = null }
    this.fillAll(); this.sendStateAll(); this.changed()
  }
  setSaver(on) { const was = this.cls; this.saver = !!on; if (was !== this.cls) { this.sendMeta(); this.reroute() } this.pickWatch(true); this.fillAll(); this.changed() }
  setHand(up) { this.state.hand = up ? now() : 0; this.sendStateAll(); this.changed() }
  pin(id) { this.pinned = this.pinned === id ? null : id; this.pickWatch(true); this.changed() }

  // my own voice level (to light my tile), from the microphone itself
  listenToMe() {
    try {
      if (this.analyser) try { this.analyser.ctx.close() } catch {}
      const ctx = new AudioContext(), src = ctx.createMediaStreamSource(new MediaStream([this.local.mic])), an = ctx.createAnalyser()
      an.fftSize = 512; src.connect(an); this.analyser = { ctx, an, buf: new Uint8Array(an.fftSize) }
    } catch { this.analyser = null }
  }
  // who's talking: the level every device stamps on its sound (readable without the key), checked 4 times a second
  levels() {
    const t = now(); let moved = false
    for (const p of this.people.values()) {
      const L = p.link, e = p.remote && this.ext.get(p.id), f = !L && this.fwd.get(p.id), r = L ? L.tx && L.tx[0] && L.tx[0].receiver : e ? e.recv : f && f.recv
      let lvl = 0
      try { const s = r && r.getSynchronizationSources(); if (s && s[0] && t - s[0].timestamp < 1000) lvl = s[0].audioLevel || 0 } catch {}
      p.level = lvl
      if (lvl > 0.03 && p.st.mic) { if (!this.speaking.has(p.id)) moved = true; this.speaking.set(p.id, t) }
    }
    if (this.analyser && this.state.mic) {
      const { an, buf } = this.analyser; an.getByteTimeDomainData(buf); let peak = 0
      for (const v of buf) peak = Math.max(peak, Math.abs(v - 128))
      this.myLevel = peak / 128
      if (this.myLevel > 0.06) this.speaking.set(this.me, t)
    } else this.myLevel = 0
    if (moved) { this.pickWatch(); if (this.R.on) this.forward() }
    this.emit('levels')
  }
  isSpeaking(id) { const t = this.speaking.get(id); return !!t && now() - t < 900 }

  // whose camera this device watches: the pinned person, then whoever spoke most recently, the host, then the rest;
  // at most 6 on a computer, 4 on a phone, none in Data saver. Each person is told, so they only send where watched.
  pickWatch(force = false) {
    if (force) this.lastPick = 0
    if (now() - (this.lastPick || 0) < 1500) return
    this.lastPick = now()
    const cams = [...this.people.values()].filter((p) => p.st.cam && this.camOkFor(p))
    const rank = (p) => (p.id === this.pinned ? 1e15 : 0) + (this.speaking.get(p.id) || 0) + (p.card.h ? 1e12 : 0) + (p.st.hand ? 1e9 : 0)
    const max = this.saver ? 0 : this.phone ? MAX_WATCH.phone : MAX_WATCH.computer
    const keep = new Set(cams.sort((a, b) => rank(b) - rank(a)).slice(0, max).map((p) => p.id))
    const need = new Set(this.extNeed || []); for (const T of this.people.values()) for (const x of T.fwdWant || []) need.add(x)   // what my phones (or other computers, or the other cells) asked me to pass on
    for (const p of this.people.values()) {
      const want = keep.has(p.id), screen = !this.saver || p.st.screen
      p.iWatch = want
      if (!p.link) continue
      const send = want || need.has(p.id), sendScreen = screen || need.has(p.id + ':s')
      if (send !== p.sentWant || sendScreen !== p.iWatchScreen) { p.sentWant = send; p.iWatchScreen = sendScreen; this.ctl(p, { t: 'want', cam: send, screen: sendScreen }) }
    }
    if (this.R.on || this.info.event) this.askForward(keep)
  }

  // ---------- the control channel ----------
  // to one person: straight over our link; someone this device isn't linked to (hubs): a host's word goes as a sealed
  // note, anything else through the hub that passes things on between us
  ctl(p, o) {
    const L = p.link
    if (!L || (!p.need && !this.linkUp(p))) {
      if (!p.need && o.t !== 'want' && o.t !== 'slots' && o.t !== 'want-fwd') {
        if (p.remote && this.boss && AUTH.has(o.t)) { if (o.t !== 'state') this.signed(o, p.id) }   // another cell: Olexweb signs it (my state goes as 'hs')
        else if (p.remote && this.amBridge && this.onOut) { if (!RELAYED.has(o.t) || o.t === 'd') this.onOut(this.me, o, p.id) }
        else if (this.boss && AUTH.has(o.t)) this.sealCmd(p, o)
        else if (!RELAYED.has(o.t) || o.t === 'd') { const fw = this.hop(p.id); if (fw && fw.link) this.ctl(fw, { t: 'via', f: this.me, to: p.id, m: o }) }
      }
      if (!L || !L.dc) return
    }
    if (L.dc.readyState === 'open') { try { L.dc.send(JSON.stringify(o)) } catch {} } else if (L.dcq.length < 50) L.dcq.push(o)
  }
  // to everyone: over my links (a hub passes it on to the rest); a host's word also as a sealed note to the rest
  ctlAll(o) {
    for (const p of this.people.values()) {
      if (p.link && (p.need || this.linkUp(p))) this.ctl(p, o)
      else if (!p.need && !p.remote && this.boss && AUTH.has(o.t)) this.sealCmd(p, o)
    }
    if (this.info.event && this.cells > 1) {
      if (this.boss && AUTH.has(o.t) && o.t !== 'state') this.signed(o, null)   // the other cells: one signed copy for all
      if (this.amBridge && this.onOut && RELAYED.has(o.t)) this.onOut(this.me, o)
    }
  }
  // ---------- big events: other cells (bridge.js) ----------
  get cells() { return Math.max((this.info.event && this.info.event.cells) || 1, this.cellsSeen || 1) }
  towardsBridge() { const b = this.people.get(this.bridgeId); if (!b) return null; return this.linkUp(b) ? b.id : (this.hop(b.id) || {}).id || null }
  // someone in another cell: a card of their own (no key: they never link with anyone here), dropped when quiet a while
  remoteSeen(id, name) {
    if (typeof id !== 'string' || id === this.me || !/^[A-Za-z0-9_-]{1,80}$/.test(id)) return null
    let p = this.people.get(id)
    if (p && !p.remote) return p
    if (!p) {
      if ([...this.people.values()].filter((x) => x.remote).length >= 2000) return null
      p = { id, remote: true, card: { i: id, n: name || 'Guest', j: Number.MAX_SAFE_INTEGER }, link: null, st: {}, stream: new MediaStream(), audio: null, iWatch: false, since: now(), need: false, fwdWant: [] }
      this.people.set(id, p)
    }
    if (name) p.card.n = String(name).slice(0, 60)
    p.seen = now(); return p
  }
  dropRemote(id) { const p = this.people.get(id); if (p && p.remote) { this.people.delete(id); this.speaking.delete(id); this.fwd.delete(id); this.ext.delete(id); this.changed() } }
  // something from another cell, handed in by this cell's bridge: shown here and passed on to the rest of the cell
  inject(O, m) {
    const p = this.remoteSeen(O, m && m.t === 'state' && typeof m.n === 'string' ? m.n : null); if (!p || !m || typeof m !== 'object') return
    if (typeof m.to === 'string') return
    if (m.t === 'bye') { this.passOn('x', O, m, true); this.dropRemote(O); return }
    this.passOn('x', O, m, true)
    this.onCtl(p, m, { via: true })
  }
  inTo(O, to, m) {                                                       // for one person in this cell, from another cell
    const p = this.remoteSeen(O); const T = this.people.get(to); if (!p || !T || T.remote) return
    if (to === this.me) return this.onCtl(p, m, { via: true })
    if (this.linkUp(T)) this.ctl(T, { t: 'via', f: O, to, m }); else { const fw = this.hop(to); if (fw && this.linkUp(fw)) this.ctl(fw, { t: 'via', f: O, to, m, h: 1 }) }
  }
  // a host's command for people in other cells: Olexweb signs it, it travels to everyone, only its target obeys
  async signed(o, to) {
    try {
      const r = await fetch('/api/meet/p2p', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code: this.code, as: this.me, seat: this.info.seat, sign: { t: o.t === 'state' ? 'hs' : o.t, m: o, to: to || null } }) })
      const j = await r.json().catch(() => null)
      if (j && j.s && j.sig) this.ctlAll({ t: 'scmd', s: j.s, sig: j.sig })
    } catch {}
  }
  hostStateOut() {                                                      // the host's word on co-hosts, cameras, video, marks: to the other cells
    if (!this.info.host || !this.info.event || this.cells < 2) return
    clearTimeout(this.hsT); this.hsT = setTimeout(() => this.signed({ t: 'state', co: [...this.co], cams: [...this.camSet], video: this.videoOn, rec: this.state.rec, notes: this.state.notes, cc: this.state.cc }, null), 800)
  }
  async gotSigned(m) {
    const ev = this.info.event; if (!ev || !ev.cmdKey || typeof m.s !== 'string' || typeof m.sig !== 'string' || m.s.length > 4000) return
    if (this.seenSig.has(m.sig)) return
    let ok = false
    try {
      const key = this.cmdPub || (this.cmdPub = await crypto.subtle.importKey('raw', unb64(ev.cmdKey), { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']))
      ok = await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, key, unb64(m.sig), new TextEncoder().encode(m.s))
    } catch {}
    if (!ok) return
    let b; try { b = JSON.parse(m.s) } catch { return }
    if (!b || b.c !== this.code || !(Math.abs(Date.now() - b.t) < 120_000) || !b.x || typeof b.f !== 'string') return
    this.seenSig.add(m.sig); if (this.seenSig.size > 500) this.seenSig = new Set([...this.seenSig].slice(-250))
    const from = this.people.get(b.f)
    if (from && !from.remote) return                                     // my own cell: sealed notes carry it already
    if (b.x.to && b.x.to !== this.me) return
    const p = this.remoteSeen(b.f); if (!p) return
    if (b.host) p.card.h = 1
    const x = b.x.m || {}
    if (b.x.t === 'hs') { if (b.host) { this.fromHostState(x); for (const k of ['rec', 'notes', 'cc']) if (k in x) p.st[k] = k === 'rec' ? (x.rec === 'paused' ? 'paused' : x.rec ? 'on' : '') : !!x[k]; this.changed() } return }
    this.onCtl(p, x, { sealed: true })
  }
  // a hub passes on what one of its links said to everyone: from one of my phones to all my other links, from anyone
  // else to my phones only (so nothing goes round in circles)
  passOn(X, O, m, via) {
    if (!RELAYED.has(m.t)) return
    if (this.amBridge && this.onOut && X !== 'x') this.onOut(O, m)      // a big event: out to the other cells
    if (!this.R.on && X !== 'x') return
    if (m.t === 'd' && this.isBoss(this.people.get(O)) && !(this.people.get(O) || {}).remote) return   // a host's poll goes sealed to everyone in the cell already
    const Xid = X === 'x' ? 'x' : X.id
    for (const T of this.people.values()) {
      if (T.id === Xid || T.id === O || !this.linkUp(T)) continue
      if (this.passTo(T.id, Xid)) this.ctl(T, { t: 'via', f: O, m })
    }
  }
  sendState(p) { this.ctl(p, { t: 'state', mic: this.state.mic || !!this.music, cam: this.state.cam, screen: this.state.screen, hand: this.state.hand, speak: this.state.speak, pic: this.info.pic || null, ask: !!this.state.ask, ...(this.boss ? { rec: this.state.rec, notes: this.state.notes, cc: this.state.cc } : {}), ...(this.info.host ? { co: [...this.co], cams: [...this.camSet], video: this.videoOn } : {}) }) }
  sendStateAll() { for (const p of this.people.values()) if (p.need || this.linkUp(p) || (this.boss && !p.remote)) this.sendState(p); this.hostStateOut() }
  // opt.via: passed on by a hub (never counts as the host's word); opt.sealed: a sealed note, so surely from them
  onCtl(p, raw, opt = {}) {
    let m = raw
    if (typeof raw === 'string') { if (raw.length > 6000) return; try { m = JSON.parse(raw) } catch { return } }
    if (!m || typeof m !== 'object' || typeof m.t !== 'string') return
    const direct = !opt.via && !opt.sealed
    if (m.t === 'via') { if (direct) this.onVia(p, m); return }
    if (m.t === 'slots' || m.t === 'want-fwd') { if (direct) this.onHubCtl(p, m); return }
    if (m.t === 'scmd') { if (direct) this.passOn(p, p.id, m, false); this.gotSigned(m); return }
    if (opt.via && !RELAYED.has(m.t)) return
    const fromHost = !opt.via && !!p.card.h, fromBoss = !opt.via && this.isBoss(p), overMe = fromHost || !this.boss   // a co-host can't steer the host or another co-host
    if (direct && !m.one) this.passOn(p, p.id, m, false)                  // a hub passes it on to those not linked with them
    if (direct && this.onIn && RELAYED.has(m.t) && !p.remote) this.onIn(p.id, m, m.one ? this.me : null, p.id)   // a bridge room: another cell's bridge said it
    if (m.t === 'bye') { this.depart(p.id, 'gone'); return }
    if (m.t === 'state') {
      const wasCam = p.st.cam, wasScreen = p.st.screen, wasAsk = p.st.ask
      p.st = { mic: !!m.mic, cam: !!m.cam, screen: !!m.screen, hand: Number(m.hand) || 0, speak: !!m.speak, pic: typeof m.pic === 'string' ? m.pic : null, ask: !!m.ask, ...(fromBoss ? { rec: m.rec === 'paused' ? 'paused' : m.rec ? 'on' : '', notes: !!m.notes, cc: !!m.cc } : opt.via ? { rec: p.st.rec, notes: p.st.notes, cc: p.st.cc } : {}) }
      if (direct) p.lastState = m
      else if (opt.via) p.lastState = { ...m, rec: undefined, notes: undefined, cc: undefined, co: undefined, cams: undefined, video: undefined }
      if (fromHost) this.fromHostState(m)
      if (p.st.ask && !wasAsk && this.boss) this.emit('cam-ask', p.card.n || 'Someone')
      if (wasCam !== p.st.cam || wasScreen !== p.st.screen) this.pickWatch(true); this.changed()
    }
    else if (m.t === 'want') { p.wantsMyCam = !!m.cam; p.wantsMyScreen = m.screen !== false; this.fillLanes(p); for (const x of this.people.values()) this.tuneVideo(x) }
    else if (m.t === 'chat' && typeof m.text === 'string') this.emit('chat', { id: Math.random(), who: p.id, name: p.card.n || 'Guest', text: m.text.slice(0, 1000) })
    else if (m.t === 'cc' && typeof m.x === 'string') { const d = { id: p.id, name: p.card.n || 'Guest', text: m.x.slice(-300), final: !!m.f }; for (const f of this.ccFns || []) try { f(d) } catch {} }
    else if (m.t === 'react' && typeof m.e === 'string') this.emit('react', { e: m.e.slice(0, 8), who: p.card.n || 'Guest' })
    else if (m.t === 'd' && typeof m.k === 'string') { for (const f of this.dataFns) try { f(m.k, m.o, { identity: p.id, name: p.card.n || 'Guest', isBoss: fromBoss }) } catch {} }
    else if (fromBoss && m.t === 'br' && (m.b === null || (m.b && typeof m.b === 'object'))) this.emit('breakout', m.b)
    else if (fromBoss && m.t === 'cam' && typeof m.id === 'string') this.camMark(m.id, !!m.on, !!m.deny)
    else if (fromBoss && m.t === 'drop' && typeof m.id === 'string' && (overMe || m.id !== this.me)) { if (m.id === this.me) this.leave('removed'); else if (!this.co.has(m.id) || fromHost) { this.banned.add(m.id); this.depart(m.id); this.changed() } }
    else if (fromBoss && overMe && m.t === 'mute') { this.setMic(false); this.emit('muted-by-host') }
    else if (fromBoss && overMe && m.t === 'speak') { this.state.speak = !!m.on; if (!m.on) { this.setMic(false); this.setCam(false); this.setScreen(false) } this.state.hand = 0; this.sendStateAll(); this.emit(m.on ? 'may-speak' : 'stop-speak'); this.changed() }
    else if (fromBoss && overMe && m.t === 'stop-share') { this.setScreen(false) }
  }
  // something a hub passed on: { t: 'via', f: who said it, to?: for one person, m: what they said }
  onVia(X, v) {
    if (typeof v.f !== 'string' || v.f.length > 80 || !v.m || typeof v.m !== 'object' || v.f === this.me) return
    let O = this.people.get(v.f)
    if (!O && this.onIn) { this.onIn(v.f, v.m, typeof v.to === 'string' ? v.to : null, X.id); return }   // a bridge room: from another cell, for mine
    if (!O && this.info.event && X.id === this.towardsBridge()) O = this.remoteSeen(v.f)   // someone in another cell of a big event
    if (!O) return
    const way = this.hop(v.f)
    if (v.f !== X.id && (way ? way.id : nextHop(this.R, this.me, v.f)) !== X.id) return   // only what could truly come this way
    if (typeof v.to === 'string' && v.to !== this.me) {                  // for someone else: onwards (a few steps at most)
      const T = this.people.get(v.to)
      if (T && this.linkUp(T) && T !== X) this.ctl(T, { t: 'via', f: v.f, to: v.to, m: v.m })
      else if (this.amBridge && this.onOut && (!T || T.remote)) this.onOut(v.f, v.m, v.to)
      else if ((v.h || 0) < 10) { const fw = this.hop(v.to); if (fw && fw !== X && this.linkUp(fw)) this.ctl(fw, { t: 'via', f: v.f, to: v.to, m: v.m, h: (v.h || 0) + 1 }) }
      return
    }
    if (!v.to) this.passOn(X, v.f, v.m, true)
    this.onCtl(O, v.m, { via: true })
  }
  onHubCtl(p, m) {
    const L = p.link; if (!L) return
    if (m.t === 'slots') {
      const ids = (x, n) => Array.from({ length: n }, (_, k) => (Array.isArray(x) && typeof x[k] === 'string' ? x[k].slice(0, 80) : null))
      L.rmap = { a: ids(m.a, FWD_AUDIO), v: ids(m.v, FWD_VIDEO) }; this.mapFwd()
    } else {
      const w = Array.isArray(m.w) ? m.w.filter((x) => typeof x === 'string' && this.people.has(x.split(':')[0])).slice(0, 12) : []
      if (String(w) !== String(p.fwdWant)) { p.fwdWant = w; this.pickWatch(true); this.forward() }
    }
  }
  // a hub tells a new link what everyone it passes on is doing (their last state), so a phone sees the whole call at once
  replay(T) {
    if (!this.R.on) return
    for (const O of this.people.values()) if (O.id !== T.id && O.lastState && this.passTo(T.id, this.cameFrom(O))) this.ctl(T, { t: 'via', f: O.id, m: O.lastState })
  }
  chat(text) { const t = String(text || '').trim().slice(0, 1000); if (!t) return false; this.ctlAll({ t: 'chat', text: t }); return true }
  react(e) { this.ctlAll({ t: 'react', e }) }
  onCaption(f) { (this.ccFns = this.ccFns || new Set()).add(f); return () => this.ccFns.delete(f) }
  caption(text, final) { const x = String(text || '').slice(-300); if (x) this.ctlAll({ t: 'cc', x, f: final ? 1 : 0 }) }
  // the host's marks everyone sees: recording ('' | 'on' | 'paused'), AI notes, live captions
  setMarks(o) { if (!this.boss) return; for (const k of ['rec', 'notes', 'cc']) if (k in o) this.state[k] = o[k]; this.sendStateAll(); this.changed() }
  // every voice in the call as this device hears it, plus its own microphone (for recording and AI notes on this device)
  audioTracks() { const out = []; const mine = this.state.mic && this.out('mic'); if (mine) out.push(mine); for (const p of this.people.values()) if (p.mic && p.mic.readyState === 'live') out.push(p.mic); return out }
  // host only (the others check that it really came from the host, whose mark comes from Olexweb's ticket)
  hostMute(id) { const p = this.people.get(id); if (p) this.ctl(p, { t: 'mute' }) }
  hostMuteAll() { for (const p of this.people.values()) if (!this.isBoss(p)) this.ctl(p, { t: 'mute' }) }
  // ---------- co-hosts, cameras in an audio-first call, switch to video, small messages (polls, questions) ----------
  isBoss(p) { return !!(p && p.card && (p.card.h || this.co.has(p.id))) }
  get boss() { return !!this.info.host || this.co.has(this.me) }
  camOkFor(p) { return this.videoOn || this.isBoss(p) || this.camSet.has(p.id) }
  get myCamOk() { return this.videoOn || this.boss || this.camSet.has(this.me) }
  fromHostState(m) {                                     // only the host's word counts for who's a co-host, whose camera is allowed, video for all
    const wasBoss = this.boss, wasCam = this.myCamOk
    if (Array.isArray(m.co)) this.co = new Set(m.co.filter((x) => typeof x === 'string').slice(0, 5))
    if (Array.isArray(m.cams)) this.camSet = new Set(m.cams.filter((x) => typeof x === 'string').slice(0, 50))
    if (m.video && !this.videoOn) { this.videoOn = true; this.emit('video-on') }
    if (wasBoss !== this.boss) { this.emit('cohost', this.boss); this.sendStateAll() }
    if (wasCam !== this.myCamOk) this.camChanged(wasCam)
    this.pickWatch(true)
  }
  camMark(id, on, deny) {
    const wasCam = this.myCamOk
    if (on) this.camSet.add(id); else this.camSet.delete(id)
    if (id === this.me) { if (this.state.ask) { this.state.ask = false; this.sendStateAll() } if (deny) this.emit('cam-denied'); else if (wasCam !== this.myCamOk) this.camChanged(wasCam) }
    this.pickWatch(true); this.changed()
  }
  camChanged(was) { if (!was && this.myCamOk) this.emit('cam-allowed'); else if (was && !this.myCamOk) { if (this.state.cam) this.setCam(false).catch(() => {}); this.emit('cam-stopped') } }
  camsUsed(but) { return [...this.people.values()].filter((p) => p.id !== but && (this.isBoss(p) || this.camSet.has(p.id))).length + (this.boss ? 1 : 0) }   // the host and co-hosts count
  askCam(on) { this.state.ask = !!on; this.sendStateAll(); this.changed() }
  bossCam(id, on, deny = false) { if (!this.boss) return false; if (on && !this.videoOn && this.camsUsed(id) >= FREE_CAMERAS) return false; this.camMark(id, on, deny); this.ctlAll({ t: 'cam', id, on, deny }); if (this.info.host) this.sendStateAll(); return true }
  setCohost(id, on) { if (!this.info.host) return; if (on) this.co.add(id); else this.co.delete(id); this.camSet.delete(id); this.sendStateAll(); this.pickWatch(true); this.changed() }
  setVideoOn() { if (!this.info.host) return; this.videoOn = true; this.sendStateAll(); this.pickWatch(true); this.changed() }
  bossRemove(id) { if (!this.boss) return; if (this.info.host) this.hostRemove(id); this.ctlAll({ t: 'drop', id }); this.banned.add(id); this.depart(id, 'gone'); this.changed() }
  data(k, o, to) { if (to && to.length) { const msg = { t: 'd', k, o, one: 1 }; for (const id of to) { const p = this.people.get(id); if (p) this.ctl(p, msg) } } else this.ctlAll({ t: 'd', k, o }) }
  sendBreakout(b) { if (this.boss) this.ctlAll({ t: 'br', b }) }       // breakout rooms opened (the plan) or closed (null)
  // ---------- the safety check ----------
  // 1) every key the meeting point showed is checked against Olexweb's key log (a key Olexweb never vouched for = warning)
  // 2) the safety code: made from everyone's keys; the same on every device when nobody is in the middle. Read it out.
  // in a big call people arrive all the time: check at most every 15–30 s (500 devices asking at once would swamp Olexweb)
  checkKeysSoon() { if (this.people.size > MESH_MAX) { if (!this.keyT) this.keyT = setTimeout(() => { this.keyT = null; this.checkKeys() }, 15_000 + Math.random() * 15_000); return } clearTimeout(this.keyT); this.keyT = setTimeout(() => { this.keyT = null; this.checkKeys() }, 1500) }
  async checkKeys() {
    if (this.closed) return
    let log = null
    try { const r = await fetch('/api/meet/p2p', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body: JSON.stringify({ code: this.code, as: this.me, seat: this.info.seat, keys: true, ...(this.people.size > MESH_MAX ? { ids: [this.me, ...[...this.people.values()].filter((p) => !p.remote && p.card.k).map((p) => p.id)].slice(0, 600) } : {}) }) }); if (r.ok) log = (await r.json()).keys } catch {}
    if (!Array.isArray(log)) return
    const has = new Set(log.map((x) => x.i + ' ' + x.f))
    const me = (this.dev && this.dev.pub) || null
    this.myKeyOk = me ? has.has(this.me + ' ' + await fpOf(me)) : null
    for (const p of [...this.people.values()]) {
      if (!p.card.k) { p.keyOk = null; continue }
      const ok = has.has(p.id + ' ' + await fpOf(p.card.k))
      if (!ok && p.keyOk !== false) this.emit('key-warning', p.card.n || 'Someone')
      p.keyOk = ok
    }
    this.changed()
  }
  async safetyCode() {
    const me = (this.dev && this.dev.pub) || null
    const all = [[this.me, me], ...[...this.people.values()].map((p) => [p.id, p.card.k])].filter((x) => x[1]).map((x) => x[0] + ':' + x[1]).sort()
    const b = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('olexweb-meet safety ' + this.info.room + '\n' + all.join('\n'))))
    const groups = []; for (let i = 0; i < 4; i++) groups.push(String(((b[3 * i] << 16) | (b[3 * i + 1] << 8) | b[3 * i + 2]) % 100000).padStart(5, '0'))
    return { code: groups.join(' '), people: all.length }
  }
  onData(f) { this.dataFns.add(f); return () => this.dataFns.delete(f) }
  onFx(f) { this.fxFns.add(f); return () => this.fxFns.delete(f) }   // notes for shared files: a separate direct link per download, set up through the meeting point
  hostSpeak(id, on) { const p = this.people.get(id); if (p) this.ctl(p, { t: 'speak', on }) }
  hostRemove(id) { if (this.ws && this.ws.readyState === 1) this.ws.send(JSON.stringify({ t: 'kick', i: id })) }

  // ---------- the meeting key ----------
  view() { return [{ i: this.me, j: this.myJ, h: this.info.host ? 1 : 0, k: this.dev.pub, m: { c: this.cls } }, ...[...this.people.values()].filter((p) => !p.remote).map((p) => p.card)] }
  keysChanged() {
    const kp = keeper(this.view()), K = this.keys
    if (!kp) return
    const was = K.seenKeeper; K.seenKeeper = kp.i
    const ids = new Set([...this.people.values()].filter((p) => !p.remote).map((p) => p.id))
    const left = K.lastIds ? [...K.lastIds].some((i) => !ids.has(i)) : false
    const joined = K.lastIds ? [...ids].filter((i) => !K.lastIds.has(i)) : [...ids]
    K.lastIds = ids
    if (kp.i !== this.me) { this.askKeySoon(); return }
    // I keep the key
    if (!K.cur || was !== this.me) return this.rotate(K.cur ? KEY_SWITCH_MS : 0)   // the first key, or taking over from a keeper who left
    if (left && !(this.people.size > MESH_MAX && K.rotateTimer)) { clearTimeout(K.rotateTimer); K.rotateTimer = setTimeout(() => { K.rotateTimer = null; this.rotate(KEY_SWITCH_MS) }, this.people.size > MESH_MAX ? 5000 : 800) }   // someone left: a new key (grouped; in big calls at most every 5 s)
    for (const id of joined) this.giveKey(id)
  }
  async rotate(switchAfter) {
    const K = this.keys
    const epoch = Math.max(K.maxEpoch, K.cur ? epochOf(K.cur.kid) : 0) + 1
    const kid = kidFor(epoch, this.me), key = newMeetingKey()
    this.useKey(kid, key, 0)              // I can open it at once; I start sending with it after the others have it
    for (const id of this.people.keys()) await this.giveKey(id)
    this.keys.pendingSend = setTimeout(() => this.sendWith(this.bestKid()), this.people.size ? switchAfter : 0)
  }
  // the keeper gives the key to newcomers; anyone in the call who has it answers someone who asks (they're in the
  // call: Olexweb vouched for their key, and people who left or were removed are no longer in anyone's list)
  async giveKey(id, asked = false) {
    const K = this.keys, p = this.people.get(id)
    const latest = K.latest
    if (!p || !p.card.k || !latest || (!asked && keeper(this.view()).i !== this.me)) return
    try { this.note(id, { kind: 'key', kid: latest.kid, sealed: await sealFor(this.dev, p.card.k, { room: this.info.room, from: this.me, to: id }, { kid: latest.kid, key: latest.key }) }) } catch {}
  }
  // a key from someone in the call (sealed to this device, so it really came from them). Everyone keeps every recent key,
  // so whichever one a person seals with, the others can open it; each device sends with the newest it has (the highest
  // round; if two people briefly both acted as keeper, the same pick on every device).
  async gotKey(from, d) {
    const p = this.people.get(from)
    if (!p || !p.card.k) return
    const got = await openFrom(this.dev, p.card.k, { room: this.info.room, from, to: this.me }, d.sealed)
    if (!got || got.kid !== d.kid || typeof got.key !== 'string' || !(got.kid > 0)) return
    const first = !this.keys.cur
    this.useKey(got.kid, got.key)
    if (this.keys.cur && this.keys.cur.kid >= this.bestKid()) return
    clearTimeout(this.keys.sendTimer)
    this.keys.sendTimer = setTimeout(() => this.sendWith(this.bestKid()), first ? 0 : KEY_SWITCH_MS - 500)
  }
  bestKid() { let b = 0; for (const k of this.keys.have.keys()) if (k > b) b = k; return b }
  useKey(kid, key) {
    const K = this.keys
    if (K.have.has(kid)) return
    K.have.set(kid, key); K.maxEpoch = Math.max(K.maxEpoch, epochOf(kid))
    const best = this.bestKid(); K.latest = { kid: best, key: K.have.get(best) }
    this.worker.postMessage({ t: 'key', kid, key })
    for (const [old] of K.have) if (epochOf(old) < epochOf(kid) - 1) { K.have.delete(old); setTimeout(() => this.worker.postMessage({ t: 'forget', kid: old }), 10_000) }
    this.changed()
  }
  sendWith(kid) { this.keys.cur = { kid }; this.worker.postMessage({ t: 'send', kid }); this.changed() }
  askKeySoon() {
    clearTimeout(this.keys.askTimer)
    this.keys.askTimer = setTimeout(() => {
      if (this.keys.cur) return
      const kp = keeper(this.view()), others = [...this.people.values()].filter((p) => p.card.k)
      const ask = (this.keys.asked = (this.keys.asked || 0) + 1) === 1 && kp && kp.i !== this.me ? kp : others[Math.floor(Math.random() * others.length)]   // the keeper first, then anyone
      if (ask) this.note(ask.id || ask.i, { kind: 'need-key' })
      this.askKeySoon()
    }, 3000)
  }
  get secured() { return !!this.keys.cur }

  // ---------- minutes, data used ----------
  checkIn(leaving = false) {
    if (this.quiet) return
    if (!leaving && this.info.host && this.cells > 1) this.hostStateOut()   // newcomers in other cells learn the host's word
    const sent = Math.floor(this.relay.unsent)
    const renew = !leaving && this.relay.ok && this.relay.until - Date.now() < 45 * 60_000      // a fresh pass well before this one ends
    const body = JSON.stringify({ code: this.code, as: this.me, seat: this.info.seat, name: this.name, ...(leaving ? { leaving: true } : {}), ...(sent > 0 ? { relay: sent } : {}), ...(renew ? { renew: true } : {}), ...(this.info.event && (this.boss || this.amBridge) ? { cells: true } : {}) })
    fetch('/api/meet/p2p', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', body, keepalive: true })
      .then((r) => { if (r.ok) this.relay.unsent = Math.max(0, this.relay.unsent - sent); return r.json() })   // not counted twice, never lost
      .then((j) => {
        if (!j) return
        if (j.ended && !leaving) return this.leave('ended')
        if (j.moved && !leaving) return this.movedOut(false)
        if ('breakout' in j && !leaving) this.emit('breakout', j.breakout)
        if (j.cells > 0) this.cellsSeen = j.cells
        if (j.relay === false && this.relay.ok) this.useRelay(null)
        else if (j.relay && j.relay.ice) this.useRelay(j.relay)
      }).catch(() => {})
  }
  // a fresh relay pass (renewal), or none: the monthly stop, when links through the relay must move to a direct route or wait
  useRelay(pass) {
    this.relay.ok = !!pass; this.relay.until = pass ? pass.until : 0
    this.ice = pass ? [...ICE, ...pass.ice.filter((x) => [].concat(x.urls).some((u) => /^turns?:/.test(u)))] : ICE
    for (const p of this.people.values()) {
      const L = p.link; if (!L || L.dead) continue
      try { L.pc.setConfiguration({ ...L.pc.getConfiguration(), iceServers: this.ice }) } catch {}
      if (pass || !L.relayed) continue
      // a link on the relay keeps it until the link is replaced: replace it now (a moment's gap; on a network that
      // allows direct links it comes straight back, on a strict one it waits, using no relay)
      if (L.offerer) this.makeLink(p, true)
      else {
        this.note(p.id, { kind: 'rebuild', s: L.s })
        setTimeout(() => { if (p.link === L && !L.dead && L.relayed && !this.relay.ok) this.dropLink(p) }, 8000)
      }
    }
    this.emit('relay', this.relay.ok)
  }
  async measure() {
    let sum = 0
    for (const p of this.people.values()) {
      const L = p.link; if (!L) continue
      try {
        let n = 0, inn = 0, relayed = false, room = 0
        const rep = await L.pc.getStats()
        rep.forEach((s) => {
          if (s.type !== 'transport') return
          n += (s.bytesSent || 0) + (s.bytesReceived || 0); inn += s.bytesReceived || 0
          const pair = s.selectedCandidatePairId && rep.get(s.selectedCandidatePairId)
          if (pair && pair.availableOutgoingBitrate) room = pair.availableOutgoingBitrate
          const lc = pair && rep.get(pair.localCandidateId), rc = pair && rep.get(pair.remoteCandidateId)
          if ((lc && lc.candidateType === 'relay') || (rc && rc.candidateType === 'relay')) relayed = true
        })
        // what came in while the link went through the relay (either end's relay: both are Cloudflare's to send)
        const d = Math.max(0, inn - (L.inn || 0)); L.inn = inn
        if (relayed) { this.relay.unsent += d; this.relay.total += d }
        L.relayed = relayed
        if (this.state.screen && p.wantsMyScreen) this.fitScreen(p, room)
        L.bytes = n; sum += n
      } catch {}
    }
    const total = (this.bytes.closed || 0) + sum                       // links that closed keep their bytes
    this.bytes.now = Math.max(this.bytes.now || 0, total)
    this.emit('bytes', this.bytes.now)
  }

  // for the screen
  list() {
    const meP = { id: this.me, me: true, name: this.name, host: !!this.info.host, co: this.co.has(this.me), camOk: this.myCamOk, st: { ...this.state }, cam: this.state.cam ? this.out('cam') : null, screen: this.state.screen ? this.local.screen : null, link: 'ok', pic: this.info.pic || null }
    const others = [...this.people.values()].map((p) => {
      const fw = !p.need && this.hop(p.id), L = p.link || (fw && fw.link), st = L ? L.pc.connectionState : 'none'   // through a hub: its link
      return { id: p.id, name: p.card.n || 'Guest', host: !!p.card.h, co: this.co.has(p.id), camOk: this.camOkFor(p), keyOk: p.keyOk, keyChanged: !!p.keyChanged, st: p.st, cam: p.st.cam && this.camOkFor(p) && p.iWatch && p.cam && p.cam.readyState === 'live' ? p.cam : null, camOn: !!p.st.cam, screen: p.st.screen && p.screen ? p.screen : null, link: st === 'connected' ? 'ok' : L && L.everUp ? 'weak' : 'joining', pic: p.st.pic || null }
    })
    return [meP, ...others]
  }
}
