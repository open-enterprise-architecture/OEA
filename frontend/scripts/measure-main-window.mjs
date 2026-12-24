#!/usr/bin/env node
// Measures the response times of REQ-225 in the main window (change us-173-work-area-tabs, design D9):
//   select an entity in a catalog until its 50 properties show        p95 <= 500 ms, while 50 sessions read entity details
//   switch to an open tab (10 open, catalog page of 50 rows)          p95 <= 200 ms
//   a frame while an edge moves beside a diagram of 150 shapes        p95 <=  33 ms (edge of the explorer, border of two sides)
// The time runs from the input event (its `timeStamp`) to the frame after the one that holds the result.
//
// Needs a fresh local instance that serves the built frontend, filled by scripts/perf_seed.py, which prints the seed file:
//   python3 scripts/perf_seed.py --url http://localhost:8080 --setup-token-file FILE > seed.json
//   node frontend/scripts/measure-main-window.mjs seed.json
// OEA_RUNS (100) sets the runs per value, OEA_SESSIONS (50) the reading sessions. Exits with 1 above a target.
import { readFileSync } from 'node:fs'
import { cpus } from 'node:os'
import { chromium } from 'playwright'

if (!process.argv[2]) {
  console.error('Usage: node scripts/measure-main-window.mjs seed.json')
  process.exit(2)
}
const seed = JSON.parse(readFileSync(process.argv[2], 'utf8'))
const runs = Number(process.env.OEA_RUNS ?? 100)
// one person per session, because the rate limit counts per person
const readers = seed.readers.slice(0, Number(process.env.OEA_SESSIONS ?? 50))
const sessions = readers.length
const api = `${seed.url}/api/v1`

const percentile = (values, p) => [...values].sort((a, b) => a - b)[Math.max(0, Math.ceil((p / 100) * values.length) - 1)]
const results = []
function report(name, values, target) {
  const p95 = percentile(values, 95)
  results.push(p95 <= target)
  console.log(`${name}: n=${values.length} p50=${percentile(values, 50).toFixed(1)} p95=${p95.toFixed(1)} max=${Math.max(...values).toFixed(1)} ms, target p95 <= ${target} ms: ${p95 <= target ? 'reached' : 'NOT REACHED'}`)
}

