// Peer-to-peer Meet: hubs, for calls of 9 to 50 people. Phones (and anyone on Data saver) link to ONE computer, their
// "hub", instead of to everyone: their upload is a single voice whatever the size of the call, and they keep one link
// instead of up to 49. Computers ("core") stay linked to each other directly. Each hub passes on:
//   to its phones: the voices of the few people talking most recently (from anywhere in the call) and the cameras or
//                  screen each phone asked for;
//   to other computers: its own phones' voices and the cameras they asked for.
// A hub is a member of the meeting with the meeting key, so it opens what it passes on and seals it again with its own
// key: nothing leaves any device unsealed, and the meeting point still sees no sound or picture.
//
// Every device works the roles out for itself from the same list (the meeting point's), so they all agree without
// talking. Pure functions, no browser code (tested in Node).
export const HUB_FROM = 9          // hubs start when the call has this many people
export const MESH_MAX = 50         // up to here every computer links to every other computer; above, a tree (below)
export const PER_HUB = 8           // phones one computer carries (up to 50 people)
export const CORE_MAX = 10         // above 50 people: the computers linked to each other at the top of the tree
export const KIDS_C = 6            // above 50: computers one computer carries…
export const FAN = 12              // …and everyone it carries, phones included
export const FWD_AUDIO = 5         // voices a hub passes on over one link (the most recent talkers)
export const FWD_VIDEO = 2         // cameras or screens a hub passes on over one link
export const LIMITS = { HUB_FROM, MESH_MAX, PER_HUB, CORE_MAX, KIDS_C, FAN }   // (tests pass smaller ones)

const byJ = (a, b) => (a.j || 0) - (b.j || 0) || (a.i < b.i ? -1 : a.i > b.i ? 1 : 0)
const hostFirst = (a, b) => (b.h ? 1 : 0) - (a.h ? 1 : 0) || byJ(a, b)
// a stable score per device and carrier (when a carrier comes or goes, mostly only its own devices move)
function score(a, b) { let h = 2166136261; for (const c of a + '|' + b) { h ^= c.charCodeAt(0); h = Math.imul(h, 16777619) } return h >>> 0 }
export const canCarry = (card) => !!(card && card.m && card.m.c === 'h')
const best = (who, list, ok) => list.map((h) => [h, score(who, h)]).sort((x, y) => y[1] - x[1]).find(([h]) => ok(h))

