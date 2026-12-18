// Olexweb Meet voice leveller (runs on the sound thread, so it keeps working when the page is busy).
// Brings every voice to one steady, strong level: quiet or far-away voices up (at most +18 dB), loud ones down,
// silence and background hiss left alone, and a soft ceiling so nothing ever crackles.
class OlexLevel extends AudioWorkletProcessor {
  constructor() {
    super()
    this.target = 10 ** (-16 / 20)      // aim: about -16 dBFS while talking (phone-call loud)
    this.maxGain = 10 ** (18 / 20)      // never more than +18 dB
    this.gate = 10 ** (-52 / 20)        // below this it's silence or hiss: don't chase it
    this.level = this.target; this.gain = 1
    this.up = Math.exp(-128 / (sampleRate * 1.2))    // gain rises slowly (about 1.2 s)
    this.down = Math.exp(-128 / (sampleRate * 0.15)) // and falls quickly (0.15 s) when someone gets loud
    this.lvl = Math.exp(-128 / (sampleRate * 0.4))
    this.n = 0; this.heard = false
  }
  process(inputs, outputs) {
    const inp = inputs[0], out = outputs[0]
    if (!inp || !inp.length || !inp[0]) return true
    const x = inp[0]; let s = 0
    for (let i = 0; i < x.length; i++) s += x[i] * x[i]
    if (s > 0) this.heard = true
    if (++this.n >= 150) { this.port.postMessage(this.heard ? 1 : 0); this.n = 0; this.heard = false }   // about every 0.4 s: "still running" (1 = the mic gave sound)
    const rms = Math.sqrt(s / x.length)
    if (rms > this.gate) this.level = this.lvl * this.level + (1 - this.lvl) * rms
    const want = Math.min(this.maxGain, Math.max(0.25, this.target / Math.max(this.level, 1e-6)))
    const k = want < this.gain ? this.down : this.up
    const g0 = this.gain, g1 = this.gain = k * this.gain + (1 - k) * want
    for (let c = 0; c < out.length; c++) {
      const src = inp[c] || x, o = out[c]
      for (let i = 0; i < o.length; i++) {
        let y = src[i] * (g0 + (g1 - g0) * i / o.length)
        const a = Math.abs(y)                        // soft ceiling at about -1 dBFS
        if (a > 0.7) y = Math.sign(y) * (0.7 + 0.19 * Math.tanh((a - 0.7) / 0.19))
        o[i] = y
      }
    }
    return true
  }
}
registerProcessor('olex-level', OlexLevel)
