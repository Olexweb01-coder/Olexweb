'use client'
// Admin → Analytics → Meet: the same live numbers as Olexweb Meet → Overview (reuses its console, nothing new is counted)
import AdminMeetConsole, { Kpis, useConsole, CONSOLE_CSS } from './AdminMeetConsole'

export default function AnalyticsMeet() {
  const [d, err] = useConsole()
  return (<div style={{ display: 'grid', gap: 14 }}>
    <style dangerouslySetInnerHTML={{ __html: CONSOLE_CSS + '.mg-box{padding:18px;border-radius:20px;border:1px solid var(--line);background:var(--raise)}.mg-box h2{margin:0 0 10px;font-size:18px}.mg-dim{color:var(--dim)}' }} />
    <Kpis d={d} />
    <AdminMeetConsole d={d} err={err} go={(k) => { window.location.href = '/admin/meetings' + (k && k !== 'overview' ? '#' + k : '') }} />
  </div>)
}
