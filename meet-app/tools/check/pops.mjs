// The pop-ups on the website (celebrations, What's new, the big update), with made-up home data (FIX=pops-fx/x.json),
// the update shown (ANN=show), and movements stopped at AT ms or switched off. Same output as boxes.mjs.
// Run from meet-app/tools/check with the rig's node_modules (puppeteer-core) on the path.
import puppeteer from 'puppeteer-core'
import fs from 'node:fs'
const [name = 'home', url = 'http://localhost:3100/meet', theme = 'dark'] = process.argv.slice(2)
const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox'] })
const p = await b.newPage(); await p.setViewport({ width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true })
await p.setUserAgent('Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36')
if (!process.env.NOCOOKIE) await p.setCookie({ name: '__Host-meet_sess', value: fs.readFileSync('/tmp/tok', 'utf8').trim(), url: 'http://localhost:3100', secure: true, path: '/' })
// STUB=part=file,...: a request whose address has that part gets the file as its answer (e.g. a meeting's AI notes)
const stubs = (process.env.STUB || '').split(',').filter(Boolean).map((x) => x.split('='))
if (process.env.FIX || stubs.length) { const fix = process.env.FIX ? JSON.parse(fs.readFileSync(process.env.FIX, 'utf8')) : null; await p.setRequestInterception(true)
  p.on('request', async (q) => { const st = stubs.find(([k]) => q.url().includes(k)); if (st) return q.respond({ status: 200, contentType: 'application/json', body: fs.readFileSync(st[1], 'utf8') })
    if (!fix) return q.continue()
    if (q.url().endsWith('/api/meet/home') && q.method() === 'GET') { const r = await fetch(q.url(), { headers: { cookie: '__Host-meet_sess=' + fs.readFileSync('/tmp/tok', 'utf8').trim() } }); const j = await r.json(); Object.assign(j, fix); q.respond({ status: 200, contentType: 'application/json', body: JSON.stringify(j) }) } else if (q.url().includes('/api/meet/home') && q.method() === 'POST') q.respond({ status: 200, contentType: 'application/json', body: '{}' }); else q.continue() }) }
// THEME=light: the look they picked (MeetApp.jsx keeps it in localStorage meet-theme)
if (process.env.THEME) await p.evaluateOnNewDocument((t) => { try { localStorage.setItem('meet-theme', t) } catch {} }, process.env.THEME)
await p.evaluateOnNewDocument((ann) => { try { if (ann !== 'show') localStorage.setItem('meet-announce-update-2026-12-17', JSON.stringify({ off: true })); else localStorage.removeItem('meet-announce-update-2026-12-17'); localStorage.setItem('meet-tour-v1', 'done') } catch {} }, process.env.ANN || '')
await p.goto(url, { waitUntil: 'networkidle2' }); await new Promise((r) => setTimeout(r, 1500))
for (let i = 0; i < (process.env.NOPOP ? 0 : 4); i++) { await p.evaluate(() => { const b = [...document.querySelectorAll('a,button')].find((x) => /^(Let’s go|Got it|Not now|Close|Skip|Later|Maybe later)$/i.test(x.innerText) && x.offsetParent); if (b) b.click() }); await new Promise((r) => setTimeout(r, 400)) }
if (process.env.CLICK) { await p.evaluate((t) => { const b = [...document.querySelectorAll('a,button')].find((x) => (x.innerText.trim() === t || x.getAttribute('aria-label') === t || (x.getAttribute('aria-label') || '').endsWith(t)) && x.offsetParent); if (b) b.click() }, process.env.CLICK); await new Promise((r) => setTimeout(r, 800)) }
if (process.env.EVAL) { await p.evaluate(process.env.EVAL); await new Promise((r) => setTimeout(r, 800)) }
// DUMP=file: save what the page put in window.__out (e.g. a picture made by EVAL), so the app test can use the same
if (process.env.DUMP) { const { writeFileSync } = await import('node:fs'); writeFileSync(process.env.DUMP, String(await p.evaluate('window.__out || ""'))) }
for (let i = 0; i < Number(process.env.NEXT || 0); i++) { await p.evaluate(() => { const b = [...document.querySelectorAll('.tour-card button')].find((x) => x.innerText.trim() === 'Next'); if (b) b.click() }); await new Promise((r) => setTimeout(r, 900)) }
if (process.env.AT) await p.evaluate((t) => { document.getAnimations().forEach((a) => { a.pause(); a.currentTime = t }) }, Number(process.env.AT))
else await p.evaluate(() => { document.querySelectorAll('*').forEach((e) => { e.style.animation = 'none'; e.style.transition = 'none' }) })
await new Promise((r) => setTimeout(r, 300))
const out = await p.evaluate(() => {
  const res = []; const root = document.querySelector(document.querySelector('.ma .sheet.on') && !document.querySelector('.ma .main') ? '.ma:has(.sheet.on)' : '.ma')
  const key = (e, i) => '/' + e.tagName.toLowerCase() + (e.classList.length ? '.' + [...e.classList].join('.') : '') + ':' + i
  const walk = (e, path) => {
    const r = e.getBoundingClientRect(); const cs = getComputedStyle(e)
    if (cs.display !== 'none' && cs.display !== 'inline') res.push(path + ' ' + [r.x, r.y, r.width, r.height].map((v) => v.toFixed(1)).join(' '))
    if (e.tagName.toLowerCase() === 'svg') return
    ;[...e.children].forEach((k, i) => walk(k, path + key(k, i)))
  }
  walk(root, '/div.' + [...root.classList].join('.') + ':0')
  return res.join('\n')
})
fs.mkdirSync('/tmp/wboxes', { recursive: true }); fs.writeFileSync('/tmp/wboxes/' + name + '.boxes', out)
await p.screenshot({ path: '/tmp/ref/' + name + '.png' })
await b.close()
