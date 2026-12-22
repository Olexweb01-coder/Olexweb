// The Olexweb Meet Android app's download, from Olexweb's own address: meet.olexweb.com/app.apk (next.config.js sends
// /app.apk here). The app is built and signed on GitHub (.github/workflows/android.yml) and put on this repository's
// Releases page; this server fetches each new version from there ONCE, keeps a copy on its own disk and hands it out
// itself, so people never see a github.com address. A new build shows up here within 10 minutes, by itself.
// GET /api/meet/android?check=1 says whether there is one yet (the "Get the Android app" button shows only then).
import { NextResponse } from 'next/server'
import { promises as fs } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
export const dynamic = 'force-dynamic'
const REPO = 'Olexweb01-coder/Olexweb'
const DIR = path.join(os.tmpdir(), 'olexweb-meet-app')        // this server's copies: <version>.apk
let cache = { at: 0, app: null }
async function newest() {
  if (Date.now() - cache.at < 600_000) return cache.app
  let app = cache.app
  // first: GitHub's own "latest download" address, which points at the newest app version. No GitHub API involved, so
  // its hourly limit for unsigned requests (shared by everything on this server's address) can't leave an old answer.
  try {
    const r = await fetch(`https://github.com/${REPO}/releases/latest/download/olexweb-meet.apk`, { method: 'HEAD', redirect: 'manual', headers: { 'User-Agent': 'olexweb-meet' }, cache: 'no-store', signal: AbortSignal.timeout(8000) })
    const m = /\/releases\/download\/android-([0-9]+\.[0-9]+\.[0-9]+)\/olexweb-meet\.apk$/.exec(r.headers.get('location') || '')
    if (m) {
      const url = `https://github.com/${REPO}/releases/download/android-${m[1]}/olexweb-meet.apk`
      const h = await fetch(url, { method: 'HEAD', headers: { 'User-Agent': 'olexweb-meet' }, cache: 'no-store', signal: AbortSignal.timeout(8000) })
      const size = h.ok ? Number(h.headers.get('content-length') || 0) : 0
      if (h.ok) { cache = { at: Date.now(), app: { url, size, mb: Math.round((size / 1048576) * 10) / 10, version: m[1] } }; return cache.app }
    }
  } catch {}
  try {
    const r = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=20`, { headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'olexweb-meet' }, cache: 'no-store', signal: AbortSignal.timeout(8000) })
    if (r.ok) {
      const rel = (await r.json()).find((x) => /^android-/.test(x.tag_name) && !x.draft && !x.prerelease)
      const a = rel && rel.assets.find((x) => x.name === 'olexweb-meet.apk')
      app = a ? { url: a.browser_download_url, size: a.size, mb: Math.round((a.size / 1048576) * 10) / 10, version: rel.tag_name.replace(/^android-/, '') } : null
    }
  } catch {}
  cache = { at: Date.now(), app }
  return app
}
const safe = (v) => String(v).replace(/[^0-9.]/g, '').slice(0, 20)
// the APK for this version: from this server's disk, or fetched from GitHub once and kept (older copies removed)
let getting = null
async function apkFile(app) {
  const file = path.join(DIR, safe(app.version) + '.apk')
  try { const s = await fs.stat(file); if (s.size > 1000 && (!app.size || s.size === app.size)) return file } catch {}
  if (!getting) getting = (async () => {
    const r = await fetch(app.url, { headers: { 'User-Agent': 'olexweb-meet' }, cache: 'no-store', signal: AbortSignal.timeout(60_000) })
    if (!r.ok) throw new Error('download ' + r.status)
    const b = Buffer.from(await r.arrayBuffer())
    if (b.length < 1000 || b[0] !== 0x50 || b[1] !== 0x4b || (app.size && b.length !== app.size)) throw new Error('not the app')   // an APK is a zip: starts "PK"
    await fs.mkdir(DIR, { recursive: true })
    await fs.writeFile(file + '.part', b); await fs.rename(file + '.part', file)
    for (const f of await fs.readdir(DIR).catch(() => [])) if (f !== path.basename(file)) fs.unlink(path.join(DIR, f)).catch(() => {})
    return file
  })().finally(() => { getting = null })
  return getting
}
// GitHub out of reach: the newest copy this server already has
async function lastCopy() {
  const all = (await fs.readdir(DIR).catch(() => [])).filter((f) => /^[0-9.]+\.apk$/.test(f))
  all.sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
  return all.length ? path.join(DIR, all[0]) : null
}
export async function GET(request) {
  const app = await newest()
  if (new URL(request.url).searchParams.get('check')) return NextResponse.json(app ? { ok: true, mb: app.mb, version: app.version } : { ok: false }, { headers: { 'Cache-Control': 'public, max-age=300' } })
  let file = null
  if (app) file = await apkFile(app).catch(() => null)
  if (!file) file = await lastCopy()
  if (!file) return new NextResponse('The Android app isn’t ready yet. Try again in a few minutes.', { status: 503, headers: { 'Cache-Control': 'no-store' } })
  const body = await fs.readFile(file)
  return new NextResponse(body, { headers: {
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Disposition': 'attachment; filename="olexweb-meet.apk"',
    'Content-Length': String(body.length),
    'Cache-Control': 'no-store',                              // always the newest version
    'X-Content-Type-Options': 'nosniff',
  } })
}
