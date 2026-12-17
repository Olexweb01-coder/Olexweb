// Olexweb Meet's service worker. It makes the app installable, shows a friendly page when there's no connection, and shows phone notifications.
// It stores nothing private for other people to see: never meetings' sound or video, recordings or API answers.
// Opening fast (2026-12-17): the app's own files (/_next/static, which never change once built) are kept on the phone, and
// the signed-in app's home page is kept too, so Meet opens at once from the phone; a fresh copy is fetched behind it every
// time and kept for the next open. Signed out (or signing out) removes the kept page. Every other page comes fresh from the network.
const CACHE = 'olexweb-meet-v1', FILES = 'olexweb-meet-files-v1', PAGE = 'olexweb-meet-page-v1', OFFLINE = '/meet/offline.html'
const KEEP = [CACHE, FILES, PAGE], MAX_FILES = 400
self.addEventListener('install', (e) => { e.waitUntil(caches.open(CACHE).then((c) => c.addAll([OFFLINE, '/meet/icon-192.png'])).then(() => self.skipWaiting())) })
self.addEventListener('activate', (e) => { e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => !KEEP.includes(k)).map((k) => caches.delete(k)))).then(() => self.clients.claim())) })
const isApp = (t) => t.includes('id="meet-app"')                                   // the signed-in app (MeetApp.jsx), not the signed-out home
async function trim() { const c = await caches.open(FILES), ks = await c.keys(); for (const k of ks.slice(0, Math.max(0, ks.length - MAX_FILES))) await c.delete(k) }
// a fresh home page from the network; kept for the next open only when it is the signed-in app
async function freshHome(r) {
  const res = await fetch(r)
  try {
    const c = await caches.open(PAGE)
    if (res.ok && res.type === 'basic' && !res.redirected && isApp(await res.clone().text())) await c.put('/', res.clone())
    else await c.delete('/')
  } catch {}
  return res
}
self.addEventListener('fetch', (e) => {
  const r = e.request
  if (r.method !== 'GET') return
  const u = new URL(r.url)
  if (u.origin !== self.location.origin) return                                     // everything else goes straight to the network
  if (u.pathname.startsWith('/_next/static/')) {                                    // built files: named by their content, safe to keep
    e.respondWith(caches.open(FILES).then(async (c) => {
      const hit = await c.match(r); if (hit) return hit
      const res = await fetch(r); if (res.ok && res.type === 'basic') { c.put(r, res.clone()).then(() => (Math.random() < 0.05 ? trim() : null)).catch(() => {}) }
      return res
    }))
    return
  }
  if (r.mode !== 'navigate') return
  if (u.pathname === '/' && !u.search) {                                            // the app's home: open at once from the phone, refresh behind it
    const fresh = freshHome(r)
    e.waitUntil(fresh.then(() => {}, () => {}))
    e.respondWith(caches.open(PAGE).then((c) => c.match('/')).then((hit) => hit || fresh.catch(() => caches.match(OFFLINE))))
    return
  }
  e.respondWith(fetch(r).catch(() => caches.match(OFFLINE)))
})
// the app asks to forget the kept page (signing out)
self.addEventListener('message', (e) => { if (e.data === 'forget-page') e.waitUntil(caches.delete(PAGE)) })
// Phone notifications (reminders, people you follow, streaks…): shown as they arrive; a tap opens Meet there and tells
// Meet the notification worked (a random one-time token, nothing else).
self.addEventListener('push', (e) => {
  let d = {}; try { d = e.data ? e.data.json() : {} } catch {}
  const title = String(d.title || 'Olexweb Meet').slice(0, 80)
  e.waitUntil(self.registration.showNotification(title, { body: String(d.body || '').slice(0, 200), icon: '/meet/icon-192.png', badge: '/meet/icon-192.png',
    tag: d.tag || undefined, renotify: !!d.tag, data: { url: typeof d.url === 'string' && /^\/(?!\/)/.test(d.url) ? d.url : '/', t: d.t || '' } }))
})
self.addEventListener('notificationclick', (e) => {
  e.notification.close()
  const { url = '/', t = '' } = e.notification.data || {}
  const target = new URL(url, self.location.origin); if (t) target.searchParams.set('nz', t)
  e.waitUntil(Promise.all([
    t ? fetch('/api/meet/push?tap=' + encodeURIComponent(t), { cache: 'no-store', credentials: 'omit' }).catch(() => {}) : null,
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((list) => {
      for (const c of list) if (new URL(c.url).origin === self.location.origin && 'navigate' in c) return c.navigate(target.href).then((w) => (w || c).focus()).catch(() => self.clients.openWindow(target.href))
      return self.clients.openWindow(target.href)
    }),
  ]))
})
