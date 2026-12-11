// The look of olexweb.com/courses and each item's page (same family as /aoc).
export const SHOP_CSS = `
html,body{background:#F1F3EE!important;color-scheme:light}
.shop{--ink:#121510;--dim:#5A6154;--line:rgba(18,21,16,.10);--green:#6CBF3C;--deep:#2F6B16;--soft:#E3EFD9;background:#F1F3EE;color:var(--ink);font-family:var(--font-mona),system-ui,sans-serif;line-height:1.5;overflow-x:clip;min-height:100vh}
.shop *{box-sizing:border-box}.shop p{margin:0}.shop h1,.shop h2,.shop h3{margin:0}.shop a{color:inherit}
.shop .wrap{max-width:1120px;margin:0 auto;padding:0 clamp(18px,4vw,32px)}.shop .narrow{max-width:760px}
.shop .disp{font-family:var(--font-hubot),system-ui,sans-serif;font-stretch:78%;font-weight:900;letter-spacing:-.015em;line-height:.98}
.shop .eyebrow{display:inline-flex;align-items:center;gap:10px;font-weight:800;font-size:12.5px;letter-spacing:.2em;text-transform:uppercase;color:var(--deep)}.shop .eyebrow i{width:8px;height:8px;border-radius:50%;background:var(--green)}
.shop .btn{display:inline-flex;align-items:center;justify-content:center;gap:10px;padding:16px 26px;border-radius:999px;background:var(--ink);color:#fff;font:800 16px var(--font-mona),system-ui;text-decoration:none;border:0;cursor:pointer}.shop .btn.g{background:var(--green);color:var(--ink)}.shop .btn.wide{width:100%;margin-top:16px}.shop .btn:disabled{opacity:.7}
.shop a:focus-visible,.shop button:focus-visible,.shop input:focus-visible,.shop summary:focus-visible{outline:3px solid var(--deep);outline-offset:3px}
.shop .nav{position:sticky;top:0;z-index:10;background:rgba(241,243,238,.92);backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px);border-bottom:1px solid var(--line)}
.shop .nav .wrap{display:flex;align-items:center;gap:18px;height:64px}.shop .brand{font-weight:900;text-decoration:none;font-size:18px}.shop .lnk{margin-left:auto;font-weight:700;color:var(--dim);text-decoration:none;font-size:15px}.shop .nav .btn{padding:10px 18px;font-size:14px}
@media(max-width:560px){.shop .lnk{display:none}.shop .nav .btn{margin-left:auto}}
.shop .hero{padding:clamp(28px,6vw,72px) 0}.shop .herogrid{display:grid;gap:28px;align-items:center}@media(min-width:900px){.shop .herogrid{grid-template-columns:1.1fr .9fr}}
.shop .hero h1{font-size:clamp(44px,7vw,84px);margin:14px 0 0}.shop .lead{font-size:clamp(18px,2.3vw,22px);color:var(--dim);margin-top:16px;max-width:42ch}
.shop .proof{display:flex;flex-wrap:wrap;gap:8px;margin:20px 0 24px}.shop .proof span{padding:8px 14px;border-radius:999px;background:#fff;border:1px solid var(--line);font-weight:700;font-size:14px}
.shop .cover{width:100%;height:auto;border-radius:26px;border:1px solid var(--line);box-shadow:0 30px 60px -38px rgba(18,21,16,.5);background:#e9efe3}
.shop section.s{padding:clamp(48px,7vw,84px) 0}.shop .s.alt{background:var(--soft)}.shop .s h2{font-size:clamp(36px,5vw,56px);margin:12px 0 0}
.shop .body{font-size:18px;color:#2b3027;margin-top:16px;max-width:62ch;white-space:pre-line}
.shop .gets{list-style:none;padding:0;margin:28px 0 0;display:grid;gap:12px}.shop .gets li{display:grid;grid-template-columns:auto 1fr;gap:16px;align-items:start;padding:18px 20px;border-radius:20px;background:#fff;border:1px solid var(--line);font-weight:700;font-size:clamp(16px,2vw,19px)}.shop .gets .n{font-weight:900;font-size:26px;line-height:1;color:var(--green);min-width:36px}
.shop .inside{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-top:22px}.shop .inside b{width:100%;font-size:15px}.shop .inside span{padding:8px 13px;border-radius:12px;background:#fff;font-size:14.5px;font-weight:600}
.shop .chips{display:flex;flex-wrap:wrap;gap:10px;margin-top:20px}.shop .chips span{padding:10px 16px;border-radius:999px;background:#fff;border:1px solid var(--line);font-weight:700;font-size:15.5px}
.shop .getgrid{display:grid;gap:26px}@media(min-width:900px){.shop .getgrid{grid-template-columns:.9fr 1.1fr;align-items:start}}.shop #get{scroll-margin-top:70px}
.shop .card{padding:clamp(22px,4vw,32px);border-radius:26px;background:#fff;border:1px solid var(--line);box-shadow:0 30px 60px -40px rgba(18,21,16,.4);display:grid;gap:4px}
.shop .card h3{font-family:var(--font-hubot),system-ui;font-stretch:78%;font-weight:900;font-size:clamp(30px,4.4vw,42px);margin:6px 0 4px;line-height:1}
.shop label.f{display:grid;gap:8px;margin-top:14px;font-weight:700}.shop input[type=text],.shop input[type=email]{width:100%;padding:15px;border-radius:14px;border:1px solid var(--line);background:#F8F9F6;font:inherit;font-size:16px;color:var(--ink)}
.shop .code{display:flex;flex-wrap:wrap;gap:8px;margin-top:14px;align-items:center}.shop .code input{flex:1;min-width:150px}
.shop .mini{justify-self:start;margin-top:12px;padding:9px 15px;border-radius:999px;border:1px solid var(--line);background:#fff;font:800 14px var(--font-mona),system-ui;text-decoration:none;cursor:pointer;color:var(--ink)}
.shop .err{margin-top:12px;color:#B42318;font-weight:700}.shop .small{margin-top:10px;text-align:center;font-size:14px;color:var(--dim)}.shop .small.left{text-align:left;width:100%}
.shop .skel{height:180px;border-radius:16px;background:#F3F5F0}
.shop .file{display:grid;gap:8px;padding:14px 0;border-bottom:1px solid var(--line)}.shop .file audio,.shop .file video{width:100%}.shop .file .row{display:flex;gap:8px;flex-wrap:wrap}.shop .file .mini{margin-top:0}
.shop .yt{position:relative;aspect-ratio:16/9;margin-top:14px;border-radius:16px;overflow:hidden;background:#000}.shop .yt iframe{position:absolute;inset:0;width:100%;height:100%;border:0}
.shop .faq{padding:16px 0;border-bottom:1px solid var(--line)}.shop .faq summary{cursor:pointer;font-weight:800;font-size:17px}.shop .faq p{margin-top:10px;color:#2b3027;font-size:16.5px;white-space:pre-line}
.shop .final{text-align:center;padding:clamp(56px,8vw,96px) 0;background:var(--ink);color:#fff}.shop .final p.disp{font-size:clamp(36px,6vw,68px);margin:0 auto 26px;max-width:16ch}
.shop .foot{padding:34px 0 calc(env(safe-area-inset-bottom,0px) + 30px)}.shop .foot .wrap{display:flex;flex-wrap:wrap;gap:18px;color:var(--dim);font-weight:600}.shop .foot a{text-decoration:none}.shop .foot small{width:100%}
.shop .grid{display:grid;gap:18px;grid-template-columns:repeat(auto-fill,minmax(270px,1fr));margin-top:30px}
.shop .item{display:grid;grid-template-rows:auto 1fr;border-radius:24px;background:#fff;border:1px solid var(--line);overflow:hidden;text-decoration:none;transition:transform .2s,box-shadow .2s}.shop .item:hover{transform:translateY(-3px);box-shadow:0 24px 50px -34px rgba(18,21,16,.5)}
.shop .item .ph{aspect-ratio:1600/840;background:var(--soft);display:grid;place-items:center;font-size:44px}.shop .item .ph img{width:100%;height:100%;object-fit:cover;display:block}
.shop .item .tx{display:grid;gap:8px;padding:18px 20px 20px;align-content:start}.shop .item .ki{font-size:12px;font-weight:800;letter-spacing:.16em;text-transform:uppercase;color:var(--deep)}.shop .item b{font-size:20px;line-height:1.2}.shop .item p{color:var(--dim);font-size:15px}
.shop .item .pr{justify-self:start;margin-top:6px;padding:6px 12px;border-radius:999px;background:var(--soft);font-weight:800;font-size:14px}
@media(prefers-reduced-motion:reduce){.shop .item{transition:none}}
`
