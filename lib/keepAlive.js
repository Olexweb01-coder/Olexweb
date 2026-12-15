// Long jobs behind Cloudflare: Cloudflare cuts any request that sends nothing back for 100 seconds (error 524).
// A job that finishes within 25 s answers exactly as before. A slower one answers "200, still working" at once, sends a
// space every 15 s so the line never goes quiet, and when the job ends sends its normal JSON answer (JSON allows the
// spaces in front, so `await r.json()` still works). Its real status (say 400 for "AI busy") rides along as `_status`,
// and components/LateFetch.jsx puts it back in the browser, so every page sees the same answer it always did.
import 'server-only'
const WAIT = 25_000, PING = 15_000
const LATE_HEADERS = { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-store, no-transform', 'X-Accel-Buffering': 'no', 'X-Olex-Late': '1' }
async function finalText(res) {
  let text = ''; try { text = await res.text() } catch {}
  try { const j = JSON.parse(text); if (j && typeof j === 'object' && !Array.isArray(j)) return JSON.stringify({ ...j, _status: res.status }) } catch {}
  return text || JSON.stringify({ error: 'Something went wrong. Try again.', _status: 500 })
}
export async function keepAlive(work) {
  const job = Promise.resolve().then(work)
  let timer
  const early = await Promise.race([job.then((r) => ({ r }), (e) => ({ e })), new Promise((ok) => { timer = setTimeout(() => ok(null), WAIT) })])
  clearTimeout(timer)
  if (early) { if ('e' in early) throw early.e; return early.r }
  const enc = new TextEncoder()
  let ping
  const body = new ReadableStream({
    start(c) {
      const put = (s) => { try { c.enqueue(enc.encode(s)); return true } catch { return false } }
      put(' ')
      ping = setInterval(() => { if (!put(' ')) clearInterval(ping) }, PING)
      job.then(finalText, (e) => { console.error('long job failed', e); return JSON.stringify({ error: 'Something went wrong. Try again.', _status: 500 }) })
        .then((text) => { clearInterval(ping); put(text); try { c.close() } catch {} })
    },
    cancel() { clearInterval(ping) },   // the page was closed: the job itself still finishes and saves its work
  })
  return new Response(body, { status: 200, headers: LATE_HEADERS })
}
