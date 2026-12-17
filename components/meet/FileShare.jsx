'use client'
// Files in chat (Pro, 2026-12-16): the host or a co-host shares a document, PDF, picture or video during a peer-to-peer
// call, and people open or save it. Nothing is stored by Olexweb: the file stays on the sender's device, and each person
// who taps Download gets their own copy straight from it, over a link of its own (encrypted by the browsers; set up
// through the meeting point with 'fx' notes, p2p/engine.js onFx). When the sender leaves or the call ends, it's gone.
// The sender is told before sharing that each download uses their own data. At most 3 downloads go out at once from one
// device; the rest wait their turn. Big events: people in the host's own group of 400 can download.
import { useEffect, useRef, useState } from 'react'

const MAX_UP = 3, LOW = 1 << 20, HIGH = 4 << 20, ASK_SIZE = 20e6
export const fsize = (n) => (n >= 1e9 ? (n / 1e9).toFixed(1) + ' GB' : n >= 1e6 ? (n / 1e6).toFixed(1) + ' MB' : Math.max(1, Math.round(n / 1e3)) + ' KB')
const rid = () => Math.random().toString(36).slice(2, 12)
const clean = (x, n) => String(x || '').replace(/[\u0000-\u001f]/g, ' ').trim().slice(0, n)
// what a received file may open as in the browser: pictures, PDFs, video, sound and plain text. Anything else (a web page,
// an SVG, a script…) is saved only, never opened here, so a shared file can't act as Olexweb's own page
const SAFE = /^(image\/(png|jpe?g|gif|webp|avif|bmp)|application\/pdf|video\/(mp4|webm|ogg|quicktime)|audio\/(mpeg|mp4|aac|ogg|opus|wav|webm|x-m4a)|text\/plain)$/i
export const safeType = (t) => (SAFE.test(String(t || '').trim()) ? String(t).trim().toLowerCase() : 'application/octet-stream')
const card = (id, file) => ({ id, name: clean(file.name, 120) || 'File', size: file.size, type: clean(file.type, 80) })

