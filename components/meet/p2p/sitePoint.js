// The second meeting point: when Cloudflare's doesn't answer or its free day is used up, devices are introduced through
// Meet's own address instead (app/api/meet/point). Same notes, same rules; it behaves like a WebSocket so the engine
// doesn't mind which one it has. Notes come in as a stream, and go out in small posts, in order.
export class SitePoint {
  constructor(url) {
    this.readyState = 0; this.q = []; this.sending = false; this.sid = null
    const u = new URL(url, location.href); this.post = u.origin + u.pathname; this.room = u.searchParams.get('room'); this.t = u.searchParams.get('t')
    this.es = new EventSource(u.href)
    this.es.onmessage = (e) => { if (this.readyState === 1) this.onmessage && this.onmessage({ data: e.data }) }
    this.es.addEventListener('open-as', (e) => { this.sid = e.data; this.readyState = 1; this.onopen && this.onopen(); this.flush() })
    this.es.addEventListener('close-as', (e) => this.done(Number(e.data) || 1006))
    this.es.onerror = () => this.done(1006)
  }
  done(code) { if (this.readyState === 3) return; this.readyState = 3; this.es.close(); this.onclose && this.onclose({ code }) }
  send(text) { if (this.readyState !== 1) return; this.q.push(text); this.flush() }
  async flush() {
    if (this.sending || !this.q.length || !this.sid) return
    this.sending = true
    await new Promise((r) => setTimeout(r, 20))
    const m = []; let size = 0
    while (this.q.length && m.length < 100 && size < 200_000) { size += this.q[0].length; m.push(this.q.shift()) }
    try {
      const r = await fetch(this.post, { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin', keepalive: size < 50_000, body: JSON.stringify({ room: this.room, t: this.t, sid: this.sid, m }) })
      if (!r.ok) this.done(1006)
    } catch { this.done(1006) }
    this.sending = false
    if (this.q.length) this.flush()
  }
  close(code = 1000) { if (this.readyState === 3) return; if (code === 1000 && this.readyState === 1) { this.q.push(JSON.stringify({ t: 'bye' })); this.flush() } setTimeout(() => this.es.close(), 400); this.readyState = 3; this.onclose && this.onclose({ code }) }
}
export const openPoint = (signal, room, ticket, meta) => /^http/.test(signal)
  ? new SitePoint(`${signal}?room=${room}&t=${encodeURIComponent(ticket)}&m=${encodeURIComponent(meta)}`)
  : new WebSocket(`${signal}/room/${room}?t=${encodeURIComponent(ticket)}&m=${encodeURIComponent(meta)}`)
