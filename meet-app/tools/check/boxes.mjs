// Every element's box on the website, keyed by its place in the markup (same keys as the app's check)
// Run from meet-app/tools/check with the rig's node_modules (puppeteer-core) on the path.
import puppeteer from 'puppeteer-core'
import fs from 'node:fs'
const [name = 'home', url = 'http://localhost:3100/meet', theme = 'dark'] = process.argv.slice(2)
const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox'] })
const p = await b.newPage(); await p.setViewport({ width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true })
await p.setUserAgent('Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36')
if (!process.env.NOCOOKIE) await p.setCookie({ name: '__Host-meet_sess', value: fs.readFileSync('/tmp/tok', 'utf8').trim(), url: 'http://localhost:3100', secure: true, path: '/' })
await p.goto(url, { waitUntil: 'networkidle2' }); await new Promise((r) => setTimeout(r, 1500))
for (let i = 0; i < 4; i++) { await p.evaluate(() => { const b = [...document.querySelectorAll('a,button')].find((x) => /^(Let’s go|Got it|Not now|Close|Skip|Later|Maybe later)$/i.test(x.innerText) && x.offsetParent); if (b) b.click() }); await new Promise((r) => setTimeout(r, 400)) }
if (process.env.CLICK) { await p.evaluate((t) => { const b = [...document.querySelectorAll('a,button')].find((x) => (x.innerText.trim() === t || x.getAttribute('aria-label') === t || (x.getAttribute('aria-label') || '').endsWith(t)) && x.offsetParent); if (b) b.click() }, process.env.CLICK); await new Promise((r) => setTimeout(r, 800)) }
await p.evaluate(() => { document.querySelectorAll('*').forEach((e) => { e.style.animation = 'none'; e.style.transition = 'none' }) })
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
