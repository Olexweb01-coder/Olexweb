// The Olexweb Meet Android app's download. The app is built and signed on GitHub (.github/workflows/android.yml) and kept
// on this repository's Releases page. GET /api/meet/android?check=1 says whether there is one yet (the "Get the Android
// app" button shows only then); GET /api/meet/android downloads the newest. Asked of GitHub at most every 10 minutes.
import { NextResponse } from 'next/server'
export const dynamic = 'force-dynamic'
const REPO = 'Olexweb01-coder/Olexweb'
let cache = { at: 0, app: null }
async function newest() {
  if (Date.now() - cache.at < 600_000) return cache.app
  let app = cache.app
  try {
    const r = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=20`, { headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'olexweb-meet' }, cache: 'no-store', signal: AbortSignal.timeout(8000) })
    if (r.ok) {
      const rel = (await r.json()).find((x) => /^android-/.test(x.tag_name) && !x.draft && !x.prerelease)
      const a = rel && rel.assets.find((x) => x.name === 'olexweb-meet.apk')
      app = a ? { url: a.browser_download_url, mb: Math.round((a.size / 1048576) * 10) / 10, version: rel.tag_name.replace(/^android-/, '') } : null
    }
  } catch {}
  cache = { at: Date.now(), app }
  return app
}
export async function GET(request) {
  const app = await newest()
  if (new URL(request.url).searchParams.get('check')) return NextResponse.json(app ? { ok: true, mb: app.mb, version: app.version } : { ok: false }, { headers: { 'Cache-Control': 'public, max-age=300' } })
  if (!app) return new NextResponse('The Android app isn’t ready yet.', { status: 404 })
  return NextResponse.redirect(app.url, 302)
}
