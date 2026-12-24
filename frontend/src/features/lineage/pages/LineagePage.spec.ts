import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { LINEAGE_LIMITS, type LineageEdge, type LineageNode } from '../api/lineage'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import {
  DWH,
  entityViewApi,
  lineageChain,
  ME_DETAILS_ARCHITECT,
  ME_DETAILS_READER,
  SAP,
  TYPE_DATA_OBJECT,
  TYPE_FLOW,
  TYPE_SYSTEM,
  type EntityViewApiOptions,
} from '../../../test/entityDetails'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import LineagePage from './LineagePage.vue'

const mounted: VueWrapper[] = []

async function page(query = '?start=500', options: EntityViewApiOptions = {}) {
  const recorded: RecordedRequest[] = options.recorded ?? []
  const fetchFn = entityViewApi({ ...options, recorded, search: options.search ?? [{ id: 500, name: 'Customer Master', metatype: TYPE_DATA_OBJECT }, { id: SAP, name: 'SAP ERP', metatype: TYPE_SYSTEM }] })
  const router = testRouter()
  await router.push(`/lineage${query}`)
  const wrapper = mount(LineagePage, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router, recorded }
}

const queries = (recorded: RecordedRequest[]) =>
  recorded.filter((request) => request.path === '/api/v1/views/lineage/query').map((request) => JSON.parse(String(request.init?.body)) as Record<string, unknown>)

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)