export function useFiles({ call }) {
  const [files, setFiles] = useState([])   // { id, name, size, type, from, fromName, mine, state: '' | 'getting' | 'done' | 'error', pct, url, why }
  const mine = useRef(new Map()), ups = useRef(new Map()), downs = useRef(new Map()), waiting = useRef([]), urls = useRef([])
  const filesRef = useRef(files); filesRef.current = files
  const patch = (id, o) => setFiles((l) => l.map((f) => (f.id === id ? { ...f, ...o } : f)))
  const listOf = () => [...mine.current].map(([id, file]) => card(id, file))

  // one direct link for one download
  function link(s, to) {
    const pc = new RTCPeerConnection({ iceServers: call.ice })
    const x = { s, pc, to, pend: [], remote: false, out: [], tm: null, over: false }
    pc.onicecandidate = (e) => { if (!e.candidate) return; x.out.push(e.candidate.toJSON()); if (!x.tm) x.tm = setTimeout(() => { x.tm = null; if (x.out.length) call.note(to, { kind: 'fx', t: 'c', s, c: x.out.splice(0, 20) }) }, 120) }
    pc.onconnectionstatechange = () => { if (pc.connectionState === 'failed' && x.fail) x.fail() }
    return x
  }
  const shut = (x) => { if (!x) return; clearTimeout(x.tm); clearTimeout(x.wait); try { x.pc.close() } catch {} }
  async function setRemote(x, desc) { await x.pc.setRemoteDescription(desc); x.remote = true; for (const c of x.pend.splice(0)) x.pc.addIceCandidate(c).catch(() => {}) }

  // the sender: send one file to one person
  function next() { while (ups.current.size < MAX_UP && waiting.current.length) { const w = waiting.current.shift(); serve(w.from, w.s, w.id) } }
  async function serve(to, s, id) {
    const file = mine.current.get(id)
    if (!file) { call.note(to, { kind: 'fx', t: 'no', s }); return }
    const x = link(s, to); ups.current.set(s, x)
    const done = () => { if (x.over) return; x.over = true; shut(x); ups.current.delete(s); next() }
    x.fail = done
    x.wait = setTimeout(() => { if (!x.open) done() }, 45_000)
    const dc = x.pc.createDataChannel('f', { ordered: true }); dc.binaryType = 'arraybuffer'; dc.bufferedAmountLowThreshold = LOW
    dc.onclose = done
    dc.onmessage = (e) => { if (e.data === 'ok') done() }
    dc.onopen = async () => {
      x.open = true
      const chunk = Math.max(16_384, Math.min(65_536, (x.pc.sctp && x.pc.sctp.maxMessageSize) || 16_384))
      try {
        dc.send(JSON.stringify(card(id, file)))
        for (let off = 0; off < file.size; off += chunk) {
          if (dc.readyState !== 'open') return done()
          if (dc.bufferedAmount > HIGH) await new Promise((r) => { dc.onbufferedamountlow = () => { dc.onbufferedamountlow = null; r() } })
          dc.send(await file.slice(off, off + chunk).arrayBuffer())
        }
        dc.send('end')
      } catch { done() }
    }
    try { await x.pc.setLocalDescription(await x.pc.createOffer()); call.note(to, { kind: 'fx', t: 'offer', s, sdp: x.pc.localDescription.sdp }) } catch { done() }
  }

  // the person downloading
  function get(id) {
    const f = filesRef.current.find((y) => y.id === id)
    if (!f || f.mine || f.state === 'getting' || f.url) return
    const s = rid(), x = link(s, f.from); x.id = id; x.parts = []; x.got = 0; x.shown = 0
    downs.current.set(s, x)
    patch(id, { state: 'getting', pct: 0, why: '' })
    const fail = (why) => { if (x.over) return; x.over = true; shut(x); downs.current.delete(s); patch(id, { state: 'error', why, pct: 0 }) }
    x.fail = () => fail('The download stopped. Try again.')
    x.stop = () => { if (x.over) return; x.over = true; shut(x); downs.current.delete(s); patch(id, { state: '', pct: 0 }) }
    x.no = () => fail('The host stopped sharing this file.')
    x.wait = setTimeout(() => { if (!x.open) fail('The host’s device didn’t answer. Try again in a moment.') }, 60_000)
    x.pc.ondatachannel = (e) => {
      const dc = e.channel; dc.binaryType = 'arraybuffer'
      dc.onopen = () => { x.open = true }
      dc.onclose = () => { if (!x.over) x.fail() }
      dc.onmessage = (m) => {
        if (typeof m.data === 'string') {
          if (m.data !== 'end') return
          const blob = new Blob(x.parts, { type: safeType(f.type) }); x.parts = []
          x.over = true; try { dc.send('ok') } catch {} setTimeout(() => shut(x), 1500); downs.current.delete(s)
          const url = URL.createObjectURL(blob); urls.current.push(url)
          patch(id, { state: 'done', pct: 100, url }); return
        }
        x.parts.push(m.data); x.got += m.data.byteLength
        const pct = f.size ? Math.min(99, Math.floor((x.got / f.size) * 100)) : 0
        if (pct !== x.shown) { x.shown = pct; patch(id, { pct }) }
      }
    }
    call.note(f.from, { kind: 'fx', t: 'get', id, s })
  }
  const stop = (id) => { for (const x of downs.current.values()) if (x.id === id) x.stop() }

  function onFx(from, d) {
    if (!d || typeof d.s !== 'string' || d.s.length > 20) return
    if (d.t === 'get') {
      if (!mine.current.has(d.id)) { call.note(from, { kind: 'fx', t: 'no', s: d.s }); return }
      if (ups.current.size >= MAX_UP) { if (waiting.current.length < 300) waiting.current.push({ from, s: d.s, id: d.id }); return }
      serve(from, d.s, d.id); return
    }
    const x = ups.current.get(d.s) || downs.current.get(d.s)
    if (!x || x.to !== from || x.over) return
    if (d.t === 'offer' && typeof d.sdp === 'string') (async () => { try { await setRemote(x, { type: 'offer', sdp: d.sdp }); await x.pc.setLocalDescription(await x.pc.createAnswer()); call.note(from, { kind: 'fx', t: 'answer', s: d.s, sdp: x.pc.localDescription.sdp }) } catch { x.fail() } })()
    else if (d.t === 'answer' && typeof d.sdp === 'string') setRemote(x, { type: 'answer', sdp: d.sdp }).catch(() => x.fail())
    else if (d.t === 'c' && Array.isArray(d.c)) for (const c of d.c.slice(0, 20)) { if (x.remote) x.pc.addIceCandidate(c).catch(() => {}); else x.pend.push(c) }
    else if (d.t === 'no' && x.no) x.no()
  }

  useEffect(() => {
    if (!call) return
    const offData = call.onData((k, o, from) => {
      if (k !== 'file' || !o || typeof o !== 'object') return
      if ((o.t === 'offer' || o.t === 'list') && from.isBoss) {
        const add = (o.t === 'offer' ? [o.f] : Array.isArray(o.files) ? o.files.slice(0, 50) : []).filter((f) => f && typeof f.id === 'string' && f.id.length <= 20)
        setFiles((l) => { const have = new Set(l.map((y) => y.id)); return [...l, ...add.filter((f) => !have.has(f.id)).map((f) => ({ id: f.id, name: clean(f.name, 120) || 'File', size: Math.max(0, Number(f.size) || 0), type: clean(f.type, 80), from: from.identity, fromName: clean(from.name, 60), state: '', pct: 0 }))].slice(-100) })
      }
      if (o.t === 'gone' && from.isBoss) setFiles((l) => l.filter((f) => !(f.id === o.id && f.from === from.identity && !f.url)))
      if (o.t === 'ask' && mine.current.size) call.data('file', { t: 'list', files: listOf() }, [from.identity])
    })
    const offFx = call.onFx(onFx)
    const t = setTimeout(() => call.data('file', { t: 'ask' }), 4000)   // joined late: the host's device sends what's shared
    return () => { offData(); offFx(); clearTimeout(t); for (const x of [...ups.current.values(), ...downs.current.values()]) shut(x); for (const u of urls.current) URL.revokeObjectURL(u) }
  }, [call]) // eslint-disable-line react-hooks/exhaustive-deps

  function share(file) {
    const id = rid(); mine.current.set(id, file)
    const url = URL.createObjectURL(file); urls.current.push(url)
    setFiles((l) => [...l, { ...card(id, file), from: call.me, fromName: 'You', mine: true, state: 'done', pct: 100, url }])
    call.data('file', { t: 'offer', f: card(id, file) })
  }
  function unshare(id) { mine.current.delete(id); setFiles((l) => l.filter((f) => f.id !== id)); call.data('file', { t: 'gone', id }) }
  const onJoin = (p) => { if (mine.current.size && p && p.identity) call.data('file', { t: 'list', files: listOf() }, [p.identity]) }
  return { files, share, unshare, get, stop, onJoin }
}

