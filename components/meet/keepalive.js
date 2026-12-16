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

export function keepAlive({ onHide, onShow } = {}) {
  if (typeof document === 'undefined') return () => {}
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
    off = true
    document.removeEventListener('visibilitychange', seen); document.removeEventListener('resume', back); window.removeEventListener('pageshow', seen)
    if (lock) lock.release().catch(() => {})
    try { if (ms) ms.playbackState = 'none' } catch {}
  }
}
