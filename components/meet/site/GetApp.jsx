// "Get the app" (18 Dec): the Olexweb Meet app straight from Olexweb's own address. Android: a direct download
// (meet.olexweb.com/app.apk, built and signed for Olexweb); iPhone and computers: install from the browser. Plain markup,
// works in server and client pages (the home page and /download).
import { Check } from './Bits'

export const APK = '/app.apk'
export const WAYS = [
  ['Android', 'Tap Download for Android, open the file when it finishes and tap Install. Your phone may say the app isn’t from the Play Store. That’s expected: Olexweb Meet isn’t on the Play Store yet.'],
  ['iPhone and iPad', 'Open meet.olexweb.com in Safari, tap Share, then Add to Home Screen.'],
  ['Computer', 'Open meet.olexweb.com in Chrome or Edge and click Install in the address bar.'],
]
export const PERKS = ['Calls keep going with the screen off or in other apps', 'Voices on the loudspeaker or your Bluetooth headset', 'Back no longer ends your call', 'Recordings and files saved to your Downloads', 'Meeting links open in the app']

export function GetAppButtons({ more = null }) {
  return (<div className="cta"><a className="btn go" href={APK} download="olexweb-meet.apk"><svg className="ico" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 4v11M7 10l5 5 5-5M5 20h14" /></svg>Download for Android</a>{more}</div>)
}
export default function GetApp({ base = '', full = false }) {
  return (<div className={'frow' + (full ? '' : ' flip')} style={full ? { borderTop: 0 } : undefined}>
    <div className="rv">
      <span className="tag">The app</span>
      <h3 style={{ marginTop: 14 }}>Olexweb Meet, now an app you can install</h3>
      <p>Free, and made for phones: the Android app keeps your meeting going when life happens on your phone.</p>
      <ul className="checks">{PERKS.map((x) => <Check key={x}>{x}</Check>)}</ul>
      <GetAppButtons more={full ? null : <a className="btn" href={(base || '') + '/download'}>iPhone and computers</a>} />
    </div>
    <div className="vis rv d1"><img src="/meet/get-app.webp" alt="Olexweb Meet on a phone: the home screen, checking the microphone and camera, and a call with four people" width="1200" height="760" loading="lazy" decoding="async" style={{ width: '100%', height: 'auto', borderRadius: 24, display: 'block' }} /></div>
  </div>)
}
