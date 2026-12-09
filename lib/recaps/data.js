// Olexweb Wrapped: which recaps exist and the finished 2026 one.
// From 2027: a recap for each quarter (ready the day after it ends) and a full-year wrap (ready on 1 January).
export const OWNER = 'Olaitan Adebayo · Olexweb'
const Q = { 1: ['January', 'March', '01-01', '03-31'], 2: ['April', 'June', '04-01', '06-30'], 3: ['July', 'September', '07-01', '09-30'], 4: ['October', 'December', '10-01', '12-31'] }
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

// '2027-q1' … '2027-q4', '2027' (the full year), '2026' (the finished second-half wrap)
export function periodInfo(key) {
  const m = /^(\d{4})(?:-q([1-4]))?$/.exec(String(key || '')); if (!m) return null
  const year = Number(m[1]), q = m[2] ? Number(m[2]) : 0
  if (year < 2026 || year > 2100 || (year === 2026 && q)) return null
  if (year === 2026) return { key, year, q: 0, fixed: true, label: '2026 · The second half', from: '2026-07-01', to: '2026-12-31', readyOn: '2026-12-09' }
  if (q) { const [a, b, s, e] = Q[q]; const next = q === 4 ? `${year + 1}-01-01` : `${year}-${String(q * 3 + 1).padStart(2, '0')}-01`
    return { key, year, q, label: `Q${q} ${year}`, months: `${a} to ${b} ${year}`, from: `${year}-${s}`, to: `${year}-${e}`, readyOn: next } }
  return { key, year, q: 0, label: `Wrapped ${year}`, months: `All of ${year}`, from: `${year}-01-01`, to: `${year}-12-31`, readyOn: `${year + 1}-01-01` }
}
export const periodsOf = (year) => year === 2026 ? ['2026'] : [`${year}-q1`, `${year}-q2`, `${year}-q3`, `${year}-q4`, String(year)]
export const monthName = (i) => MONTHS[i]
export const fmtDay = (iso) => { const [y, m, d] = String(iso).split('-').map(Number); return `${d} ${MONTHS[m - 1]} ${y}` }

// The finished 2026 wrap, exactly as approved on 9 December 2026. Numbers come from the site's own update history
// (first update 30 September 2026): 206 updates, 35 days, 54 in October, 132 in November, 19 in December to the 9th, 73 for Meet.
export const WRAP_2026 = {
  title: 'Olexweb Wrapped 2026',
  cards: [
    { kind: 'cover', ring: 'OLEXWEB WRAPPED · 2026 · THE SECOND HALF', kicker: 'Olexweb Wrapped · 2026', name: 'Olaitan,', title: 'your year\nis wrapped.', line: 'From creator to *true creator*.' },
    { kind: 'story', kicker: 'Where it began', title: 'It started\nwith exams.', lines: ['The exam period put me into solitude.', 'Solitude isn’t being alone.\nIt’s where my focus came back.'], punch: 'When the exams ended,\nI came back to build.' },
    { kind: 'timeline', kicker: 'The comeback', title: 'Then the\nbuilding began.', items: [['30 SEPT', 'First update to the new Olexweb'], ['6 OCT', 'The new olexweb.com goes live'], ['2 NOV', 'Olexweb Meet is born'], ['30 NOV', 'Meet runs on its own server']] },
    { kind: 'count', kicker: 'Updates shipped', n: 206, line: 'Every one of them live\non olexweb.com.', bands: ['206 UPDATES SHIPPED', 'LIVE ON OLEXWEB.COM'] },
    { kind: 'months', kicker: 'Your busiest month', title: 'November', months: [['Oct', 54], ['Nov', 132], ['Dec, so far', 19]], line: 'November more than *doubled* October.' },
    { kind: 'orbit', kicker: 'What grew most', title: 'Olexweb Meet', n: 73, chips: ['Own app', 'Pro plans', 'Community', 'Live captions', 'Own server'], line: 'updates, in just weeks.' },
    { kind: 'websites', kicker: 'Websites that stood out', images: ['/recaps/sites/viverst.jpg', '/recaps/sites/mojatech.jpg', '/recaps/sites/leathrock.jpg', '/recaps/sites/tolu.jpg', '/recaps/sites/edithe.jpg'], title: 'A few among *many websites* I worked on.', line: 'Viverst Global · Mojatech Electrical · Leathrock · Tolu Afilaka Live · Edithe Lekwachi' },
    { kind: 'sticks', kicker: 'What you built', title: 'One creator.\nA family of\nproducts.', items: ['olexweb.com', 'Olex AI', 'Olexweb Meet', 'Belloft', 'Apps and products'] },
    { kind: 'days', kicker: 'Days you shipped something', n: 35, unit: '*days*\nof showing up', line: 'Showing up is the whole secret.' },
    { kind: 'type', kicker: 'Your 2026 creator type', title: 'The True\nCreator.', badges: ['Ships fast', 'Owns the tools', 'Shows up daily'], line: 'From creator to *true creator*.' },
    { kind: 'outro', kicker: 'That’s a wrap', title: 'See you\nin 2027.', line: 'Your first quarter recap opens on 1 April 2027.', bands: ['SEE YOU IN 2027', 'OLEXWEB ✦ OLAITAN ADEBAYO'] },
  ],
}