// cards: everyone in the call, this device included ({ i, j, h, m }). Returns who carries whom:
//   core: linked to each other directly; parent: who carries each other device; hubs: devices carrying someone.
//   Up to 50 people every computer is core and phones hang off one computer each. Above 50 a tree: CORE_MAX computers
//   (the host first) at the top, other computers carried level by level (each carries up to KIDS_C computers), phones
//   carried by any computer with room, nearest the top first. stuck: nobody can carry (all phones): the call moves to LiveKit.
export function roles(cards, L = LIMITS) {
  if (newRules(cards)) return rolesBySpeed(cards, L)
  const { HUB_FROM, MESH_MAX, PER_HUB, CORE_MAX, KIDS_C, FAN } = L
  const R = { on: false, tree: false, stuck: false, core: new Set(), parent: new Map(), hubs: new Set() }
  const all = (cards || []).filter((c) => c && c.i)
  if (all.length < HUB_FROM) return R
  const comps = all.filter(canCarry).sort(all.length > MESH_MAX ? hostFirst : byJ), phones = all.filter((c) => !canCarry(c)).sort(byJ)
  if (all.length <= MESH_MAX) {
    if (!comps.length || !phones.length) return R
    R.on = true
    const load = new Map()
    for (const c of comps) R.core.add(c.i)
    for (const s of phones) {
      const pick = best(s.i, comps.map((c) => c.i), (h) => (load.get(h) || 0) < PER_HUB)
      if (pick) { R.parent.set(s.i, pick[0]); load.set(pick[0], (load.get(pick[0]) || 0) + 1) } else R.core.add(s.i)   // no room: links to all computers itself
    }
  } else {
    if (!comps.length) { R.stuck = true; return R }
    R.on = true; R.tree = true
    const kidsC = new Map(), kids = new Map(), level = new Map()
    let parents = comps.slice(0, CORE_MAX).map((c) => c.i)
    for (const id of parents) { R.core.add(id); level.set(id, 0) }
    let rest = comps.slice(CORE_MAX), lv = 0
    while (rest.length) {
      const next = []
      lv++
      const room = parents.length * KIDS_C, now = rest.slice(0, room)
      for (const c of now) {
        const pick = best(c.i, parents, (h) => (kidsC.get(h) || 0) < KIDS_C)
        R.parent.set(c.i, pick[0]); kidsC.set(pick[0], (kidsC.get(pick[0]) || 0) + 1); kids.set(pick[0], (kids.get(pick[0]) || 0) + 1)
        level.set(c.i, lv); next.push(c.i)
      }
      rest = rest.slice(room); parents = next
    }
    const ids = comps.map((c) => c.i).sort((a, b) => level.get(a) - level.get(b))
    if (phones.length > ids.length * FAN * 2) { R.stuck = true }   // far too many phones for the computers: LiveKit
    for (const s of phones) {
      let pick = null
      for (let l = 0; l <= lv && !pick; l++) pick = best(s.i, ids.filter((h) => level.get(h) === l), (h) => (kids.get(h) || 0) < FAN)
      const p = pick ? pick[0] : ids.reduce((a, b) => ((kids.get(b) || 0) < (kids.get(a) || 0) ? b : a))   // all full: the least busy one
      R.parent.set(s.i, p); kids.set(p, (kids.get(p) || 0) + 1)
    }
  }
  for (const p of R.parent.values()) R.hubs.add(p)
  return R
}
export const isCore = (R, a) => !R || !R.on || R.core.has(a)
// do a and b link directly?
export function linked(R, a, b) {
  if (!R || !R.on) return true
  if (R.core.has(a) && R.core.has(b)) return true
  return R.parent.get(a) === b || R.parent.get(b) === a
}
// does their link carry passed-on voices and pictures (extra lanes)?
export const slotted = (R, a, b) => !!(R && R.on && (R.hubs.has(a) || R.hubs.has(b)) && linked(R, a, b))
function up(R, x) { const out = [x]; for (let k = 0; k < 12 && R.parent.has(x); k++) { x = R.parent.get(x); out.push(x) } return out }
// the next device on the way from me to someone (them, if we're linked)
export function nextHop(R, me, to) {
  if (!R || !R.on) return to
  if (linked(R, me, to)) return to
  const path = up(R, to), k = path.indexOf(me)
  if (k > 0) return path[k - 1]                          // they're below me
  if (!R.core.has(me)) return R.parent.get(me) || null   // up towards the top
  return path[path.length - 1]                           // across the top to the computer above them
}
// keep what's already placed if still wanted, fill free places with the rest (so a lane doesn't flip back and forth)
export function place(current, wanted, n) {
  const out = new Array(n).fill(null), want = wanted.slice(0, n), left = new Set(want)
  for (let k = 0; k < n; k++) if (current[k] != null && left.has(current[k])) { out[k] = current[k]; left.delete(current[k]) }
  for (let k = 0; k < n && left.size; k++) if (out[k] == null) { const x = left.values().next().value; out[k] = x; left.delete(x) }
  return out
}
// a big event (over 400 people, several cells): the one device in each cell that links with the other cells' bridges.
// A computer (not the host's, who is busy enough, unless it's the only one), the longest here; every device in the
// cell picks the same one.
export function electBridge(cards) {
  if (newRules(cards)) { const c = carriers(cards)[0]; if (c) return c.i }
  const all = (cards || []).filter((c) => c && c.i).sort(byJ)
  const comps = all.filter(canCarry)
  const pick = comps.find((c) => !c.h) || comps[0] || all[0]
  return pick ? pick.i : null
}

