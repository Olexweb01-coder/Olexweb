// Peer-to-peer Meet: how much this device can do for the others (hub.js rules 2). A big call is carried by the people in
// it: whoever has a good line passes voices and pictures on to people who don't. So each device measures its own upload
// and says how many others it can carry. Fast computers carry most, phones on Wi-Fi a few; mobile data is protected.
export const PER_PERSON = 0.4                            // Mbps one carried person takes (voices, and a small picture)
export const HAND_MB = 60                                // a phone on mobile data lets others go first after passing on this much in one call
export const SAVER_MB = 15                               // the same for a device on Data saver

export function deviceKind() {
  const n = typeof navigator === 'undefined' ? {} : navigator, ua = String(n.userAgent || '')
  const mobile = !!(n.userAgentData && n.userAgentData.mobile) || /Android|iPhone|iPad|iPod|Mobile/i.test(ua) || (/Macintosh/.test(ua) && n.maxTouchPoints > 1)
  const c = n.connection || {}
  return { mobile, net: ['wifi', 'ethernet'].includes(c.type) ? 'wifi' : c.type === 'cellular' ? 'mobile' : '', save: !!c.saveData, slow: /2g|3g/.test(c.effectiveType || '') }
}
// up: measured upload in Mbps (null: not measured yet); ease: 0 to 3, how much this device had to slow down (engine.js)
export function slotsFor({ kind, saver, up, low = false, hidden = false, ease = 0 }) {
  if (saver || kind.save || low) return 0
  if (kind.mobile) return kind.net === 'wifi' && !hidden && up >= 2 && ease < 2 ? 3 : 0       // a phone only when it's surely on Wi-Fi and fast enough
  const u = up == null ? 3 : Math.min(12, Math.floor(up * 0.6 / PER_PERSON))
  return ease < 2 ? u : ease === 2 ? u >> 1 : u >> 2
}
// 0: can't help now. 1 to 3: may pass on voices to 2 others when the call needs it, 1 asked first (hub.js)
export function handFor({ kind, saver, low = false, hidden = false, passedMB = 0 }) {
  if (kind.slow || low || hidden) return 0
  if (saver || kind.save) return passedMB < SAVER_MB ? 2 : 3
  return kind.mobile ? (passedMB < HAND_MB ? 1 : 2) : 0
}

// The upload test: a few small random packets to Meet's own address, nothing kept there. A slow line stops after 96 KB.
let last = null
export const forgetSpeed = () => { last = null }
export async function uploadSpeed(url = '/api/meet/p2p/speed') {
  if (last && Date.now() - last.at < 10 * 60_000) return last.up
  const send = async (kb) => {
    const b = new Uint8Array(kb * 1024); for (let k = 0; k < b.length; k += 65536) crypto.getRandomValues(b.subarray(k, Math.min(b.length, k + 65536)))
    const t = performance.now(), r = await fetch(url, { method: 'POST', body: b, credentials: 'same-origin', headers: { 'Content-Type': 'application/octet-stream' }, signal: AbortSignal.timeout ? AbortSignal.timeout(15_000) : undefined })
    if (r.status === 429) throw Object.assign(new Error('busy'), { busy: true })
    if (!r.ok) throw new Error('no answer')
    return (performance.now() - t) / 1000
  }
  const rtt = await send(1)                              // (the connection is already open from joining)
  const rate = (kb, t) => kb * 8.192 / 1000 / Math.max(0.01, t - rtt)
  let up = rate(96, await send(96))
  if (up > 1.2) up = Math.max(up, rate(640, await send(640)))
  last = { at: Date.now(), up }
  return up
}
