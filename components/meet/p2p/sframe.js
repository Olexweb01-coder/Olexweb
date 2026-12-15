// SFrame (RFC 9605), cipher suite AES_128_GCM_SHA256_128 (0x0004): seals each piece of sound or picture on the
// sender's device so only people holding the meeting key can open it. Devices that pass it on can't read it.
// Plain Web Crypto, so the same code runs in the browser's encryption worker and in Node for tests (RFC test vector).
const SUITE = 0x0004, NK = 16, NN = 12
const te = new TextEncoder()
const u64 = (n) => { const b = new Uint8Array(8); let v = BigInt(n); for (let i = 7; i >= 0; i--) { b[i] = Number(v & 0xffn); v >>= 8n } return b }
const cat = (...a) => { const out = new Uint8Array(a.reduce((n, x) => n + x.length, 0)); let o = 0; for (const x of a) { out.set(x, o); o += x.length } return out }

async function hkdf(base, label, len) {
  const k = await crypto.subtle.importKey('raw', base, 'HKDF', false, ['deriveBits'])
  return new Uint8Array(await crypto.subtle.deriveBits({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info: label }, k, len * 8))
}
// the key and salt for one key id (HKDF-Extract with an empty salt, then Expand with the RFC's labels)
export async function deriveKey(baseKey, kid) {
  const tail = cat(u64(kid), new Uint8Array([SUITE >> 8, SUITE & 0xff]))
  const key = await hkdf(baseKey, cat(te.encode('SFrame 1.0 Secret key '), tail), NK)
  const salt = await hkdf(baseKey, cat(te.encode('SFrame 1.0 Secret salt '), tail), NN)
  return { raw: key, salt, key: await crypto.subtle.importKey('raw', key, 'AES-GCM', false, ['encrypt', 'decrypt']) }
}
// big-endian, shortest form
const minBytes = (n) => { const out = []; let v = BigInt(n); do { out.unshift(Number(v & 0xffn)); v >>= 8n } while (v > 0n); return out }
export function encodeHeader(kid, ctr) {
  let first = 0; const extra = []
  if (kid < 8) first |= Number(kid) << 4; else { const b = minBytes(kid); first |= 0x80 | ((b.length - 1) << 4); extra.push(...b) }
  if (ctr < 8) first |= Number(ctr); else { const b = minBytes(ctr); first |= 0x08 | (b.length - 1); extra.push(...b) }
  return new Uint8Array([first, ...extra])
}
export function decodeHeader(buf) {
  const f = buf[0]; let o = 1, kid, ctr
  const read = (n) => { let v = 0n; for (let i = 0; i < n; i++) v = (v << 8n) | BigInt(buf[o + i]); o += n; return v }
  kid = f & 0x80 ? read(((f >> 4) & 7) + 1) : BigInt((f >> 4) & 7)
  ctr = f & 0x08 ? read((f & 7) + 1) : BigInt(f & 7)
  if (o > buf.length) throw new Error('short')
  return { kid, ctr, len: o }
}
const nonce = (salt, ctr) => { const n = salt.slice(); const c = u64(ctr); for (let i = 0; i < 8; i++) n[NN - 8 + i] ^= c[i]; return n }

// seal: header + ciphertext (tag included). `meta` is extra data that is checked but not hidden (here: the unencrypted
// codec bytes some video packetizers need to see)
export async function seal(k, kid, ctr, plain, meta = new Uint8Array(0)) {
  const header = encodeHeader(kid, ctr)
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv: nonce(k.salt, ctr), additionalData: cat(header, meta), tagLength: 128 }, k.key, plain))
  return cat(header, ct)
}
export async function open(getKey, data, meta = new Uint8Array(0)) {
  const h = decodeHeader(data)
  const k = await getKey(h.kid)
  if (!k) return null
  const header = data.subarray(0, h.len)
  try { return new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: nonce(k.salt, h.ctr), additionalData: cat(header, meta), tagLength: 128 }, k.key, data.subarray(h.len))) } catch { return null }
}
export { cat }
