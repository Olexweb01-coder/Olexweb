# Olexweb Meet: the meeting point

The small piece that introduces devices to each other for peer-to-peer calls. It only passes short text notes
between people in the same meeting. Voice and video never touch it.

- `src/core.js`: the meeting logic. The same file runs on Cloudflare and on your own server.
- `src/worker.js`: Cloudflare's free Workers plan, with one Durable Object per meeting. It sleeps between notes, and keep-alive pings are free.
- `src/node.js`: your own server, for when you move off Cloudflare. Point `MEET_SIGNAL_URL` at it and the app works the same.
- `test/run.mjs`: correctness checks and crowd tests, from 8 meetings of 8 up to 5,000 fake people at once.

## Settings

| Where | Name | What |
|---|---|---|
| Cloudflare (`npx wrangler secret put`) | `SIGNAL_SECRET` | 32+ random characters, shared with Olexweb |
| Olexweb server | `MEET_SIGNAL_URL` | the address that `wrangler deploy` prints |
| Olexweb server | `MEET_SIGNAL_SECRET` | the same value as `SIGNAL_SECRET` |
| Cloudflare, optional | `CF_API_TOKEN`, `CF_ACCOUNT_ID` | a read-only Account Analytics token, so the admin shows Cloudflare's real count |

## Free plan

Cloudflare's free plan has no card, so it can't bill you. When a daily limit is reached, it just refuses.
Olexweb's money guard (`lib/meet/p2p.js`) sends new meetings to LiveKit at 80% of the day's budget, or whenever this
meeting point doesn't answer. Calls that are already running carry on, because they don't need the meeting point.

## Commands (run in this folder)

- `npm install`: once
- `npx wrangler deploy`: put it on Cloudflare
- `npm test`: runs the tests against a local copy (needs `ws`, installed by `npm install`)
- `npm test -- --url ws://127.0.0.1:8787`: runs the tests against `npx wrangler dev`
