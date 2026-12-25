// Peer-to-peer Meet, big events (over 400 people): cells and bridges.
//
// Olexweb puts each person in a "cell" of up to 400 (lib/meet/p2p.js cellFor): its own meeting point room and its own
// call (hubs, a tree), with its own meeting key. One device in each cell, its bridge (hub.js electBridge: a computer
// that isn't the host's, the longest there), also joins the bridge room, where the bridges of all the cells link to each
// other. The bridge passes on, both ways:
//   voices: whoever is talking (the most recent few), so everyone hears the people talking in any cell;
//   pictures: the cameras and shared screens people in other cells are watching;
//   messages: chat, reactions, raised hands, questions and polls, and who has their microphone or camera on;
//   the host's word: commands the host's device had Olexweb sign (the bridge can't make one up; engine.js signed).
// The bridge opens what it receives (it is a member of both calls, with both keys) and seals it again for the other
// side, so nothing travels unsealed. People in other cells show up as "remote" people: no key, no link, reached through
// the bridge.
// The next in line for the job waits in the bridge room too, linked but passing nothing (its details there say w: 1). When
// the bridge leaves or stops answering, it takes over at once (takeOver) and the cell hardly notices.
import { P2PCall } from './engine.js'
import { carriers } from './hub.js'

const ACTIVE = (st) => !!(st && (st.mic || st.cam || st.screen || st.hand))

export class Bridge {
  constructor(cell) {
    this.cell = cell; this.x = null; this.origin = new Map(); this.active = new Set(); this.peers = new Map(); this.wantSent = new Map(); this.on = false; this.lost = new Map()
    cell.onOut = (O, m, to) => this.out(O, m, to)
    this.timer = setInterval(() => { const c = this.cell; this.n = (this.n || 0) + 1; if (this.n % 2 === 0 || (c.bridgeOver && c.amBridge !== this.on)) this.tick(); else if (this.waiting) this.watch() }, 300)
  }
  stop() { clearInterval(this.timer); this.close() }
  close() {
    const x = this.x; if (!x) return
    this.x = null
    x.local = { mic: null, cam: null, screen: null }                 // the cell's own tracks: not the bridge room's to stop
    x.leave('left')
    this.cell.ext.clear(); this.cell.extNeed = null; this.peers.clear(); this.active.clear(); this.wantSent.clear()
    this.cell.mapFwd()
  }
  tick() {
    const c = this.cell
    if (c.closed) return this.stop()
    const ev = c.info.event, line = carriers(c.view()).map((x) => x.i), next = line.find((i) => i !== c.bridgeId && i !== c.deadBridge && c.people.size > 2)
    const wait = !c.amBridge && next === c.me && !!c.people.get(c.bridgeId), want = !!(ev && ev.bridge && (c.amBridge || wait) && c.cells > 1 && c.wsUp)
    this.waiting = wait; if (wait) this.watch()
    if (want && !this.x) this.open()
    else if (!want && this.x && !c.amBridge) this.close()
    if (this.x && this.on !== c.amBridge) this.turn(c.amBridge)
    if (this.x && this.on) this.sync()
  }
  // start (or stop) being the bridge
  turn(on) {
    const x = this.x; this.on = on; this.peers.clear(); this.active.clear()
    if (!on) { for (const k of ['mic', 'cam', 'screen']) { x.local[k] = null; x.state[k] = false } x.fillAll(); x.sendStateAll(); this.cell.ext.clear(); this.cell.extNeed = null; this.cell.mapFwd() }
    const makeMeta = P2PCall.prototype.makeMeta.bind(x)
    x.makeMeta = () => (this.on ? makeMeta() : { ...makeMeta(), w: 1 })
    x.newMeta()
    if (on) { for (const p of x.people.values()) x.ctl(p, { t: 'awake' }); x.reroute() }   // straight to the others: they start sending now
  }
  // the bridge isn't answering (asked 3 times a second, no answer for 0.9 s), and my own
  // line is fine: take over, and tell the cell
  watch() {
    const c = this.cell; if (c.closed || c.amBridge) return
    const B = c.people.get(c.bridgeId), L = B && B.link, t = Date.now()
    if (!B || !L || !c.linkUp(B)) { if (!B || t - (this.missed || t) < 2500) { this.missed = this.missed || t; return } } else {
      this.missed = 0
      if (!L.asked || t - L.asked > 280) { L.asked = t; if (!L.askFrom || L.beat >= L.askFrom || t - (this.looked || 0) > 1000) L.askFrom = t; c.say(L, { t: 'hq' }) }
      this.looked = t
      if (L.beat >= L.askFrom || t - L.askFrom < 900 || t - (c.stalled || 0) < 2000) return
    }
    if (![...c.people.values()].some((p) => p.id !== c.bridgeId && c.linkUp(p) && t - (p.link.beat || 0) < 1500) && !(c.pongAt > t - 6000)) { for (const p of c.people.values()) if (c.linkUp(p)) c.say(p.link, { t: 'hq' }); return }
    this.missed = 0; c.tell(c.bridgeId); c.newBridge(c.bridgeId, c.me); this.tick()
  }
  open() {
    const c = this.cell, ev = c.info.event
    const info = { signal: c.info.signal, room: ev.bridge.room, ticket: ev.bridge.ticket, identity: c.me, seat: c.info.seat, host: false, speaker: true, relay: c.info.relay, video: true, cohosts: [] }
    const x = this.x = new P2PCall({ info, dev: c.dev, name: c.name, code: c.code, quiet: true, lanes: true, onUpdate: () => {}, onEvent: (t, d) => { if (t === 'left' && d && d.id) this.bridgeLeft(d.id) } })
    x.onIn = (O, m, to, via) => this.in(O, m, to, via)
    this.on = null; this.turn(c.amBridge)
    x.start({ mic: false }).catch(() => {})
  }