// ---------- who carries whom, by measured speed (rules 2) ----------
// Every device says how many others it can carry (meta: { c, v: 2, u, r }):
//   u: 0 to 12, from its measured upload (engine.js slotsFor). Computers, and phones on Wi-Fi (3 at most). Anyone on
//      mobile data, on Data saver or with a slow line says 0: carried by others, and helping only as r says.
//   r: may pass on voices to 2 others, only when the call has no better way. 1: a phone on mobile data. 2: a device on Data
//      saver, or a phone that has passed on its share. 3: a device on Data saver that has passed on its (small) share.
// These rules are used when every device in the call has them; while one older page is in the call, everyone keeps the
// older rules above, so all devices always agree. Whole-number arithmetic only: the Android app gets the same answers.
export const SLOTS_MAX = 12, CORE_BY_SPEED = 6, STRETCH = 2
export const newRules = (cards) => { let some = false; for (const c of cards || []) if (c && c.i && c.m) { if (!(c.m.v >= 2)) return false; some = true } return some }
export function hid(x) { let h = 2166136261; for (let k = 0; k < x.length; k++) { h ^= x.charCodeAt(k); h = Math.imul(h, 16777619) } return h | 0 }
function mix(a, b, k) {
  let h = a ^ Math.imul(b, 0x9e3779b1) ^ Math.imul(k, 0x85ebca6b)
  h ^= h >>> 16; h = Math.imul(h, 0x85ebca6b); h ^= h >>> 13; h = Math.imul(h, 0xc2b2ae35); h ^= h >>> 16
  return h >>> 0
}
// a carrier with twice the room is picked twice as often; when one comes or goes, mostly only its own devices move
function pull(a, b, room) { let m = 0; for (let k = 0; k < room; k++) { const x = mix(a, b, k); if (x > m) m = x } return m }
const slots = (c) => { const u = c && c.m && Number.isInteger(c.m.u) ? c.m.u : 0; return u < 2 ? 0 : Math.min(SLOTS_MAX, u) }
const tier = (c) => (!c.m || c.m.c !== 'h' ? 3 : c.m.u >= 8 ? 0 : c.m.u >= 4 ? 1 : 2)
const byTierAll = (a, b) => (slots(b) ? 1 : 0) - (slots(a) ? 1 : 0) || (slots(a) ? byTier(a, b) : byJ(a, b))
const byTier = (a, b) => (a.h ? 1 : 0) - (b.h ? 1 : 0) || tier(a) - tier(b) || byJ(a, b)
// everyone able to carry, best first: strong computers, then slower ones, then phones on Wi-Fi; the host last (the
// host's upload is for the host's own voice and screen)
export const carriers = (cards) => (cards || []).filter((c) => c && c.i && slots(c)).sort(byTier)

