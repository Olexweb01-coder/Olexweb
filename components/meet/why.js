// When something in Meet can't work, say why: the real cause (a permission this browser or phone said no to, a phone
// that can't do it, the app not installed, no internet) and the way out (steps for this exact browser, a Download or
// Reload button). A cause is named only when it was actually seen; anything else is reported as Meet's own problem.
// showWhy(card) opens the card (components/meet/WhyCard.jsx, on every Meet page that can call or record).
import { appVersion } from '@/lib/meet/appVersion'

const ua = () => (typeof navigator === 'undefined' ? '' : navigator.userAgent || '')
export const APK = 'https://meet.olexweb.com/app.apk'

export function device() {
  const u = ua()
  const app = appVersion(u)
  const ios = /iPhone|iPad|iPod/.test(u) || (/Macintosh/.test(u) && typeof navigator !== 'undefined' && navigator.maxTouchPoints > 1)
  const android = !ios && /Android/i.test(u)
  let standalone = false
  try { standalone = matchMedia('(display-mode: standalone)').matches || matchMedia('(display-mode: minimal-ui)').matches || !!navigator.standalone } catch {}
  const inside = /FBAN|FBAV|FB_IAB/.test(u) ? 'Facebook' : /Instagram/.test(u) ? 'Instagram' : /musical_ly|TikTok|BytedanceWebview/.test(u) ? 'TikTok'
    : /Snapchat/.test(u) ? 'Snapchat' : /LinkedInApp/.test(u) ? 'LinkedIn' : /\bLine\//.test(u) ? 'LINE' : /Twitter/.test(u) ? 'X' : null
  const browser = /SamsungBrowser/.test(u) ? 'samsung' : /Edg(A|iOS)?\//.test(u) ? 'edge' : /OPR\/|Opera/.test(u) ? 'opera' : /Firefox|FxiOS/.test(u) ? 'firefox'
    : /CriOS/.test(u) ? 'chrome-ios' : /Chrome\//.test(u) ? 'chrome' : /Safari\//.test(u) ? 'safari' : 'other'
  return { app, ios, android, standalone: standalone && !app, inside, browser, mac: !ios && /Macintosh|Mac OS X/.test(u), win: /Windows/.test(u) }
}

export function showWhy(card) { if (card && typeof window !== 'undefined') window.dispatchEvent(new CustomEvent('meet-why', { detail: card })) }

const reload = { label: 'Reload the page', run: () => location.reload() }
const download = (label = 'Download the Meet app') => ({ label, href: APK, primary: true })
const word = { mic: 'microphone', cam: 'camera', notifications: 'notifications' }
const Word = { mic: 'Microphone', cam: 'Camera', notifications: 'Notifications' }

// where this browser keeps its "allow" switch for meet.olexweb.com
function siteSteps(kind) {
  const d = device(), W = Word[kind], allow = kind === 'notifications' ? 'Allow' : 'Allow'
  const androidChrome = `If it’s already allowed there, Android itself may be blocking Chrome: open Android Settings → Apps → Chrome → Permissions → ${W} → Allow.`
  if (d.standalone && d.android) return [`Open Chrome and go to meet.olexweb.com.`, `Tap the icon at the left of the address bar → Permissions → turn on ${W}.`, `Come back here and reload.`, androidChrome]
  if (d.ios) {
    if (d.browser === 'chrome-ios' || d.browser === 'edge' || d.browser === 'firefox') return [`Open the iPhone Settings app → scroll to this browser (${d.browser === 'chrome-ios' ? 'Chrome' : d.browser === 'edge' ? 'Edge' : 'Firefox'}) → turn on ${W}.`, 'Come back here and reload.']
    if (kind === 'notifications') return ['Notifications on iPhone work only after you add Meet to your Home Screen: tap Share → Add to Home Screen, then open Meet from there.', 'If you already did: open the iPhone Settings app → Notifications → Olexweb Meet → Allow Notifications.']
    return [`Tap the page button (aA) at the left of the address bar → Website Settings → ${W} → Allow.`, `Or open the iPhone Settings app → Safari → ${W} → Ask or Allow.`, 'Then reload this page.']
  }
  if (d.browser === 'samsung') return [`Tap the menu (☰) → Settings → Sites and downloads → Site permissions → ${W}.`, `Find meet.olexweb.com and allow it, then reload.`, androidChrome.replace(/Chrome/g, 'Samsung Internet')]
  if (d.browser === 'firefox') return d.android
    ? [`Tap the lock at the left of the address bar and turn on ${W}.`, 'Then reload this page.']
    : [`Click the crossed-out ${word[kind]} icon (or the lock) in the address bar.`, `Click the × next to “Blocked”, or set ${W} to ${allow}.`, 'Then reload this page.']
  if (d.browser === 'safari') return [`In the menu bar choose Safari → Settings → Websites → ${W}.`, `Set meet.olexweb.com to ${allow}, then reload this page.`]
  if (d.browser === 'chrome' || d.browser === 'edge' || d.browser === 'opera') return d.android
    ? [`Tap the icon at the left of the address bar → Permissions → turn on ${W}.`, 'Then reload this page.', androidChrome.replace(/Chrome/g, d.browser === 'edge' ? 'Edge' : d.browser === 'opera' ? 'Opera' : 'Chrome')]
    : [`Click the icon at the left of the address bar (a lock or two sliders).`, `Set ${W} to ${allow} (in Edge: Permissions for this site → ${W} → ${allow}).`, 'Then reload this page.']
  return [`Open this browser’s settings for meet.olexweb.com and allow the ${word[kind]}.`, 'Then reload this page.']
}

