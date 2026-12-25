// signs a test command the way lib/meet/p2p.js signCmd does, for KeysTest
import crypto from 'node:crypto'
const ecdh = crypto.createECDH('prime256v1'); ecdh.generateKeys()
const raw = ecdh.getPublicKey(), d = ecdh.getPrivateKey()
const key = crypto.createPrivateKey({ key: { kty: 'EC', crv: 'P-256', d: d.toString('base64url'), x: raw.subarray(1, 33).toString('base64url'), y: raw.subarray(33, 65).toString('base64url') }, format: 'jwk' })
const s = JSON.stringify({ c: 'abc-defg-hij', t: Date.now(), f: 'h_x', x: { t: 'mute', m: { t: 'mute' }, to: null } })
const out = []
for (let k = 0; k < 20; k++) out.push({ s, sig: crypto.sign('sha256', Buffer.from(s), { key, dsaEncoding: 'ieee-p1363' }).toString('base64url') })
console.log(JSON.stringify({ pub: raw.toString('base64url'), out }))
