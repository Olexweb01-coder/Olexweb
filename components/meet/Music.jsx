'use client'
// Background music (Pro, 2026-12-17): the host or a co-host plays music under the meeting to keep the room lively.
// Songs come from their own device (MP3 and other audio files: a playlist, nothing uploaded) or, on a computer, from a
// browser tab's sound. The music is mixed with their voice on their own device and goes out in their voice lane, so it
// adds no extra data for anyone. It gets quieter by itself while they talk (on by default), and they set the volume.
// Streaming services (Spotify, Apple Music, Boomplay…) can't be played into a meeting: their terms don't allow it.
import { useEffect, useRef, useState } from 'react'

export class MusicMix {
  constructor() {
    const AC = window.AudioContext || window.webkitAudioContext
    this.ctx = new AC()
    this.dest = this.ctx.createMediaStreamDestination()
    this.music = this.ctx.createGain(); this.music.gain.value = 0.35; this.music.connect(this.dest)
    this.duckGain = this.ctx.createGain(); this.duckGain.connect(this.music)
    this.local = this.ctx.createGain(); this.local.gain.value = 0; this.music.connect(this.local); this.local.connect(this.ctx.destination)   // "listen here"
    this.voice = this.ctx.createGain(); this.voice.connect(this.dest)
    this.meter = this.ctx.createAnalyser(); this.meter.fftSize = 512; this.voice.connect(this.meter)
    this.track = this.dest.stream.getAudioTracks()[0]
    this.micTrack = null; this.micNode = null; this.duck = true; this.vol = 0.35; this.src = null
    this.el = new Audio(); this.el.crossOrigin = 'anonymous'; this.el.preload = 'auto'
    this.elNode = this.ctx.createMediaElementSource(this.el); this.elNode.connect(this.duckGain)
    const buf = new Uint8Array(this.meter.fftSize)
    this.timer = setInterval(() => {                                       // lower the music while they talk
      if (!this.micNode || !this.duck) { this.duckGain.gain.setTargetAtTime(1, this.ctx.currentTime, 0.3); return }
      this.meter.getByteTimeDomainData(buf); let m = 0; for (const v of buf) m = Math.max(m, Math.abs(v - 128))
      this.duckGain.gain.setTargetAtTime(m > 14 ? 0.3 : 1, this.ctx.currentTime, m > 14 ? 0.05 : 0.6)
    }, 120)
  }
  resume() { if (this.ctx.state !== 'running') return this.ctx.resume().catch(() => {}) }
  // the engine hands over my voice (or null when my microphone is off)
  mic(track) {
    if (track === this.micTrack) return
    if (this.micNode) { try { this.micNode.disconnect() } catch {} this.micNode = null }
    this.micTrack = track
    if (track) { this.micNode = this.ctx.createMediaStreamSource(new MediaStream([track])); this.micNode.connect(this.voice) }
  }
  setVolume(v) { this.vol = v; this.music.gain.setTargetAtTime(v, this.ctx.currentTime, 0.05) }
  setListen(on) { this.local.gain.value = on ? 0.8 : 0 }
  async playFile(file) {
    this.stopTab()
    if (this.url) URL.revokeObjectURL(this.url)
    this.url = URL.createObjectURL(file); this.el.src = this.url
    await this.resume(); await this.el.play()
  }
  async playTab() {
    const s = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false }, systemAudio: 'include', preferCurrentTab: false, selfBrowserSurface: 'exclude' })
    s.getVideoTracks().forEach((t) => t.stop())
    const a = s.getAudioTracks()[0]
    if (!a) throw new Error('No sound came with it. Choose a browser tab and tick “Share tab audio”.')
    this.el.pause(); this.stopTab()
    this.tab = a; this.src = this.ctx.createMediaStreamSource(new MediaStream([a])); this.src.connect(this.duckGain)
    await this.resume()
    return a
  }
  stopTab() { if (this.src) { try { this.src.disconnect() } catch {} this.src = null } if (this.tab) { this.tab.stop(); this.tab = null } }
  close() { clearInterval(this.timer); this.el.pause(); this.stopTab(); if (this.url) URL.revokeObjectURL(this.url); this.mic(null); try { this.track.stop() } catch {} this.ctx.close().catch(() => {}) }
}

const canTab = () => typeof navigator !== 'undefined' && navigator.mediaDevices && 'getDisplayMedia' in navigator.mediaDevices && !/android|iphone|ipad|ipod/i.test(navigator.userAgent)

