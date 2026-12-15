// Admin → Mail (Olaitan only): the pipes, the message log, the do-not-send list, and a test send. lib/mail.
import { currentUser, sameOrigin, ownerOnly } from '@/lib/admin/auth'
import { respondLong, refuse, readJson } from '@/lib/admin/respond'
import { Refused } from '@/lib/admin/content'
import * as Mail from '@/lib/mail'
import { testEmail } from '@/lib/mail/design'
export const dynamic = 'force-dynamic'
export async function POST(request) {
  if (!sameOrigin(request)) return refuse('Request refused.', 403)
  const u = await currentUser().catch(() => null)
  if (!u) return refuse('Sign in first.', 401)
  if (!ownerOnly(u)) return refuse('Only Olaitan can use Mail.', 403)
  const b = await readJson(request); if (!b) return refuse('Request refused.', 400)
  return respondLong(async () => {
    if (b.action === 'overview') return Mail.mailOverview()
    if (b.action === 'log') return { messages: await Mail.mailLog({ search: b.search }) }
    if (b.action === 'suppressions') return { list: await Mail.suppressions() }
    if (b.action === 'suppress') { try { return await Mail.suppress(b.email, 'manual', b.note) } catch (e) { if (e instanceof Mail.MailError) throw new Refused(e.message); throw e } }   // a plain message for a mistyped address
    if (b.action === 'unsuppress') return Mail.unsuppress(b.email)
    if (b.action === 'test') {
      try {
        const o = await Mail.mailOverview(), m = testEmail({ pipes: o.pipes.filter((x) => x.ready).map((x) => x.name), from: o.from })   // the shared design
        const r = await Mail.sendMail({ to: b.to || u.email, kind: 'system', source: 'admin-test', subject: m.subject, html: m.html, text: m.text })
        return r
      } catch (e) { throw new Refused(e.message) }
    }
    throw new Refused('Unknown action.')
  })
}
