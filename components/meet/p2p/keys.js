// Peer-to-peer Meet: the meeting key, made and shared by the devices themselves. Olexweb's server never sees it.
//
// Each device makes its own key pair when joining (the private half never leaves the device and can't be copied out of
// the browser). Olexweb signs the public half into the person's ticket, so the meeting point shows everyone a public key
// that Olexweb vouched for: nobody can pretend to be someone else to get the meeting key.
//
// One person, the "key keeper" (whoever has been in the meeting longest), makes the meeting key and gives it to each new
// person, sealed so only that person's device can open it. When anyone leaves, the keeper makes a new key and gives it
// to everyone still there, so a person who left (or was removed) can't follow the meeting any more. If the keeper leaves,
// the next longest-present person takes over and does the same.
//
// Pure Web Crypto (browser and Node), no other code.
const te = new TextEncoder()
export const b64u = (b) => { let s = ''; for (const x of new Uint8Array(b)) s += String.fromCharCode(x); return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '') }
export const unb64u = (s) => { const b = atob(String(s).replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((String(s).length + 3) % 4)); return Uint8Array.from(b, (c) => c.charCodeAt(0)) }
const EC = { name: 'ECDH', namedCurve: 'P-256' }

// this device's key pair; `pub` goes to Olexweb with the join (87 characters)
export async function deviceKey() {
  const kp = await crypto.subtle.generateKey(EC, false, ['deriveBits'])
  return { priv: kp.privateKey, pub: b64u(await crypto.subtle.exportKey('raw', kp.publicKey)) }
}

// a shared secret between two devices, for one purpose (who sends to whom, in which meeting)
// kept per device key (a big call's key keeper seals for hundreds of people at every change)
const pairs = new WeakMap()
function pairKey(myPriv, theirPub, info) {
  let m = pairs.get(myPriv); if (!m) pairs.set(myPriv, (m = new Map()))
  const id = info + '|' + theirPub
  if (!m.has(id)) { if (m.size > 4000) m.clear(); m.set(id, makePairKey(myPriv, theirPub, info).catch((e) => { m.delete(id); throw e })) }
  return m.get(id)
}
async function makePairKey(myPriv, theirPub, info) {
  const pub = await crypto.subtle.importKey('raw', unb64u(theirPub), EC, false, [])
  const bits = await crypto.subtle.deriveBits({ name: 'ECDH', public: pub }, myPriv, 256)
  const k = await crypto.subtle.importKey('raw', bits, 'HKDF', false, ['deriveKey'])
  return crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info: te.encode(info) }, k, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt'])
}
// seal a meeting key for one person: only their device can open it, and they can tell it came from this device
export async function sealFor(me, theirPub, { room, from, to }, payload) {
  const k = await pairKey(me.priv, theirPub, `olexweb-meet key ${room} ${from}>${to}`)
  const iv = crypto.getRandomValues(new Uint8Array(12))
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, k, te.encode(JSON.stringify(payload)))
  return b64u(iv) + '.' + b64u(ct)
}
export async function openFrom(me, theirPub, { room, from, to }, sealed) {
  try {
    const [iv, ct] = String(sealed).split('.')
    const k = await pairKey(me.priv, theirPub, `olexweb-meet key ${room} ${from}>${to}`)
    return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64u(iv) }, k, unb64u(ct))))
  } catch { return null }
}

// who keeps the key: the person here longest (earliest join time; the id breaks a tie), among people with a key
export function keeper(people) {
  let best = null
  for (const p of people) if (p && p.k && (!best || p.j < best.j || (p.j === best.j && p.i < best.i))) best = p
  return best
}
// a key's number: the round (1, 2, 3…) and a little of the keeper's id, so two people who both briefly think they're
// the keeper (a split network) never make two different keys with the same number
export function kidFor(epoch, keeperId) {
  let h = 0; for (const c of String(keeperId)) h = (h * 31 + c.charCodeAt(0)) & 0xffff
  return epoch * 65536 + h
}
export const epochOf = (kid) => Math.floor(kid / 65536)
export const newMeetingKey = () => b64u(crypto.getRandomValues(new Uint8Array(16)))
