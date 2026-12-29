// Olexweb Meet's policies (Install 58), in plain English. Numbers come from lib/meet/money.js so the policy can never
// say something different from what the app charges. Olexweb's general Terms and Privacy policy (olexweb.com/terms,
// /privacy) still apply; these add what's specific to Meet. Version and date are shown on each page.
import { PCT, PS_FEE, INVITE_PCT, INVITE_MONTHS, INVITES_FOR_SPOT, HOLD_DAYS, AMBASSADOR, PAYOUT_MIN, breakdown, naira } from './money'

export const UPDATED = '2026-11-22', VERSION = '1.1', SUPPORT = 'support@olexweb.com'
const ex = breakdown(5000, 'ticket')
export const POLICIES = {
  earnings: { title: 'Earnings and Payouts', lead: 'How you earn on Olexweb Meet, what it costs, and when the money reaches your bank. Every fee is shown before you sell, never after.',
    sections: [
      ['What you keep', [
        `Every payment is split the moment it’s made. Olexweb’s share is fixed: ${PCT.ticket}% on tickets, one-on-one sessions, course bundles and certificates; ${PCT.membership}% on memberships (for running the platform); ${PCT.directory}% on sessions booked from Find a mentor (because we brought you the client).`,
        `Paystack, the payment company, charges its own fee on every payment, and you pay it. Today it is ${PS_FEE.pct10000 / 100}% plus ₦${PS_FEE.flat / 100} (the ₦${PS_FEE.flat / 100} is waived under ₦${(PS_FEE.waiveUnder / 100).toLocaleString('en-NG')}), at most ₦${(PS_FEE.cap / 100).toLocaleString('en-NG')} a payment. Paystack sets it; if it changes, we show you the new amount before your next sale.`,
        `A ₦5,000 ticket, to the kobo: ${naira(ex.paystack)} to Paystack, ${naira(ex.olexweb)} to Olexweb, ${naira(ex.host)} to you.`,
        'Olexweb’s share is rounded down to the kobo, so any part of a kobo stays with you.']],
      ['When you’re paid', [
        'Payments for your sales go straight to your own bank account through Paystack. Olexweb never holds your money.',
        'Paystack pays your sales into your bank every week. You can see every sale, with its exact split, in Earn.',
        `Money Olexweb pays you (referral commission and the Ambassador prize) is sent every Monday by bank transfer, once ${naira(PAYOUT_MIN)} or more is waiting. Smaller amounts wait for the next Monday.`]],
      ['Memberships', [
        'You choose a monthly price and promise a number of members-only meetings a month. Olexweb counts the members-only meetings you actually hold and shows that count on your membership page.',
        'If you hold no members-only meeting in a member’s month, that member is not charged for the next one. Their membership pauses and starts again (with a charge) when you hold one.',
        'Members can cancel any time and keep access until the end of the month they paid for. A new price applies to new members only.']],
      ['Referrals and the Ambassador prize', [
        `You earn ${INVITE_PCT}% of every Pro payment made by someone who joined through your invite link, for their first ${INVITE_MONTHS} months of Pro.`,
        `Commission can be paid out ${HOLD_DAYS} days after the payment it comes from (so refunds can be handled first), on the next Monday once ${naira(PAYOUT_MIN)} or more is ready. If that payment is refunded before then, its commission is cancelled.`,
        `${INVITES_FOR_SPOT} people you invite who host their first meeting within 15 days: the Super connector badge, a week in the spotlight and a day of Pro, free.`,
        `Ambassador of the month: whoever’s invites brought the most new hosts last month (at least ${AMBASSADOR.minInvites}) wins a fixed cash prize, paid when the payments of the people they invited that month cover it. Otherwise the prize is the Ambassador badge and a week in the spotlight.`]],
      ['Refunds and disputes', [
        'If a buyer is refunded, or wins a dispute with their bank, the refunded amount comes back out of that sale: your part and Olexweb’s part are both returned to the buyer. Paystack doesn’t give back its own fee on a refunded payment.',
        'See the Refunds policy for when buyers can ask for their money back.']],
      ['What’s not allowed', [
        'Inviting yourself, fake accounts, or paying people to sign up.',
        'Selling something you don’t deliver, or charging for meetings you don’t hold.',
        'Reviews that aren’t from real attendees, or certificates for people who didn’t attend.',
        'Breaking these rules cancels the rewards involved and can close your account. Money already paid for undelivered sales may be refunded to buyers.']],
      ['Taxes', ['You are responsible for any tax on what you earn. Your sales and payouts are listed in Earn, to help with your records.']],
      ['Changes and contact', [`We tell you in the app at least 30 days before we change Olexweb’s share. Questions about a payout: ${SUPPORT}.`]],
    ] },
  refunds: { title: 'Refunds', lead: 'When you can get your money back on Olexweb Meet, and how.',
    sections: [
      ['Tickets, bundles and one-on-one sessions', [
        'If a paid meeting or session never happens (the host doesn’t start it) or the host cancels it, ask for a refund within 14 days. We check our records, and if it didn’t happen, you get your money back in full through Paystack.',
        'If you couldn’t attend a meeting that did happen, the host decides whether to refund you. Ask them first; if they don’t answer within 7 days, contact us.',
        'For a course bundle, sessions that didn’t happen are refunded in proportion to the bundle’s price.']],
      ['Memberships', [
        'Cancel any time in the app; you won’t be charged again, and you keep access until your paid month ends. The current month isn’t refunded.',
        'If the host held no members-only meeting in your month, you aren’t charged for the next month at all: your membership pauses automatically.',
        'If you were charged by mistake, tell us within 14 days and we refund it.']],
      ['Certificates', ['A paid certificate is issued straight away, so it isn’t refunded once issued, unless it was issued with a mistake we can’t fix.']],
      ['Pro plans and invoices', [
        'Pro is not refunded for part of a month or year. If you were charged twice or by mistake, tell us within 14 days and we refund it.',
        'Bank transfers we can’t match to your account are refunded to the account they came from.']],
      ['How to ask', [`Use Help in the app (your request is answered there), or write to ${SUPPORT}. Include the email you paid with and the date. Refunds go back to the card or account you paid with; Paystack usually takes 5 to 10 working days.`]],
    ] },
  privacy: { title: 'Privacy policy', updated: '2026-12-30', version: '1.2', lead: 'What Olexweb Meet (the website meet.olexweb.com and the Olexweb Meet Android app) collects, why, who else handles it, and how you stay in control. We don’t sell your data and we don’t show ads.',
    sections: [
      ['Who we are', [
        'Olexweb Meet is run by Olexweb, in Nigeria. This policy covers the Meet website and the Olexweb Meet app for Android. Questions or requests: support@olexweb.com.']],
      ['What you give us', [
        'Joining a meeting: the name you type. You don’t need an account to join.',
        'An account (to host, sell or follow people): your name, email address and profile picture, from the sign-in you choose (Google, LinkedIn, GitHub or another option shown on the sign-in screen) or an email and password you set (stored only as a secure hash). You can add a phone number for support replies on WhatsApp, a profile address, a bio and a banner.',
        'If a host asks for it: registration details for their meeting (for example your email for an entry code), and anything their own form asks.',
        'If you sell or teach: your bank account for payouts (we keep the bank name, account name and last 4 digits; the full details are held by Paystack), and what you list (mentoring, memberships, tickets, courses).',
        'Messages you send us: reports, reviews and support questions.']],
      ['Calls', [
        'Calls go straight between the devices in the call and are encrypted end to end: voices, video, screens, chat and shared files are locked with keys that only those devices hold, so Olexweb can’t see or hear them. A meeting point (on Cloudflare, or on Olexweb’s own site when Cloudflare isn’t available) helps devices find each other, and when a network blocks a direct link, the call passes through Cloudflare’s relay, still encrypted.',
        'In bigger calls, some devices pass sound and pictures on to other people in the same call, so that everyone hears well. This uses some of their internet data. Computers and phones on Wi-Fi are asked first; a phone on mobile data that has passed on about 60 MB in a call, or a device on Data saver that has passed on about 15 MB, goes to the back of the line and is asked again only if nobody else can help. What is passed on stays encrypted the whole way.',
        'If peer-to-peer calls are switched off, calls run on Olexweb’s own call server (LiveKit, on Amazon Web Services in Sweden) or on LiveKit Cloud as a backup. These are encrypted in transit and the call screen shows when a call is encrypted end to end.',
        'To run calls, count data and prevent abuse, we keep records of each meeting: its title, host, start and end times, the names people joined with, when they joined and left, how many people were in, and how much relay data was used. We never record the content of a call on our servers.']],
      ['Recordings, captions and AI notes', [
        'Recordings are made on the host’s own device and saved there. They are not uploaded to Olexweb. Everyone in the call sees when recording is on.',
        'AI notes happen only if the host asks for them: the host’s device sends the meeting audio, in pieces, to Olexweb, which has it turned into text by speech services we use (such as Groq, Deepgram and Cloudflare) and then written up into notes by an AI writing service. The audio isn’t kept after it is turned into text. The transcript and notes are kept on the host’s account, where the host can read and search them, until the host or their account is deleted.',
        'Live captions in peer-to-peer calls are made on each device. In other calls, captions use your browser’s own speech recognition, which some browsers (for example Chrome) may process on the browser maker’s servers.']],
      ['Payments', [
        'Payments (tickets, Pro, memberships, sessions, certificates) are handled by Paystack. Your card or bank details go to Paystack, never to Olexweb. We keep a record of each payment: who paid, what for, the amount, the date and Paystack’s reference, for receipts, payouts, refunds and the law.']],
      ['Emails and notifications', [
        'We don’t send newsletters or marketing emails. Emails go out only for something you did or asked for: receipts and tickets for purchases, and service messages such as sign-in codes, registration or entry codes for a meeting you registered for, reminders a host set for it, and replies to your support questions.',
        'Phone and browser notifications come only if you allow them (for example when someone you follow starts a meeting). They are delivered by your browser’s or phone’s push service. You can turn them off in your browser, your phone settings or Meet.']],
      ['What others can see', [
        'Your profile (name, picture, profile address and bio) is public, so people can find you, follow you and book you. You can make it private in My profile. Reviews you choose to share, public meetings you list, leaderboards and badges are public too.',
        'In a meeting, everyone in it sees the name you joined with, your picture if you’re signed in, and what you share. The host can see who joined and when.']],
      ['On your device', [
        'Meet keeps some things on your device so it works well: your sign-in (a secure cookie), the name you last used, your microphone, camera and data saver choices, a key that identifies your device in calls, unsaved recordings, and a copy of recent screens so the app opens fast. Signing out clears your saved account screens from the device.',
        'We don’t use advertising or tracking cookies, and Meet has no ad trackers.']],
      ['The Android app', [
        'The app opens Olexweb Meet and asks only for what calls need: the microphone (to speak), the camera (only when you turn video on), notifications (to show the ongoing-call notice that keeps a call running when the screen is off, and alerts you allow), and nearby devices (Bluetooth, so call sound can go to your headset). It also keeps the phone awake during a call and saves recordings and files you download to your Downloads folder.',
        'Every permission is asked for when it’s first needed, and you can turn any of them off in your phone’s settings. Signing in opens your phone’s browser and returns to the app with a one-time code.',
        'If the app crashes or stops responding, it sends Olexweb a short report the next time it opens, so we can fix the problem: what went wrong in the app’s own code, the app version, the Android version and the phone model, and which account it came from if you’re signed in. The report doesn’t include your calls, messages, files or contacts.']],
      ['Who else handles your data', [
        'Only services that help run Meet: Amazon Web Services (our servers, in Sweden), Neon (our database), Cloudflare (website delivery, the meeting point, call relay and file storage), LiveKit Cloud (backup call server), Paystack (payments), Resend (emails), the speech and AI services named above (AI notes, only when a host asks), the sign-in provider you choose, and your browser’s push service. Each gets only what it needs for its part.',
        'We share data with the authorities only when the law requires it. We never sell personal data.']],
      ['How long we keep it', [
        'Your account and what’s on it are kept until you delete your account. Meeting records are kept while the host’s account exists. Payment records are kept as long as tax and accounting law requires, even after an account is deleted. Reports are kept as long as needed to keep Meet safe.']],
      ['Your choices and rights', [
        'You can see and change your details in My profile, make your profile private, turn notifications off, and delete your account in Meet (Settings → Delete my account) or at meet.olexweb.com/delete-account, which also explains how to ask by email if you can’t sign in. Deleting removes your profile, meetings and notes. A few things (such as an unfinished Pro period or earnings still on their way to you) have to finish first, and Meet tells you which.',
        'You can also ask us for a copy of your data, to correct it, or to delete it, at support@olexweb.com. You have these rights under data protection laws such as Nigeria’s Data Protection Act 2023.']],
      ['Children', [
        'Meet is not meant for children under 13 on their own. Schools, churches and parents who use Meet with children should supervise them.']],
      ['Changes', [
        'If this policy changes, we update the date and version at the top of this page.']],
    ] },
  community: { title: 'Community rules', lead: 'Olexweb Meet works because people can trust it. These rules apply to everyone: hosts, guests, mentors and members.',
    sections: [
      ['Be respectful', ['No harassment, hate, threats or bullying, in meetings, chat, reviews or profiles.', 'Hosts can remove anyone who breaks these rules from their meeting. Anyone can report a meeting from inside it.']],
      ['Keep it legal and safe', ['No illegal content, scams, or sharing someone else’s private information.', 'Nothing sexual involving anyone under 18, ever. We report it.']],
      ['Be honest', ['Your profile, prices and promises must be true. Sell only what you deliver.', 'Reviews come only from people who were in the meeting. Don’t ask for fake reviews or write them.', 'Certificates are only for people who really attended. Don’t sell them for meetings that didn’t happen.']],
      ['Play fair', ['One account per person. No self-invites, fake accounts or paid sign-ups to win rewards or climb the leaderboard.', 'Leaderboard numbers come from real meetings; gaming them removes you from the board and cancels the rewards.']],
      ['What happens if rules are broken', ['We may warn you, remove content, cancel rewards, stop payouts linked to the abuse, refund buyers, or close the account. Serious cases may be reported to the authorities.', `To appeal a decision, write to ${SUPPORT}.`]],
    ] },
}
