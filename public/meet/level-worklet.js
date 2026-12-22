// Olexweb Meet voice leveller (runs on the sound thread, so it keeps working when the page is busy).
// Brings quiet or far-away voices up (at most +12 dB) and loud ones down, gently. It only listens while someone is
// actually talking (clearly above the room's own background sound) and holds its setting between words, so the
// background never swells up in pauses and the voice never pumps or shakes. A soft ceiling stops any crackle.
// (The browser's own level control runs before this one; this only adds a calm final touch.)
class OlexLevel extends AudioWorkletProcessor {
  constructor() {
    super()
    this.target = 10 ** (-18 / 20)      // aim: about -18 dBFS while talking
    this.maxGain = 10 ** (12 / 20)      // never more than +12 dB
    this.gate = 10 ** (-50 / 20)        // below this it's silence or hiss
    this.level = this.target; this.gain = 1; this.floor = this.gate
    const blk = (sec) => Math.exp(-128 / (sampleRate * sec))
    this.up = blk(2.5)                  // gain rises slowly (about 2.5 s)
    this.down = blk(0.3)                // and falls fairly quickly (0.3 s) when someone gets loud
    this.lvl = blk(0.6)                 // the talking level is followed over about 0.6 s
    this.floorUp = blk(4); this.floorDown = blk(0.2)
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
    // the room's background sound: drops quickly to quiet moments, rises only slowly
    const fk = rms < this.floor ? this.floorDown : this.floorUp
    this.floor = Math.max(1e-5, fk * this.floor + (1 - fk) * rms)
    const talking = rms > this.gate && rms > this.floor * 3.2              // about 10 dB over the background
    let g0 = this.gain, g1 = g0
    if (talking) {
      this.level = this.lvl * this.level + (1 - this.lvl) * rms
      const want = Math.min(this.maxGain, Math.max(0.3, this.target / Math.max(this.level, 1e-6)))
      const k = want < this.gain ? this.down : this.up
      g1 = this.gain = k * this.gain + (1 - k) * want
    }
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
