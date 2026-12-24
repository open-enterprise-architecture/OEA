import ui from '@nuxt/ui/vue-plugin'
import { VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { DiagramEdge, DiagramShape } from '../api/diagramView'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import {
  diagramApi,
  diagramView,
  edge,
  ME_DIAGRAM_ARCHITECT,
  ME_DIAGRAM_READER,
  ME_DIAGRAM_WRITER,
  METATYPE_CARRIES,
  METATYPE_COMPONENT,
  METATYPE_SECURITY,
  shape,
  type DiagramApiOptions,
  type NEntry, saveCanvas } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { editingSession } from '../../../test/collaboration'
import DiagramCanvas from './DiagramCanvas.vue'
import { inBody } from '../../../test/body'

const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const FLOW = 21

const SHAPES: DiagramShape[] = [
  shape({ id: ERP, x: 100, y: 50 }),
  shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50 }),
]

const carries = (id: number, target: number, targetName: string): NEntry => ({ id, edgeConnectionId: FLOW, metatypeId: METATYPE_CARRIES, metatypeName: 'Carries Data', targetId: target, targetName, targetMetatypeName: 'Data Object' })
const N_ENTRIES: NEntry[] = [
  carries(103, 42, 'Customer Master'),
  carries(104, 43, 'Invoice'),
  { id: 105, edgeConnectionId: FLOW, metatypeId: METATYPE_SECURITY, metatypeName: 'Security Control', targetId: 44, targetName: 'Firewall', targetMetatypeName: 'Control' },
]
const ORDER_ITEM = { id: 77, name: 'Order Item', metatype: { id: 'c1000000-0000-4000-8000-0000000000a2', name: 'Data Object', abbreviation: 'DO' }, childCount: 0, parentEntityId: null }

const mounted: VueWrapper[] = []

async function mountCanvas(options: Partial<DiagramApiOptions> = {}, role: 'reader' | 'writer' | 'architect' = 'writer', edges: DiagramEdge[] = [edge()]) {
  const me = role === 'reader' ? ME_DIAGRAM_READER : role === 'architect' ? ME_DIAGRAM_ARCHITECT : ME_DIAGRAM_WRITER
  const router = testRouter()
  await router.push('/')
  const fetchFn = diagramApi({ relaxed: true, me, shapes: SHAPES, edges, nEntries: N_ENTRIES, nTargets: [ORDER_ITEM], ...options })
  const view = diagramView(SHAPES, {}, fetchFn.state.edges.length > 0 ? (await (await fetchFn(`/api/v1/views/diagrams/${diagramView(SHAPES).diagram.id}`)).json()).edges : edges)
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: role !== 'reader', canDelete: role === 'architect', fetchFn, presence: editingSession() },
    global: { plugins: [ui, router] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, fetchFn, router }
}

const indicator = (wrapper: VueWrapper) => wrapper.find(`[data-testid="edge-indicator-${EDGE}"]`)
const byId = (testid: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const all = (testid: string) => [...document.body.querySelectorAll<HTMLElement>(`[data-testid="${testid}"]`)]

async function contextMenu(wrapper: VueWrapper, id: string) {
  wrapper.findComponent(VueFlow).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id } })
  await flushPromises()
}

async function openPanel(wrapper: VueWrapper) {
  await indicator(wrapper).trigger('dblclick')
  await flushPromises()
}

async function save(wrapper: VueWrapper) {
  await saveCanvas(wrapper)
  await flushPromises()
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
})

// spec diagram/n-connections, SCR-021 (us-066-lineage-view): the indicator, the panel, "Add" and "×"
describe('the indicator of n-connections', () => {
  it('shows one focusable indicator with the count on an edge with n-connections, and none without', async () => {
    const { wrapper } = await mountCanvas()
    expect(indicator(wrapper).exists()).toBe(true)
    expect(indicator(wrapper).get('[data-testid="edge-indicator-count"]').text()).toBe('3')
    expect(indicator(wrapper).attributes('tabindex')).toBe('0')
    expect(indicator(wrapper).attributes('role')).toBe('button')
    expect(indicator(wrapper).attributes('aria-label')).toBe('3 further connections')
    const plain = await mountCanvas({ nEntries: [] })
    expect(plain.wrapper.find(`[data-testid="edge-indicator-${EDGE}"]`).exists()).toBe(false)
  })

  it('opens the panel with a double click, with Enter and with Space, and adds no bend point', async () => {
    const { wrapper } = await mountCanvas()
    await openPanel(wrapper)
    expect(byId('n-panel')).not.toBeNull()
    expect(wrapper.findAll(`[data-testid^="edge-bend-${EDGE}"]`)).toHaveLength(0)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'Escape' })
    byId('n-panel-close')!.click()
    await flushPromises()
    expect(byId('n-panel')).toBeNull()
    for (const key of ['Enter', ' ']) {
      await indicator(wrapper).trigger('keydown', { key })
      await flushPromises()
      expect(byId('n-panel')).not.toBeNull()
      byId('n-panel-close')!.click()
      await flushPromises()
    }
    // the panel changed nothing: no unsaved changes, no bend point
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
  })

  it('keeps the size of the indicator on the screen: it is scaled against the zoom', async () => {
    const { wrapper } = await mountCanvas()
    expect(indicator(wrapper).attributes('transform')).toMatch(/scale\(1\)$/)
  })
})