// the computer or phone itself (not the browser) is blocking it
function systemSteps(kind) {
  const d = device(), W = Word[kind]
  const name = { chrome: 'Chrome', edge: 'Edge', firefox: 'Firefox', opera: 'Opera', safari: 'Safari' }[d.browser] || 'your browser'
  if (d.mac) return kind === 'screen'
    ? [`Open System Settings → Privacy & Security → Screen & System Audio Recording.`, `Turn on ${name}.`, `Quit ${name} completely and open it again, then rejoin.`]
    : [`Open System Settings → Privacy & Security → ${W}.`, `Turn on ${name}.`, `Quit ${name} completely and open it again, then rejoin.`]
  if (d.win) return [`Open Windows Settings → Privacy & security → ${W}.`, `Turn on “${W} access” and “Let desktop apps access your ${word[kind]}”.`, 'Then reload this page.']
  if (d.android) return [`Open Android Settings → Apps → ${name} → Permissions → ${W} → Allow.`, 'Then reload this page.']
  return [`Your device’s privacy settings are blocking the ${word[kind]} for this browser. Allow it there, then reload this page.`]
}

function appSettings(kind) {
  const can = (() => { try { return typeof window.OlexApp.openSettings === 'function' } catch { return false } })()
  return {
    steps: [`Open Android Settings → Apps → Olexweb Meet → Permissions → ${Word[kind]} → Allow.`, 'Then come back to the call.'],
    actions: can ? [{ label: 'Open app settings', primary: true, run: () => { try { window.OlexApp.openSettings() } catch {} } }] : [],
  }
}

async function permState(kind) {
  try { const p = await navigator.permissions.query({ name: kind === 'mic' ? 'microphone' : kind === 'cam' ? 'camera' : 'notifications' }); return p.state } catch { return '' }
}
function appAllows(kind) { try { const f = window.OlexApp[kind === 'mic' ? 'micAllowed' : 'camAllowed']; return typeof f === 'function' ? !!f.call(window.OlexApp) : null } catch { return null } }