async function type(testid: string, value: string) {
  const input = byId(testid) as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  session.me = ME_DETAILS_READER as never
  detailsState.stack = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the lineage page', () => {
  it('queries the start of the URL with the direction and the default depth and draws the chain', async () => {
    const { recorded } = await page('?start=500&direction=downstream')
    expect(queries(recorded)).toEqual([{ startEntityId: 500, direction: 'downstream', maxDepth: LINEAGE_LIMITS.depthDefault }])
    expect(byId(`lineage-node-${SAP}`)!.textContent).toContain('SAP ERP')
    expect(byId(`lineage-node-${SAP}`)!.textContent).toContain('Origin')
    expect(byId('lineage-node-105')!.textContent).toContain('Sink')
    expect(document.querySelectorAll('[data-testid^="lineage-edge-"]')).toHaveLength(2)
    expect(byId('lineage-edge-301')!.textContent).toContain('Customer Master')
    // flows run from left to right
    expect(byId(`lineage-node-${SAP}`)!.getAttribute('data-shape')).toBe('system')
  })

  it('selects a node with Enter and with Space, reaching the nodes in reading order', async () => {
    await page('?start=500&direction=downstream')
    const nodes = [...document.querySelectorAll<HTMLElement>('[data-testid^="lineage-node-"]')]
    expect(nodes.map((node) => node.getAttribute('data-testid'))).toEqual([`lineage-node-${SAP}`, `lineage-node-${DWH}`, 'lineage-node-105'])
    expect(nodes.every((node) => node.getAttribute('tabindex') === '0')).toBe(true)
    nodes[1]!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
    await flushPromises()
    expect(byId(`lineage-node-${DWH}`)!.getAttribute('aria-pressed')).toBe('true')
    byId('lineage-node-105')!.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }))
    await flushPromises()
    expect(byId('lineage-node-105')!.getAttribute('aria-pressed')).toBe('true')
    expect(byId(`lineage-node-${DWH}`)!.getAttribute('aria-pressed')).toBe('false')
  })

  it('selects the entity of a node with a click and opens its history with a double click, back to the lineage', async () => {
    clearSelection()
    const { router } = await page('?start=500&direction=downstream')
    byId(`lineage-node-${DWH}`)!.click()
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: DWH })
    expect(router.currentRoute.value.path).toBe('/lineage')
    byId(`lineage-node-${DWH}`)!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/entities/${DWH}/history`)
    expect(router.currentRoute.value.query.from).toContain('/lineage')
  })

  it('asks for a start while the URL names none, and finds one by name', async () => {
    const { recorded, router } = await page('')
    expect(byId('lineage-pick')).not.toBeNull()
    expect(queries(recorded)).toEqual([])
    await type('lineage-start-search', 'cust')
    expect([...document.querySelectorAll('[data-testid="lineage-start-option"]')].map((option) => option.textContent?.trim())).toEqual(['Customer Master (Data Object)'])
    ;(byId('lineage-start-option') as HTMLElement).click()
    await flushPromises()
    await flushPromises()
    expect(queries(recorded)).toEqual([{ startEntityId: 500, direction: 'both', maxDepth: 50 }])
    expect(router.currentRoute.value.query).toMatchObject({ start: '500', direction: 'both', depth: '50' })
  })

  it('keeps the choice in the URL', async () => {
    const { router } = await page('?start=500')
    ;(byId('lineage-direction-upstream') as HTMLInputElement).click()
    await flushPromises()
    expect(router.currentRoute.value.query.direction).toBe('upstream')
  })

  it.each([
    ['1', 1],
    ['100', 100],
  ])('queries the depth %s', async (value, depth) => {
    const { recorded } = await page()
    await type('lineage-depth', value)
    expect(queries(recorded).at(-1)).toMatchObject({ maxDepth: depth })
    expect(byId('lineage-depth')!.closest('[data-testid]') && document.body.textContent).not.toContain('The depth is a whole number')
  })

  it.each(['0', '101', '-1', 'abc'])('refuses the depth %s with a message and does not query it', async (value) => {
    const { recorded } = await page()
    const before = queries(recorded).length
    await type('lineage-depth', value)
    expect(document.body.textContent).toContain('The depth is a whole number from 1 to 100.')
    expect(queries(recorded)).toHaveLength(before)
  })

  it('filters by at most 50 types and refuses the 51st', async () => {
    const { recorded } = await page('?start=500', { extraMetatypes: 60 })
    const boxes = [...document.querySelectorAll<HTMLInputElement>('[data-testid^="lineage-filter-c1000000-0000-4000-8000-0000000"]')]
    expect(boxes.length).toBeGreaterThanOrEqual(51)
    boxes.slice(0, 50).forEach((box) => box.click())
    await flushPromises()
    await flushPromises()
    expect(byId('lineage-filter-refused')).toBeNull()
    expect((queries(recorded).at(-1)!.metatypeIds as string[]).length).toBe(50)
    boxes[50]!.click()
    await flushPromises()
    expect(byId('lineage-filter-refused')!.textContent).toBe('At most 50 types can be chosen.')
    expect((queries(recorded).at(-1)!.metatypeIds as string[]).length).toBe(50)
  }, 30_000)

  it('takes at most 255 characters in the search', async () => {
    const { recorded } = await page('')
    const input = byId('lineage-start-search') as HTMLInputElement
    expect(input.getAttribute('maxlength')).toBe('255')
    const searched = () => recorded.filter((request) => request.path.startsWith('/api/v1/views/entities')).map((request) => new URL(request.path, 'http://localhost').searchParams.get('q')!.length)
    await type('lineage-start-search', 'a'.repeat(255))
    expect(searched()).toEqual([255])
    // a 256th character is not taken: the search keeps the 255
    await type('lineage-start-search', 'a'.repeat(256))
    await type('lineage-start-search', 'b'.repeat(256))
    expect(Math.max(...searched())).toBe(255)
  })

  it('says that the lineage model is incomplete, with a link for an administrator', async () => {
    await page('?start=500', { lineageRejection: { status: 422, invalidFields: ['lineageModel'], errors: [{ field: 'lineageModel', code: 'LINEAGE_MODEL_INCOMPLETE', message: 'The lineage model is incomplete' }] } })
    expect(byId('lineage-incomplete')!.textContent).toContain('The lineage model is incomplete')
    expect(byId('lineage-graph')).toBeNull()
    expect(byId('lineage-configure')).toBeNull()
    session.me = ME_DETAILS_ARCHITECT as never
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    await page('?start=500', { lineageRejection: { status: 422, invalidFields: ['lineageModel'], errors: [{ field: 'lineageModel', code: 'LINEAGE_MODEL_INCOMPLETE', message: 'x' }] } })
    expect(byId('lineage-configure')).not.toBeNull()
  })

  it('says that the start is gone and that no lineage exists', async () => {
    await page('?start=500', { lineageRejection: { status: 404 } })
    expect(byId('lineage-gone')).not.toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    await page('?start=500', { lineage: lineageChain({ nodes: [], edges: [], paths: [] }) })
    expect(byId('lineage-empty')!.textContent).toBe('No lineage for this entity')
  })

  it('notes a cycle in text, marks its edges and notes a truncated result', async () => {
    const chain = lineageChain()
    const back: LineageEdge = { ...chain.edges[0]!, id: 303, sourceId: DWH, targetId: SAP }
    await page('?start=500', { lineage: { ...chain, cycleDetected: true, truncated: true, edges: [...chain.edges, back] } })
    expect(byId('lineage-cycle')!.textContent).toContain('Cycle detected')
    expect(byId('lineage-truncated')).not.toBeNull()
    expect(document.querySelectorAll('[data-cycle="true"]').length).toBeGreaterThanOrEqual(2)
    expect(byId('lineage-edge-301')!.textContent).toContain('Cycle')
  })

  it.each([
    [500, 0],
    [501, 1],
  ])('draws 500 nodes and lists the rest: %i nodes give %i in the table', async (count, listed) => {
    const nodes: LineageNode[] = Array.from({ length: count }, (_, index) => ({ id: 1000 + index, name: `Node ${String(index).padStart(4, '0')}`, metatypeId: TYPE_SYSTEM.id, roles: ['intermediate'], depth: 1, impact: false }))
    await page('?start=500', { lineage: lineageChain({ nodes, edges: [], paths: [] }) })
    expect(document.querySelectorAll('[data-testid^="lineage-node-"]')).toHaveLength(Math.min(count, 500))
    expect(document.querySelectorAll('[data-testid="lineage-rest-row"]')).toHaveLength(listed)
    expect(byId('lineage-capped') !== null).toBe(listed > 0)
  }, 60_000)

  it('offers "Show details" and "Show lineage from here" on a node and starts there', async () => {
    const { recorded, router } = await page('?start=500&direction=downstream')
    const name = byId(`lineage-node-${DWH}`)!.querySelector<HTMLElement>('[data-testid="entity-name"]')!
    name.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 5, clientY: 5 }))
    await flushPromises()
    const entries = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].map((element) => element.textContent?.trim())
    expect(entries).toEqual(['Show details', 'Show lineage from here'])
    const from = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((element) => element.textContent?.trim() === 'Show lineage from here')!
    from.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
    from.click()
    await flushPromises()
    await flushPromises()
    expect(queries(recorded).at(-1)).toMatchObject({ startEntityId: DWH })
    expect(router.currentRoute.value.query.start).toBe(String(DWH))
  })

  it('labels a restricted transformation type "Restricted"', async () => {
    const chain = lineageChain()
    const output: LineageEdge = { id: 310, kind: 'data-output', metatypeId: TYPE_FLOW.id, sourceId: SAP, targetId: 500, carriedBy: [], carriedByTruncated: false, transformationRestricted: true }
    await page('?start=500', { lineage: { ...chain, edges: [...chain.edges, output] } })
    expect(byId('lineage-edge-310')!.textContent).toContain('Restricted')
    expect(byId('lineage-edge-310')!.getAttribute('data-dashed')).toBe('true')
  })
})
