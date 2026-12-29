// meet.olexweb.com/delete-account: how to delete an Olexweb Meet account, open to anyone without signing in (app stores
// link here). Signing in on this page lets the person delete their account here, with the same two steps as in Meet.
import PubTop from '@/components/meet/PubTop'
import DeleteBox from '@/components/meet/DeleteBox'
import { SUPPORT } from '@/lib/meet/policies'
export const dynamic = 'force-static'
export const metadata = { title: { absolute: 'Delete your account | Olexweb Meet' }, description: 'How to delete your Olexweb Meet account and what is deleted, in the app, on the website or by email.' }
const GONE = ['Your profile, photo, banner and sign-ins', 'Every meeting you made, with its AI notes, guest lists, sign-ups, ratings and certificates', 'Your course bundles, links, community and memberships', 'Your badges, levels, rewards, free Pro and notifications', 'Your bookings, reviews, follows and support tickets']
export default function DeleteAccountPage() {
  return (<div className="pb"><PubTop />
    <main className="pb-main pb-narrow pb-stack pol">
      <div><span className="pb-pill">Olexweb Meet · Account</span><h1 className="pb-h1" style={{ marginTop: 10 }}>Delete your Olexweb Meet account</h1>
        <p className="pb-dim" style={{ margin: '8px 0 0', fontSize: 17 }}>Olexweb Meet is run by Olexweb. You can delete your account and what’s in it at any time: in the app, here on this page, or by email.</p></div>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">1</span>Delete it here</h2>
        <p style={{ margin: 0 }}>Sign in with the same account you use in Meet, then follow the two steps below. Nothing is deleted until the last button.</p>
        <DeleteBox /></section>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">2</span>Or in the app</h2>
        <p style={{ margin: 0 }}>In the Olexweb Meet app or on meet.olexweb.com, open the menu, tap Settings, then “Delete my account”. Read what will be deleted and tap Continue, then type DELETE and tap “Delete my account forever”.</p></section>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">3</span>What is deleted</h2>
        <ul style={{ margin: 0 }}>{GONE.map((x) => <li key={x}>{x}</li>)}</ul>
        <p style={{ margin: 0 }}>It all goes at once and for good. We can’t bring any of it back, not even if you ask us.</p></section>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">4</span>What is kept, and why</h2>
        <p style={{ margin: 0 }}>Records of payments (what was paid for, the amount, the date and Paystack’s reference) are kept as long as tax and accounting law requires, because they’re needed for the accounts, refunds and Paystack disputes. Your name and email are taken off them and they are no longer linked to you.</p>
        <p style={{ margin: 0 }}>Reports about abuse are kept as long as needed to keep Meet safe. Calls are never recorded on our servers, and recordings made on your phone stay on your phone until you delete them.</p></section>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">5</span>When it has to wait</h2>
        <p style={{ margin: 0 }}>A few things have to finish first, and Meet tells you which: Pro you paid for that is still running, a paid meeting of yours that hasn’t happened yet, earnings still on their way to your bank, a booked one-on-one session, paying members of your community, or an unpaid invoice.</p></section>
      <section className="pb-stack"><h2 className="pb-h2" style={{ margin: 0 }}><span className="pol-n">6</span>Can’t sign in?</h2>
        <p style={{ margin: 0 }}>Write to <a href={'mailto:' + SUPPORT + '?subject=' + encodeURIComponent('Delete my Olexweb Meet account')}>{SUPPORT}</a> from the email address on your account, with the subject “Delete my Olexweb Meet account”. We check it is your account, then delete it and reply to tell you, usually within 7 days.</p></section>
      <div className="pb-card pb-stack"><p style={{ margin: 0 }}>Read also the <a href="/privacy">Meet privacy policy</a>. Questions: <a href={'mailto:' + SUPPORT}>{SUPPORT}</a>.</p></div>
    </main></div>)
}
