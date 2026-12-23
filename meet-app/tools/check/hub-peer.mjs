// The browser's answer for the app's hub test (HubTest): Meet's own hub.js on the same lists.
import { roles, nextHop, electBridge } from '../../../components/meet/p2p/hub.js'
const lists = JSON.parse(process.argv[2])
console.log(JSON.stringify(lists.map((cards) => { const R = roles(cards); const me = cards[0].i
  return { on: R.on, tree: R.tree, stuck: R.stuck, core: [...R.core].sort(), parent: Object.fromEntries([...R.parent].sort()), hop: cards.map((c) => nextHop(R, me, c.i)), bridge: electBridge(cards) } })))