// ---- the load: every session reads the details of a random entity once a second ----
async function logIn(loginName) {
  const response = await fetch(`${api}/auth/local/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ loginName, password: seed.password }),
  })
  if (response.status !== 201) throw new Error(`login: HTTP ${response.status}`)
  return response.headers.getSetCookie().map((cookie) => cookie.split(';')[0]).join('; ')
}
let loading = true
let reads = 0
let failedReads = 0
async function read(cookie) {
  await new Promise((resolve) => setTimeout(resolve, Math.random() * 1000))
  while (loading) {
    const id = seed.entityIds[Math.floor(Math.random() * seed.entityIds.length)]
    const response = await fetch(`${api}/entities/${id}/details`, { headers: { Cookie: cookie } })
    await response.arrayBuffer()
    reads += 1
    if (!response.ok) failedReads += 1
    await new Promise((resolve) => setTimeout(resolve, 1000))
  }
}

const browser = await chromium.launch()
const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, locale: 'en-US' })
const login = await context.request.post(`${api}/auth/local/login`, { data: { loginName: seed.loginName, password: seed.password }, headers: { Origin: seed.url } })
if (login.status() !== 201) throw new Error(`login in the browser: HTTP ${login.status()}`)
const page = await context.newPage()
await page.addInitScript(() => {
  /** Resolves with the time from the next `click` to the frame after the first one in which `done` holds. */
  window.__measure = (done) =>
    new Promise((resolve, reject) => {
      document.addEventListener(
        'click',
        (event) => {
          const start = event.timeStamp
          const check = () => {
            if (performance.now() - start > 10_000) return reject(new Error('no result within 10 s'))
            if (!done()) return requestAnimationFrame(check)
            requestAnimationFrame(() => resolve(performance.now() - start))
          }
          requestAnimationFrame(check)
        },
        { capture: true, once: true },
      )
    })
})
const shown = '[data-tab-page][data-in-view="true"]'

// ---- ten tabs ----
await page.goto(`${seed.url}/diagrams/${seed.diagramId}`)
await page.locator('.vue-flow__node').nth(149).waitFor({ state: 'attached' })
const paths = ['/', '/catalogs', '/diagrams', '/dashboards', '/solutions', '/plateaus', '/lineage', '/entities/deleted', `/catalogs/${seed.catalogId}`]
// each address opens a tab of its own; the tabs are kept over the reload
const tab = page.locator('[data-tab-bar] [role="tab"]')
for (const [at, path] of paths.entries()) {
  await page.goto(seed.url + path)
  // the tab opens when the session is known; the next address must not come before that
  await tab.nth(at + 1).waitFor()
}
if ((await tab.count()) !== 10) throw new Error(`${await tab.count()} tabs instead of 10`)
await page.getByTestId('catalog-table').locator('tbody tr').nth(49).waitFor()
const catalogTab = page.locator('[data-tab-bar] [role="tab"][aria-selected="true"]')
const catalogTabId = await catalogTab.getAttribute('data-tab-id')
// every page is shown once, so that a switch goes to a tab that is open and mounted
for (let at = 0; at < 10; at += 1) {
  await tab.nth(at).click()
  await page.waitForTimeout(1000)
}
const catalog = page.locator(`[data-tab-id="${catalogTabId}"]`)

// ---- 1 select ----
const cookies = []
for (const reader of readers) cookies.push(await logIn(reader))
const load = cookies.map(read)
await catalog.click()
const names = page.locator(`${shown} [data-testid="catalog-table"] tbody tr`).getByText(/^Application \d{5}$/)
const selecting = []
for (let run = 0; run < runs; run += 1) {
  const name = names.nth((run * 7) % 50)
  await name.scrollIntoViewIfNeeded()
  const text = (await name.textContent()).trim()
  const last = `value ${Number(text.slice(-5))}-50`
  const time = page.evaluate(
    ([expected, value]) =>
      window.__measure(() => document.querySelector('[data-testid="properties-name"]')?.textContent.includes(expected) && document.querySelector('[data-testid="properties-value-Measure 50"]')?.textContent.includes(value)),
    [text, last],
  )
  await name.click()
  selecting.push(await time)
  await page.waitForTimeout(100)
}
report(`select an entity (${sessions} sessions)`, selecting, 500)

// ---- 2 switch, to the catalog and to the diagram, from another tab ----
const switching = { catalog: [], diagram: [] }
for (let run = 0; run < runs; run += 1) {
  for (const [kind, target, content] of [
    ['catalog', catalog, '[data-testid="catalog-table"] tbody tr:nth-child(50)'],
    ['diagram', tab.first(), '.vue-flow__node:nth-child(150)'],
  ]) {
    await tab.nth(1 + (run % 8)).click()
    await page.waitForTimeout(50)
    const id = await target.getAttribute('data-tab-id')
    const time = page.evaluate(
      ([tabId, inside]) => window.__measure(() => document.querySelector(`#tabpanel-${tabId}[data-in-view="true"]`)?.querySelector(inside) != null),
      [id, content],
    )
    await target.click()
    switching[kind].push(await time)
    await page.waitForTimeout(50)
  }
}
report(`switch to the catalog tab (${sessions} sessions)`, switching.catalog, 200)
report(`switch to the diagram tab (${sessions} sessions)`, switching.diagram, 200)
loading = false
await Promise.all(load)
console.log(`load: ${reads} reads of entity details, ${failedReads} failed`)
if (failedReads > 0) throw new Error('the load was not complete')

// ---- 3 frames while an edge moves beside the diagram ----
async function frames(edge) {
  const box = await edge.boundingBox()
  const y = box.y + 300
  const x = box.x + box.width / 2
  await page.mouse.move(x, y)
  await page.mouse.down()
  await page.evaluate(() => {
    window.__frames = []
    window.__stop = false
    let last
    const tick = (now) => {
      if (last !== undefined) window.__frames.push(now - last)
      last = now
      if (!window.__stop) requestAnimationFrame(tick)
    }
    requestAnimationFrame(tick)
  })
  const widths = new Set()
  for (let step = 1; step <= runs * 2; step += 1) {
    await page.mouse.move(x + 60 + 60 * Math.sin(step / 8), y)
    if (step % 5 === 0) widths.add((await edge.boundingBox()).x)
  }
  const values = await page.evaluate(() => {
    window.__stop = true
    return window.__frames
  })
  await page.mouse.up()
  if (widths.size < 3) throw new Error('the edge did not move')
  return values
}
await tab.first().click()
await page.locator(`${shown} .vue-flow__node`).nth(149).waitFor({ state: 'attached' })
report('frame, edge of the explorer', await frames(page.getByTestId('resizer-explorer')), 33)
// the catalog beside the diagram
await catalog.click({ button: 'right' })
await page.getByRole('menuitem', { name: 'Move to the side' }).click()
await page.getByTestId('resizer-sides').waitFor()
report('frame, border of two sides', await frames(page.getByTestId('resizer-sides')), 33)

console.log(`machine: ${cpus()[0].model}, ${cpus().length} threads, ${process.platform}, headless Chromium ${browser.version()}, ${new Date().toISOString().slice(0, 10)}`)
await browser.close()
process.exit(results.every(Boolean) ? 0 : 1)
