'use client'
// Olexweb Meet's audio and video effects, run on each person's own device (free, private, any server).
// VOICE: every mic goes through a leveller (quiet voices up, loud ones held, never distorted).
// NOISE: RNNoise (an open-source AI noise suppressor, @sapphi-red/web-noise-suppressor, MIT) on the microphone, on top of
//   the browser's own noise suppression. Works as a LiveKit track processor, so everyone hears the cleaned voice and
//   recordings use it too. Light enough for phones. Files are served from this site (/meet/noise).
// BLUR: LiveKit's background processor (@livekit/track-processors, MediaPipe's selfie segmenter), with the model and
//   engine served from this site (/meet/vision), so no third party is contacted. Loaded only when switched on.
// Each person's choice is remembered on their device.

const KEY = 'olexweb-meet-effects'
export const saved = () => { try { return { noise: true, blur: false, ...JSON.parse(localStorage.getItem(KEY) || '{}') } } catch { return { noise: true, blur: false } } }
export const remember = (v) => { try { localStorage.setItem(KEY, JSON.stringify({ ...saved(), ...v })) } catch {} }
export const canCleanNoise = () => typeof window !== 'undefined' && typeof AudioWorkletNode !== 'undefined' && typeof WebAssembly !== 'undefined'
export async function canBlur() { try { const m = await import('@livekit/track-processors'); return m.supportsBackgroundProcessors() } catch { return false } }

// a LiveKit audio track processor: microphone → RNNoise (48 kHz, its native rate; only while Noise cancellation is on)
// → voice leveller → the track everyone hears. The leveller (public/meet/level-worklet.js, 18 Dec) brings every voice to
// one steady, phone-call-loud level: quiet or distant voices up (up to +18 dB), loud ones down, silence left alone; a
// limiter after it stops anything from distorting. It runs whether Noise cancellation is on or off. It runs on the sound
// thread and says "still running" about every 0.4 s, so a phone that pauses sound processing in the background is
// noticed (alive() false) and the plain microphone is sent instead. Older browsers get the earlier gentle compressor.
class VoiceProcessor {
  constructor(clean) { this.name = 'olexweb-voice'; this.clean = !!clean }
  async init({ track }) {
    this.track = track
    this.ctx = new AudioContext({ sampleRate: 48000, latencyHint: 'balanced' })   // a little more room on busy phones: no crackle
    this.src = this.ctx.createMediaStreamSource(new MediaStream([track]))
    try {
      await this.ctx.audioWorklet.addModule('/meet/level-worklet.js')
      this.lev = new AudioWorkletNode(this.ctx, 'olex-level', { numberOfInputs: 1, numberOfOutputs: 1, outputChannelCount: [1] })
      this.beat = Date.now(); this.lev.port.onmessage = (e) => { if (e.data) this.beat = Date.now() }
    } catch {
      const c = this.ctx.createDynamicsCompressor()               // earlier leveller: soft voices up, loud ones down
      c.threshold.value = -24; c.knee.value = 12; c.ratio.value = 3; c.attack.value = 0.005; c.release.value = 0.25
      this.lev = c; this.beat = 0
    }
    const l = this.ctx.createDynamicsCompressor()               // limiter: nothing ever clips
    l.threshold.value = -2; l.knee.value = 0; l.ratio.value = 20; l.attack.value = 0.001; l.release.value = 0.1
    this.lim = l
    this.dest = this.ctx.createMediaStreamDestination()
    this.lev.connect(l); l.connect(this.dest)
    if (this.clean) await this.loadNoise()
    this.wire()
    if (this.ctx.state === 'suspended') await this.ctx.resume().catch(() => {})
    this.processedTrack = this.dest.stream.getAudioTracks()[0]
  }
  // is the voice chain still turning the microphone into sound? (false: paused by the phone, or no heartbeat to check)
  alive() { return !!this.ctx && this.ctx.state === 'running' && !!this.beat && Date.now() - this.beat < 2500 }
  async loadNoise() {
    if (this.node) return
    const { loadRnnoise, RnnoiseWorkletNode } = await import('@sapphi-red/web-noise-suppressor')
    const [wasm] = await Promise.all([loadRnnoise({ url: '/meet/noise/rnnoise.wasm', simdUrl: '/meet/noise/rnnoise_simd.wasm' }), this.ctx.audioWorklet.addModule('/meet/noise/rnnoise-worklet.js')])
    this.node = new RnnoiseWorkletNode(this.ctx, { maxChannels: 1, wasmBinary: wasm })
  }
  wire() {                                                       // mic → (RNNoise) → leveller
    try { this.src.disconnect(); this.node && this.node.disconnect() } catch {}
    if (this.clean && this.node) { this.src.connect(this.node); this.node.connect(this.lev) } else this.src.connect(this.lev)
    // one noise remover at a time: with ours on, the browser's own is switched off (both together made voices
    // watery and broken up); with ours off, the browser's comes back
    try { const t = this.track; if (t && t.applyConstraints && t.readyState === 'live') t.applyConstraints({ ...(t.getConstraints ? t.getConstraints() : {}), noiseSuppression: !(this.clean && this.node) }).catch(() => {}) } catch {}
  }
  async setClean(on) { if (on) await this.loadNoise(); this.clean = !!on; this.wire() }
  async restart(opts) { await this.destroy(); await this.init(opts) }
  async destroy() {
    try { this.src && this.src.disconnect(); this.node && (this.node.port.postMessage('destroy'), this.node.disconnect()) } catch {}
    this.node = undefined
    if (this.ctx && this.ctx.state !== 'closed') await this.ctx.close().catch(() => {})
    this.processedTrack = undefined
  }
}

