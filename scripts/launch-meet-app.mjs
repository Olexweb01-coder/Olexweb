// One-off (18 Dec): publishes the Olexweb Meet app launch on olexweb.com. Updates the Olexweb Meet entry in Apps and
// products (new picture, words and type) and publishes the launch article at /insights/olexweb-meet-app. Safe to run
// again: it only ever updates these two records. Reads the database address from .env.local, like the site does.
// Run from the site folder: node scripts/launch-meet-app.mjs
import nextEnv from '@next/env'
import pg from 'pg'
nextEnv.loadEnvConfig(process.cwd())
const raw = process.env.DATABASE_URL_POOLED || process.env.DATABASE_URL
if (!raw) { console.log('STOP: no database address (DATABASE_URL) in .env.local. Nothing was changed.'); process.exit(1) }
function tidy(value) {                                          // as lib/admin/dburl.js: quotes, a name in front, psql '...'
  let s = String(value || '').split(/\r?\n/)[0].trim()
  s = s.replace(/^export\s+/, '').replace(/^[A-Z][A-Z0-9_]*\s*=\s*/, '').replace(/^psql\s+/, '').trim().replace(/^['"`]+|['"`]+$/g, '').trim()
  if (!/^postgres(ql)?:\/\/\S+$/.test(s)) { console.log('STOP: the database address in .env.local doesn’t look right. Nothing was changed.'); process.exit(1) }
  return new URL(s)
}
const u = tidy(raw); const local = /^(localhost|127\.0\.0\.1)$/.test(u.hostname)
u.searchParams.delete('sslmode'); u.searchParams.delete('channel_binding')
const db = new pg.Client({ connectionString: u.toString(), ssl: local ? false : { rejectUnauthorized: true } })

const APP = {
  name: 'Olexweb Meet',
  line: 'Free voice and video meetings, now an app for Android, iPhone and computers.',
  kind: 'App · Android, iPhone, computer',
  summary: 'Meet, teach and grow. Start a meeting in one tap and share the link: guests join with no account. No time limit, built for mobile data, encrypted calls, free recordings. Download it for Android, or add it to your iPhone or computer.',
  text: [
    'Olexweb Meet is a meeting app for classes, churches, coaches and teams. Start a meeting in one tap, share the link, and people join from it with no account and no sign-up. Meetings have no time limit.',
    'It’s built for real phones on real mobile data. Meet protects the voice first and lowers video on its own when the signal drops, so people keep hearing each other. Data saver turns other people’s cameras off, and noise cancellation keeps voices clear.',
    'The Android app keeps your call going when the screen is off or while you use other apps, plays voices on the loudspeaker (or your Bluetooth headset), and the Back button no longer ends a call by mistake. Recordings and files you download are saved straight to your phone’s Downloads folder.',
    'Free for everyone: voice meetings with up to 100 people, up to 5 cameras at once, screen sharing, chat, reactions, raise hand, encrypted calls and recordings saved to your device. Olexweb Meet Pro adds full video meetings, polls and quizzes, presentation mode, background music, file sharing in chat and meeting memory.',
  ],
  url: 'https://meet.olexweb.com',
  image: '/v2/sites/olexweb-meet-app-full.webp',
}

const P = (text) => ({ type: 'p', text }), H = (text) => ({ type: 'h', text })
const IMG = (src, alt, cap = '') => ({ type: 'img', text: [src, alt, cap].join(' | ') })
const CTA = (...pairs) => ({ type: 'cta', text: pairs.map(([l, h]) => l + ' | ' + h).join(' || ') })
const POST = {
  slug: 'olexweb-meet-app',
  title: 'Olexweb Meet is now an app you can install',
  summary: 'Olexweb Meet now installs like a normal app. On Android, calls keep going with the screen off, voices play on the loudspeaker and the Back button no longer hangs up. On iPhone and computers, it sits on your home screen or desktop. Free, with no account needed to join.',
  body: [
    IMG('/v2/sites/olexweb-meet-app-full.webp', 'Olexweb Meet, now an app you can install, shown on two phones'),
    P('Olexweb Meet started as a website: open a link, join a meeting. That still works. What’s new is that Meet now installs like a normal app, on Android, iPhone and computers, and the Android app does things a browser tab can’t.'),
    CTA(['Download for Android', 'https://meet.olexweb.com/app.apk'], ['iPhone and computers', 'https://meet.olexweb.com/download']),
    H('Why an app'),
    P('On a phone, a meeting in a browser tab is fragile. Turn the screen off, answer a message, or press Back once too often, and the call can go quiet or end. For a class, a church service or a coaching session, that’s the moment people drop off. The app is built to stop that.'),
    H('What the Android app adds'),
    P('Your call keeps going with the screen off or while you use other apps. An ongoing-call notice keeps it running, the same way a phone call does.'),
    P('Voices come through the loudspeaker, or your Bluetooth headset when one is connected, so you’re not straining to hear.'),
    P('The Back button no longer ends your call. It takes you out of the call screen while the call carries on, and a home button lets you look around the rest of Meet without leaving the meeting.'),
    P('Recordings and files you download are saved straight to your phone’s Downloads folder, and meeting links open in the app.'),
    IMG('/v2/sites/olexweb-meet-app-phones.webp', 'Three phones showing Olexweb Meet: the home screen, checking the microphone and camera, and a call with four people', 'Start in one tap, check your mic and camera, and keep talking with the screen off.'),
    H('Better calls for everyone'),
    P('Alongside the app, calls got sturdier on every device. Voices are levelled to one clear, steady loudness, so a quiet speaker isn’t drowned out. If the host’s connection drops, their place in the meeting is held while they reconnect, and their recording pauses instead of stopping, then carries on in the same file when they’re back within 10 minutes.'),
    H('How to get it'),
    P('Android: open meet.olexweb.com/app.apk on your phone, or tap the button below, and tap Install when the download finishes. Your phone may say the app isn’t from the Play Store. That’s expected: Olexweb Meet isn’t on the Play Store yet.'),
    P('iPhone: open meet.olexweb.com in Safari, tap Share, then Add to Home Screen.'),
    P('Computer: open meet.olexweb.com in Chrome or Edge and click Install in the address bar.'),
    CTA(['Download for Android', 'https://meet.olexweb.com/app.apk'], ['Open Olexweb Meet', 'https://meet.olexweb.com']),
    H('Still free, still no account to join'),
    P('Guests still join from a link with no account. Voice meetings with up to 100 people, up to 5 cameras, screen sharing, chat and recordings are free, with no time limit. Olexweb Meet Pro adds full video meetings, polls and quizzes, presentation mode, background music, file sharing in chat and meeting memory.'),
    H('Who builds it'),
    P('Olexweb Meet is made by Olaitan Adebayo, a Nigerian creative ideator, builder and developer, and the founder of Olexweb. Meet is one of the [apps and products](/apps) Olexweb makes and runs itself.'),
  ],
  seo: { keyword: 'free meeting app', title: 'Olexweb Meet app: free meetings on Android, iPhone, PC', description: 'Olexweb Meet now installs like an app. Calls keep going with the screen off, voices on the loudspeaker, free recordings, no account to join.' },
}
const words = POST.body.filter((b) => b.type === 'p' || b.type === 'h').map((b) => b.text).join(' ').split(/\s+/).length
const minutes = Math.max(1, Math.round(words / 200))
const today = new Date(Date.now() + 3600_000).toISOString().slice(0, 10)          // Lagos date

try {
  await db.connect()
  await db.query('begin')
  const found = await db.query("select id from apps where slug = 'olexweb-meet' or url ilike '%meet.olexweb.com%' order by (slug = 'olexweb-meet') desc, id limit 1")   // the existing Meet entry, even if renamed
  const a = found.rowCount ? await db.query("update apps set name=$2, line=$3, kind=$4, summary=$5, text=$6, url=$7, image=$8, status='live', updated_at=now() where id=$1 returning id",
    [found.rows[0].id, APP.name, APP.line, APP.kind, APP.summary, JSON.stringify(APP.text), APP.url, APP.image]) : { rowCount: 0 }
  if (!a.rowCount) await db.query("insert into apps (slug, name, line, kind, summary, text, url, image, sort, status) values ('olexweb-meet',$1,$2,$3,$4,$5,$6,$7,1,'live')",
    [APP.name, APP.line, APP.kind, APP.summary, JSON.stringify(APP.text), APP.url, APP.image])
  const had = await db.query('select id, published_on from posts where slug=$1', [POST.slug])
  if (had.rowCount) await db.query("update posts set title=$2, summary=$3, body=$4, minutes=$5, seo=$6, status='live', updated_at=now() where slug=$1",
    [POST.slug, POST.title, POST.summary, JSON.stringify(POST.body), minutes, JSON.stringify(POST.seo)])
  else await db.query("insert into posts (slug, title, summary, body, minutes, seo, status, published_on) values ($1,$2,$3,$4,$5,$6,'live',$7)",
    [POST.slug, POST.title, POST.summary, JSON.stringify(POST.body), minutes, JSON.stringify(POST.seo), today])
  await db.query('commit')
  console.log(`OK: Apps and products entry ${a.rowCount ? 'updated' : 'added'}; article ${had.rowCount ? 'updated' : 'published'} (olexweb.com/insights/${POST.slug}).`)
  await db.end()
} catch (e) {
  try { await db.query('rollback') } catch {}
  console.log('STOP: the database step failed, nothing was changed there: ' + (e && e.message)); process.exit(1)
}
