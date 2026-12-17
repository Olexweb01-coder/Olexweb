// Olexweb Meet's service worker. It makes the app installable, shows a friendly page when there's no connection, and shows phone notifications.
// It stores nothing private: never meetings, API answers, recordings or video. Pages always come fresh from the network.
const CACHE = 'olexweb-meet-v1', OFFLINE = '/meet/offline.html'
self.addEventListener('install', (e) => { e.waitUntil(caches.open(CACHE).then((c) => c.addAll([OFFLINE, '/meet/icon-192.png'])).then(() => self.skipWaiting())) })
self.addEventListener('activate', (e) => { e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())) })
self.addEventListener('fetch', (e) => {
  const r = e.request
  if (r.method !== 'GET' || r.mode !== 'navigate' || new URL(r.url).origin !== self.location.origin) return   // everything else goes straight to the network
  e.respondWith(fetch(r).catch(() => caches.match(OFFLINE)))
})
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
