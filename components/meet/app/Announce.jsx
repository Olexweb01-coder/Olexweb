'use client'
import { useEffect, useMemo, useState } from 'react'
import { I } from './icons'

// Install 67: the big "what's new" announcement for people who had an account before this release (ANNOUNCE below still
// decides who gets the guided tour by itself). Install 71: every release is kept in RELEASES, newest first. The newest
// shows to EVERYONE, new accounts included, the first time the app opens in each 24 hours, 7 times (2026-12-17; it was
// once a day for 3 days), unless they tick "Don't show this again". Anyone can open every release any time from What's new (side menu
// and Help). Remembered in the browser only (no database change).
export const ANNOUNCE = { id: 'big-update-2026-11', newFrom: '2026-11-28T00:00:00+01:00', days: 3 }
export const RELEASES = [
  { id: 'update-2026-12-17', date: '17 December 2026', title: 'Meet just got a lot bigger', intro: 'Six things you’ll love.', six: true, groups: [
    { icon: 'users', bg: 'bg-g', t: 'Bigger calls, less data', d: 'Up to 5,000 people, encrypted, steady on weak networks.' },
    { icon: 'mic', bg: 'bg-o', t: 'Clearer voices', d: 'Quiet voices lifted, noise removed, no jumping tiles.' },
    { icon: 'play', bg: 'bg-v', t: 'Present like a pro', d: 'Slides from your phone, background music, video meetings.', pro: true },
    { icon: 'chat', bg: 'bg-b', t: 'Bring your room to life', d: 'Polls, quizzes, file sharing and breakout rooms.', pro: true },
    { icon: 'search', bg: 'bg-y', t: 'Meeting memory', d: 'Search everything said in your meetings.', pro: true },
    { icon: 'bell', bg: 'bg-g', t: 'Never miss a meeting', d: 'Phone reminders, faster opening, app shortcuts.' },
  ] },
  { id: 'update-2026-11-30', date: '30 November 2026', title: 'Find meetings on Community', groups: [
    { icon: 'search', bg: 'bg-g', t: 'Community', d: 'A new page where anyone can find public meetings by title, host or topic, with filters for live now, today, this week, free or paid.' },
    { icon: 'users', bg: 'bg-b', t: 'List your meeting publicly', d: 'When you schedule, tick List publicly and pick a topic. Nothing is public unless you tick it; encrypted and members-only meetings stay private.' },
    { icon: 'trophy', bg: 'bg-y', t: 'Top hosts and people', d: 'See this month’s top hosts and everyone with a public profile. No messaging: register, join, or share the link.' },
    { icon: 'cal', bg: 'bg-v', t: 'Add to calendar everywhere', d: 'Every public meeting and booked call has Add to Google Calendar and Apple or Outlook buttons.' },
  ] },
  { id: 'update-2026-11-29', date: '29 November 2026', title: 'Audio first, live captions and your logo', groups: [
    { icon: 'mic', bg: 'bg-g', t: 'Audio first', d: 'Meetings now start as audio calls, clearer on weak networks and light on data. Audio is free at any size a meeting allows.' },
    { icon: 'cam', bg: 'bg-b', t: 'Up to 5 cameras', d: 'The host and co-hosts can turn on their camera, and anyone else can ask. Video meetings for everyone are part of Pro.' },
    { icon: 'play', bg: 'bg-v', t: 'One screen at a time', d: 'Everyone sees who is sharing, and the host or a co-host can take over.' },
    { icon: 'chat', bg: 'bg-o', t: 'Live captions (Pro)', d: 'See what’s said as text. Speakers need Chrome or Edge on a computer; everyone else just reads.' },
    { icon: 'link', bg: 'bg-g', t: 'WhatsApp invites', d: 'One tap to share with Register now, Join now or Enter now, and every link shows the meeting’s own picture. Free.' },
    { icon: 'star', bg: 'bg-y', t: 'Your logo on your meetings (Pro)', d: 'Add a logo, photo or text, faint over everyone or small in the corner, with a preview first.' },
  ] },
  { id: ANNOUNCE.id, date: '28 November 2026', title: 'Meet just got better', groups: [
    { icon: 'star', bg: 'bg-y', t: 'Pro, your way', d: 'Pro for just one meeting, a free Pro meeting at your 3rd meeting and another at 10 badges, and a new Billing page with all your payments.' },
    { icon: 'user', bg: 'bg-b', t: 'You, in every call', d: 'Your profile photo shows on the join screen and in the call, and your mic starts off so you join calmly.' },
    { icon: 'out', bg: 'bg-g', t: 'Meet on your home screen', d: 'Install Olexweb Meet like an app with one tap, with easy steps for iPhone.' },
    { icon: 'trophy', bg: 'bg-v', t: 'New badges and the spotlight', d: 'Learner and critic, Super connector and Ambassador badges, a week in the spotlight, and 15% of your friends’ Pro payments for 6 months.' },
    { icon: 'spark', bg: 'bg-o', t: 'Smarter and safer', d: 'Quiet meetings end by themselves (with a warning first), a guided tour of the app, and you can delete your account any time.' },
  ] },
]
const LATEST = RELEASES[0], KEY = 'meet-announce-' + LATEST.id, TIMES = 7, GAP = 864e5
function load() { try { return JSON.parse(localStorage.getItem(KEY) || 'null') || {} } catch { return { off: true } } }
function save(s) { try { localStorage.setItem(KEY, JSON.stringify(s)) } catch {} }
// should the newest release show now? (checked in the browser after the home data arrives) Everyone, new accounts too:
// the first time the app opens in each 24 hours, 7 times in all, unless they tick "Don't show this again" (2026-12-17)
export function announceDue() {
  const s = load()
  if (s.off || (s.times || 0) >= TIMES) return false
  return !s.last || Date.now() - s.last >= GAP
}
// What's new, any time: the side menu and Help ask the app to open every release
export function openWhatsNew() { window.dispatchEvent(new Event('meet:whatsnew')) }
export default function Announce({ onClose, onTour, all = false }) {
  const [never, setNever] = useState(false)
  const bits = useMemo(() => Array.from({ length: 30 }, (_, i) => ({ left: (i * 89) % 100, delay: (i % 10) * 0.3, dur: 2.8 + (i % 4) * 0.5, color: ['#8fe36a', '#e9c46a', '#f2efe9', '#c9f2a8'][i % 4] })), [])
  useEffect(() => { if (all) return; const s = load(); save({ ...s, times: (s.times || 0) + 1, last: Date.now() }) }, []) // eslint-disable-line react-hooks/exhaustive-deps
  function close(tour) { if (never) save({ ...load(), off: true }); onClose(); if (tour) onTour() }
  return (<div className="cele on ann" role="dialog" aria-modal="true" aria-label="What’s new in Olexweb Meet">
    <div className={'cele-card ann-card' + (!all && LATEST.six ? ' ann-six' : '')}>
      <div className="conf" aria-hidden="true">{bits.map((b, i) => <i key={i} style={{ left: b.left + '%', background: b.color, animationDelay: b.delay + 's', animationDuration: b.dur + 's' }} />)}</div>
      <div className="rays" aria-hidden="true" />
      <span className="combo-tag"><I n="rocket" />{all ? 'What’s new' : 'New update'}</span>
      <h2>{all ? 'Everything new in Meet' : LATEST.title}</h2>
      <p>{all ? 'Every update, newest first.' : LATEST.intro || 'Here’s everything new, in one place. You can see it again any time from What’s new.'}</p>
      <div className="ann-list">{(all ? RELEASES : [LATEST]).map((r) => <div key={r.id}>{all ? <p className="dim" style={{ margin: '10px 0 4px', fontSize: 13 }}><b>{r.title}</b> · {r.date}</p> : null}
        {r.groups.map((g, i) => <div key={g.t} className="perk ann-item" style={{ animationDelay: 0.15 + i * 0.09 + 's' }}><span className={'ni ' + g.bg}><I n={g.icon} /></span><span><b>{g.t}</b>{g.pro ? <b className="ann-pro">PRO</b> : null}<br /><small>{g.d}</small></span></div>)}</div>)}</div>
      <div className="row"><button className="btn go" onClick={() => close(false)}>Let’s go</button><button className="btn w" onClick={() => close(true)}><I n="spark" />Take the tour</button></div>
      {all ? null : <label className="ann-never"><input type="checkbox" checked={never} onChange={(e) => setNever(e.target.checked)} /> Don’t show this again</label>}
    </div></div>)
}
