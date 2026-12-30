// node meet-app/tools/check/muted-sound.mjs <meeting code> [site]  (STUCK=1: the fault also ignores being taken off; TALK=1: plain unmute then mute)
// Forced-leak test: a host and a guest, both muted. The host's browser is made to put a live microphone on its voice lane
// and to ignore taking it off (a fake fault). Pass = the guest plays none of it (and, with no fake fault, the host's own check takes it off).
import puppeteer from 'puppeteer-core'
const code = process.argv[2], base = process.argv[3] || 'http://meet.localhost:3100', stuck = process.env.STUCK === '1'
const args = ['--no-sandbox', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--autoplay-policy=no-user-gesture-required']
const wrap = () => { const O = window.RTCPeerConnection; window.__pcs = []; window.RTCPeerConnection = function (...a) { const pc = new O(...a); window.__pcs.push(pc); return pc }; window.RTCPeerConnection.prototype = O.prototype; Object.assign(window.RTCPeerConnection, O)
  const A = window.Audio; window.__auds = []; window.Audio = function (...a) { const el = new A(...a); window.__auds.push(el); return el }; window.Audio.prototype = A.prototype }
async function open(cookie, name) {
  const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', userDataDir: '/tmp/snd' + name + Date.now(), args })
  const p = await b.newPage(); await p.setViewport({ width: 1100, height: 800 }); await p.evaluateOnNewDocument(wrap)
  if (cookie) await p.setCookie(...cookie)
  await p.goto(base + '/' + code, { waitUntil: 'networkidle2' }); await new Promise((r) => setTimeout(r, 2000))
  return { b, p }
}
const clickText = (p, re) => p.evaluate((s) => { const b = [...document.querySelectorAll('button')].find((x) => new RegExp(s).test(x.textContent.trim())); if (b) { b.click(); return b.textContent.trim() } return null }, re)
const H = await open(null, 'h')
{ const i = await H.p.$('form.mt-lobby input'); await i.click({ clickCount: 3 }); await i.type('Bo Web'); await H.p.click('form.mt-lobby button.mt-go') }
await new Promise((r) => setTimeout(r, 6000))
const G = await open(null, 'g')
const inp = await G.p.$('form.mt-lobby input'); if (inp) { await inp.click({ clickCount: 3 }); await inp.type('Ada Web') }
await G.p.click('form.mt-lobby button.mt-go').catch(() => {}); console.log('guest joined')
await new Promise((r) => setTimeout(r, 15000))
const mic = (p) => p.evaluate(() => [...document.querySelectorAll('button')].map((b) => b.textContent.trim()).filter((t) => t === 'Mute' || t === 'Unmute'))
console.log('buttons host', await mic(H.p), 'guest', await mic(G.p))
// the fake fault on the host: a live microphone on the voice lane
if (process.env.TALK) { console.log('host presses', await clickText(H.p, '^Unmute$')); await new Promise((r) => setTimeout(r, 3000)) } else console.log('fault:', await H.p.evaluate(async (stuck) => {
  const s = await navigator.mediaDevices.getUserMedia({ audio: true }); const t = s.getAudioTracks()[0]; let n = 0
  for (const pc of window.__pcs) { if (pc.connectionState === 'closed') continue; for (const x of pc.getTransceivers()) if (x.mid === '0' && x.sender) {
    if (stuck) { const r = x.sender.replaceTrack.bind(x.sender); x.sender.replaceTrack = (v) => v ? r(v) : Promise.resolve() }
    await x.sender.replaceTrack(t); n++ } }
  return n + ' voice lanes given a live microphone'
}, stuck))
const out = (p, kind) => p.evaluate(async (kind) => { let by = 0; for (const pc of window.__pcs) { if (pc.connectionState === 'closed') continue; (await pc.getStats()).forEach((s) => { if (s.type === kind && s.kind === 'audio') by += s.bytesSent || s.bytesReceived || 0 }) } return by }, kind)
const heard = () => G.p.evaluate(() => window.__auds.filter((a) => a.srcObject && a.srcObject.getAudioTracks().some((t) => t.readyState === 'live')).map((a) => (a.muted ? 'muted' : 'PLAYING') + (a.paused ? '/paused' : '')))
let o0 = await out(H.p, 'outbound-rtp'), i0 = await out(G.p, 'inbound-rtp'), bad = 0
for (let k = 0; k < 6; k++) {
  await new Promise((r) => setTimeout(r, 2000))
  const o = await out(H.p, 'outbound-rtp'), i = await out(G.p, 'inbound-rtp'), h = await heard()
  const playing = h.filter((x) => x.startsWith('PLAYING')).length
  if (process.env.TALK) { if (k < 3 && !(i - i0 > 2000 && playing)) bad++; if (k === 2) { console.log('host presses', await clickText(H.p, '^Mute$')); await new Promise((r) => setTimeout(r, 1500)) } if (k > 3 && (i - i0 > 300 || playing)) bad++ } else if (i - i0 > 500 && playing) bad++
  console.log(`${2 * (k + 1)}s host sent +${o - o0} B, guest got +${i - i0} B, guest audio: ${JSON.stringify(h)}`); o0 = o; i0 = i
}
console.log('buttons host', await mic(H.p), 'guest', await mic(G.p))
console.log(bad ? 'FAIL: the guest played sound from a muted host' : 'PASS: nothing from the muted host was played')
await H.b.close(); await G.b.close()
