// meet.olexweb.com/.well-known/assetlinks.json: tells Android that the Olexweb Meet app may open meeting links itself
// (verified app links), so a tapped meeting link goes straight into the app for people who have it.
// The fingerprint is the app's signing certificate (SHA-256). MEET_APP_CERTS can add more, comma separated (for
// example the Google Play signing key, once the app is on Play).
import { NextResponse } from 'next/server'
export const dynamic = 'force-dynamic'
const OWN = '97:6B:7B:2E:67:43:7F:43:15:F1:00:67:6D:B3:A9:D4:0C:D5:EF:03:CF:A6:43:A7:4F:80:6E:3E:6E:AF:05:76'
export function GET() {
  const more = String(process.env.MEET_APP_CERTS || '').split(',').map((x) => x.trim().toUpperCase()).filter((x) => /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(x))
  const certs = [...new Set([OWN, ...more])]
  return NextResponse.json([{ relation: ['delegate_permission/common.handle_all_urls'], target: { namespace: 'android_app', package_name: 'com.olexweb.meet', sha256_cert_fingerprints: certs } }],
    { headers: { 'Cache-Control': 'public, max-age=3600' } })
}