// the microphone or camera didn't start: why, and what to do
export async function whyMedia(e, kind = 'mic', retry) {
  const d = device(), w = word[kind], name = e && e.name, msg = String((e && e.message) || '')
  const again = retry ? [{ label: 'Try again', primary: true, run: retry }] : []
  if (d.inside) return { title: `${d.inside}’s browser can’t use your ${w}`, text: `You opened this link inside the ${d.inside} app, and its built-in browser doesn’t allow ${w}s. Open the link in your phone’s own browser and join from there.`,
    steps: ['Tap the ⋯ menu (top or bottom corner).', `Choose “Open in browser” (or “Open in Chrome” / “Open in Safari”).`], actions: [{ label: 'Copy the meeting link', primary: true, run: () => navigator.clipboard && navigator.clipboard.writeText(location.href) }] }
  if (typeof window !== 'undefined' && (!window.isSecureContext || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia))
    return { title: `This browser can’t use a ${w} here`, text: d.ios ? `Open this meeting in Safari to use your ${w}.` : `Open this meeting in Chrome, Edge, Firefox or Safari to use your ${w}.` }
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError' || name === 'SecurityError') {
    if (d.app) {
      const ok = appAllows(kind)
      const s = appSettings(kind)
      return { title: `The Meet app isn’t allowed to use your ${w}`, text: ok === false ? `Your phone’s settings have the ${w} turned off for Olexweb Meet.` : `You said no when the app asked for the ${w}.`, steps: s.steps, actions: [...s.actions, ...(ok === false ? [] : again)] }
    }
    if (/system/i.test(msg)) return { title: `Your ${d.mac ? 'Mac' : d.win ? 'computer' : 'phone'} is blocking the ${w}`, text: `Your ${d.mac ? 'Mac' : d.win ? 'Windows' : 'phone'} privacy settings don’t let this browser use the ${w}, so Meet can’t turn it on.`, steps: systemSteps(kind), actions: [reload] }
    const st = await permState(kind)
    if (st === 'prompt') return { title: `The ${w} wasn’t allowed`, text: `The browser asked to use your ${w} and the question was closed without “Allow”. Tap Try again and choose Allow.`, actions: again }
    return { title: `You blocked the ${w} for Meet in this browser`, text: `This browser remembers an earlier “Block” for meet.olexweb.com, so it won’t let Meet use your ${w} until you change it.`, steps: siteSteps(kind), actions: [reload] }
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError' || name === 'OverconstrainedError')
    return { title: `No ${w} found`, text: `This ${d.android || d.ios ? 'phone' : 'device'} doesn’t have a ${w} Meet can use${kind === 'mic' ? '. Plug in a headset or microphone' : ''}, then try again.`, actions: again }
  if (name === 'NotReadableError' || name === 'TrackStartError' || name === 'AbortError')
    return { title: `Your ${w} is busy`, text: `Another app is using your ${w} (a phone call, WhatsApp call or another meeting app). Close it or end that call, then try again.`,
      steps: d.win ? [`If nothing else is using it, Windows may be blocking it: Settings → Privacy & security → ${Word[kind]} → turn on “Let desktop apps access your ${w}”.`] : undefined, actions: again }
  return ourFault(`Turning on the ${w}`, e, retry)
}

// screen sharing can't start here, or didn't
export function whyNoShare() {
  const d = device()
  if (d.app) return { title: 'Update the Meet app to share your screen', text: 'This version of the app can’t share your screen yet. The new version can. Install it over this one and you stay signed in.', actions: [download('Update the app')] }
  if (d.ios) return { title: 'iPhone doesn’t allow screen sharing from a browser', text: 'Apple doesn’t let any browser on iPhone or iPad share the screen. Join from a computer to share, or use an Android phone with the Meet app.' }
  if (d.android && d.standalone) return { title: 'Screen sharing needs the full Meet app', text: 'You’re using the version of Meet added from Chrome. Android doesn’t let it share your screen, but the full Meet app can. It also keeps calls going with the screen off. Once it’s installed, you can remove this one.', actions: [download()] }
  if (d.android) return { title: 'Screen sharing on Android needs the Meet app', text: 'Android doesn’t let browsers share the screen. The free Olexweb Meet app can: download it, open this meeting there, then tap Share screen.', actions: [download()] }
  return { title: 'This browser can’t share your screen', text: 'Open this meeting in Chrome, Edge, Firefox or Safari on a computer to share your screen.' }
}
export function whyShareFailed(e, retry) {
  const d = device(), name = e && e.name, msg = String((e && e.message) || '')
  const again = retry ? [{ label: 'Try again', primary: true, run: retry }] : []
  if (e && e.why === 'denied') return { title: 'Screen sharing wasn’t allowed', text: 'Android asked whether to start recording your screen, and it was cancelled. Tap Try again and choose “Start now”.', actions: again }
  if (d.app) return ourFault('Screen sharing in the app', e, retry)
  if (name === 'NotAllowedError' && /system/i.test(msg)) return { title: `Your ${d.mac ? 'Mac' : 'computer'} is blocking screen sharing`, text: 'Your computer’s privacy settings don’t let this browser record the screen.', steps: systemSteps('screen'), actions: [reload] }
  if (name === 'NotAllowedError' || name === 'AbortError') return null                    // they pressed Cancel in the browser's own picker: nothing to explain
  if (name === 'NotReadableError') return { title: 'Your screen couldn’t be captured', text: 'Something on your computer is stopping the browser from capturing the screen (often a privacy or screen-protection app). Try sharing one window or tab instead.', actions: again }
  return ourFault('Screen sharing', e, retry)
}