  // ---------- my cell → the other cells ----------
  out(O, m, to) {
    const x = this.x; if (!x || !this.on || !m || typeof m !== 'object') return
    const links = [...x.people.values()].filter((p) => !p.remote && x.linkUp(p))
    if (to) { for (const X of links) x.ctl(X, { t: 'via', f: O, to, m }); return }
    if (m.t === 'state') {                                              // only people doing something (and when they stop)
      const was = this.active.has(O), now = ACTIVE(m)
      if (!now && !was) return
      if (now) this.active.add(O); else this.active.delete(O)
      if (O === this.cell.me) return                                    // my own state goes straight (x.sendStateAll)
      const p = this.cell.people.get(O); m = { ...m, n: (p && p.card.n) || 'Guest' }
    }
    if (O === this.cell.me) { x.ctlAll(m); return }
    for (const X of links) x.ctl(X, { t: 'via', f: O, m })
  }
  // ---------- the other cells → my cell ----------
  in(O, m, to, via) {
    if (!m || typeof m !== 'object' || O === this.cell.me) return
    this.origin.set(O, via)
    if (!this.on) return                                                // only waiting: the bridge hands it in
    if (to) this.cell.inTo(O, to, m); else this.cell.inject(O, m)
  }
  bridgeLeft(id) {                                                       // another cell's bridge left: its people come back with the next one; gone after 15 s without one
    for (const [O, via] of this.origin) if (via === id) { this.origin.delete(O); this.lost.set(O, Date.now()) }
    this.lost.set(id, Date.now()); this.peers.delete(id)
  }

