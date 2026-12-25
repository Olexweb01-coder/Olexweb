// Keeping a call going when the phone's screen goes off or the app goes to the background.
// - The screen stays on during a call (Screen Wake Lock), the way call apps do; pressing the power button still turns
//   it off. The lock is asked for again each time the page comes back, because browsers drop it when the page hides.
// - The phone's media controls show the call as playing, so Android treats the page as an active call.
// - onHide / onShow let the room adapt: on phones the voice goes out as the plain microphone (with the browser's own
//   noise suppression) while the screen is off, because some phones pause sound processing in the background, which
//   made the voice go silent. It goes back through Olexweb's voice chain when the screen comes back.
// What a website can't change: an iPhone pauses a web page (even one on the home screen) when the screen locks, so the
// call can't be heard there until the screen is on again. onShow then brings the microphone and sound back by itself.
export const onPhone = () => typeof navigator !== 'undefined' && (/Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1))

// The Olexweb Meet Android app (android/): told when a call starts and ends, so it keeps the call running in the
// background (an "ongoing call" notice), plays it on the loudspeaker and makes Back keep the call. A call that ends and
// starts again at once (moving to a breakout room) isn't reported as ended in between.
export const app = () => (typeof window !== 'undefined' && window.OlexApp) || null
let appOff = null
function appCall(on) {
  const a = app(); if (!a) return
  clearTimeout(appOff)
  if (on) { try { a.callState(true, (document.title || 'Olexweb Meet').replace(/ \| Olexweb Meet$/, '')) } catch {} }
  else appOff = setTimeout(() => { try { a.callState(false, '') } catch {} }, 1500)
}

export function keepAlive({ onHide, onShow } = {}) {
  if (typeof document === 'undefined') return () => {}
  appCall(true)
  let lock = null, off = false, hidden = document.visibilityState === 'hidden'
  const want = async () => {
    if (off || document.visibilityState !== 'visible' || !navigator.wakeLock) return
    try { if (!lock || lock.released) lock = await navigator.wakeLock.request('screen') } catch {}
    if (off && lock) lock.release().catch(() => {})
  }
  const ms = navigator.mediaSession
  const playing = () => { try { if (ms) ms.playbackState = 'playing' } catch {} }
  const seen = () => {
    if (off) return
    if (document.visibilityState === 'visible') {
      want(); playing()
      if (hidden) { hidden = false; try { onShow && onShow() } catch {} }
    } else if (!hidden) { hidden = true; try { onHide && onHide() } catch {} }
  }
  const back = () => { hidden = true; seen() }                    // 'resume': the page was frozen, check everything again
  document.addEventListener('visibilitychange', seen)
  document.addEventListener('resume', back)
  window.addEventListener('pageshow', seen)
  want(); playing()
  return () => {
    off = true; appCall(false)
    document.removeEventListener('visibilitychange', seen); document.removeEventListener('resume', back); window.removeEventListener('pageshow', seen)
    if (lock) lock.release().catch(() => {})
    try { if (ms) ms.playbackState = 'none' } catch {}
  }
}

// The phone's Back button (or a back swipe) during a call: instead of leaving the call page (which hung up), it asks
// first: "Leave the call?" with Stay as the easy choice. An extra history entry (same address) catches the first Back.
// In the Olexweb Meet Android app, Back sends the app to the background instead and the call carries on.
// Moving to a breakout room and back closes one call screen and opens the next at once: the new one takes over the entry.
// (Before, removing the old entry looked like a Back press to the new screen, and it asked "Leave the call?".)
let goBack = null
export function backGuard(onBack) {
  if (typeof window === 'undefined' || !window.history || !history.pushState) return () => {}
  const mark = { olexCall: Date.now() + Math.random() }
  let off = false
  if (goBack) { clearTimeout(goBack); goBack = null }
  const had = !!(history.state && history.state.olexCall)
  try { history[had ? 'replaceState' : 'pushState']({ ...(history.state || {}), olexCall: mark.olexCall }, '') } catch { return () => {} }
  const pop = (e) => {
    if (off || (e.state && e.state.olexCall)) return                           // still on a call entry (an older call screen's): nothing to do
    try { history.pushState({ ...(e.state || {}), olexCall: mark.olexCall }, '') } catch {}
    onBack()
  }
  window.addEventListener('popstate', pop)
  return () => {
    if (off) return
    off = true; window.removeEventListener('popstate', pop)
    if (history.state && history.state.olexCall === mark.olexCall) goBack = setTimeout(() => { goBack = null; if (history.state && history.state.olexCall === mark.olexCall) try { history.back() } catch {} }, 300)
  }
}
