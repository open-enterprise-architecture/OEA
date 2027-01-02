import ui from '@nuxt/ui/vue-plugin'
import { VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import DiagramCanvas from '../../diagram/components/DiagramCanvas.vue'
import type { DiagramView } from '../../diagram/api/diagramView'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { inBody } from '../../../test/body'
import { ME_WITHOUT_ROLE } from '../../../test/catalogs'
import { ME_ARCHITECT } from '../../../test/portal'
import { portalDiagramApi, PROCESS_ID, PROCESS_NOTE, PROCESS_VIEW, STORE_CONNECTION, STORE_EDGE, TASK_ENTITY, TASK_SHAPE, withNotes, type PortalDiagramApiOptions } from '../../../test/portalDiagram'
import { testRouter } from '../../../test/router'
import { fakeTab } from '../../../test/tabTitle'
import PortalDiagramPage from './PortalDiagramPage.vue'

// spec portal/portal-diagrams "Page SCR-052" and "Select and open in a diagram" (US-187, design D3 and D4 of us-187-portal-diagrams)
const mounted: VueWrapper[] = []
const calls: string[] = []

async function mountPage(options: PortalDiagramApiOptions = {}, id = PROCESS_ID) {
  const router = testRouter()
  await router.push(`/portal/diagrams/${id}`)
  const wrapper = mount(PortalDiagramPage, { props: { id, fetchFn: portalDiagramApi({ recorded: calls, ...options }) }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}
const id = (value: string) => `[data-testid="${value}"]`
const node = (wrapper: VueWrapper) => wrapper.get(id(`shape-${TASK_SHAPE}`)).element.closest('.vue-flow__node') as HTMLElement
const reads = () => calls.filter((path) => path.startsWith('/api/v1/portal/diagrams/')).length
const changed = (entityId: number): LiveEvent => ({ type: 'changes', entities: [{ id: entityId, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false }) as unknown as LiveEvent
async function settle() {
  await vi.advanceTimersByTimeAsync(400)
  await flushPromises()
}

beforeEach(() => {
  calls.length = 0
  session.me = undefined
  session.loaded = false
  clearSelection()
})
afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalDiagramPage', () => {
  it('shows the diagram with name, description and viewpoint, the responsible person, and nothing that edits', async () => {
    const { wrapper } = await mountPage()
    expect(wrapper.get(id('portal-diagram-title')).text()).toBe('Order Process')
    expect(wrapper.text()).toContain('From the order to its acceptance')
    expect(wrapper.get(id('portal-diagram-viewpoint')).text()).toBe(PROCESS_VIEW.viewpoint.name)
    const avatar = wrapper.get(id('assignment-avatar'))
    expect(avatar.attributes('title')).toBe('Anna Keller')
    for (const button of ['canvas-zoom-in', 'canvas-zoom-out', 'canvas-fit-view']) expect(wrapper.find(id(button)).exists(), button).toBe(true)
    for (const gone of ['canvas-add-existing', 'canvas-remove', 'canvas-undo', 'canvas-grid-toggle', 'canvas-add-note', 'canvas-comment', 'stencil-list', 'note-layer', 'assignment-remove']) {
      expect(wrapper.find(id(gone)).exists(), gone).toBe(false)
    }
    expect(calls.filter((path) => !path.startsWith('/api/v1/portal/') && path !== '/api/v1/me' && !path.startsWith('/api/v1/i18n/'))).toEqual([])
  })

  it('selects a shape with a click for the properties panel and opens it with a double click', async () => {
    const { wrapper, router } = await mountPage()
    const flow = wrapper.findComponent(VueFlow).vm
    flow.$emit('node-click', { node: { id: TASK_SHAPE } })
    await flushPromises()
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: TASK_ENTITY, name: 'Check order' })
    expect(router.currentRoute.value.path).toBe(`/portal/diagrams/${PROCESS_ID}`)
    flow.$emit('node-double-click', { node: { id: TASK_SHAPE } })
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${TASK_ENTITY}`)
  })

  it('selects the diagram with a click on the empty canvas', async () => {
    const { wrapper } = await mountPage()
    wrapper.findComponent(VueFlow).vm.$emit('pane-click', new MouseEvent('click'))
    await flushPromises()
    expect(selectionState.current).toEqual({ kind: 'diagram', id: PROCESS_ID, name: 'Order Process' })
  })

  it('selects with the focus and opens with Enter, and ignores the keys that edit and the context menu', async () => {
    const { wrapper, router } = await mountPage()
    node(wrapper).dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await flushPromises()
    expect(selectionState.current).toMatchObject({ entityId: TASK_ENTITY })
    for (const key of ['Delete', 'ArrowRight', 'ContextMenu', 'g']) node(wrapper).dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }))
    wrapper.findComponent(VueFlow).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu'), node: { id: TASK_SHAPE } })
    await flushPromises()
    expect(wrapper.find(id(`shape-${TASK_SHAPE}`)).exists()).toBe(true)
    expect(inBody().find(id('canvas-menu')).exists()).toBe(false)
    expect(router.currentRoute.value.path).toBe(`/portal/diagrams/${PROCESS_ID}`)
    // Enter on the surface itself opens nothing, on the shape its entity
    await wrapper.get(id('canvas-surface')).trigger('keydown', { key: 'Enter' })
    expect(router.currentRoute.value.path).toBe(`/portal/diagrams/${PROCESS_ID}`)
    node(wrapper).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${TASK_ENTITY}`)
  })

  it('selects a connection with a click and opens it with a double click', async () => {
    const { wrapper, router } = await mountPage()
    const line = wrapper.get(id(`edge-hit-${STORE_EDGE}`))
    await line.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: STORE_CONNECTION, connection: true })
    await line.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${STORE_CONNECTION}`)
  })

  it('shows the number of the n-connections and their panel read-only, read through the portal', async () => {
    const { wrapper } = await mountPage()
    expect(wrapper.get(id('edge-indicator-count')).text()).toBe('2')
    await wrapper.get(id(`edge-indicator-${STORE_EDGE}`)).trigger('dblclick')
    await flushPromises()
    const panel = wrapper.get(id('n-panel'))
    expect(panel.findAll(id('n-entry')).map((entry) => entry.text())).toEqual([expect.stringContaining('Customer'), expect.stringContaining('Order Line')])
    expect(panel.find(`${id('n-add')}, ${id('n-remove')}`).exists()).toBe(false)
    expect(calls.some((path) => path.startsWith(`/api/v1/portal/entities/${STORE_CONNECTION}/connections?`))).toBe(true)
    expect(calls.some((path) => path.startsWith('/api/v1/entities/'))).toBe(false)
    // a name of the panel selects for the properties panel, and the panel stays
    await panel.findAll(id('entity-name')).find((name) => name.text() === 'Customer')!.trigger('click')
    expect(selectionState.current).toMatchObject({ entityId: 821, name: 'Customer' })
    expect(wrapper.find(id('n-panel')).exists()).toBe(true)
    await panel.get(id('n-panel-close')).trigger('click')
    expect(wrapper.find(id('n-panel')).exists()).toBe(false)
  })

  it('draws the notes read-only when the answer holds them', async () => {
    const { wrapper } = await mountPage({ view: () => withNotes(PROCESS_VIEW) })
    expect(wrapper.get(id(`note-text-${PROCESS_NOTE.id}`)).text()).toBe('The limit changes in March.')
    expect(wrapper.find(id(`note-actions-${PROCESS_NOTE.id}`)).exists()).toBe(false)
    await wrapper.get(id(`note-${PROCESS_NOTE.id}`)).trigger('dblclick')
    expect(wrapper.find(id(`note-input-${PROCESS_NOTE.id}`)).exists()).toBe(false)
  })

  it('shows "Diagram not found" for a diagram that is unknown or not released, and a failure as such', async () => {
    const gone = await mountPage({ view: () => undefined })
    expect(gone.wrapper.get(id('portal-diagram-not-found')).text()).toContain('Diagram not found')
    expect(gone.wrapper.findComponent(DiagramCanvas).exists()).toBe(false)
    const failed = await mountPage({ failing: true })
    expect(failed.wrapper.get(id('portal-diagram-failure')).text()).toBe('The diagram could not be loaded.')
  })

  it('reads nothing without portal:read and works for an architect', async () => {
    const { wrapper } = await mountPage({ me: ME_WITHOUT_ROLE })
    expect(wrapper.find(id('no-portal-access')).exists()).toBe(true)
    expect(reads()).toBe(0)
    const architect = await mountPage({ me: ME_ARCHITECT })
    expect(architect.wrapper.find(id('portal-diagram-title')).exists()).toBe(true)
  })

  it('reads again for a hint for a shown entity or connection only, and follows the release', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    let view: DiagramView | undefined = PROCESS_VIEW
    const { wrapper } = await mountPage({ view: () => view })
    await wrapper.get(id(`edge-indicator-${STORE_EDGE}`)).trigger('dblclick')
    await flushPromises()
    emitLive(changed(999_999))
    await settle()
    expect(reads()).toBe(1)
    view = { ...PROCESS_VIEW, shapes: PROCESS_VIEW.shapes.map((shape) => (shape.id === TASK_SHAPE ? { ...shape, entity: { ...shape.entity, name: 'Verify order' } } : shape)) }
    emitLive(changed(TASK_ENTITY))
    await settle()
    expect(reads()).toBe(2)
    expect(wrapper.get(id(`shape-${TASK_SHAPE}`)).text()).toContain('Verify order')
    // the open panel of the n-connections stays
    expect(wrapper.find(id('n-panel')).exists()).toBe(true)
    emitLive(changed(STORE_CONNECTION))
    await vi.advanceTimersByTimeAsync(5000)
    await flushPromises()
    expect(reads()).toBe(3)
    view = undefined
    emitLive({ type: 'access_changed', purgeLocalData: false })
    await vi.advanceTimersByTimeAsync(5000)
    await flushPromises()
    expect(wrapper.find(id('portal-diagram-not-found')).exists()).toBe(true)
  })
})

describe('PortalDiagramPage names its tab', () => {
  it('after the name of the diagram', async () => {
    const tab = fakeTab()
    try {
      await mountPage()
      expect(tab.title).toBe('Order Process')
    } finally {
      tab.restore()
    }
  })
})
