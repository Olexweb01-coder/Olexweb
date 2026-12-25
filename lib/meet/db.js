// Olexweb Meet's database connection (server only). Meet's own database (MEET_DATABASE_URL_POOLED / MEET_DATABASE_URL)
// when it's set, so busy public meetings can't use up the admin database's monthly limits; otherwise the main one.
import 'server-only'
import pg from 'pg'
import * as main from '@/lib/admin/db'
import { tidyDbUrl } from '@/lib/admin/dburl'
import { used, answered } from './quiet'

const raw = () => process.env.MEET_DATABASE_URL_POOLED || process.env.MEET_DATABASE_URL || ''
export const ownDatabase = () => !!raw()
function config() {
  const u = tidyDbUrl(raw(), process.env.MEET_DATABASE_URL_POOLED ? 'MEET_DATABASE_URL_POOLED' : 'MEET_DATABASE_URL'), local = ['localhost', '127.0.0.1'].includes(u.hostname)
  u.searchParams.delete('sslmode'); u.searchParams.delete('channel_binding')   // TLS is configured below instead
  return { connectionString: u.toString(), ssl: local ? false : { rejectUnauthorized: true }, max: 10, idleTimeoutMillis: 60_000, connectionTimeoutMillis: 15_000 }   // 10 at once (the home asks its questions together), kept a minute between clicks
}
const pool = () => (globalThis.__olexMeetPool ||= new pg.Pool(config()))   // opened on the first query, never at build time
// Every query is parameterized: values never become part of the SQL text.
export const q = (text, params = []) => { used(); return (ownDatabase() ? pool().query(text, params) : main.q(text, params)).finally(answered) }
export const one = async (text, params = []) => { used(); try { return ownDatabase() ? (await pool().query(text, params)).rows[0] || null : await main.one(text, params) } finally { answered() } }