const kindOf = (f) => (/^image\//.test(f.type) ? 'Picture' : /^video\//.test(f.type) ? 'Video' : /^audio\//.test(f.type) ? 'Audio' : /pdf/.test(f.type) || /\.pdf$/i.test(f.name) ? 'PDF' : 'File')

// the files box at the top of the chat panel
export function FilesBox({ fs, boss, proNow, people, onPro, pickRef }) {
  const input = useRef(null)
  useEffect(() => { if (pickRef) pickRef.current = () => (proNow ? input.current && input.current.click() : onPro('Sharing files')) })
  if (!fs.files.length && !boss) return null
  function picked(file) {
    if (!file) return
    const n = Math.max(1, people - 1)
    if (!window.confirm(`“${file.name}” is ${fsize(file.size)}.\n\nSharing uses your own internet data: everyone who downloads it gets their own copy straight from your device. If all ${n} ${n === 1 ? 'person downloads' : 'people download'} it, that’s about ${fsize(file.size * n)} from your data.\n\nShare it?`)) return
    fs.share(file)
  }
  function get(f) {
    if (f.size > ASK_SIZE && !window.confirm(`“${f.name}” is ${fsize(f.size)}. It downloads straight from the host’s device and uses your data too. Download it?`)) return
    fs.get(f.id)
  }
  return (<div className="fs-box" role="region" aria-label="Shared files">
    <div className="fs-h"><b>Files</b>{boss ? <button type="button" className="mt-btn mt-sm" onClick={() => (proNow ? input.current.click() : onPro('Sharing files'))}>Share a file{proNow ? '' : <b className="mt-pro">PRO</b>}</button> : null}
      <input ref={input} type="file" hidden onChange={(e) => { const f = e.target.files && e.target.files[0]; e.target.value = ''; picked(f) }} /></div>
    {fs.files.length ? <ul className="fs-list">{fs.files.map((f) => <li key={f.id}>
      <div className="fs-name"><span>{f.name}</span><small>{kindOf(f)} · {fsize(f.size)}{f.mine ? ' · shared by you' : f.fromName ? ' · from ' + f.fromName : ''}</small>
        {f.state === 'getting' ? <i className="fs-bar" role="progressbar" aria-valuenow={f.pct} aria-valuemin={0} aria-valuemax={100} aria-label={'Downloading ' + f.name}><i style={{ width: Math.max(3, f.pct) + '%' }} /></i> : null}
        {f.state === 'error' ? <small className="fs-err">{f.why}</small> : null}</div>
      <div className="fs-acts">
        {f.url ? <>{f.mine || safeType(f.type) !== 'application/octet-stream' ? <a className="mt-btn mt-sm" href={f.url} target="_blank" rel="noopener">Open</a> : null}<a className="mt-btn mt-sm mt-go" href={f.url} download={f.name}>Save</a></> : null}
        {!f.url && f.state === 'getting' ? <button type="button" className="mt-btn mt-sm" onClick={() => fs.stop(f.id)}>Stop {f.pct}%</button> : null}
        {!f.url && f.state !== 'getting' ? <button type="button" className="mt-btn mt-sm mt-go" onClick={() => get(f)}>{f.state === 'error' ? 'Try again' : 'Download'}</button> : null}
        {f.mine ? <button type="button" className="mt-link" onClick={() => fs.unshare(f.id)}>Stop sharing</button> : null}
      </div></li>)}</ul>
      : <p className="mt-hint fs-hint">Share documents, PDFs, pictures or videos. They go straight from your device to each person who downloads them, and are gone when the meeting ends.</p>}
  </div>)
}
