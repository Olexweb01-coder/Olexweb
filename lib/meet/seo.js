// Olexweb Meet's search content: one place for the homepage's title, description, FAQ and structured data, so what Google
// reads always matches what people see (Google requires FAQ answers to be visible on the page). Honest claims only.
import { meetBase, mainOrigin } from '@/lib/site/meet'

export const homeUrl = () => (meetBase() || mainOrigin() + '/meet') + '/'
export const TITLE = 'Olexweb Meet: free online meetings, no time limit'
export const DESCRIPTION = 'Free audio-first online meetings with no time limit. Up to 5 cameras, screen sharing, free MP3 recordings, AI meeting notes, scheduling and invites. Join with a link, no account needed. Light on mobile data.'

export const FAQ = [
  ['Is Olexweb Meet free?', 'Yes. Joining and hosting meetings is free, with no time limit. Hosts need a free account to create or schedule meetings; people joining never need one. Meetings are audio first, and up to 5 people can use their camera in any meeting.'],
  ['How does video work?', 'Every meeting starts audio first. The host and co-hosts can turn on their camera, and anyone else can tap the camera button to ask the host. Up to 5 people can use their camera at once (the host and co-hosts count), and the host can stop a camera at any time. Video for everyone, with up to 25 people on camera, will be a paid option for the host of each meeting. It isn’t available yet, and we’ll show the price before anyone pays. Larger video meetings can be arranged as special paid meetings.'],
  ['Why audio first?', 'Voice is what people need most, and it uses far less data than video. Keeping cameras to a few people keeps calls clear on weak networks and lets free meetings stay free for everyone. Audio is free at any size a meeting allows.'],
  ['Can people share their screen?', 'Yes. Anyone who can speak can share their screen, one screen at a time. If someone is already sharing, others are told who it is. The host or a co-host can take over, and everyone sees who is sharing now.'],
  ['Do guests need to sign up or install anything?', 'No. Guests open the meeting link in their browser, type a name and join. You can also install Olexweb Meet as an app on your phone or computer from the browser.'],
  ['Does it work on a slow or unstable connection?', 'It is built to stay light on data. Voice is protected first and video adjusts itself to the connection. Data saver turns cameras off to use far less data, and noise cancellation keeps voices clear.'],
  ['Can I record a meeting?', 'Yes. Hosts can record video and audio or audio only (as an MP3). Recordings are saved on the host’s own device, not on our servers, and everyone in the meeting can see when recording is on.'],
  ['Can it take notes for me?', 'Yes. Hosts can switch on AI notes to get a summary, decisions and action items after the meeting. The first 60 minutes of each meeting are free.'],
  ['Are there live captions?', 'Yes, with Pro. The host turns on live captions and everyone sees what is said as text at the bottom of the screen; each person can hide them. To be clear about the limits: speech is captioned only when the speaker uses Chrome or Edge on a computer, never while they are muted, and not in end-to-end encrypted meetings. Chrome and Edge send the speaker’s voice to Google or Microsoft to turn it into text. People on phones or Safari still see captions, but their own speech is not captioned yet.'],
  ['Can I invite people on WhatsApp?', 'Yes, free. Every meeting has a WhatsApp button that writes the invite for you with the right call to action: Register now, Join now, or Enter now once the meeting has started. The link shows the meeting’s own picture with its title, time, host and a matching button. WhatsApp does not allow real buttons in normal messages, so tapping the link or the picture is what opens the meeting.'],
  ['Can I put my logo on my meetings?', 'Yes, with Pro. Add a logo, a photo or a line of text to any meeting, either faint over everyone or small in the top corner, and see a preview before you save. Everyone in the meeting sees it and it appears in your video recording. If you change it during a meeting, people see the new one when they rejoin.'],
  ['Can I schedule meetings and send invites?', 'Yes. Schedule a meeting, copy a ready-made invite, and guests can add it to Google Calendar, Apple Calendar or Outlook with reminders.'],
  ['Can I see who attended?', 'Yes, if you choose. Hosts can ask guests for details such as phone or email when they join, and get an attendance list with a download for Excel after the meeting. Guests are told exactly what is asked and how long it is kept.'],
  ['Does it work on iPhone and Android?', 'Yes, in the browser on both. On Android and computers the meeting can keep going in a small floating window. On iPhone, Apple pauses a website’s microphone while you use another app, so keep the meeting page open while you talk.'],
]

export function structuredData(which = 'all') {
  const url = homeUrl()
  const all = [
    { '@context': 'https://schema.org', '@type': 'WebApplication', name: 'Olexweb Meet', url, applicationCategory: 'CommunicationApplication', operatingSystem: 'Web, Android, iOS, Windows, macOS',
      description: DESCRIPTION, browserRequirements: 'A modern browser such as Chrome, Edge, Safari or Firefox',
      offers: { '@type': 'Offer', price: '0', priceCurrency: 'USD' },
      featureList: ['Audio-first meetings with up to 5 cameras, built for weak networks', 'Join with a link, no account needed', 'Screen sharing', 'Recording to your device (video or MP3)', 'AI meeting notes', 'Scheduling with calendar invites and reminders', 'Attendance lists', 'Noise cancellation and background blur'],
      image: url + 'meet/og.png?v=2', publisher: { '@type': 'Organization', name: 'Olexweb', url: mainOrigin() } },
    { '@context': 'https://schema.org', '@type': 'FAQPage', mainEntity: FAQ.map(([q, a]) => ({ '@type': 'Question', name: q, acceptedAnswer: { '@type': 'Answer', text: a } })) },
  ]
  return which === 'app' ? all.slice(0, 1) : which === 'faq' ? all.slice(1) : all      // Install 58g: the questions live on Help now
}
