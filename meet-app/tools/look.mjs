// Takes Meet's look from its own source and writes it into the app, so the app never drifts from Meet:
//   app/meet/meet.css, pub.css, app.css, site.css (the order app/meet/layout.js loads them), then the <style> parts
//   inside components/meet
//                              -> CssData.kt (every rule: selector, the screen sizes it applies to, its values)
//   components/meet/app/icons.jsx -> Icons.kt (every icon's drawing)
// Run from the repo root after any change to those files:  node meet-app/tools/look.mjs
import fs from 'node:fs'
import postcss from 'postcss'
const OUT = 'meet-app/app/src/main/java/com/olexweb/meet/app/look/'
fs.mkdirSync(OUT, { recursive: true })
const kt = (s) => JSON.stringify(s).replace(/\$/g, '\\$')

// ---- css
const rules = []
const ua = postcss.parse(fs.readFileSync('meet-app/tools/ua.css', 'utf8'))
ua.walkRules((r) => { const props = []; r.walkDecls((d) => props.push([d.prop, d.value])); for (const sel of r.selectors) rules.push([sel.trim(), 'ua', props]) })
const SHEETS = ['app/meet/meet.css', 'app/meet/pub.css', 'app/meet/app.css', 'app/meet/site.css']
const root = postcss.root(); for (const f of SHEETS) root.append(postcss.parse(fs.readFileSync(f, 'utf8')).nodes)
// styles that Meet's components carry themselves (<style> inside a component, like the join-details form): they come after
// the sheets in the page, so they come after them here too
const walk = (d) => fs.readdirSync(d, { withFileTypes: true }).flatMap((e) => e.isDirectory() ? walk(d + '/' + e.name) : e.name.endsWith('.jsx') ? [d + '/' + e.name] : []).sort()
for (const f of walk('components/meet')) {
  const js = fs.readFileSync(f, 'utf8')
  const found = [...js.matchAll(/(?:__html:\s*(?:[A-Z_]+\s*\+\s*)?|const\s+[A-Z_]*CSS\s*=\s*)`([^`]*)`/g), ...js.matchAll(/<style>\{'([^']*)'\}<\/style>/g)].map((m) => m[1])
  for (const css of found) if (!css.includes('${') && /\{[^}]*:[^}]*\}/.test(css)) { try { root.append(postcss.parse(css).nodes) } catch (e) { console.error('skipped a style in', f, e.message) } }
}
// the app's own touches, after everything of the website's (meet-app/tools/app-look.css): only what a phone app needs
if (fs.existsSync('meet-app/tools/app-look.css')) root.append(postcss.parse(fs.readFileSync('meet-app/tools/app-look.css', 'utf8')).nodes)
root.walkRules((r) => {
  let media = '', p = r.parent
  while (p && p.type !== 'root') { if (p.type === 'atrule' && p.name === 'media') media = p.params; if (p.type === 'atrule' && p.name === 'keyframes') return; p = p.parent }
  const props = []
  r.walkDecls((d) => props.push([d.prop, d.value + (d.important ? ' !important' : '')]))
  for (const sel of r.selectors) rules.push([sel.trim(), media, props])
})
const keyframes = []
root.walkAtRules('keyframes', (a) => { const steps = []; a.walkRules((r) => { const pr = []; r.walkDecls((d) => pr.push([d.prop, d.value])); steps.push([r.selector, pr]) }); keyframes.push([a.params, steps]) })
let out = '// Written by tools/look.mjs from Meet style sheets (app/meet/*.css). Do not edit by hand: change Meet, then run the tool again.\npackage com.olexweb.meet.app.look\n\n'
out += 'internal object CssData {\n    val rules: List<CssRule> = listOf(\n'
// split into chunks of functions to stay under the JVM method size limit
const chunks = []; for (let i = 0; i < rules.length; i += 150) chunks.push(rules.slice(i, i + 150))
out = out.replace('    val rules: List<CssRule> = listOf(\n', '    val rules: List<CssRule> by lazy { ' + chunks.map((_, i) => `part${i}()`).join(' + ') + ' }\n')
chunks.forEach((c, i) => {
  out += `    private fun part${i}(): List<CssRule> = listOf(\n` + c.map(([s, m, p]) => `        CssRule(${kt(s)}, ${kt(m)}, listOf(${p.map(([k, v]) => `${kt(k)} to ${kt(v)}`).join(', ')}))`).join(',\n') + '\n    )\n'
})
out += '    val keyframes: Map<String, List<Pair<String, List<Pair<String, String>>>>> by lazy { mapOf(\n' + keyframes.map(([n, st]) => `        ${kt(n)} to listOf(${st.map(([s, pr]) => `${kt(s)} to listOf(${pr.map(([k, v]) => `${kt(k)} to ${kt(v)}`).join(', ')})`).join(', ')})`).join(',\n') + '\n    ) }\n}\n'
fs.writeFileSync(OUT + 'CssData.kt', out)

// ---- icons
const src = fs.readFileSync('components/meet/app/icons.jsx', 'utf8')
const P = JSON.parse(src.match(/const P = (\{.*?\})\n/s)[1])
let ic = '// Written by tools/look.mjs from components/meet/app/icons.jsx. Do not edit by hand.\npackage com.olexweb.meet.app.look\n\ninternal object IconData {\n    val svg: Map<String, String> by lazy { mapOf(\n'
// the call page's own drawings (MeetRoom.jsx's I), named "mt.<name>"
const mr = fs.readFileSync('components/meet/MeetRoom.jsx', 'utf8').match(/\nconst I = \{\n(.*?)\n\}\n/s)[1]
for (const m of mr.matchAll(/^\s*(\w+): <svg[^>]*>(.*?)<\/svg>,?$/gm)) P['mt.' + m[1]] = m[2].replace(/className=/g, 'class=').replace(/([a-z])([A-Z])([a-z]*)=/g, (x, a, b, c) => a + '-' + b.toLowerCase() + c + '=').replace(/ \/>/g, '/>')
P['mt.back'] = '<path d="M15 5l-7 7 7 7"/>'   // BackButton.jsx
// the phone app's own drawings: share (to other apps) and More (the ⋯ menu)
P['app.share'] = '<path d="M12 3v12M7 8l5-5 5 5"/><path d="M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6"/>'
P['app.more'] = '<circle cx="5" cy="12" r="1.2"/><circle cx="12" cy="12" r="1.2"/><circle cx="19" cy="12" r="1.2"/>'
P['app.stop'] = '<circle cx="12" cy="12" r="9"/><rect x="9" y="9" width="6" height="6" rx="1"/>'
P['app.trash'] = '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/>'
P['app.image'] = '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M7 15l3-3 3 3 2-2 3 3"/>'
P['app.wa'] = '<path d="M4 20l1.3-3.9A8 8 0 1 1 8 19z"/>'
ic += Object.entries(P).map(([k, v]) => `        ${kt(k)} to ${kt(v)}`).join(',\n') + '\n    ) }\n}\n'
fs.writeFileSync(OUT + 'IconData.kt', ic)

// ---- What's new releases (Announce.jsx), so the update pop-up says exactly what the website says
const an = fs.readFileSync('components/meet/app/Announce.jsx', 'utf8')
const ANNOUNCE = new Function('return ' + an.match(/export const ANNOUNCE = (\{.*?\})\n/s)[1])()
const RELEASES = new Function('ANNOUNCE', 'return ' + an.match(/export const RELEASES = (\[.*?\n\])\n/s)[1])(ANNOUNCE)
fs.writeFileSync(OUT + 'ReleaseData.kt', '// Written by tools/look.mjs from components/meet/app/Announce.jsx. Do not edit by hand.\npackage com.olexweb.meet.app.look\n\ninternal object ReleaseData {\n    const val announce = ' + kt(JSON.stringify(ANNOUNCE)) + '\n    const val releases = ' + kt(JSON.stringify(RELEASES)) + '\n}\n')
console.log('releases', RELEASES.length)
console.log('rules', rules.length, 'keyframes', keyframes.length, 'icons', Object.keys(P).length)
