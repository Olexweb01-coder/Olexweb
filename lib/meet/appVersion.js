// The Olexweb Meet Android app says its version in every request: "OlexwebMeetApp/1.0.<n>" (web pages inside the app
// and the app's own requests). Newer apps add "upd" (the meet.olexweb.com download: it updates itself) or "store"
// (an app-store build: the store updates it).
export function appVersion(userAgent) {
  const m = /OlexwebMeetApp\/1\.0\.(\d+)(?: \((?:Android; )?(upd|store)\)| (upd|store))?/.exec(String(userAgent || ''))
  if (!m) return null
  return { code: Number(m[1]), kind: m[2] || m[3] || 'old' }
}
// MEET_APP_MIN_VERSION (a number, e.g. 60): app versions below it are asked to update before signing in with email or
// password. Not set = every version may sign in (the default).
export function appTooOld(userAgent) {
  const min = Number(process.env.MEET_APP_MIN_VERSION || 0)
  const v = appVersion(userAgent)
  return !!(min > 0 && v && v.kind !== 'store' && v.code < min)
}
export const UPDATE_TEXT = 'Please update the Meet app to sign in: open meet.olexweb.com/download on this phone, install the new version over this one, then sign in again.'