  // ---------- voices, pictures and wishes, every 0.6 s ----------
  sync() {
    const c = this.cell, x = this.x
    for (const [id, at] of this.lost) if (this.origin.has(id) || (x.people.has(id) && !x.people.get(id).remote)) this.lost.delete(id); else if (Date.now() - at > 15_000) { this.lost.delete(id); c.dropRemote(id) }
    // who in my cell is doing something: also those who began before this device was the bridge
    for (const O of c.people.values()) if (!O.remote && O.lastState && ACTIVE(O.st) && !this.active.has(O.id)) this.out(O.id, O.lastState)
    for (const id of this.active) if (!c.people.has(id)) this.active.delete(id)
    // my own microphone, camera and screen, straight to the other bridges
    const mine = { mic: c.state.mic ? c.out('mic') : null, cam: c.state.cam ? c.out('cam') : null, screen: c.state.screen ? c.local.screen : null }
    let mineChanged = false
    for (const k of ['mic', 'cam', 'screen']) if (x.local[k] !== mine[k]) { x.local[k] = mine[k]; x.state[k] = !!mine[k]; mineChanged = true }
    if (x.state.hand !== c.state.hand) { x.state.hand = c.state.hand; mineChanged = true }
    if (mineChanged) { x.fillAll(); x.sendStateAll() }
    // the people of my cell who are talking or showing something: "remote" people in the bridge room, fed from my cell
    const keep = new Set()
    for (const O of c.people.values()) {
      if (O.remote || !ACTIVE(O.st)) continue
      const p = x.remoteSeen(O.id, O.card.n); if (!p) continue
      keep.add(O.id); p.st = { ...O.st }
      const f = c.fwd.get(O.id), r = O.link && O.link.tx ? O.link.tx[0].receiver : f && f.recv
      x.ext.set(O.id, { mic: c.srcAudio(O), cam: c.srcVideo(O.id), screen: c.srcVideo(O.id + ':s'), recv: r || null })
      const t = c.speaking.get(O.id); if (t) x.speaking.set(O.id, t)
    }
    for (const p of [...x.people.values()]) if (p.remote && !keep.has(p.id)) x.dropRemote(p.id)
    // a bridge that just arrived hears who in my cell is doing something
    for (const X of x.people.values()) {
      if (X.remote || !x.linkUp(X) || this.peers.get(X.id) === X.link) continue
      this.peers.set(X.id, X.link)
      for (const id of this.active) { const O = c.people.get(id); if (O && O.lastState) x.ctl(X, { t: 'via', f: id, m: { ...O.lastState, n: O.card.n || 'Guest' } }) }
    }
    // the other cells' voices and pictures, handed to my cell (the bridges themselves, and what they pass on)
    const ext = new Map()
    for (const B of x.people.values()) {
      if (B.remote || !x.linkUp(B) || (B.card.m && B.card.m.w)) continue    // (one that only waits is just a person of its cell)
      const tx = B.link.tx && B.link.tx[0]
      ext.set(B.id, { mic: B.mic || (tx && tx.receiver.track) || null, cam: B.cam || null, screen: B.screen || null, recv: tx ? tx.receiver : null })
      const p = c.remoteSeen(B.id, B.card.n); if (p) { p.st = { ...B.st }; this.origin.set(B.id, B.id) }
    }
    for (const [id, f] of x.fwd) {
      if (id === c.me || (c.people.get(id) && !c.people.get(id).remote)) continue
      const p = c.remoteSeen(id); if (!p) continue
      ext.set(id, { mic: f.mic || null, cam: f.cam || null, screen: f.screen || null, recv: f.recv || null })
    }
    c.ext = ext
    // what the other cells want from mine (their bridges ask in the bridge room), and what mine wants from them
    const need = new Set(); for (const X of x.people.values()) if (!X.remote) for (const it of X.fwdWant || []) need.add(it)
    c.extNeed = need
    const per = new Map()
    const direct = new Set()                                            // a bridge's own camera or screen: asked for straight
    const wantFrom = (it) => { const id = it.split(':')[0], via = this.origin.get(id); if (!via) return; if (via === id) { direct.add(it); return } const l = per.get(via) || []; if (!l.includes(it)) l.push(it); per.set(via, l) }
    for (const p of c.people.values()) if (p.remote && p.st.cam && p.iWatch) wantFrom(p.id)
    for (const p of c.people.values()) if (p.remote && p.st.screen) wantFrom(p.id + ':s')
    for (const T of c.people.values()) for (const it of T.fwdWant || []) { const o = c.people.get(it.split(':')[0]); if (o && o.remote) wantFrom(it) }
    x.extNeed = direct
    for (const X of x.people.values()) {
      if (X.remote || !x.linkUp(X)) continue
      const w = (per.get(X.id) || []).slice(0, 12)
      if (String(w) !== String(this.wantSent.get(X.id) || '')) { this.wantSent.set(X.id, w); x.ctl(X, { t: 'want-fwd', w }) }
    }
    x.forward(); c.mapFwd(); c.pickWatch(); c.forward()
  }
}
