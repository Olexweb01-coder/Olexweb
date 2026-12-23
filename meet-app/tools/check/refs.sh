#!/bin/bash
# every website picture the app is compared with (run after the rig is up on the current code)
cd /home/user/rig; U='http://localhost:3100/meet#'; FX=/tmp/ox/meet-app/tools/check/pops-fx
r() { local n=$1; shift; env "$@" timeout 120 node pops-run.mjs $n "${URL:-${U}home}" >/dev/null 2>&1 || echo "failed $n"; }
for pg in home meetings notes; do URL=${U}$pg r $pg; URL=${U}$pg r light-$pg THEME=light; done
URL=${U}home r bell CLICK=Notifications
URL=${U}meetings r schedule CLICK=Schedule; URL=${U}meetings r light-schedule CLICK=Schedule THEME=light
URL='http://localhost:3100/meet' r signin NOCOOKIE=1
for f in cele-welcome cele-welcome0 cele-badge cele-combo cele-level news newslong paused paused-sent; do URL=${U}home r $f FIX=$FX/$f.json NOPOP=1; done
URL=${U}home r ann FIX=$FX/ann.json ANN=show NOPOP=1
URL=${U}meetings r mark-off CLICK=Watermark EVAL="[...document.querySelectorAll('.seg button')].find(b=>b.textContent==='Nothing').click()"
URL=${U}meetings r mark-text CLICK=Watermark EVAL="(async()=>{[...document.querySelectorAll('.seg button')].find(b=>b.textContent==='Text').click(); await new Promise(r=>setTimeout(r,200)); const i=document.querySelector('.sheet input.in'); const s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set; s.call(i,'Grace Academy'); i.dispatchEvent(new Event('input',{bubbles:true}))})()"
URL=${U}meetings r light-mark CLICK=Watermark THEME=light EVAL="[...document.querySelectorAll('.seg button')].find(b=>b.textContent==='Text').click()"
URL=${U}meetings r mark-image CLICK=Watermark EVAL="[...document.querySelectorAll('.seg button')].find(b=>b.textContent==='Logo or photo').click()"
URL=${U}meetings r ga-notes CLICK=Notes
URL=${U}meetings r ga-notes-rich CLICK=Notes STUB=/api/meet/notes=$FX/ga-notes-rich.json
URL=${U}meetings r ga-att CLICK=Attendance
URL=${U}meetings r ga-att-rich CLICK=Attendance STUB=/api/meet/attendance=$FX/ga-att-rich.json
URL=${U}meetings r light-att CLICK=Attendance THEME=light STUB=/api/meet/attendance=$FX/ga-att-rich.json
# My profile (the test account has a picture, a banner picture and a bio)
P=${U}profile; URL=$P r profile; URL=$P r light-profile THEME=light; URL=$P r profile-low EVAL='window.scrollTo(0,1100)'
URL=$P r profile-banner CLICK=Banner; URL=$P r profile-pat CLICK=Banner EVAL="[...document.querySelectorAll('button.opt')].find((b) => b.innerText.startsWith('A pattern')).click()"; URL=$P r profile-edit CLICK='Edit profile'
for f in prof-bio prof-p5 prof-p6; do URL=$P r $f FIX=$FX/$f.json; done
# Settings (owner; then as everyone else: the role is switched on the local rig only, and back)
S=${U}settings; URL=$S r settings; URL=$S r light-settings THEME=light
DB=postgresql://ox@127.0.0.1:5433/ox; psql $DB -Atqc "update meet_users set role='user' where id=1"
URL=$S r settings-user; URL=$S r settings-del CLICK='Delete my account'
URL=$S r settings-del2 CLICK='Delete my account' STUB=/api/meet/me=$FX/del-none.json EVAL="[...document.querySelectorAll('button')].find((b) => b.innerText.trim() === 'Continue').click()"
psql $DB -Atqc "update meet_users set role='owner' where id=1"
# Billing (the owner; then Free with a transfer, an invoice and past payments; then Pro)
B=${U}billing; URL=$B r billing; URL=$B r bill-pro FIX=$FX/bill-pro.json
URL=$B r bill-free FIX=$FX/bill-free.json; URL=$B r light-bill-free FIX=$FX/bill-free.json THEME=light; URL=$B r bill-free-low FIX=$FX/bill-free.json EVAL='window.scrollTo(0,700)'
URL=$B r bill-one FIX=$FX/bill-free.json CLICK='Pro for one meeting ₦1,000'; URL=$B r bill-onefree FIX=$FX/bill-free.json CLICK='Use my free Pro meeting'
URL=$B r bill-choose FIX=$FX/bill-free.json CLICK='Pro ₦4,500/month' EVAL='window.scrollTo(0,500)'
# Leaderboard (the rig's own board; then a full board with a rank, a private profile, the other boards)
L=${U}leaders; R="community?board=$FX/lb-rich.json"; URL=$L r leaders
URL=$L r lb-rich STUB=$R FIX=$FX/lb-rank.json; URL=$L r light-lb STUB=$R FIX=$FX/lb-rank.json THEME=light; URL=$L r lb-rich-low STUB=$R FIX=$FX/lb-rank.json EVAL='window.scrollTo(0,500)'
URL=$L r lb-big STUB=$R FIX=$FX/lb-private.json CLICK='Biggest meeting'; URL=$L r lb-empty CLICK='Best rated'
# Community (the rig's own; then live, paid, dated and open meetings; a filter picked; nothing public)
C=${U}community; R="community?find=$FX/com-rich.json"; URL=$C r community
URL=$C r com-rich STUB=$R; URL=$C r light-com STUB=$R THEME=light; URL=$C r com-rich-low STUB=$R EVAL='window.scrollTo(0,700)'
URL=$C r com-live STUB=$R CLICK='Live now'; URL=$C r com-none STUB="community?find=$FX/com-none.json"; URL=$C r com-none-low STUB="community?find=$FX/com-none.json" EVAL="window.scrollTo(0,400)"
# Help (the rig's own; Olex AI answers, not solved and solved; sent to the team; past requests)
HL=${U}help; Q="const t=document.querySelector('textarea');Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(t,'How do I record only the sound?');t.dispatchEvent(new Event('input',{bubbles:true}));new Promise((r)=>setTimeout(()=>{[...document.querySelectorAll('button')].find((b)=>b.innerText.trim()==='Ask').click();setTimeout(r,800)},100))"
URL=$HL r help; URL=$HL r light-help THEME=light; URL=$HL r help-tk FIX=$FX/help-tk.json
URL=$HL r help-ans STUB=meet/dash=$FX/help-ans.json EVAL="$Q"; URL=$HL r help-ok STUB=meet/dash=$FX/help-ok.json EVAL="$Q"
URL=$HL r help-sent STUB=meet/dash=$FX/help-ans.json EVAL="$Q.then(()=>new Promise((r)=>{[...document.querySelectorAll('button')].find((b)=>b.innerText.trim()==='Send to the Olexweb team').click();setTimeout(r,1500)}))"
URL=$HL r help-tk-low FIX=$FX/help-tk.json EVAL="window.scrollTo(0,500)"; URL=$HL r help-ans-low STUB=meet/dash=$FX/help-ans.json EVAL="$Q.then(()=>window.scrollTo(0,400))"
# Earn (the rig's own; then sales, bank, bundles, links, members, mentoring, certificates, rewards; Free; each window)
E=${U}earn; R=meet/earn=$FX/earn-rich.json; C1="const c=(t)=>[...document.querySelectorAll('a,button')].filter((x)=>x.innerText.trim()===t&&x.offsetParent)"
URL=$E r earn; URL=$E r light-earn THEME=light; URL=$E r earn-rich STUB=$R; URL=$E r earn-rich-low STUB=$R EVAL='window.scrollTo(0,600)'
for t in Sell:sell Members:members Mentoring:mentor Certificates:certs; do URL=$E r earn-${t#*:} STUB=$R CLICK=${t%%:*}; URL=$E r earn-${t#*:}-low STUB=$R CLICK=${t%%:*} EVAL='window.scrollTo(0,700)'; done
URL=$E r earn-mentor-low2 STUB=$R CLICK=Mentoring EVAL='window.scrollTo(0,1400)'; URL=$E r earn-sell-low2 STUB=$R CLICK=Sell EVAL='window.scrollTo(0,1400)'
URL=$E r earn-invite STUB=$R CLICK='Invite and rewards'; URL=$E r earn-invite-low STUB=$R CLICK='Invite and rewards' EVAL='window.scrollTo(0,700)'
URL=$E r earn-sell-free STUB=$R FIX=$FX/bill-free.json CLICK=Sell; URL=$E r earn-mentor-free STUB=$R FIX=$FX/bill-free.json CLICK=Mentoring EVAL='window.scrollTo(0,700)'
URL=$E r earn-bank STUB=$R CLICK='Change bank'; URL=$E r earn-bundle STUB=$R CLICK=Sell EVAL="$C1;c('New bundle')[0].click()"
URL=$E r earn-bundle-edit STUB=$R CLICK=Sell EVAL="$C1;c('Change')[0].click()"; URL=$E r earn-link STUB=$R CLICK=Sell EVAL="$C1;c('Make a link')[0].click()"
URL=$E r earn-issued STUB=$R CLICK=Certificates EVAL="$C1;c('Issued')[0].click()"
URL=${U}home r unread FIX=$FX/unread.json
# Phone notifications: the website at a meet. address inside the app (Meet's notification keys answered by a stub)
M='http://meet.localhost:3100/#'
URL=${M}settings r push-card INAPP=1 STUB=/api/meet/push=$FX/push-off.json
URL=${M}settings r push-prefs INAPP=1 STUB=/api/meet/push=$FX/push-prefs.json EVAL='window.scrollTo(0,700)'
URL=${M}home r push-ask INAPP=1 STUB=/api/meet/push=$FX/push-off.json NOPOP=1
# The meeting's page before the call (host signed in; a guest without an account)
URL=${M%#}qrs-dmwz-utg r room-host INAPP=1 NOPOP=1 ROOT=.mt; URL=${M%#}qrs-dmwz-utg r room-guest INAPP=1 NOPOP=1 ROOT=.mt NOCOOKIE=1