// x: short names (hid) of up to 6 devices this one can't reach directly (engine.js): the two then never have to link
const cant = (a, b, ids) => !!((Array.isArray(a.m && a.m.x) && a.m.x.includes(ids.get(b.i))) || (Array.isArray(b.m && b.m.x) && b.m.x.includes(ids.get(a.i))))
// who helps first when a call is short of room: phones on mobile data, computers with a slow line, then phones on Data saver
// (and phones that have already passed on their share), then those that have used their Data saver share too
const handTurn = (c) => { const r = c.m ? c.m.r : 0; return r === 1 ? 0 : r === 2 ? 2 : r === 3 ? 3 : c.m && c.m.c === 'h' ? 1 : 9 }
const HAND = 2                                                          // what a phone on mobile data carries when it has to
function rolesBySpeed(cards, L) {
  const R = { v: 2, on: false, tree: false, short: false, core: new Set(), parent: new Map(), hubs: new Set(), level: new Map(), room: new Map() }
  const all = (cards || []).filter((c) => c && c.i).sort(byJ), n = all.length
  const ids = new Map(all.map((c) => [c.i, hid(c.i)])), of = new Map(all.map((c) => [c.i, c])), kids = new Map()
  const broken = all.some((c) => c.m && Array.isArray(c.m.x) && c.m.x.length)
  const meets = (x, h) => !broken || !cant(of.get(x), of.get(h), ids)
  const give = (x, p) => { R.parent.set(x, p); R.hubs.add(p); kids.set(p, (kids.get(p) || 0) + 1) }
  const free = (h) => R.room.get(h) - (kids.get(h) || 0)
  const pick = (x, list, ok) => { let b = null, m = -1; for (const h of list) { if (h === x || !ok(h) || !meets(x, h)) continue; const s = pull(ids.get(x), ids.get(h), R.room.get(h)); if (s > m) { m = s; b = h } } return b }
  // everyone's full: whoever is the least over (kids / room, compared without fractions)
  const least = (x, list) => { let a = null; for (const h of list) if (h !== x && meets(x, h) && (a == null || (kids.get(h) || 0) * R.room.get(a) < (kids.get(a) || 0) * R.room.get(h))) a = h; return a || list[0] }
  // devices that should all link to each other, minus the ones that can't reach some of the others (they get a carrier)
  const mesh = (list) => {
    if (!broken) return [list, []]
    const inn = [...list], out = []
    for (;;) {
      let w = -1, most = 0
      for (let k = 0; k < inn.length; k++) { let bad = 0; for (const o of inn) if (o !== inn[k] && cant(inn[k], o, ids)) bad++; if (bad && bad >= most) { most = bad; w = k } }   // the one missing the most (the latest of equals)
      if (w < 0) return [inn, out]
      out.push(inn.splice(w, 1)[0])
    }
  }
  const pool = carriers(all)

  if (n < L.HUB_FROM) {
    // a small call: everyone links to everyone. Two people who can't reach each other hear each other through a third.
    if (n < 3 || !broken) return R
    const [inn, out] = mesh(all.slice().sort((a, b) => byTierAll(a, b)))
    if (!out.length) return R
    R.on = true
    for (const c of inn) { R.core.add(c.i); R.level.set(c.i, 0); R.room.set(c.i, slots(c) || HAND) }
    const hs = inn.map((c) => c.i)
    for (const c of out) { const p = pick(c.i, hs, (h) => free(h) > 0) || least(c.i, hs); give(c.i, p) }
    return R
  }

  if (n <= L.MESH_MAX) {
    // up to 50: computers link to each other directly, phones hang off the ones with a good line. When those are short of
    // room, phones on Wi-Fi join in. Not enough even then: the tree below, whatever the size.
    let phones = all.filter((c) => !canCarry(c))
    if (!phones.length && !broken) return R
    const [comps, out] = mesh(all.filter(canCarry))
    phones = phones.concat(out).sort(byJ)
    const list = comps.filter(slots).sort(byTier); let room = list.reduce((k, c) => k + Math.min(L.PER_HUB, slots(c)), 0)
    if (!broken) for (const c of pool) if (!canCarry(c) && phones.length > room && comps.length < 12) { comps.push(c); list.push(c); phones = phones.filter((x) => x !== c); room += slots(c) }
    // never just one: if it dropped, everyone it carries would wait for a new list. A phone stands by as the second.
    if (list.length === 1 && phones.length > 1) for (let turn = 0, c; turn < 4 && list.length < 2; turn++) if ((c = phones.find((x) => !x.h && handTurn(x) === turn && meets(x.i, list[0].i))) || (turn === 1 && (c = comps.find((x) => !x.h && !slots(x))))) { if (!comps.includes(c)) comps.push(c); list.push(c); phones = phones.filter((x) => x !== c) }
    if (list.length && phones.length <= room * STRETCH) {
      R.on = true
      for (const c of comps) { R.core.add(c.i); R.level.set(c.i, 0) }
      for (const c of list) R.room.set(c.i, Math.min(L.PER_HUB, slots(c) || 1) * (phones.length > room ? STRETCH : 1))
      const hs = list.map((c) => c.i)
      for (const s of phones) give(s.i, pick(s.i, hs, (h) => free(h) > 0) || least(s.i, hs))
      return R
    }
  }

  // above 50: a tree. As many carriers as the call needs (counted in steps of 16 people, so it doesn't change with every
  // arrival), best first: 6 at the top linked to each other, the rest carried level by level, everyone else spread over
  // all of them by how much each can carry.
  const need = Math.ceil(n / 16) * 16, total = pool.reduce((k, c) => k + slots(c), 0)
  let use = pool, times = 1
  if (total < need) {
    times = STRETCH                                                     // short of room: each carries up to twice as many (pictures shrink first)
    let room = total * STRETCH
    if (room < need) {                                                  // still short (nearly everyone on mobile data): phones pass on voices to two others each, only as many as needed
      R.short = true
      use = pool.slice()
      for (let turn = 0; turn < 4; turn++) for (const c of all) if (room < need + 2 && !slots(c) && !c.h && handTurn(c) === turn) { use.push(c); room += HAND }
    }
  } else { let k = 0, room = 0; const want = need + (need >> 3); while (k < pool.length && room < want) room += slots(pool[k++]); use = pool.slice(0, Math.max(k, Math.min(pool.length, CORE_BY_SPEED))) }
  if (!use.length) use = all.filter((c) => !c.h).slice(0, 1 + (n >> 1))   // nobody offered: the longest here do it
  R.on = true; R.tree = true
  const strong = use.filter((c) => slots(c) > 2).length
  const [top, lower] = mesh(use.slice(0, Math.min(CORE_BY_SPEED, L.CORE_MAX, use.length, Math.max(strong, 3))))
  const order = [...top, ...lower, ...use.filter((c) => !top.includes(c) && !lower.includes(c))]
  order.forEach((c, k) => {
    let room = slots(c) ? slots(c) * times : HAND
    if (c === use[0] && n > 300) room = 2                                // a big event's bridge (electBridge): it has the other groups to serve
    else if (k < top.length) room = Math.max(2, room - 3)                 // the top: some of its upload goes to the others up there
    R.room.set(c.i, room)
  })
  for (const c of top) { R.core.add(c.i); R.level.set(c.i, 0) }
  const forC = (h) => (R.short ? R.room.get(h) : (R.room.get(h) + 1) >> 1)   // half of each one's room is for other carriers
  let above = top.map((c) => c.i), k = top.length, lv = 0
  while (k < order.length) {
    lv++
    const next = [], spots = above.reduce((m, h) => m + forC(h), 0)
    for (const end = Math.min(order.length, k + spots); k < end; k++) {
      const x = order[k].i, p = pick(x, above, (h) => (kids.get(h) || 0) < forC(h)) || least(x, above)
      give(x, p); R.level.set(x, lv); next.push(x)
    }
    above = next
  }
  const hs = order.map((c) => c.i), tops = top.map((c) => c.i)
  const rest = all.filter((c) => !R.level.has(c.i)).sort(hostFirst)       // the host first, straight under the top
  for (const c of rest) give(c.i, (c.h && pick(c.i, tops, (h) => free(h) > 0)) || pick(c.i, hs, (h) => free(h) > 0) || least(c.i, hs))
  return R
}
// who else could carry this device, best first: only carriers nearer the top than it is, so a detour can never go in a circle
export function backups(R, x) {
  if (!R || R.v !== 2 || !R.on || !R.parent.has(x)) return []
  const mine = R.level.has(x) ? R.level.get(x) : Infinity, a = hid(x), p = R.parent.get(x)
  return [...R.room.keys()].filter((h) => h !== x && h !== p && R.level.get(h) < mine && !up(R, h).includes(x)).map((h) => [h, pull(a, hid(h), R.room.get(h))]).sort((c, d) => d[1] - c[1] || (c[0] < d[0] ? -1 : 1)).map(([h]) => h)
}
// a device's carrier stopped working and another took it on: both use this until the list changes who carries it
export const canTake = (R, x, h) => backups(R, x).includes(h)
