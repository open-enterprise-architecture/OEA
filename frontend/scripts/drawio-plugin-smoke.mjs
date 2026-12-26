// Smoke test of the OEA entity search plugin against the pinned Draw.io image (spec platform/deployment "Draw.io entity search
// plugin"; design D7 of us-077-drawio-entity-search; D7 of us-180-drawio-label-names adds the mentions). The editor is the `drawio` service of compose.yaml: the same digest, the
// plugin mounted over the file of the built-in plugin "rnd" and the strict CSP. A harness page on another origin embeds it the
// way OEA does, with the real `bridge.ts` and a stubbed search, and the test drives a label of a shape in Chromium.
//
// Usage: docker compose up -d drawio && cd frontend && DRAWIO_URL=http://localhost:8081 node scripts/drawio-plugin-smoke.mjs
// The workflow .github/workflows/drawio-plugin.yml runs it on every change of compose.yaml, deploy/drawio/ or the bridge.
import { createServer } from 'node:http'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { chromium } from 'playwright'
import { build } from 'vite'

const frontend = join(dirname(fileURLToPath(import.meta.url)), '..')
const editorUrl = process.env.DRAWIO_URL ?? 'http://localhost:8081'
const editorOrigin = new URL(editorUrl).origin
const names = [
  { name: 'CRM-System', metatype: 'Application', entityId: 12 },
  { name: 'CRM Cloud', metatype: 'Application', entityId: 13 },
  { name: 'ERP', metatype: 'Application', entityId: 3 },
]
// one shape with an empty label, a second for a label that must keep its typed brackets, a third (a UserObject) that holds
// custom data and a mention already: its tooltip lists "owner" and not "oeaMentions"
const model =
  '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' +
  '<mxCell id="a" value="" style="html=1;whiteSpace=wrap" vertex="1" parent="1"><mxGeometry x="40" y="40" width="160" height="60" as="geometry"/></mxCell>' +
  '<mxCell id="b" value="" style="html=1;whiteSpace=wrap" vertex="1" parent="1"><mxGeometry x="40" y="160" width="160" height="60" as="geometry"/></mxCell>' +
  '<UserObject label="Order desk" owner="Kurt" oeaMentions="[[Order desk#entity:5]]" id="c"><mxCell style="html=1;whiteSpace=wrap" vertex="1" parent="1"><mxGeometry x="40" y="280" width="160" height="60" as="geometry"/></mxCell></UserObject>' +
  '</root></mxGraphModel>'

// the real bridge of the application, as one script for the harness page
const built = await build({
  configFile: false,
  logLevel: 'silent',
  root: frontend,
  build: {
    write: false,
    lib: { entry: join(frontend, 'src/features/documentation/state/drawio/bridge.ts'), formats: ['iife'], name: 'bridge', fileName: 'bridge' },
  },
})
const bridgeScript = (Array.isArray(built) ? built : [built]).flatMap((entry) => entry.output).find((output) => output.type === 'chunk').code

const harnessPage = `<!doctype html><meta charset="utf-8"><title>OEA harness</title><iframe id="editor" style="width:1650px;height:950px"></iframe>
<iframe id="attacker" style="width:10px;height:10px"></iframe>
<script src="/bridge.js"></script><script>
const api = window.bridge
const editorOrigin = ${JSON.stringify(editorOrigin)}
const frame = document.getElementById('editor')
// what the OEA side saw, for the test
window.seen = { init: 0, ready: 0, queries: [], saved: null, rejected: 0, answered: 0 }
window.delay = 0
window.loadXml = (xml) => frame.contentWindow.postMessage(JSON.stringify({ action: 'load', xml, autosave: 0 }), editorOrigin)
frame.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-downloads allow-popups')
// ?oeaOrigin=... makes the plugin target another origin than this page: a plugin that posts to "*" would still reach us
frame.src = api.embedUrl(editorOrigin, 'en', new URLSearchParams(location.search).get('oeaOrigin') || location.origin)
const NAMES = ${JSON.stringify(names)}
window.addEventListener('message', (event) => {
  if (event.origin !== editorOrigin || event.source !== frame.contentWindow) { window.seen.rejected++; return }
  const plugin = api.pluginEvent(event.data)
  if (plugin && plugin.kind === 'ready') { window.seen.ready++; return }
  if (plugin && plugin.kind === 'search') {
    window.seen.queries.push(plugin.q)
    const items = NAMES.filter((item) => item.name.toLowerCase().includes(plugin.q.toLowerCase()))
    setTimeout(() => { window.seen.answered++; frame.contentWindow.postMessage(JSON.stringify(api.searchResults(plugin.seq, items)), editorOrigin) }, window.delay)
    return
  }
  const received = api.editorEvent(event.data)
  if (!received) return
  if (received.event === 'init') {
    window.seen.init++
    frame.contentWindow.postMessage(JSON.stringify({ action: 'load', xml: ${JSON.stringify(model)}, autosave: 0 }), editorOrigin)
  } else if (received.event === 'save') {
    window.seen.saved = received.xml
  } else if (received.event === 'exit') {
    window.seen.exit = true
  }
})
</script>`

