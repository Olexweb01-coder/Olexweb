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
// the bridge. If the bridge leaves, the cell picks the next one within seconds and it joins the bridge room.
import { P2PCall } from './engine.js'

const ACTIVE = (st) => !!(st && (st.mic || st.cam || st.screen || st.hand))

export class Bridge {
  constructor(cell) {
    this.cell = cell; this.x = null; this.origin = new Map(); this.active = new Set(); this.peers = new Set(); this.wantSent = new Map()
    cell.onOut = (O, m, to) => this.out(O, m, to)
    this.timer = setInterval(() => this.tick(), 700)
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
    const ev = c.info.event, want = !!(ev && ev.bridge && c.amBridge && c.cells > 1 && c.wsUp)
    if (want && !this.x) this.open()
    else if (!want && this.x && !c.amBridge) this.close()
    if (this.x) this.sync()
  }
  open() {
    const c = this.cell, ev = c.info.event
    const info = { signal: c.info.signal, room: ev.bridge.room, ticket: ev.bridge.ticket, identity: c.me, seat: c.info.seat, host: false, speaker: true, relay: c.info.relay, video: true, cohosts: [] }
    const x = this.x = new P2PCall({ info, dev: c.dev, name: c.name, code: c.code, quiet: true, lanes: true, onUpdate: () => {}, onEvent: (t, d) => { if (t === 'left' && d && d.id) this.bridgeLeft(d.id) } })
    x.onIn = (O, m, to, via) => this.in(O, m, to, via)
    x.start({ mic: false }).catch(() => {})
  }

  // ---------- my cell → the other cells ----------
  out(O, m, to) {
    const x = this.x; if (!x || !m || typeof m !== 'object') return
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
    if (to) this.cell.inTo(O, to, m); else this.cell.inject(O, m)
  }
  bridgeLeft(id) {                                                       // another cell's bridge left: its people come back with the next one
    for (const [O, via] of this.origin) if (via === id) { this.origin.delete(O); this.cell.dropRemote(O) }
    this.cell.dropRemote(id); this.peers.delete(id)
  }

  // ---------- voices, pictures and wishes, every 0.7 s ----------
  sync() {
    const c = this.cell, x = this.x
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
      if (X.remote || !x.linkUp(X) || this.peers.has(X.id)) continue
      this.peers.add(X.id)
      for (const id of this.active) { const O = c.people.get(id); if (O && O.lastState) x.ctl(X, { t: 'via', f: id, m: { ...O.lastState, n: O.card.n || 'Guest' } }) }
    }
    // the other cells' voices and pictures, handed to my cell (the bridges themselves, and what they pass on)
    const ext = new Map()
    for (const B of x.people.values()) {
      if (B.remote || !x.linkUp(B)) continue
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
