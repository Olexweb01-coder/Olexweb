// Runs once when the site's server starts. On Olexweb's own server (not Vercel, not GitHub's copy, not a build) it calls
// the Meet notifications agent every 5 minutes on this same machine (127.0.0.1). The agent does nothing until the owner
// turns Meet notifications on in the admin, and a lock in the database stops two runs overlapping.
export async function register() {
  if (process.env.NEXT_RUNTIME !== 'nodejs' || process.env.NODE_ENV !== 'production') return
  if (process.env.VERCEL || process.env.GITHUB_ACTIONS || process.env.CI || process.env.MEET_NUDGES_TICK === 'off') return
  if (process.env.NEXT_PHASE === 'phase-production-build' || globalThis.__olexNudgeTick) return
  const port = process.env.PORT || '3000'
  const run = async () => {
    if (!process.env.AUTH_SECRET) return
    const enc = new TextEncoder(), k = await crypto.subtle.importKey('raw', enc.encode(process.env.AUTH_SECRET), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign'])
    const key = Array.from(new Uint8Array(await crypto.subtle.sign('HMAC', k, enc.encode('meet-nudge-tick'))), (b) => b.toString(16).padStart(2, '0')).join('')
    try { await fetch(`http://127.0.0.1:${port}/api/meet/push?tick=1`, { headers: { 'x-olex-tick': key }, cache: 'no-store', signal: AbortSignal.timeout(280000) }) } catch {}
  }
  globalThis.__olexNudgeTick = setInterval(run, 5 * 60 * 1000)
  setTimeout(run, 90 * 1000)                                                // the first run shortly after the server starts
}