// a window of another origin: it posts to the OEA window and to the editor frame, and records what it receives
const attackerPage = `<!doctype html><meta charset="utf-8"><title>other origin</title><script>
window.received = []
window.addEventListener('message', (event) => window.received.push(event.data))
window.attack = (seq) => {
  parent.postMessage(JSON.stringify({ event: 'oea-entity-search', seq, q: 'CRM' }), '*')
  parent.frames[0].postMessage(JSON.stringify({ action: 'oea-entity-results', seq, items: [{ name: 'EVIL', metatype: 'x' }] }), '*')
}
</script>`

const servers = []
function serve(files) {
  return new Promise((resolve) => {
    const server = createServer((request, response) => {
      const file = files[new URL(request.url, 'http://x').pathname]
      if (!file) {
        response.statusCode = 404
        response.end()
        return
      }
      response.setHeader('Content-Type', file.type)
      response.end(file.body)
    }).listen(0, '127.0.0.1', () => resolve(server))
    servers.push(server)
  })
}

const failures = []
function check(ok, message) {
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${message}`)
  if (!ok) failures.push(message)
}

const harness = await serve({
  '/': { type: 'text/html', body: harnessPage },
  '/bridge.js': { type: 'text/javascript', body: bridgeScript },
})
const harnessOrigin = `http://127.0.0.1:${harness.address().port}`
// the other origin has a port of its own, and the host name differs from the harness page
const attackerServer = await serve({ '/attacker.html': { type: 'text/html', body: attackerPage } })
const attackerOrigin = `http://localhost:${attackerServer.address().port}`

const browser = await chromium.launch()
try {
  const context = await browser.newContext({ viewport: { width: 1700, height: 1000 } })
  const page = await context.newPage()
  page.on('console', (message) => process.env.SMOKE_DEBUG && console.log('console:', message.text()))
  page.on('pageerror', (error) => console.log('pageerror:', error.message))
  const foreign = []
  const responded = []
  const allowed = new Set([harnessOrigin, editorOrigin, attackerOrigin])
  page.on('request', (request) => {
    const url = new URL(request.url())
    if (['data:', 'blob:', 'about:'].includes(url.protocol)) return
    if (!allowed.has(url.origin)) foreign.push(request.url())
  })
  page.on('response', (response) => {
    const url = new URL(response.url())
    if (!allowed.has(url.origin) && !['data:', 'blob:', 'about:'].includes(url.protocol)) responded.push(response.url())
  })
  await page.goto(`${harnessOrigin}/`)
  // the other origin lives on its own port and host name

  await page.evaluate((origin) => {
    document.getElementById('attacker').src = `${origin}/attacker.html`
  }, attackerOrigin)
  const editor = page.frameLocator('#editor')
  const seen = () => page.evaluate(() => window.seen)
  // "Save & Exit" posts the XML of the diagram to the harness; the shape of an ID is read from it in the page
  const saveAndExit = async () => {
    await page.evaluate(() => {
      window.seen.saved = null
    })
    await editor.getByRole('button', { name: /save.*exit/i }).first().click()
    await page.waitForFunction(() => window.seen.saved !== null, undefined, { timeout: 10_000 })
    return (await seen()).saved
  }
  const shapeOf = (xml, id) =>
    page.evaluate(
      ([source, shape]) => {
        const element = new DOMParser().parseFromString(source, 'text/xml').querySelector(`[id="${shape}"]`)
        return element ? { tag: element.tagName, label: element.getAttribute('label') ?? element.getAttribute('value'), mentions: element.getAttribute('oeaMentions') } : null
      },
      [xml, id],
    )

  // 1. the plugin loads, and the editor says init
  await page.waitForFunction(() => window.seen.init === 1, undefined, { timeout: 90_000 })
  check((await seen()).ready === 1, 'the plugin announced itself before init (ready)')
  const meta = await editor.locator('meta[http-equiv="Content-Security-Policy"]').first().getAttribute('content')
  check(meta?.includes("connect-src 'self'") === true && meta.includes("default-src 'self'"), 'the CSP meta tag is present in the editor page')

  // 2. a label of a new shape: `[[CR` posts the query after the debounce, the list shows the stub names, Enter inserts the name
  const shapeA = editor.locator('.geDiagramContainer svg rect[x="40"][y="40"]')
  const shapeB = editor.locator('.geDiagramContainer svg rect[x="40"][y="160"]')
  const diagramText = async () => (await editor.locator('.geDiagramContainer svg').first().textContent()) ?? ''
  await page.waitForTimeout(1500)
  await shapeA.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.type('[[CR')
  const list = editor.locator('[role="listbox"]')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  const queries = (await seen()).queries
  check(queries.length >= 1 && queries.at(-1) === 'CR', `the query "CR" was posted (queries: ${JSON.stringify(queries)})`)
  const options = await list.locator('[role="option"]').allTextContents()
  check(options.length === 2, `the list shows the two stub names that match (${JSON.stringify(options)})`)
  check(options[0]?.includes('CRM-System') && options[0].includes('Application'), 'the first entry shows name and metatype')
  await page.keyboard.press('Enter')
  await list.waitFor({ state: 'detached', timeout: 5_000 })
  await page.keyboard.press('Escape') // not consumed: ends the label editing
  await page.waitForTimeout(500)
  check((await diagramText()).includes('CRM-System'), `the label reads "CRM-System" (got ${JSON.stringify(await diagramText())})`)

  // 2b. the choice stored the mention with the shape (design D2 of us-180-drawio-label-names): label and attribute, one undo step
  const chosen = await shapeOf(await saveAndExit(), 'a')
  check(chosen?.tag === 'UserObject' && chosen.label === 'CRM-System' && chosen.mentions === '[[CRM-System#entity:12]]', `Save & Exit returns the label and oeaMentions of the choice (${JSON.stringify(chosen)})`)
  await editor.locator('.geDiagramContainer').click({ position: { x: 700, y: 500 } })
  await page.keyboard.press('Control+Z')
  const undone = await shapeOf(await saveAndExit(), 'a')
  check(undone?.tag === 'mxCell' && !undone.label && undone.mentions === null, `one undo takes back label and attribute together (${JSON.stringify(undone)})`)
  await page.keyboard.press('Control+Shift+Z')
  const redone = await shapeOf(await saveAndExit(), 'a')
  check(redone?.label === 'CRM-System' && redone.mentions === '[[CRM-System#entity:12]]', `a redo brings both back (${JSON.stringify(redone)})`)

  // 2c. the same name chosen again leaves the label as it is: the mention is set when the editing stops, listed twice
  await shapeA.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.press('Control+A')
  await page.keyboard.type('[[CR')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  await page.keyboard.press('Enter')
  await page.keyboard.press('Escape')
  await page.waitForTimeout(500)
  const again = await shapeOf(await saveAndExit(), 'a')
  check(again?.label === 'CRM-System' && again.mentions === '[[CRM-System#entity:12]][[CRM-System#entity:12]]', `the same name chosen again is stored (${JSON.stringify(again)})`)

  // 3. Escape keeps the typed text and closes the list; the next Escape ends the editing
  await shapeB.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.type('[[CR')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  await page.keyboard.press('Escape')
  await list.waitFor({ state: 'detached', timeout: 5_000 })
  check(
    (await editor.locator('.mxCellEditor').first().textContent())?.includes('[[CR') === true,
    'Escape closes the list and keeps "[[CR" in the label',
  )
  await page.keyboard.press('Escape')

  // 4. `A[[x]]` is typed as it is: no list, nothing consumed
  const before = (await seen()).queries.length
  await shapeB.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.press('Control+A')
  await page.keyboard.type('A[[x]]')
  await page.waitForTimeout(600)
  check((await list.count()) === 0, 'no list for A[[x]]')
  check((await editor.locator('.mxCellEditor').first().textContent())?.trim() === 'A[[x]]', 'A[[x]] stays as typed')
  check((await seen()).queries.slice(before).every((query) => !query.includes(']')), 'no query holds a closing bracket')
  await page.keyboard.press('Control+Enter') // stops the editing with the typed text

  // 5. a window of another origin gets no answer from OEA and cannot fill the list of the editor
  await page.evaluate(() => {
    window.delay = 800
  })
  const answeredBefore = (await seen()).answered
  const queriesBefore = (await seen()).queries.length
  const attacker = page.frames().find((frame) => frame.url().endsWith('/attacker.html'))
  await attacker.evaluate(() => window.attack(1))
  await page.waitForTimeout(1200)
  check((await seen()).queries.length === queriesBefore && (await seen()).answered === answeredBefore, 'a search of a foreign window is not answered')
  check((await attacker.evaluate(() => window.received.length)) === 0, 'the foreign window received nothing')
  await shapeB.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.press('Control+A')
  await page.keyboard.type('[[ERP')
  await attacker.evaluate(() => {
    for (let seq = 1; seq <= 30; seq++) window.attack(seq)
  })
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  const shown = (await list.locator('[role="option"]').allTextContents()).join('|')
  check(shown.includes('ERP') && !shown.includes('EVIL'), `a results message of a foreign window is ignored by the plugin (${shown})`)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')

  // 6. Shift+Escape cancels the editing: label and mention stay as they were (the label of b is "[[ERP" after step 5)
  const labelBefore = (await shapeOf(await saveAndExit(), 'b'))?.label
  await shapeB.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.press('Control+A')
  await page.keyboard.type('[[ER')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  await page.keyboard.press('Enter')
  await page.keyboard.press('Shift+Escape')
  await page.waitForTimeout(500)
  const cancelled = await shapeOf(await saveAndExit(), 'b')
  check(cancelled?.label === labelBefore && cancelled.mentions === null, `Shift+Escape drops the choice (${JSON.stringify(cancelled)})`)

  // 7. two choices in one label, and "Save & Exit" while the label is still edited: both are in the XML
  await shapeB.dblclick({ force: true })
  await editor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await page.keyboard.press('Control+A')
  await page.keyboard.type('[[ER')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  await page.keyboard.press('Enter')
  await list.waitFor({ state: 'detached', timeout: 5_000 })
  await page.keyboard.type(' and [[CRM')
  await list.waitFor({ state: 'visible', timeout: 10_000 })
  await page.keyboard.press('Enter')
  await list.waitFor({ state: 'detached', timeout: 5_000 })
  const saved = await saveAndExit()
  const two = await shapeOf(saved, 'b')
  check(two?.label === 'ERP and CRM-System' && two.mentions === '[[ERP#entity:3]][[CRM-System#entity:12]]', `two choices and Save & Exit during the editing (${JSON.stringify(two)})`)

  // 8. a shape that holds custom data keeps its attribute when the XML is loaded and saved again; the tooltip lists "owner" only
  await page.evaluate((xml) => window.loadXml(xml), saved)
  await page.waitForTimeout(1500)
  const reopened = await shapeOf(await saveAndExit(), 'c')
  check(reopened?.tag === 'UserObject' && reopened.mentions === '[[Order desk#entity:5]]', `the saved XML opened again keeps the attribute (${JSON.stringify(reopened)})`)
  const keptA = await shapeOf((await seen()).saved, 'a')
  check(keptA?.mentions === '[[CRM-System#entity:12]][[CRM-System#entity:12]]', 'the mentions of a label survive loading and saving')
  await editor.locator('.geDiagramContainer svg rect[x="40"][y="280"]').hover({ force: true })
  const tooltip = editor.locator('.mxTooltip')
  await tooltip.first().waitFor({ state: 'visible', timeout: 10_000 })
  const tip = (await tooltip.first().textContent()) ?? ''
  check(tip.includes('owner') && !tip.includes('oeaMentions'), `the tooltip lists owner and not oeaMentions (${JSON.stringify(tip)})`)

  // 9. the editor sent no request to another host
  // a request that the policy blocked never left the browser; one that got an answer is a failure
  if (foreign.length > 0) console.log(`note: requests to other hosts, all blocked by the policy: ${JSON.stringify(foreign)}`)
  check(responded.length === 0, `no host other than the editor's own answered a request (${JSON.stringify(responded)})`)

  // 10. the plugin posts to the origin it was given, never to "*": with another origin the page hears nothing from it
  const other = await context.newPage()
  await other.goto(`${harnessOrigin}/?oeaOrigin=${encodeURIComponent('http://localhost:1')}`)
  await other.waitForFunction(() => window.seen.init === 1, undefined, { timeout: 90_000 })
  const otherEditor = other.frameLocator('#editor')
  await other.waitForTimeout(1500)
  await otherEditor.locator('.geDiagramContainer svg rect[x="40"][y="40"]').dblclick({ force: true })
  await otherEditor.locator('.mxCellEditor').first().waitFor({ state: 'visible' })
  await other.keyboard.type('[[CR')
  await other.waitForTimeout(800)
  const heard = await other.evaluate(() => window.seen)
  check(heard.ready === 0 && heard.queries.length === 0, `a plugin given another origin is not heard (ready ${heard.ready}, queries ${heard.queries.length})`)
} finally {
  await browser.close()
  servers.forEach((server) => server.close())
}

if (failures.length > 0) {
  console.error(`\n${failures.length} check(s) failed`)
  process.exit(1)
}
console.log('\nthe plugin and the search work against the pinned image')