// set up the local microphone track (LocalAudioTrack): the voice leveller always, RNNoise only when `on`.
// Browsers that can't run it (no AudioWorklet or WebAssembly) send the plain mic as before.
export async function setNoise(audioTrack, on) {
  if (!audioTrack) return false
  if (!canCleanNoise()) { if (on) throw new Error('This browser can’t run noise cancellation.'); return false }
  const p = audioTrack.getProcessor && audioTrack.getProcessor()
  if (p && p.name === 'olexweb-voice') { await p.setClean(on); return on }
  if (p) await audioTrack.stopProcessor()
  await audioTrack.setProcessor(new VoiceProcessor(on))
  return on
}

// switch background blur on or off for the local camera track (LocalVideoTrack)
export async function setBlur(videoTrack, on) {
  if (!videoTrack) return false
  const m = await import('@livekit/track-processors')
  if (on) {
    if (!m.supportsBackgroundProcessors()) throw new Error('This browser can’t blur backgrounds. Try Chrome or Edge.')
    await videoTrack.setProcessor(m.BackgroundProcessor({ mode: 'background-blur', blurRadius: 14,
      assetPaths: { tasksVisionFileSet: '/meet/vision', modelAssetPath: '/meet/vision/selfie_segmenter.tflite' } }))
  } else if (videoTrack.getProcessor && videoTrack.getProcessor()) await videoTrack.stopProcessor()
  return on
}

// Peer-to-peer calls (no LiveKit room): the same voice chain and blur on a plain browser track. Each returns the track
// to send, plus how to change or stop it.
export async function voiceChain(track, clean) {
  if (!canCleanNoise()) return null
  const p = new VoiceProcessor(!!clean)
  await p.init({ track })
  return { track: p.processedTrack, setClean: (on) => p.setClean(on), stop: () => p.destroy(), alive: () => p.alive(), wake: () => p.ctx && p.ctx.state !== 'closed' && p.ctx.resume().catch(() => {}) }
}
export async function blurChain(track) {
  const [{ LocalVideoTrack }, m] = await Promise.all([import('livekit-client'), import('@livekit/track-processors')])
  if (!m.supportsBackgroundProcessors()) throw new Error('This browser can’t blur backgrounds. Try Chrome or Edge.')
  const lt = new LocalVideoTrack(track, undefined, true)
  await lt.setProcessor(m.BackgroundProcessor({ mode: 'background-blur', blurRadius: 14,
    assetPaths: { tasksVisionFileSet: '/meet/vision', modelAssetPath: '/meet/vision/selfie_segmenter.tflite' } }), false)
  const out = lt.getProcessor() && lt.getProcessor().processedTrack
  if (!out) { await lt.stopProcessor().catch(() => {}); throw new Error('Blur couldn’t start.') }
  return { track: out, stop: () => lt.stopProcessor().catch(() => {}) }
}
