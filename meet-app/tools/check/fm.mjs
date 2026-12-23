// Run from meet-app/tools/check with the rig's node_modules (puppeteer-core) on the path.
import puppeteer from 'puppeteer-core'
import fs from 'node:fs'
const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox'] })
const p = await b.newPage(); await p.setViewport({ width: 390, height: 844, deviceScaleFactor: 2, isMobile: true, hasTouch: true })
await p.setCookie({ name: '__Host-meet_sess', value: fs.readFileSync('/tmp/tok', 'utf8').trim(), url: 'http://localhost:3100', secure: true, path: '/' })
await p.goto('http://localhost:3100/meet', { waitUntil: 'networkidle2' }); await new Promise((r) => setTimeout(r, 1500))
console.log(await p.evaluate(async () => {
  await document.fonts.ready
  const ma = document.querySelector('.ma'); const out = []
  for (const [fs, lh] of [[15, 22.5], [15, 'normal'], [14, 21], [12.5, 18.75], [20, 27], [26, 27.3], [100, 200], [17, 25.5]]) {
    const d = document.createElement('div'); d.style.cssText = `font-family:var(--font-mona),'Mona Sans';font-size:${fs}px;line-height:${lh === 'normal' ? 'normal' : lh + 'px'}`; d.textContent = 'H'
    const img = document.createElement('img'); img.style.cssText = 'width:1px;height:1px;vertical-align:baseline'; d.appendChild(img); ma.appendChild(d)
    const top = d.getBoundingClientRect().top
    out.push(`fs ${fs} lh ${lh}: height ${d.getBoundingClientRect().height} baseline ${img.getBoundingClientRect().bottom - top} mine ${((lh === 'normal' ? fs * 1.41 : lh) - 1.41 * fs) / 2 + 1.09 * fs}`)
  }
  return out.join('\n')
}))
await b.close()
