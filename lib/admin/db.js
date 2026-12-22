// The admin's database connection (server only). Uses Neon's pooled address; verifies the TLS certificate fully.
import 'server-only'
import { tidyDbUrl } from './dburl'
import pg from 'pg'
import { unstable_noStore as noStore } from 'next/cache'

function config() {
  const raw = process.env.DATABASE_URL_POOLED || process.env.DATABASE_URL
  if (!raw) throw new Error('DATABASE_URL_POOLED is not set')
  const u = tidyDbUrl(raw, process.env.DATABASE_URL_POOLED ? 'DATABASE_URL_POOLED' : 'DATABASE_URL')   // quotes etc. removed (lib/admin/dburl.js)
  const local = ['localhost', '127.0.0.1'].includes(u.hostname)
  u.searchParams.delete('sslmode'); u.searchParams.delete('channel_binding')   // TLS is configured below instead
  return { connectionString: u.toString(), ssl: local ? false : { rejectUnauthorized: true }, max: 5, idleTimeoutMillis: 10_000, connectionTimeoutMillis: 15_000 }
}
// Opened on the first query, not when the file loads (so building the site never needs the database).
const pool = () => (globalThis.__olexPool ||= new pg.Pool(config()))
// Every query is parameterized: values never become part of the SQL text.
// While the site is being built, a database that can't be reached (paused, over its monthly allowance, offline)
// doesn't stop the build: pages that need it are left to be made when someone visits, instead of being made now.
// On the running site, a page being refreshed while the database can't be reached keeps its last saved copy. (Many pages
// carry on without the database, so without this the refresh would "work" and save an empty list or "not found".)
const BUILDING = process.env.NEXT_PHASE === 'phase-production-build'
const unreachable = (e) => ['53000', '57P01', '57P03', '08001', '08006', 'ECONNREFUSED', 'ECONNRESET', 'ETIMEDOUT', 'ENOTFOUND', 'EAI_AGAIN'].includes(e?.code)
  || /exceeded the quota|timeout|Connection terminated|could not connect/i.test(e?.message || '')
async function later(e) {
  if (!globalThis.__olexDbDown) console.warn('Main database not reachable while building (' + (e?.code || e?.message) + '): its pages will be made on first visit.')
  globalThis.__olexDbDown = true
  const { connection } = await import('next/server')
  await connection()   // tells Next.js to make this page on each visit instead of now
  throw e
}
// saved pages only: Next.js drops this refresh and tries again later. Pages made on every visit aren't affected.
const keepSaved = () => { try { noStore() } catch {} }
const run = async (text, params) => {
  if (!BUILDING) try { return await pool().query(text, params) } catch (e) { if (unreachable(e)) keepSaved(); throw e }
  if (globalThis.__olexDbDown) return later(new Error('database not reachable'))
  try { return await pool().query(text, params) } catch (e) { if (unreachable(e)) return later(e); throw e }
}
export const q = (text, params = []) => run(text, params)
export const one = async (text, params = []) => (await run(text, params)).rows[0] || null