describe('the panel of n-connections', () => {
  it('shows the header, the chips with their counts and all entries', async () => {
    const { wrapper } = await mountCanvas()
    await openPanel(wrapper)
    expect(byId('n-panel-title')!.textContent).toContain('SAP ERP → Salesforce')
    const chips = all('n-chip-' + METATYPE_CARRIES).concat(all('n-chip-' + METATYPE_SECURITY))
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['Carries Data (2)', 'Security Control (1)'])
    expect(chips.map((chip) => chip.getAttribute('aria-pressed'))).toEqual(['true', 'true'])
    expect(all('n-entry').map((entry) => entry.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
      'Carries Data #103 → Customer Master (Data Object, ID 42)',
      'Carries Data #104 → Invoice (Data Object, ID 43)',
      'Security Control #105 → Firewall (Control, ID 44)',
    ])
  })

  it('keeps only the clicked chip while all are active, and toggles the others', async () => {
    const { wrapper } = await mountCanvas()
    await openPanel(wrapper)
    byId(`n-chip-${METATYPE_SECURITY}`)!.click()
    await flushPromises()
    expect(all('n-entry')).toHaveLength(1)
    expect(all('n-entry')[0]!.textContent).toContain('Security Control')
    // a click on the other chip while only one is active turns it on: all entries are listed
    byId(`n-chip-${METATYPE_CARRIES}`)!.click()
    await flushPromises()
    expect(all('n-entry')).toHaveLength(3)
    // a click while all are active keeps only that chip; a click on it turns it off, so that the last chip off activates all
    byId(`n-chip-${METATYPE_CARRIES}`)!.click()
    await flushPromises()
    expect(all('n-entry')).toHaveLength(2)
    byId(`n-chip-${METATYPE_CARRIES}`)!.click()
    await flushPromises()
    expect(all('n-entry')).toHaveLength(3)
  })

  it('loads more entries of a chip', async () => {
    const many = Array.from({ length: 3 }, (_, index) => carries(300 + index, 50 + index, `Object ${index}`))
    const { wrapper } = await mountCanvas({ nEntries: many, nPageSize: 2 })
    await openPanel(wrapper)
    expect(all('n-entry')).toHaveLength(2)
    byId('n-more')!.click()
    await flushPromises()
    expect(all('n-entry')).toHaveLength(3)
    expect(byId('n-more')).toBeNull()
  })

  it('offers a right click on an entry with "Show details"', async () => {
    const { wrapper } = await mountCanvas()
    await openPanel(wrapper)
    const name = byId('n-entry')!.querySelector<HTMLElement>('[data-testid="entity-name"]')!
    name.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 5, clientY: 5 }))
    await flushPromises()
    expect([...document.body.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())).toContain('Show details')
  })

  it('says that no connection has the type of an empty filter result', async () => {
    const { wrapper } = await mountCanvas({ nEntries: [] })
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('contextmenu', { clientX: 5, clientY: 5 })
    await flushPromises()
    byId('canvas-menu-nconnections')!.click()
    await flushPromises()
    expect(byId('n-panel-none')).not.toBeNull()
  })
})

