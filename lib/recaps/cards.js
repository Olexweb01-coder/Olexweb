// Olexweb Wrapped: each card of a recap, drawn from plain data (never raw HTML from the database).
// Card kinds: cover, story, timeline, count, months, orbit, websites, sticks, days, type, moment, outro.
// The same cards play as the animated story (/wrapped/<period>) and as still 4:5 flyers (?view=flyers).
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
// *word* in a line becomes green emphasis; a line break is kept
const rich = (v) => esc(v).replace(/\*([^*]+)\*/g, '<b class="gr">$1</b>').replace(/\n/g, '<br>')
const SIG = '<svg class="sign a" viewBox="0 0 400 22" aria-hidden="true"><path d="M6 14 C 30 2, 54 2, 50 12 C 47 20, 26 20, 31 13 C 40 3, 90 10, 120 16 C 160 23, 210 9, 260 10 C 310 11, 360 9, 396 3"/></svg>'
const mq = (t) => `<div>${`<span>${esc(t)} ✦</span>`.repeat(8)}</div>`
const letters = (w) => [...String(w)].map((c, i) => `<span style="--i:${i}">${esc(c)}</span>`).join('')
const d = (s) => `style="--d:${s}s"`

const R = {
  cover: (c, id) => `<div class="bg"><i class="rays"></i><i class="blob" style="width:70cqw;height:70cqw;background:#8fe36a;opacity:.35;left:-30cqw;bottom:-20cqw"></i><svg class="ring" viewBox="0 0 100 100" aria-hidden="true"><defs><path id="cp${id}" d="M50 50 m-38 0 a38 38 0 1 1 76 0 a38 38 0 1 1 -76 0"/></defs><text><textPath href="#cp${id}">${esc(c.ring)} · </textPath></text></svg></div>
<p class="k a gr">${esc(c.kicker)}</p><h2><span class="name">${letters(c.name)}</span></h2><p class="h a" ${d(.9)}>${rich(c.title)}</p><p class="t a" ${d(1.3)}>${rich(c.line)}</p>${SIG}`,
  story: (c) => `<div class="bg"><div class="moon"><i></i></div></div>
<p class="k a">${esc(c.kicker)}</p><h2 class="hx a slam" ${d(.15)}>${rich(c.title)}</h2>${(c.lines || []).map((l, i) => `<p class="t a" ${d(.9 + i * .7)}>${rich(l)}</p>`).join('')}${c.punch ? `<p class="h a pop" style="--d:${.9 + (c.lines || []).length * .7 + .3}s;font-size:7.4cqw">${rich(c.punch)}</p>` : ''}`,
  timeline: (c) => `<div class="bg"><i class="stripe"></i></div>
<p class="k a gr">${esc(c.kicker)}</p><h2 class="h a" ${d(.1)}>${rich(c.title)}</h2><div class="tiles">${(c.items || []).slice(0, 4).map(([w, t], i) => `<span class="tile a slidel" ${d(.5 + i * .3)}><b>${esc(w)}</b>${esc(t)}</span>`).join('')}</div>`,
  count: (c) => `<div class="bg"><i class="pulse"></i><i class="pulse" style="--d:.8s"></i><i class="pulse" style="--d:1.6s"></i><div class="band" style="bottom:20%">${mq(c.bands?.[0] || '')}</div><div class="band b2" style="bottom:8%">${mq(c.bands?.[1] || '')}</div></div>
<p class="k a">${esc(c.kicker)}</p><p class="big a slam d" ${d(.2)} data-count="${Number(c.n) || 0}">${Number(c.n) || 0}</p><p class="t a" ${d(.8)}>${rich(c.line)}</p><p style="height:28cqw;margin:0"></p>`,
  months: (c) => { const ms = (c.months || []).slice(0, 4), top = Math.max(1, ...ms.map((m) => Number(m[1]) || 0))
    return `<div class="bg"><i class="blob" style="width:80cqw;height:80cqw;background:#8fe36a;opacity:.22;right:-30cqw;top:-10cqw"></i></div>
<p class="k a gr">${esc(c.kicker)}</p><h2 class="hx a slam" ${d(.1)}>${esc(c.title)}<span class="gr">.</span></h2><div class="cols a" ${d(.3)}>${ms.map(([l, n], i) => `<div class="col${(Number(n) || 0) === top ? '' : ' dim'}"><span class="v">${Number(n) || 0}</span><span class="bar" style="height:${Math.max(4, Math.round((Number(n) || 0) / top * 92))}%;--d:${.5 + i * .2}s"></span><span class="m">${esc(l)}</span></div>`).join('')}</div><p class="t a" ${d(1.4)}>${rich(c.line)}</p>` },
  orbit: (c) => { const ch = (c.chips || []).slice(0, 6), step = 360 / Math.max(1, ch.length)
    return `<div class="bg"><i class="rays" style="top:55%"></i></div>
<p class="k a gr">${esc(c.kicker)}</p><h2 class="h a" ${d(.1)}>${esc(c.title)}</h2><div class="orbit a pop" ${d(.3)}><i class="path"></i><span class="core d" data-count="${Number(c.n) || 0}">${Number(c.n) || 0}</span><div class="spin">${ch.map((t, i) => `<i class="sat" style="--a:${Math.round(i * step - 90)}deg"><span>${esc(t)}</span></i>`).join('')}</div></div><p class="t a" style="--d:1s;text-align:center">${rich(c.line)}</p>` },
  websites: (c) => { const im = (c.images || []).slice(0, 5), mid = (im.length - 1) / 2
    return `<div class="bg"><i class="blob" style="width:70cqw;height:70cqw;background:#8fe36a;opacity:.25;left:-20cqw;top:30%"></i></div>
<p class="k a gr">${esc(c.kicker)}</p><div class="fan">${im.map((src, i) => `<img class="a tumble" style="--i:${i - mid};--d:${.3 + i * .15}s" src="${esc(src)}" alt="">`).join('')}</div><p class="h a" style="--d:1.4s;font-size:8.6cqw">${rich(c.title)}</p><p class="t a" style="--d:1.8s;font-size:3.8cqw;opacity:.8">${esc(c.line)}</p>` },
  sticks: (c) => `<p class="k a">${esc(c.kicker)}</p><h2 class="hx a slam" style="--d:.1s;font-size:13cqw">${rich(c.title)}</h2><div class="sticks">${(c.items || []).slice(0, 7).map((t, i) => `<span class="stick a tumble" ${d(.6 + i * .15)}>${esc(t)}</span>`).join('')}</div>`,
  days: (c) => { const n = Math.max(0, Number(c.n) || 0), show = Math.min(n, 98)
    return `<p class="k a">${esc(c.kicker)}</p><div style="display:flex;align-items:flex-end;gap:4cqw"><p class="big a slam d" style="--d:.15s;font-size:${n > 99 ? 30 : 40}cqw" data-count="${n}">${n}</p><p class="t a" style="--d:.5s;padding-bottom:3cqw">${rich(c.unit || '')}</p></div>${show ? `<div class="dots" style="grid-template-columns:repeat(${show > 42 ? 14 : 7},1fr)">${Array.from({ length: show }, (_, i) => `<i class="lit" style="--i:${Math.round(i * 35 / show)}"></i>`).join('')}</div>` : ''}<p class="t a" style="--d:2.6s">${rich(c.line)}</p>` },
  type: (c) => `<div class="bg"><i class="rays"></i></div><div class="conf">${Array.from({ length: 36 }, (_, i) => `<i style="left:${(i * 37) % 100}%;--d:${(i % 9) * .22 + .9}s;--t:${2.2 + (i % 5) * .35}s;--y:${(i * 53) % 150};background:${['#8fe36a', '#f2efe9', '#2f6b1c', '#cfeec0'][i % 4]}"></i>`).join('')}</div>
<p class="k a gr">${esc(c.kicker)}</p><div class="flip"><div class="face a flipin" ${d(.3)}><p class="k">Certified</p><h2 class="hx">${rich(c.title)}</h2></div></div><div class="badges">${(c.badges || []).slice(0, 4).map((t, i) => `<span class="badge a pop" ${d(1.2 + i * .15)}>${esc(t)}</span>`).join('')}</div><p class="t a" ${d(1.8)}>${rich(c.line)}</p>`,
  moment: (c) => `<div class="bg"><div class="moon"><i></i></div></div>
<p class="k a">${esc(c.kicker || 'A moment')}${c.date ? ' · ' + esc(c.date) : ''}</p><h2 class="h a slam" style="--d:.2s;font-size:9.4cqw">“${esc(c.text)}”</h2>`,
  outro: (c) => `<div class="bg"><div class="band" style="top:14%">${mq(c.bands?.[0] || '')}</div><div class="band b2" style="bottom:10%">${mq(c.bands?.[1] || '')}</div></div>
<p class="k a">${esc(c.kicker)}</p><h2 class="hx a slam" ${d(.15)}>${rich(c.title)}</h2><p class="t a" ${d(.7)}>${rich(c.line)}</p>${SIG}`,
}
const THEME = { cover: '', story: 'p', timeline: '', count: 'g', months: '', orbit: '', websites: '', sticks: 'p', days: 'g', type: '', moment: 'p', outro: 'g' }

export function cardHtml(c, i, total, owner, still) {
  const draw = R[c.kind]; if (!draw) return ''
  return `<div class="card ${still ? 'still ' : ''}${c.theme ?? THEME[c.kind]}" data-i="${i}">${draw(c, (still ? 'f' : 's') + i)}<div class="foot"><span>${esc(owner)}</span><span>${i + 1}/${total}</span></div></div>`
}
export { esc }
