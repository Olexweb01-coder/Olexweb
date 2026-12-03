// Install 76: checks the settings the GitHub autopilot job was given (OLEX_ENV), one by one, without changing, posting or
// sending anything. Each key gets a tiny read-only call to its own service. The answer holds only setting names and a
// fixed word for each (ok, wrong, not set, ...): never a value and never what a service replied, because the runs of a
// public repository can be seen by anyone. Used by .github/workflows/autopilot.yml ("check keys").
import 'server-only'
import { one } from '@/lib/admin/db'
import { decrypt } from '@/lib/admin/crypto'

const env = (n) => String(process.env[n] || '').trim()
const has = (...n) => n.every((x) => env(x))
async function call(url, init = {}, ms = 15000) {
  try { return await fetch(url, { cache: 'no-store', ...init, signal: AbortSignal.timeout(ms) }) } catch { return null }
}
// a service's answer → one fixed word
const word = (r, okStatuses = [200]) => (!r ? 'no answer (try again later)' : okStatuses.includes(r.status) ? 'ok' : r.status === 401 || r.status === 403 ? 'wrong' : r.status === 429 ? 'ok (busy right now)' : 'could not check (' + r.status + ')')
const bearer = (k) => ({ headers: { Authorization: 'Bearer ' + k } })

export async function checkKeys() {
  const out = []
  const add = (name, result) => out.push({ name, result })

  // the database, and AUTH_SECRET against the sign-ins it locked
  let dbOk = false
  try { await one('select 1'); dbOk = true; add('DATABASE_URL', 'ok') } catch { add('DATABASE_URL', env('DATABASE_URL') ? 'wrong (cannot connect)' : 'not set') }
  if (env('MEET_DATABASE_URL')) {
    try { const m = await import('@/lib/meet/db'); await m.one('select 1'); add('MEET_DATABASE_URL', 'ok') } catch { add('MEET_DATABASE_URL', 'wrong (cannot connect)') }
  }
  const saved = {}
  if (!dbOk) add('AUTH_SECRET', env('AUTH_SECRET') ? 'could not check (needs the database)' : 'not set')
  if (dbOk) {
    const rows = [
      ['YouTube sign-in', "select refresh_enc as v from yt_account where id = 1 and refresh_enc is not null"],
      ['Facebook Page sign-in', "select token_enc as v from meta_pages where selected and token_enc is not null limit 1"],
      ['LinkedIn sign-in', "select token_enc as v from li_settings where id = 1 and token_enc is not null"],
      ['admin two-step codes', "select totp_secret_enc as v from admin_users where totp_secret_enc is not null limit 1"],
    ]
    if (!env('AUTH_SECRET')) add('AUTH_SECRET', 'not set')
    else for (const [what, sql] of rows) {
      const r = await one(sql).catch(() => null)
      if (!r) { add('AUTH_SECRET (' + what + ')', 'nothing saved to test'); continue }
      try { saved[what] = decrypt(r.v); add('AUTH_SECRET (' + what + ')', 'ok') } catch { add('AUTH_SECRET (' + what + ')', 'wrong (cannot unlock it)') }
    }
  }

  // YouTube: renew the sign-in once (read-only: the saved sign-in is not changed)
  if (!has('YT_CLIENT_ID', 'YT_CLIENT_SECRET')) add('YT_CLIENT_ID + YT_CLIENT_SECRET', 'not set')
  else if (!saved['YouTube sign-in']) add('YT_CLIENT_ID + YT_CLIENT_SECRET', 'could not check (needs the YouTube sign-in)')
  else {
    const r = await call(env('YT_TOKEN_URL') || 'https://oauth2.googleapis.com/token', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'refresh_token', refresh_token: saved['YouTube sign-in'], client_id: env('YT_CLIENT_ID'), client_secret: env('YT_CLIENT_SECRET') }) })
    const j = r ? await r.json().catch(() => ({})) : {}
    add('YT_CLIENT_ID + YT_CLIENT_SECRET', r && r.ok ? 'ok' : j.error === 'invalid_client' || j.error === 'unauthorized_client' ? 'wrong' : j.error === 'invalid_grant' ? 'ok, but the YouTube sign-in has ended (connect again in the admin)' : word(r))
  }
  // Facebook: Meta's own token check, with the app's id and secret
  if (!has('META_APP_ID', 'META_APP_SECRET')) add('META_APP_ID + META_APP_SECRET', 'not set')
  else {
    const app = env('META_APP_ID') + '|' + env('META_APP_SECRET')
    const u = new URL((env('META_GRAPH_BASE') || 'https://graph.facebook.com') + '/debug_token')
    u.searchParams.set('input_token', saved['Facebook Page sign-in'] || app); u.searchParams.set('access_token', app)
    const r = await call(u), j = r ? await r.json().catch(() => ({})) : {}
    add('META_APP_ID + META_APP_SECRET', r && r.ok && j.data ? (saved['Facebook Page sign-in'] && j.data.is_valid === false ? 'ok, but the Facebook sign-in has ended (connect again in the admin)' : 'ok') : r && (r.status === 400 || r.status === 401) ? 'wrong' : word(r))
  }
  // LinkedIn: its token check, with the app's id and secret
  if (!has('LINKEDIN_CLIENT_ID', 'LINKEDIN_CLIENT_SECRET')) add('LINKEDIN_CLIENT_ID + LINKEDIN_CLIENT_SECRET', 'not set')
  else if (!saved['LinkedIn sign-in']) add('LINKEDIN_CLIENT_ID + LINKEDIN_CLIENT_SECRET', 'could not check (needs the LinkedIn sign-in)')
  else {
    const r = await call((env('LI_AUTH_BASE') || 'https://www.linkedin.com/oauth/v2') + '/introspectToken', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ client_id: env('LINKEDIN_CLIENT_ID'), client_secret: env('LINKEDIN_CLIENT_SECRET'), token: saved['LinkedIn sign-in'] }) })
    const j = r ? await r.json().catch(() => ({})) : {}
    add('LINKEDIN_CLIENT_ID + LINKEDIN_CLIENT_SECRET', r && r.ok ? (j.active === false ? 'ok, but the LinkedIn sign-in has ended (connect again in the admin)' : 'ok') : word(r))
  }

  // the AI services: list models (or one 1-word answer where there's no list)
  if (env('GEMINI_API_KEY')) add('GEMINI_API_KEY', word(await call((env('ASSISTANT_GEMINI_BASE') || 'https://generativelanguage.googleapis.com') + '/v1beta/models?pageSize=1', { headers: { 'x-goog-api-key': env('GEMINI_API_KEY') } }), [200]).replace('could not check (400)', 'wrong'))
  const lists = { GROQ_API_KEY: 'https://api.groq.com/openai/v1/models', OPENROUTER_API_KEY: 'https://openrouter.ai/api/v1/key', NVIDIA_API_KEY: 'https://integrate.api.nvidia.com/v1/models',
    MISTRAL_API_KEY: 'https://api.mistral.ai/v1/models', COHERE_API_KEY: 'https://api.cohere.com/v1/models?page_size=1', CEREBRAS_API_KEY: 'https://api.cerebras.ai/v1/models' }
  for (const [n, u] of Object.entries(lists)) if (env(n)) add(n, word(await call(u, bearer(env(n)))))
  if (env('ZAI_API_KEY')) {
    const r = await call('https://api.z.ai/api/paas/v4/chat/completions', { method: 'POST', headers: { Authorization: 'Bearer ' + env('ZAI_API_KEY'), 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: 'glm-4.5-flash', messages: [{ role: 'user', content: 'Say ok' }], max_tokens: 2 }) }, 30000)
    add('ZAI_API_KEY', word(r))
  }
  if (env('CLOUDFLARE_AI_TOKEN')) {
    let r = await call('https://api.cloudflare.com/client/v4/user/tokens/verify', bearer(env('CLOUDFLARE_AI_TOKEN')))
    if (r && !r.ok && env('CLOUDFLARE_ACCOUNT_ID')) r = await call(`https://api.cloudflare.com/client/v4/accounts/${encodeURIComponent(env('CLOUDFLARE_ACCOUNT_ID'))}/tokens/verify`, bearer(env('CLOUDFLARE_AI_TOKEN')))
    add('CLOUDFLARE_AI_TOKEN', r && (r.status === 400 || r.status === 404) ? 'wrong' : word(r))
  }
  if (env('DEEPGRAM_API_KEY')) add('DEEPGRAM_API_KEY', word(await call('https://api.deepgram.com/v1/projects', { headers: { Authorization: 'Token ' + env('DEEPGRAM_API_KEY') } })))

  // email
  if (env('RESEND_API_KEY')) {
    const r = await call('https://api.resend.com/domains', bearer(env('RESEND_API_KEY'))), j = r && !r.ok ? await r.json().catch(() => ({})) : {}
    add('RESEND_API_KEY', j.name === 'restricted_api_key' ? 'ok' : word(r))
  }
  if (has('MAILJET_API_KEY', 'MAILJET_SECRET_KEY')) add('MAILJET_API_KEY + MAILJET_SECRET_KEY', word(await call('https://api.mailjet.com/v3/REST/user', { headers: { Authorization: 'Basic ' + Buffer.from(env('MAILJET_API_KEY') + ':' + env('MAILJET_SECRET_KEY')).toString('base64') } })))
  if (has('GMAIL_USER', 'GMAIL_APP_PASSWORD')) {
    try {
      const nm = await import('nodemailer'), t = (nm.default || nm).createTransport({ host: 'smtp.gmail.com', port: 465, secure: true, auth: { user: env('GMAIL_USER'), pass: env('GMAIL_APP_PASSWORD') }, connectionTimeout: 15000 })
      await t.verify(); add('GMAIL_USER + GMAIL_APP_PASSWORD', 'ok')                 // signs in only; nothing is sent
    } catch (e) { add('GMAIL_USER + GMAIL_APP_PASSWORD', /auth|535|534|invalid login/i.test(String(e && e.message)) ? 'wrong' : 'no answer (try again later)') }
  }

  // files and the video factory
  if (env('BLOB_READ_WRITE_TOKEN')) {
    try { const { list } = await import('@vercel/blob'); await list({ limit: 1 }); add('BLOB_READ_WRITE_TOKEN', 'ok') } catch (e) { add('BLOB_READ_WRITE_TOKEN', /access denied|unauthor|forbidden|invalid/i.test(String(e && e.message)) ? 'wrong' : 'no answer (try again later)') }
  }
  if (has('STORAGE_ENDPOINT', 'STORAGE_BUCKET', 'STORAGE_ACCESS_KEY_ID', 'STORAGE_SECRET_ACCESS_KEY')) {
    try {
      const { AwsClient } = await import('aws4fetch')
      const c = new AwsClient({ accessKeyId: env('STORAGE_ACCESS_KEY_ID'), secretAccessKey: env('STORAGE_SECRET_ACCESS_KEY'), region: env('STORAGE_REGION') || 'auto', service: 's3' })
      const r = await c.fetch(env('STORAGE_ENDPOINT').replace(/\/$/, '') + '/' + env('STORAGE_BUCKET') + '?list-type=2&max-keys=1', { signal: AbortSignal.timeout(15000) }).catch(() => null)
      add('STORAGE_ACCESS_KEY_ID + STORAGE_SECRET_ACCESS_KEY', word(r))
    } catch { add('STORAGE_ACCESS_KEY_ID + STORAGE_SECRET_ACCESS_KEY', 'could not check') }
  }
  if (env('FACTORY_GH_TOKEN')) add('FACTORY_GH_TOKEN', word(await call('https://api.github.com/repos/' + (env('FACTORY_REPO') || 'Olexweb01-coder/olexweb-factory'), { headers: { Authorization: 'Bearer ' + env('FACTORY_GH_TOKEN'), Accept: 'application/vnd.github+json', 'User-Agent': 'olexweb-keycheck' } })))
  if (env('COMPANIES_HOUSE_API_KEY')) add('COMPANIES_HOUSE_API_KEY', word(await call('https://api.company-information.service.gov.uk/search/companies?q=olex&items_per_page=1', { headers: { Authorization: 'Basic ' + Buffer.from(env('COMPANIES_HOUSE_API_KEY') + ':').toString('base64') } })))

  // set, but tested only by a real run (no safe read-only call for them)
  for (const n of ['FACTORY_SECRET', 'SERPER_API_KEY', 'PAGESPEED_API_KEY', 'GSC_PRIVATE_KEY', 'GA_SA_KEY', 'POLLINATIONS_TOKEN', 'OWN_MAIL_TOKEN', 'VAPID_PRIVATE_KEY'])
    if (env(n)) add(n, 'set (checked by the first real run)')
  const wrong = out.filter((x) => /^wrong|^not set/.test(x.result)).length
  return { checks: out, wrong }
}