// the host's music box: a playlist from their device, play and pause, next, volume, and the two switches
export function MusicBox({ call, open, onOpen, onClose, toast }) {
  const mixRef = useRef(null)
  const [list, setList] = useState([]), [i, setI] = useState(0), [playing, setPlaying] = useState(false), [vol, setVol] = useState(35), [duck, setDuck] = useState(true), [listen, setListen] = useState(false), [tab, setTab] = useState(false)
  const input = useRef(null)
  const mix = () => {
    if (!mixRef.current) { mixRef.current = new MusicMix(); call.setMusic(mixRef.current); mixRef.current.el.onended = () => setI((k) => k + 1) }
    return mixRef.current
  }
  useEffect(() => () => { if (mixRef.current) { call.setMusic(null); mixRef.current.close(); mixRef.current = null } }, [call])
  useEffect(() => {                                                         // the next song in the list
    if (!list.length || tab || !mixRef.current) return
    if (i >= list.length) { setPlaying(false); setI(0); return }
    mixRef.current.playFile(list[i]).then(() => setPlaying(true), () => { setPlaying(false); toast('That song couldn’t play. Try an MP3.') })
  }, [i, list]) // eslint-disable-line react-hooks/exhaustive-deps
  const add = (files) => { const a = [...files].filter((f) => /^audio\//.test(f.type) || /\.(mp3|m4a|aac|wav|ogg|opus)$/i.test(f.name)).slice(0, 200); if (!a.length) { toast('Choose music files, like MP3s.'); return } mix(); setTab(false); setList(a); setI(0) }
  const toggle = async () => { const m = mix(); if (tab) return; if (playing) { m.el.pause(); setPlaying(false) } else if (list.length) { await m.resume(); m.el.play().then(() => setPlaying(true), () => {}) } }
  const useTab = async () => { try { const m = mix(); const a = await m.playTab(); setTab(true); setPlaying(true); a.onended = () => { setTab(false); setPlaying(false) } } catch (e) { if (e && e.name !== 'NotAllowedError') toast(e.message || 'The tab’s sound couldn’t be shared.') } }
  const stopAll = () => { if (mixRef.current) { call.setMusic(null); mixRef.current.close(); mixRef.current = null } setList([]); setPlaying(false); setTab(false); onClose(true) }
  const now = tab ? 'Sound from a browser tab' : list[i] ? list[i].name.replace(/\.[a-z0-9]+$/i, '') : ''
  const hide = () => onClose(!now)                                           // nothing chosen yet: closing ends it
  if (!open) return now ? <button type="button" className="mu-pill" onClick={onOpen} aria-label={'Background music: ' + now}><span aria-hidden="true">♪</span><span className="mu-pill-t">{playing ? now : 'Paused'}</span></button> : null
  return (<div className="mt-modal" role="dialog" aria-modal="true" aria-labelledby="mu-h" onClick={(e) => { if (e.target === e.currentTarget) hide() }}>
    <div className="mt-card mt-dialog mu-box">
      <h2 className="mt-h2" id="mu-h">Background music</h2>
      {now ? <p className="mu-now"><span aria-hidden="true">♪</span> <b>{now}</b>{!tab && list.length > 1 ? <small> · {i + 1} of {list.length}</small> : null}</p>
        : <p className="mt-hint">Play songs from your device under the meeting. Everyone hears them with your voice, and they get quieter while you talk. Spotify, Apple Music and other streaming apps can’t be played into meetings (their rules don’t allow it).</p>}
      <div className="mt-col">
        <button type="button" className="mt-btn mt-go" onClick={() => input.current.click()}>{list.length ? 'Choose other songs' : 'Choose songs (MP3)'}</button>
        <input ref={input} type="file" accept="audio/*,.mp3,.m4a,.aac,.wav,.ogg,.opus" multiple hidden onChange={(e) => { add(e.target.files || []); e.target.value = '' }} />
        {canTab() ? <button type="button" className="mt-btn" onClick={useTab}>Play sound from a browser tab</button> : null}
      </div>
      {now ? <>
        <div className="mu-ctl">
          {!tab ? <button type="button" className="mt-btn" onClick={toggle} aria-label={playing ? 'Pause' : 'Play'}>{playing ? '❚❚' : '▶'}</button> : null}
          {!tab && list.length > 1 ? <button type="button" className="mt-btn" onClick={() => setI((k) => (k + 1) % list.length)} aria-label="Next song">⏭</button> : null}
          <label className="mu-vol"><span>Volume</span><input type="range" min={0} max={100} value={vol} onChange={(e) => { const v = Number(e.target.value); setVol(v); mix().setVolume(v / 100) }} aria-label="Music volume" /></label>
        </div>
        <label className="mu-sw"><input type="checkbox" checked={duck} onChange={(e) => { setDuck(e.target.checked); mix().duck = e.target.checked }} /><span>Lower the music while I talk</span></label>
        <label className="mu-sw"><input type="checkbox" checked={listen} onChange={(e) => { setListen(e.target.checked); mix().setListen(e.target.checked) }} /><span>Let me hear it too (use headphones)</span></label>
        <div className="mt-col"><button type="button" className="mt-btn mt-ghost" onClick={stopAll}>Stop the music</button></div>
      </> : null}
      <div className="mt-col"><button type="button" className="mt-btn mt-ghost" onClick={hide}>{now ? 'Hide' : 'Close'}</button></div>
    </div></div>)
}
