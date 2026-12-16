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
  const all = (cards || []).filter((c) => c && c.i).sort(byJ)
  const comps = all.filter(canCarry)
  const pick = comps.find((c) => !c.h) || comps[0] || all[0]
  return pick ? pick.i : null
}
