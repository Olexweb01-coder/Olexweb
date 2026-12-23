// The website's call screen in a real two-person call (host signed in, one guest), as the phone sees it, with boxes.
import puppeteer from 'puppeteer-core'
import fs from 'node:fs'
const code = process.argv[2], base = 'http://meet.localhost:3100'
const UA = 'Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 OlexwebMeetApp/1.0.16'
const open = async (name, signed) => {
  const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', userDataDir: '/tmp/cs' + Date.now() + name.length, args: ['--no-sandbox', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--autoplay-policy=no-user-gesture-required'] })
  const p = await b.newPage(); await p.setViewport({ width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true }); await p.setUserAgent(UA)
  if (signed) await p.setCookie({ name: '__Host-meet_sess', value: fs.readFileSync('/tmp/tok', 'utf8').trim(), url: base, secure: true, path: '/' })
  await p.evaluateOnNewDocument(() => { window.OlexApp = { openHome() {}, version: () => '1.0.16' }; try { localStorage.setItem('meet-tools-seen', '1') } catch {} })
  await p.goto(base + '/' + code, { waitUntil: 'networkidle2' }); await new Promise((r) => setTimeout(r, 1200))
  const inp = await p.$('form.mt-lobby input'); await inp.click({ clickCount: 3 }); await inp.type(name)
  await p.click('form.mt-lobby button.mt-go'); await new Promise((r) => setTimeout(r, 6000))
  return { b, p }
}
const host = await open('Olaitan A', true)
const guest = await open('Ada Obi', false)
await new Promise((r) => setTimeout(r, 9000))
const click = (p, t) => p.evaluate((t) => { const b = [...document.querySelectorAll('button')].find((x) => (x.textContent.trim() === t || x.getAttribute('aria-label') === t || [...x.children].some((s) => s.tagName === 'SPAN' && s.textContent.trim() === t)) && x.offsetParent); if (b) b.click(); return !!b }, t)
const shot = async (name) => {
  await new Promise((r) => setTimeout(r, 700))
  await host.p.evaluate(() => { document.querySelectorAll('*').forEach((e) => { e.style.animation = 'none'; e.style.transition = 'none' }) })
  const out = await host.p.evaluate(() => {
    const res = []; const root = document.querySelector('.mt.mt-in-room')
    const key = (e, i) => '/' + e.tagName.toLowerCase() + (e.classList.length ? '.' + [...e.classList].join('.') : '') + ':' + i
    const walk = (e, path) => { const r = e.getBoundingClientRect(); const cs = getComputedStyle(e)
      if (cs.display !== 'none' && cs.display !== 'inline') res.push(path + ' ' + [r.x, r.y, r.width, r.height].map((v) => v.toFixed(1)).join(' '))
      if (e.tagName.toLowerCase() === 'svg') return; [...e.children].forEach((k, i) => walk(k, path + key(k, i))) }
    walk(root, '/div.' + [...root.classList].join('.') + ':0'); return res.join('\n') })
  fs.writeFileSync('/tmp/wboxes/' + name + '.boxes', out)
  const info = await host.p.evaluate(() => ({ time: (document.querySelector('.mt-time') || {}).innerText, data: (document.querySelector('.mt-datameter') || {}).innerText, sec: (document.querySelector('.mt-secbtn') || {}).innerText, toasts: [...document.querySelectorAll('.mt-toast')].map((x) => x.innerText), ids: [...document.querySelectorAll('.mt-tile[data-id]')].map((x) => x.dataset.id), pic: (document.querySelector('.mt-tile img') || {}).src || null }))
  fs.writeFileSync('/tmp/ref/' + name + '.json', JSON.stringify(info))
  await host.p.screenshot({ path: '/tmp/ref/' + name + '.png' })
  console.log(name, JSON.stringify(info))
}
await guest.p.screenshot({ path: '/tmp/ref/guest.png' }); console.log('guest', await guest.p.evaluate(() => document.body.innerText.slice(0, 300).replace(/\n+/g, ' | ')))
await shot('call-main')
await click(host.p, 'People'); await shot('call-people'); await click(host.p, 'People')
await click(guest.p, 'Chat'); await guest.p.waitForSelector('.mt-send textarea'); await guest.p.type('.mt-send textarea', 'Hello from Lagos'); await guest.p.keyboard.press('Enter'); await new Promise((r) => setTimeout(r, 800))
await click(host.p, 'Chat'); await host.p.waitForSelector('.mt-send textarea'); await host.p.type('.mt-send textarea', 'Hi Ada'); await host.p.keyboard.press('Enter'); await shot('call-chat'); await click(host.p, 'Chat')
await click(host.p, 'Meeting tools'); await shot('call-tools'); await click(host.p, 'Meeting tools')
await click(guest.p, 'Raise hand'); await new Promise((r) => setTimeout(r, 1500)); await shot('call-hand')
await click(host.p, 'Leave'); await shot('call-leave')
await host.b.close(); await guest.b.close()
