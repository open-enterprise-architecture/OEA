import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { DWH, lineageChain, ME_DETAILS_ARCHITECT, SAP, TYPE_SYSTEM } from '../../../test/entityDetails'
import { portalHistoryLineageApi } from '../../../test/portal'
import { testRouter } from '../../../test/router'
import { detailsState } from '../../../shared/state/entityDetails'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import PortalEntityPage from './PortalEntityPage.vue'

// spec portal/portal-entity-lineage-history "Tab Lineage of the portal view": the lineage graph from the entity with the direction and the
// depth in the URL, nodes that link to the portal view, only portal operations
enableAutoUnmount(afterEach)

const mounted: VueWrapper[] = []

async function mountPage(fetchFn: typeof fetch, query = '?tab=lineage', id: string | number = SAP) {
  const router = testRouter()
  await router.push(`/portal/entities/${id}${query}`)
  const wrapper = mount(PortalEntityPage, { props: { id: String(id), fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

async function selectTab(label: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((element) => element.textContent?.trim() === label)
  expect(trigger, label).toBeDefined()
  trigger!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  trigger!.click()
  trigger!.focus()
  await flushPromises()
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const START = { start: { id: SAP, name: 'SAP ERP', metatypeId: TYPE_SYSTEM.id } }

async function type(testid: string, value: string) {
  const input = byId(testid) as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalEntityPage, tab "Lineage"', () => {
  it('queries the entity with the default direction and depth and draws the graph', async () => {
    const api = portalHistoryLineageApi({ lineage: lineageChain(START) })
    await mountPage(api)
    expect(api.lineageQueries.map((query) => Object.fromEntries(query))).toEqual([{ direction: 'both', maxDepth: '50' }])
    expect(byId(`lineage-node-${DWH}`)!.textContent).toContain('DWH')
    expect(document.querySelectorAll('[data-testid^="lineage-edge-"]')).toHaveLength(2)
    expect(byId('lineage-fit')).not.toBeNull()
    // no type filter, no data object and no start search
    expect(byId('lineage-filter')).toBeNull()
    expect(byId('lineage-object-search')).toBeNull()
    expect(byId('lineage-start-search')).toBeNull()
  })

  it('draws a node box as no control, with its name as the control, and offers no menu', async () => {
    clearSelection()
    const { router } = await mountPage(portalHistoryLineageApi({ lineage: lineageChain(START) }))
    const node = byId(`lineage-node-${DWH}`)!
    expect(node.getAttribute('role')).toBeNull()
    expect(node.getAttribute('tabindex')).toBeNull()
    expect(node.getAttribute('aria-pressed')).toBeNull()
    // the name is the only control in the box, so that none is nested in another
    expect(node.querySelectorAll('button, [role="button"], a')).toHaveLength(1)
    const name = node.querySelector<HTMLElement>('[data-testid="entity-name"]')!
    expect(name.getAttribute('role')).toBe('button')
    expect(node.querySelector('a')).toBeNull()
    name.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 2, clientY: 2 }))
    await flushPromises()
    expect(document.body.textContent).not.toContain('Show details')
    expect(document.body.textContent).not.toContain('Show lineage from here')
    // a click selects and keeps the page, a double click opens the portal view
    name.click()
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: DWH })
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${SAP}`)
    name.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, cancelable: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${DWH}`)
  })

  it('opens the portal view of a node with Enter on the focused name', async () => {
    const { router } = await mountPage(portalHistoryLineageApi({ lineage: lineageChain(START) }))
    const name = byId(`lineage-node-${DWH}`)!.querySelector<HTMLElement>('[data-testid="entity-name"]')!
    name.focus()
    expect(document.activeElement).toBe(name)
    name.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${DWH}`)
  })

  it('selects with a click and opens with a double click on the label of an edge, the connection', async () => {
    const { router } = await mountPage(portalHistoryLineageApi({ lineage: lineageChain(START) }))
    const label = byId('lineage-edge-301')!.querySelector<HTMLElement>('[data-testid="entity-name"]')!
    label.click()
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 301, connection: true })
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${SAP}`)
    label.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, cancelable: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/portal/entities/301')
  })

  it('keeps the direction and the depth in the URL and restores them from it', async () => {
    const api = portalHistoryLineageApi({ lineage: lineageChain(START) })
    const { router } = await mountPage(api, '?tab=lineage&direction=upstream&depth=3')
    expect(api.lineageQueries.map((query) => Object.fromEntries(query))).toEqual([{ direction: 'upstream', maxDepth: '3' }])
    expect((byId('lineage-direction-upstream') as HTMLInputElement).checked).toBe(true)
    expect((byId('lineage-depth') as HTMLInputElement).value).toBe('3')
    await byId('lineage-direction-downstream')!.click()
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ tab: 'lineage', direction: 'downstream', depth: '3' })
    expect(api.lineageQueries.at(-1)!.get('direction')).toBe('downstream')
    await type('lineage-depth', '7')
    expect(router.currentRoute.value.query.depth).toBe('7')
    expect(api.lineageQueries.at(-1)!.get('maxDepth')).toBe('7')
    // the defaults leave the URL
    await byId('lineage-direction-both')!.click()
    await type('lineage-depth', '50')
    expect(router.currentRoute.value.query).toEqual({ tab: 'lineage' })
  })

  it.each([['direction=sideways'], ['depth=0'], ['depth=101'], ['depth=x'], ['depth=-1'], ['depth=1.5']])('ignores the invalid value %s in the URL', async (parameter) => {
    const api = portalHistoryLineageApi({ lineage: lineageChain(START) })
    await mountPage(api, `?tab=lineage&${parameter}`)
    expect(api.lineageQueries.map((query) => Object.fromEntries(query))).toEqual([{ direction: 'both', maxDepth: '50' }])
  })

  it.each([
    ['1', true],
    ['100', true],
    ['0', false],
    ['101', false],
  ])('sends the depth %s only when it is in range (%s)', async (depth, sent) => {
    const api = portalHistoryLineageApi({ lineage: lineageChain(START) })
    await mountPage(api)
    const before = api.lineageQueries.length
    await type('lineage-depth', depth)
    if (sent) {
      expect(api.lineageQueries.length).toBe(before + 1)
      expect(api.lineageQueries.at(-1)!.get('maxDepth')).toBe(depth)
      expect(document.body.textContent).not.toContain('The depth is a whole number')
    } else {
      expect(api.lineageQueries.length).toBe(before)
      expect(document.body.textContent).toContain('The depth is a whole number from 1 to 100.')
    }
  })

  it('removes the parameters of the tab when another tab is selected', async () => {
    const { router } = await mountPage(portalHistoryLineageApi({ lineage: lineageChain(START) }), '?tab=lineage&direction=upstream&depth=3&from=2026-11-02')
    await selectTab('Overview')
    expect(router.currentRoute.value.query).toEqual({})
    await selectTab('Lineage')
    expect(router.currentRoute.value.query).toEqual({ tab: 'lineage' })
  })

  it('says that there is no lineage for an empty result', async () => {
    await mountPage(portalHistoryLineageApi({ lineage: lineageChain({ ...START, nodes: [], edges: [], paths: [] }) }))
    expect(byId('lineage-empty')!.textContent).toContain('No lineage for this entity')
  })

  it('says that the lineage is not configured for 422 LINEAGE_MODEL_INCOMPLETE, without a link to the lineage model', async () => {
    await mountPage(
      portalHistoryLineageApi({
        me: ME_DETAILS_ARCHITECT,
        lineageRejection: { status: 422, invalidFields: ['lineageModel'], errors: [{ field: 'lineageModel', code: 'LINEAGE_MODEL_INCOMPLETE', message: 'x' }] },
      }),
    )
    expect(byId('lineage-incomplete')!.textContent).toContain('The data lineage is not configured')
    expect(byId('lineage-incomplete')!.textContent).not.toContain('metamodel administrator')
    expect(byId('lineage-configure')).toBeNull()
  })

  it('shows the failure and the loss of the entity', async () => {
    await mountPage(portalHistoryLineageApi({ lineageRejection: { status: 500 } }))
    expect(byId('lineage-failed')).not.toBeNull()
    document.body.innerHTML = ''
    await mountPage(portalHistoryLineageApi({ lineageRejection: { status: 404 } }))
    expect(byId('lineage-gone')).not.toBeNull()
  })

  it('calls no operation outside /portal, /me and /i18n', async () => {
    const recorded: string[] = []
    const api = portalHistoryLineageApi({ lineage: lineageChain(START), recorded })
    await mountPage(api)
    await byId('lineage-direction-upstream')!.click()
    await flushPromises()
    expect(recorded.filter((path) => path.includes('/lineage')).length).toBeGreaterThan(1)
    expect(recorded.filter((path) => !/^\/api\/v1\/(portal\/|me$|i18n)/.test(path))).toEqual([])
  })
})
