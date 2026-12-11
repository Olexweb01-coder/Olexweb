// Private file storage for paid courses: a Cloudflare R2 bucket (S3-compatible). Server only: the keys never reach a browser.
// Nobody can open a file in it without a signed link from here, and every link stops working after a few hours.
// Settings (Vercel → olexweb → Settings → Environment Variables): R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, R2_BUCKET.
import 'server-only'
import { AwsClient } from 'aws4fetch'

export const r2Ready = () => !!(process.env.R2_ACCOUNT_ID && process.env.R2_ACCESS_KEY_ID && process.env.R2_SECRET_ACCESS_KEY && process.env.R2_BUCKET)
export const KEY_OK = /^[a-z0-9][a-z0-9\-/]{0,150}\.(m4a|mp3|wav|aac|ogg|opus|pdf|mp4|zip)$/
const client = () => (globalThis.__olexR2 ||= new AwsClient({ accessKeyId: process.env.R2_ACCESS_KEY_ID.trim(), secretAccessKey: process.env.R2_SECRET_ACCESS_KEY.trim(), region: 'auto', service: 's3' }))
const objectUrl = (key) => `https://${process.env.R2_ACCOUNT_ID.trim()}.r2.cloudflarestorage.com/${encodeURIComponent(process.env.R2_BUCKET.trim())}/${key.split('/').map(encodeURIComponent).join('/')}`

// a link that works for `seconds` only; with `downloadAs` the browser saves it under that name instead of playing it
export async function signedLink(key, { method = 'GET', seconds = 6 * 3600, downloadAs, type } = {}) {
  if (!r2Ready()) throw new Error('Private storage isn’t set up yet.')
  if (!KEY_OK.test(key)) throw new Error('Bad file name.')
  const u = new URL(objectUrl(key))
  u.searchParams.set('X-Amz-Expires', String(seconds))
  if (downloadAs) u.searchParams.set('response-content-disposition', `attachment; filename="${String(downloadAs).replace(/[^\w\- .]/g, '')}"`)
  const signed = await client().sign(u.toString(), { method, aws: { signQuery: true, allHeaders: false }, ...(type && method === 'PUT' ? { headers: { 'Content-Type': type } } : {}) })
  return signed.url
}
// copy a file the site already serves (e.g. /aoc/part-1.m4a) into the bucket; used once to move the course out of the public folder
export async function copyIn(key, sourceUrl, type) {
  const r = await fetch(sourceUrl, { cache: 'no-store' }); if (!r.ok) throw new Error(`Couldn’t read ${sourceUrl} (${r.status}).`)
  const body = new Uint8Array(await r.arrayBuffer()), ct = type || r.headers.get('content-type') || 'application/octet-stream'
  // a signed link plus a plain body, so the size is sent up front (R2 refuses a streamed upload with 411 Length Required)
  const put = await fetch(await signedLink(key, { method: 'PUT', seconds: 600 }), { method: 'PUT', body, headers: { 'Content-Type': ct, 'Content-Length': String(body.length) }, cache: 'no-store' })
  if (!put.ok) throw new Error(`Private storage refused the file (${put.status}). Check the R2 keys in Vercel.`)
  return body.length
}
// is the file really there? (after an upload from the admin)
export async function exists(key) {
  const r = await client().fetch(objectUrl(key), { method: 'HEAD' }).catch(() => null)
  return !!(r && r.ok)
}