// recording or AI notes started, but this device's microphone is blocked: the host's own voice won't be in it
export async function warnMicForRecording(kind = 'recording') {
  const d = device()
  const blocked = d.app ? appAllows('mic') === false : (await permState('mic')) === 'denied'
  if (!blocked) return
  const fix = d.app ? appSettings('mic') : { steps: siteSteps('mic'), actions: [reload] }
  showWhy({ title: `Your voice won’t be in the ${kind === 'notes' ? 'AI notes' : 'recording'}`, text: `The ${kind === 'notes' ? 'AI notes are' : 'recording is'} on and picks up everyone else, but your microphone is blocked ${d.app ? 'for the Meet app' : 'for Meet in this browser'}, so your own voice can’t be included.`, steps: fix.steps, actions: fix.actions })
}
// recording couldn't be saved on this device
export function whyRecordFailed(e) {
  const name = e && e.name, msg = String((e && e.message) || '')
  if (name === 'QuotaExceededError' || /quota|space/i.test(msg)) return { title: 'This device is out of space', text: 'Recordings are saved on your device, and it has no room left. Free up some space (old videos or apps), then start recording again.' }
  if (name === 'InvalidStateError' || name === 'UnknownError' || /indexeddb|database/i.test(msg)) return { title: 'Private browsing can’t save recordings', text: 'This window doesn’t let Meet save files on your device (private or incognito mode does this). Open Meet in a normal window to record.' }
  if (msg && /browser/i.test(msg)) return { title: 'This browser can’t record', text: msg }
  return ourFault('Recording', e)
}
// notifications refused
export function whyNotifications() {
  const d = device()
  if (d.app) return { title: 'Notifications are off for the Meet app', text: 'Your phone’s settings have notifications turned off for Olexweb Meet.', ...appSettings('notifications') }
  return { title: 'You blocked notifications for Meet in this browser', text: 'This browser remembers an earlier “Block” for meet.olexweb.com, so Meet can’t send you notifications until you change it.', steps: siteSteps('notifications'), actions: [reload] }
}
// a request to Meet's server failed before any answer came back
export function whyOffline() {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) return 'You’re offline. Check your mobile data or Wi-Fi, then try again.'
  return 'Meet didn’t answer. Check your internet and try again in a minute.'
}

// A fault on Meet's own side: a calm message without the technical details, and "Lodge a complaint", which sends only
// those details (where it happened, the error, app or browser version) to Olexweb at once. Nothing from chat or call.
const techy = (e) => !!e && (['TypeError', 'ReferenceError', 'RangeError', 'SyntaxError', 'InternalError', 'EvalError', 'URIError'].includes(e.name)
  || /undefined|null\b|is not a function|is not defined|cannot read|unexpected token|json|failed to fetch|load failed|networkerror|stack|exception|\bat\s+\w+\s*\(/i.test(String(e.message || '')))
export const isOurs = (e) => !e || techy(e) || (e.status >= 500) || /^Something went wrong/.test(String(e.message || ''))
export function ourFault(area, e, retry) {
  const detail = e ? `${e.name || 'Error'}${e.status ? ' ' + e.status : ''}: ${String(e.message || '').slice(0, 400)}` : 'no details'
  const acts = [{ label: 'Lodge a complaint', primary: true, run: () => lodge(area, detail) }]
  if (retry) acts.push({ label: 'Try again', run: retry })
  return { title: 'Something went wrong on our side', text: 'It isn’t anything you did. Lodge a complaint and Olexweb is told right away, so we can fix it. Only the technical details of this problem are sent, nothing from your chat or call.', actions: acts }
}
async function lodge(area, detail) {
  const d = device(), m = /^\/(?:meet\/)?([a-z]{3}-[a-z]{4}-[a-z]{3})/.exec(location.pathname)
  const agent = (d.app ? `Meet app ${d.app.code}${d.app.kind ? ' ' + d.app.kind : ''} · ` : d.standalone ? 'Added from browser · ' : '') + ua().slice(0, 160)
  try {
    const r = await fetch('/api/meet/complaint', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'same-origin',
      body: JSON.stringify({ area, detail, page: location.pathname, code: m ? m[1] : '', agent }) })
    const j = await r.json().catch(() => ({}))
    showWhy(r.ok ? { title: 'Complaint sent', text: 'Thank you. Olexweb has been told and will look into it right away.' } : { title: 'Your complaint didn’t send', text: j.error || 'Try again in a minute.' })
  } catch { showWhy({ title: 'Your complaint didn’t send', text: whyOffline() }) }
}
// for the small messages in a call: the server's own words when it refused something; a fault of ours gets the
// complaint card instead (and the small message is skipped: returns '')
export function sayErr(e, fallback, area = 'Meet') {
  if (e && !isOurs(e) && e.message) return e.message
  if (!e && fallback) return fallback
  if (e && /offline|didn’t answer/.test(String(e.message || ''))) return e.message
  showWhy(ourFault(area, e)); return ''
}
