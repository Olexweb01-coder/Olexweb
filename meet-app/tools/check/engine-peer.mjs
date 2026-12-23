// The browser's answers for the app's engine test (EngineTest): Meet's own engine.js pieces on the same inputs.
import { readFileSync } from 'node:fs'
const src = readFileSync(new URL('../../../components/meet/p2p/engine.js', import.meta.url), 'utf8')
const take = (name) => { const a = src.indexOf((src.includes('async function ' + name) ? 'async function ' : 'function ') + name); let d = 0, i = src.indexOf('{', a); for (; i < src.length; i++) { if (src[i] === '{') d++; else if (src[i] === '}' && --d === 0) break } return src.slice(a, i + 1) }
const b64 = (u8) => { let x = ''; for (let i = 0; i < u8.length; i += 8192) x += String.fromCharCode(...u8.subarray(i, i + 8192)); return btoa(x) }
const tuneOpus = new Function(take('tuneOpus') + '; return tuneOpus')()
const packSdp = new Function('b64', take('packSdp') + '; return packSdp')(b64)
const unpackSdp = new Function(take('unpackSdp') + '; return unpackSdp')()
const fpOf = new Function(take('fpOf') + '; return fpOf')()
const job = JSON.parse(readFileSync(process.argv[2], 'utf8'))
const out = { opus: job.opus.map(([s, k]) => tuneOpus(s, k)), packed: [], unpacked: [], fp: [] }
for (const s of job.pack) out.packed.push(await packSdp(s))
for (const z of job.unpack) out.unpacked.push(await unpackSdp({ z }))
for (const k of job.fp) out.fp.push(await fpOf(k))
// the safety code, as P2PCall.safetyCode makes it
const all = job.safety.keys.filter((x) => x[1]).map((x) => x[0] + ':' + x[1]).sort()
const b = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('olexweb-meet safety ' + job.safety.room + '\n' + all.join('\n'))))
const groups = []; for (let i = 0; i < 4; i++) groups.push(String(((b[3 * i] << 16) | (b[3 * i + 1] << 8) | b[3 * i + 2]) % 100000).padStart(5, '0'))
out.safety = groups.join(' ')
console.log(JSON.stringify(out))