describe('adding and removing n-connections', () => {
  it('adds "Carries Data" with the search of the targets, marks it unsaved and saves it from the edge connection', async () => {
    const { wrapper, fetchFn } = await mountCanvas()
    await openPanel(wrapper)
    byId('n-add')!.click()
    await flushPromises()
    await vi.waitFor(() => expect(byId('n-add-form')).not.toBeNull())
    // the types that may start at a flow
    expect(byId('n-add-type')).not.toBeNull()
    const search = byId('n-add-search') as HTMLInputElement
    search.value = 'order'
    search.dispatchEvent(new Event('input', { bubbles: true }))
    await vi.waitFor(() => expect(byId('n-add-option')).not.toBeNull())
    byId('n-add-option')!.click()
    await flushPromises()
    expect(byId('n-entry-added')!.textContent).toContain('Carries Data → Order Item (Data Object, ID 77)')
    expect(byId('n-entry-added')!.getAttribute('data-unsaved')).toBe('true')
    expect(indicator(wrapper).get('[data-testid="edge-indicator-count"]').text()).toBe('4')
    // the server stores it: the canvas reads the view in the background and shows the connection as saved (design D5 of us-163-live-shape-movement)
    fetchFn.state.nEntries.push({ ...carries(900, 77, 'Order Item'), targetMetatypeName: 'Data Object' })
    await save(wrapper)
    const request = fetchFn.state.saves.at(-1)!
    expect(request.newConnections).toEqual([
      expect.objectContaining({ metatypeId: METATYPE_CARRIES, sourceEdgeConnectionId: FLOW, targetEntityId: 77 }),
    ])
    expect(request.newConnections![0]).not.toHaveProperty('sourceShapeId')
    expect(request.edges).toHaveLength(1)
    expect(indicator(wrapper).get('[data-testid="edge-indicator-count"]').text()).toBe('4')
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
  })

  it('removes an n-connection with its version, shown struck through until the save', async () => {
    const { wrapper, fetchFn } = await mountCanvas({}, 'architect')
    await openPanel(wrapper)
    all('n-remove')[0]!.click()
    await flushPromises()
    expect(all('n-entry')[0]!.getAttribute('data-removed')).toBe('true')
    expect(indicator(wrapper).get('[data-testid="edge-indicator-count"]').text()).toBe('2')
    fetchFn.state.nEntries = fetchFn.state.nEntries.filter((entry) => entry.id !== 103)
    await save(wrapper)
    expect(fetchFn.state.saves.at(-1)!.removedConnections).toEqual([{ connectionId: 103, expectedVersion: 1 }])
    expect(indicator(wrapper).get('[data-testid="edge-indicator-count"]').text()).toBe('2')
  })

  it('takes a removal back before the save', async () => {
    const { wrapper } = await mountCanvas({}, 'architect')
    await openPanel(wrapper)
    all('n-remove')[0]!.click()
    await flushPromises()
    byId('n-keep')!.click()
    await flushPromises()
    expect(all('n-entry').every((entry) => entry.getAttribute('data-removed') === null)).toBe(true)
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
  })

  it('offers no "Add" without entity:write and no "×" without entity:delete', async () => {
    const reader = await mountCanvas({}, 'reader')
    await openPanel(reader.wrapper)
    expect(byId('n-panel')).not.toBeNull()
    expect(byId('n-add')).toBeNull()
    expect(byId('n-remove')).toBeNull()
    mounted.splice(0).forEach((entry) => entry.unmount())
    document.body.innerHTML = ''
    const writer = await mountCanvas({}, 'writer')
    await openPanel(writer.wrapper)
    expect(byId('n-add')).not.toBeNull()
    expect(byId('n-remove')).toBeNull()
  })
})

describe('the canvas menu (us-066-lineage-view D2)', () => {
  it('opens for a reader with "Properties", "Show details" and "Show lineage" on a shape', async () => {
    const { wrapper } = await mountCanvas({}, 'reader')
    await contextMenu(wrapper, ERP)
    expect(inBody().findAll('[role="menuitem"]').map((item) => item.text())).toEqual(['Properties', 'Show details', 'Show lineage'])
  })

  it('offers an edge "Properties" and "Show details", and no "Show lineage"', async () => {
    const { wrapper } = await mountCanvas({}, 'reader')
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('contextmenu', { clientX: 5, clientY: 5 })
    expect(inBody().findAll('[role="menuitem"]').map((item) => item.text())).toEqual(['Properties', 'Show details'])
  })

  it('opens the details of the shape or of the connection of the edge', async () => {
    const { wrapper } = await mountCanvas({}, 'reader')
    await contextMenu(wrapper, ERP)
    await inBody().get('[data-testid="canvas-menu-show-details"]').trigger('click')
    expect(detailsState.stack.at(-1)).toMatchObject({ entityId: 12, name: 'SAP ERP' })
    detailsState.stack = []
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('contextmenu', { clientX: 5, clientY: 5 })
    await inBody().get('[data-testid="canvas-menu-show-details"]').trigger('click')
    expect(detailsState.stack.at(-1)).toMatchObject({ entityId: FLOW, connection: true })
  })

  it('opens the lineage page for an element shape', async () => {
    const { wrapper, router } = await mountCanvas({}, 'reader')
    await contextMenu(wrapper, ERP)
    await inBody().get('[data-testid="canvas-menu-lineage"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/lineage')
    expect(router.currentRoute.value.query.start).toBe('12')
  })

  it.each([
    ['Shift+F10', { key: 'F10', shiftKey: true }],
    ['the context menu key', { key: 'ContextMenu' }],
  ])('opens the menu of the selected shape with %s', async (_label, key) => {
    const { wrapper } = await mountCanvas({}, 'reader')
    wrapper.get(`[data-testid="shape-${ERP}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await flushPromises()
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', key)
    expect(inBody().find('[data-testid="canvas-menu"]').exists()).toBe(true)
    expect(inBody().findAll('[role="menuitem"]').map((item) => item.text())).toContain('Show details')
  })

  it('opens the menu of a focused edge with Shift+F10', async () => {
    const { wrapper } = await mountCanvas({}, 'reader')
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('focus')
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'F10', shiftKey: true })
    expect(inBody().findAll('[role="menuitem"]').map((item) => item.text())).toEqual(['Properties', 'Show details'])
  })
})
