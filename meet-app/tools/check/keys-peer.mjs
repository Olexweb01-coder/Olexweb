// The browser's side of the key test (app test KeysTest): Meet's own keys.js in Node.
// seal <phone pub> -> {pub, jwk, sealed}     open <jwk> <phone pub> <sealed> -> the payload
import { sealFor, openFrom, b64u, kidFor, keeper } from '../../../components/meet/p2p/keys.js'
const EC = { name: 'ECDH', namedCurve: 'P-256' }
const [cmd, a, b, c] = process.argv.slice(2)
const ids = { room: 'abc-defg-hij', from: 'g_2', to: 'h_1' }
if (cmd === 'seal') {
  const kp = await crypto.subtle.generateKey(EC, true, ['deriveBits'])
  const me = { priv: kp.privateKey, pub: b64u(await crypto.subtle.exportKey('raw', kp.publicKey)) }
  console.log(JSON.stringify({ pub: me.pub, jwk: await crypto.subtle.exportKey('jwk', kp.privateKey), sealed: await sealFor(me, a, ids, { kid: 65537, key: 'secret-key' }), kid: kidFor(3, 'h_1-x'), keeper: keeper([{ i: 'b', j: 5, k: 'x' }, { i: 'a', j: 5, k: 'y' }, { i: 'c', j: 1 }]).i }))
} else {
  const priv = await crypto.subtle.importKey('jwk', JSON.parse(a), EC, false, ['deriveBits'])
  console.log(JSON.stringify(await openFrom({ priv }, b, { room: ids.room, from: 'h_1', to: 'g_2' }, c)))
}
