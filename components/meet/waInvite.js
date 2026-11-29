// WhatsApp invites: the message changes with the meeting. Future meeting that asks people to sign up: REGISTER NOW.
// Future meeting: JOIN HERE when it starts. Ready now: JOIN NOW. Already started: ENTER NOW. WhatsApp doesn't allow real
// buttons in normal messages, so the call to action is a bold line here and a button drawn on the meeting's flyer
// (the picture WhatsApp shows for a Pro meeting's link). Opening the link opens WhatsApp to pick who gets it.
export function waText({ title, link, when = '', live = false, reg = false, future = false }) {
  const t = String(title || 'Meeting').slice(0, 120)
  if (live) return `🔴 *We’ve started:* ${t}\n\n👉 *ENTER NOW:* ${link}`
  if (future && reg) return `📅 *${t}*\n${when}\n\n👉 *REGISTER NOW:* ${link}`
  if (future) return `📅 *${t}*\n${when}\n\n👉 *JOIN HERE* when it starts: ${link}`
  return `📞 *${t}*\n\n👉 *JOIN NOW:* ${link}`
}
export const waOpen = (text) => { window.open('https://api.whatsapp.com/send?text=' + encodeURIComponent(text), '_blank', 'noopener') }
