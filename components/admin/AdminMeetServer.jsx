'use client'
// Admin → Meet → Usage and servers: a reminder to move our own meeting server off the AWS free credit before it runs
// out, and the steps to move it to Vultr. To move the reminder, change DUE (the day to have moved by).
import { useEffect, useState } from 'react'

const DUE = '2026-12-28'                      // about 5 weeks after the AWS server started (30 Nov 2026)
const SOON = 10                                // days before DUE when the reminder turns amber
const daysLeft = () => Math.ceil((Date.parse(DUE + 'T00:00:00Z') - Date.now()) / 86_400_000)

export function ServerReminderBanner() {      // shown above every Meet tab once the date is close
  const [d, setD] = useState(null)
  useEffect(() => setD(daysLeft()), [])
  if (d == null || d > SOON) return null
  return <p className="ms-banner">{d > 0 ? `Move the meeting server in ${d} day${d === 1 ? '' : 's'}: the AWS free credit runs out around 28 Dec.` : 'The AWS free credit may have run out: move the meeting server to Vultr now.'} See Usage and servers.</p>
}

export default function AdminMeetServer() {
  const [d, setD] = useState(null)
  useEffect(() => setD(daysLeft()), [])
  const lvl = d == null ? '' : d <= 0 ? ' ms-late' : d <= SOON ? ' ms-soon' : ''
  return (<section className={'mg-box ms' + lvl} id="server">
    <h2>Your meeting server</h2>
    <p>It runs on the <b>AWS free plan</b> (Stockholm), paid from the $100 free credit. <b>Move it to Vultr by 28 December 2026</b>
      {d == null ? '.' : d > 0 ? `, in ${d} day${d === 1 ? '' : 's'}.` : '. That date has passed.'} If the credit runs out first, AWS pauses the server and
      meetings use the free LiveKit backup (5,000 minutes a month) until you move.</p>
    <details>
      <summary>How to move it to Vultr (about 20 minutes)</summary>
      <p className="mg-dim">Do it when no meeting is running: meetings going on during the switch are cut off.</p>
      <ol>
        <li><b>Create the Vultr server.</b> On vultr.com: Deploy → Cloud Compute → Shared CPU. Location <b>London</b>, image <b>Ubuntu 24.04</b>,
          plan <b>Regular $10</b> (1 CPU, 2 GB) or <b>$20</b> (2 CPU, 4 GB) for bigger meetings. Under SSH Keys add your key: in PowerShell run
          <code>Get-Content ~\.ssh\id_ed25519.pub</code> and paste what it prints. Deploy, then copy the server’s IP address.</li>
        <li><b>Open its ports.</b> In PowerShell (put the IP in place of NEW_IP):
          <pre>ssh root@NEW_IP "ufw allow 22/tcp; ufw allow 80,443,7881,5349/tcp; ufw allow 3478/udp; ufw allow 50000:60000/udp"</pre></li>
        <li><b>Point the names at it.</b> Where olexweb.com’s DNS is managed, change the two A records <code>meet-rtc</code> and <code>turn-rtc</code> to NEW_IP.
          Wait about 10 minutes.</li>
        <li><b>Install.</b> In PowerShell (your email in place of YOUR_EMAIL):
          <pre>ssh root@NEW_IP "curl -fsSL https://raw.githubusercontent.com/Olexweb01-coder/Olexweb/main/meet-server/install.sh -o install.sh &amp;&amp; bash install.sh meet-rtc.olexweb.com turn-rtc.olexweb.com YOUR_EMAIL"</pre>
          At the end it prints three lines. Never paste them in a chat.</li>
        <li><b>Update Vercel.</b> Settings → Environment Variables: replace <code>LIVEKIT_SELF_API_KEY</code> and <code>LIVEKIT_SELF_API_SECRET</code> with the new ones
          (<code>LIVEKIT_SELF_URL</code> stays the same), then Redeploy.</li>
        <li><b>Check.</b> Here, under Usage this month, “Free server” should say <b>Working</b>. Start a test meeting.</li>
        <li><b>Close AWS so it can’t charge.</b> In AWS: EC2 → Instances → select the server → Instance state → <b>Terminate</b>. Then EC2 → Elastic IPs →
          select it → Actions → <b>Release</b>. Then change the date at the top of components/admin/AdminMeetServer.jsx, or ask Claude to remove this reminder.</li>
      </ol>
    </details>
    <style dangerouslySetInnerHTML={{ __html: `.ms p{margin:0 0 10px;line-height:1.6}.ms h2{margin:0 0 10px}.ms details summary{cursor:pointer;font-weight:700}.ms ol{margin:10px 0 0;padding-left:20px;display:grid;gap:10px;line-height:1.6}
.ms pre{margin:6px 0 0;padding:10px 12px;border-radius:10px;border:1px solid var(--line);white-space:pre-wrap;word-break:break-all;font-size:13px}.ms code{font-size:13px}
.ms.ms-soon{border-color:#f0b35e}.ms.ms-late{border-color:#ef7a6a}
.ms-banner{margin:0;padding:12px 14px;border-radius:12px;background:rgba(240,179,94,.14);font-size:14.5px;line-height:1.55}` }} />
  </section>)
}
