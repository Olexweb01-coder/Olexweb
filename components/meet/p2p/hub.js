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
export const PER_HUB = 8           // phones one computer carries
export const FWD_AUDIO = 5         // voices a hub passes on over one link (the most recent talkers)
export const FWD_VIDEO = 2         // cameras or screens a hub passes on over one link

const byJ = (a, b) => (a.j || 0) - (b.j || 0) || (a.i < b.i ? -1 : a.i > b.i ? 1 : 0)
// a stable score per phone and hub (when a hub comes or goes, only its own phones move)
function score(a, b) { let h = 2166136261; for (const c of a + '|' + b) { h ^= c.charCodeAt(0); h = Math.imul(h, 16777619) } return h >>> 0 }
export const canCarry = (card) => !!(card && card.m && card.m.c === 'h')

// cards: everyone in the call, this device included ({ i, j, m }). Returns who carries whom.
export function roles(cards) {
  const R = { on: false, hubs: new Set(), hubOf: new Map() }
  const all = (cards || []).filter((c) => c && c.i)
  if (all.length < HUB_FROM) return R
  const hubs = all.filter(canCarry).sort(byJ), spokes = all.filter((c) => !canCarry(c)).sort(byJ)
  if (!hubs.length || !spokes.length) return R
  R.on = true
  const load = new Map()
  for (const s of spokes) {
    const pick = hubs.map((h) => [h.i, score(s.i, h.i)]).sort((x, y) => y[1] - x[1]).find(([h]) => (load.get(h) || 0) < PER_HUB)
    if (pick) { R.hubOf.set(s.i, pick[0]); load.set(pick[0], (load.get(pick[0]) || 0) + 1) }   // no room left: links to all computers itself
  }
  for (const h of hubs) if (load.get(h.i)) R.hubs.add(h.i)
  return R
}
// do a and b link directly?
export function linked(R, a, b) {
  if (!R || !R.on) return true
  const ha = R.hubOf.get(a), hb = R.hubOf.get(b)
  if (ha === undefined && hb === undefined) return true
  return ha === b || hb === a
}
// does their link carry passed-on voices and pictures (extra lanes)?
export const slotted = (R, a, b) => !!(R && R.on && (R.hubs.has(a) || R.hubs.has(b)) && linked(R, a, b))
// who passes on what this device gets from someone it isn't linked to
export function forwarderFor(R, me, other) {
  if (!R || !R.on) return null
  const mine = R.hubOf.get(me)
  if (mine !== undefined) return mine                    // a phone: everything comes through its hub
  const theirs = R.hubOf.get(other)
  return theirs === undefined ? null : theirs            // a computer: a phone's hub
}
// keep what's already placed if still wanted, fill free places with the rest (so a lane doesn't flip back and forth)
export function place(current, wanted, n) {
  const out = new Array(n).fill(null), want = wanted.slice(0, n), left = new Set(want)
  for (let k = 0; k < n; k++) if (current[k] != null && left.has(current[k])) { out[k] = current[k]; left.delete(current[k]) }
  for (let k = 0; k < n && left.size; k++) if (out[k] == null) { const x = left.values().next().value; out[k] = x; left.delete(x) }
  return out
}
