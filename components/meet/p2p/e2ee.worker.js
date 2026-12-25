// Peer-to-peer Meet: the encryption worker. Every piece of sound and picture is sealed here (SFrame, RFC 9605) before it
// leaves this device, and opened here when it arrives. Without the meeting key nothing can be heard or seen, even by a
// device that passes it on. Pieces that can't be opened are dropped, never played as noise.
//
// Each person seals with their own key made from the meeting key and their id, so two people never use the same key
// and number together. From the page: { t: 'me', id }, { t: 'key', kid, key } (a meeting key, base64url),
// { t: 'send', kid } (start sealing with this one), { t: 'forget', kid }. Browsers with RTCRtpScriptTransform give us
// the media through `rtctransform`; older Chrome sends { t: 'stream', readable, writable, side, peer, kind }.
import { deriveKey, seal, open } from './sframe.js'

const te = new TextEncoder()
const unb64u = (s) => { const b = atob(String(s).replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((String(s).length + 3) % 4)); return Uint8Array.from(b, (c) => c.charCodeAt(0)) }
let me = null, sendKid = null
const meeting = new Map()            // kid → raw meeting key
const derived = new Map()            // `${kid}:${person}` → Promise of the SFrame key
let ctr = Math.floor(Math.random() * 2 ** 24) * 2 ** 24   // never repeats for this person and key
const fresh = new Set()              // the lanes something arrived on (and could be opened)
const miss = new Set()               // people whose sound came sealed with a key this device doesn't have
const stats = { sealed: 0, opened: 0, dropped: 0, nokey: 0 }

async function personKey(kid, who) {
  const raw = meeting.get(kid)
  if (!raw) return null
  const id = kid + ':' + who
  if (!derived.has(id)) derived.set(id, (async () => {
    const base = await crypto.subtle.importKey('raw', raw, 'HKDF', false, ['deriveBits'])
    const bits = new Uint8Array(await crypto.subtle.deriveBits({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info: te.encode('olexweb-meet sender ' + who) }, base, 128))
    return deriveKey(bits, kid)
  })())
  return derived.get(id)
}

// VP8 needs its first bytes readable for the packets to be made (10 on a key frame, 3 otherwise); sound needs none
const clear = (frame, kind) => {
  if (kind !== 'video') return 0
  let mime = ''; try { mime = String((frame.getMetadata && frame.getMetadata().mimeType) || '').toLowerCase() } catch {}
  if (mime && !mime.includes('vp8')) return 0
  return frame.type === 'key' ? 10 : 3
}

function sender(kind) {
  return new TransformStream({
    async transform(frame, out) {
      if (sendKid == null || !me) { stats.nokey++; return }           // no key yet: send nothing rather than anything readable
      const k = await personKey(sendKid, me)
      if (!k) { stats.nokey++; return }
      const data = new Uint8Array(frame.data), n = Math.min(clear(frame, kind), data.length)
      const meta = data.subarray(0, n)
      const sealed = await seal(k, sendKid, ctr++, data.subarray(n), meta)
      const buf = new Uint8Array(n + sealed.length); buf.set(meta, 0); buf.set(sealed, n)
      frame.data = buf.buffer; stats.sealed++
      out.enqueue(frame)
    },
  })
}
function receiver(kind, peer, lane) {
  return new TransformStream({
    async transform(frame, out) {
      const data = new Uint8Array(frame.data)
      let n = Math.min(clear(frame, kind), data.length)
      const read = async () => { if (data.length <= n + 17) return null; try { return await open((kid) => { if (!meeting.has(Number(kid))) miss.add(peer); return personKey(Number(kid), peer) }, data.subarray(n), data.subarray(0, n)) } catch { return null } }
      let plain = await read()
      // some browsers don't say which format a picture is in, so the other side may have left a different start readable
      if (!plain && kind === 'video') { const was = n; for (n of [0, frame.type === 'key' ? 10 : 3]) if (n !== was && (plain = await read())) break }
      if (!plain) { stats.dropped++; return }
      const buf = new Uint8Array(n + plain.length); buf.set(data.subarray(0, n), 0); buf.set(plain, n)
      frame.data = buf.buffer; stats.opened++; if (lane) fresh.add(lane)
      out.enqueue(frame)
    },
  })
}
const hook = (readable, writable, o) => readable.pipeThrough(o.side === 'send' ? sender(o.kind) : receiver(o.kind, o.peer, o.lane)).pipeTo(writable).catch(() => {})

self.onrtctransform = (e) => { const t = e.transformer; hook(t.readable, t.writable, t.options || {}) }
self.onmessage = (e) => {
  const m = e.data || {}
  if (m.t === 'me') me = m.id
  else if (m.t === 'clock') setInterval(() => { self.postMessage({ t: 'tick', in: [...fresh], ...(miss.size ? { miss: [...miss] } : {}) }); fresh.clear(); miss.clear() }, m.ms)     // engine.js guard: which lanes got something since the last tick
  else if (m.t === 'key') { meeting.set(m.kid, unb64u(m.key)) }
  else if (m.t === 'send') sendKid = m.kid
  else if (m.t === 'forget') { meeting.delete(m.kid); for (const k of [...derived.keys()]) if (k.startsWith(m.kid + ':')) derived.delete(k) }
  else if (m.t === 'stream') hook(m.readable, m.writable, m)
  else if (m.t === 'stats') self.postMessage({ t: 'stats', ...stats })
}
