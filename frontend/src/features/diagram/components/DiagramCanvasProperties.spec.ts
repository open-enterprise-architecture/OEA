import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, provide, shallowRef } from 'vue'
import { layout, measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { PROPERTIES_HOST } from '../../../shared/layout/propertiesHost'
import { clearSelection, select, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_WRITER, shape, type DiagramApiOptions } from '../../../test/diagrams'
import { editingSession } from '../../../test/collaboration'
import { harness, loseConnection, mountOffline, reconnect, reset, settle, unmountAll } from '../../../test/offlineHarness'
import { testRouter } from '../../../test/router'
import { inBody } from '../../../test/body'
import type { DiagramShape } from '../api/diagramView'
import DiagramCanvas from './DiagramCanvas.vue'

// spec diagram/diagram-entity-details "Details panel" in the properties panel (US-170, design D7 of us-170-main-window):
// the canvas keeps its panels in its component tree and shows them in the host element of the main window

const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const SHAPES: DiagramShape[] = [
  shape({ id: ERP, x: 100, y: 50 }),
  shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: '', childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50 }),
]
const mounted: VueWrapper[] = []

async function mountCanvas(options: { host?: boolean; shapes?: DiagramShape[]; panels?: boolean; apiOptions?: Partial<DiagramApiOptions>; answer?: Parameters<typeof editingSession>[0] } = {}) {
  const presence = editingSession(options.answer)
  const useHost = options.host ?? true
  const host = shallowRef<HTMLElement | null>(null)
  const fetchFn = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes: options.shapes ?? SHAPES, edges: [edge()], ...options.apiOptions })
  const reads: string[] = []
  /** the name the server answers with after someone else renamed "SAP ERP" */
  const renamed: { name?: string } = {}
  const counted = (async (input: RequestInfo | URL, init?: RequestInit) => {
    reads.push(String(input instanceof Request ? input.url : input))
    const response = await fetchFn(input, init)
    if (!renamed.name || !response.ok) return response
    return new Response((await response.text()).replaceAll('SAP ERP', renamed.name), { status: response.status, headers: response.headers })
  }) as typeof fetch
  const view = diagramView(options.shapes ?? SHAPES, {}, [edge()])
  const Harness = defineComponent({
    setup() {
      if (useHost) provide(PROPERTIES_HOST, host)
      return () =>
        h('div', [
          h('div', { 'data-testid': 'host', ref: (element: unknown) => (host.value = element as HTMLElement | null) }),
          h(DiagramCanvas, { view, version: view.diagram.version, editable: true, fetchFn: counted, presence, panelsInProperties: options.panels ?? true }),
        ])
    },
  })
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(Harness, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, presence, reads, renamed, host: wrapper.get('[data-testid="host"]'), canvas: wrapper.get('[data-testid="diagram-canvas"]') }
}

const author = { participantId: 'p-michael', personId: 2, displayName: 'Michael Meier' }
async function byMichael(presence: ReturnType<typeof editingSession>, op: Record<string, unknown>, serverSeq = 5) {
  presence.handlers.applied?.({ serverSeq, diagramVersion: serverSeq, author, op } as never)
  await flushPromises()
}

async function windowAt(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  measureWindow()
  await flushPromises()
}

async function focusShape(wrapper: VueWrapper, id: string) {
  wrapper.get(`[data-testid="shape-${id}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  clearSelection()
  session.me = ME_DIAGRAM_WRITER as unknown as typeof session.me
  setCollapsed('properties', false)
  Object.defineProperty(window, 'innerWidth', { value: 1280, configurable: true, writable: true })
  measureWindow()
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
})

describe('panels of the canvas in the properties panel', () => {
  it('opens the context menu at the pointer, in the body, with both panels of the window open', async () => {
    const { wrapper } = await mountCanvas()
    wrapper.findComponent({ name: 'VueFlow' }).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 321, clientY: 123 }), node: { id: ERP } })
    await flushPromises()
    const menu = inBody().get('[data-testid="canvas-menu"]').element as HTMLElement
    // a fixed element inside the work area would be placed relative to it, because the work area is a container
    expect(menu.parentElement).toBe(document.body)
    expect([menu.style.left, menu.style.top]).toEqual(['321px', '123px'])
  })

  it('shows the details of a selected shape in the host, without a close button and not beside the canvas', async () => {
    const { wrapper, host, canvas } = await mountCanvas()
    await focusShape(wrapper, ERP)
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
    expect(canvas.find('[data-testid="entity-details"]').exists()).toBe(false)
    expect(host.find('[data-testid="details-close"]').exists()).toBe(false)
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 12 } })
  })

  it('keeps the panel beside the canvas without a host, for an embedded canvas, and shows its close button', async () => {
    const without = await mountCanvas({ host: false })
    await focusShape(without.wrapper, ERP)
    expect(without.canvas.find('[data-testid="entity-details"]').exists()).toBe(true)
    expect(without.canvas.find('[data-testid="details-close"]').exists()).toBe(true)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    clearSelection()
    const embedded = await mountCanvas({ host: true, panels: false })
    await focusShape(embedded.wrapper, ERP)
    expect(embedded.canvas.find('[data-testid="entity-details"]').exists()).toBe(true)
    expect(embedded.host.find('[data-testid="entity-details"]').exists()).toBe(false)
    expect(selectionState.current).toBeUndefined()
  })

  it('shows the panel of an edge in the host with the connection as subject', async () => {
    const { wrapper, host } = await mountCanvas()
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('focus')
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('click')
    await flushPromises()
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 21, connection: true } })
  })

  it('shows the panel of the n-connections in the host', async () => {
    const { wrapper, host } = await mountCanvas()
    await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('contextmenu', { clientX: 5, clientY: 5 })
    await flushPromises()
    ;(inBody().get('[data-testid="canvas-menu-nconnections"]').element as HTMLElement).click()
    await flushPromises()
    expect(host.find('[data-testid="n-panel"]').exists()).toBe(true)
    expect(host.find('[data-testid="n-panel-close"]').exists()).toBe(false)
  })

  it('hides the panel when something else is selected, keeps it mounted with its input, and shows it on the next click on the same shape', async () => {
    const { wrapper, host } = await mountCanvas()
    await focusShape(wrapper, ERP)
    const field = () => host.get('[data-testid="details-field-description"] textarea')
    await field().setValue('Core ERP')
    await flushPromises()
    const panel = host.get('[data-testid="entity-details"]').element
    // a click in the explorer selects another entity: the canvas keeps its own selection
    select({ kind: 'entity', entityId: 99, name: 'Other' })
    await flushPromises()
    expect(host.get('[data-testid="entity-details"]').element).toBe(panel)
    expect((panel as HTMLElement).style.display).toBe('none')
    // a click on the shape that is still selected shows the panel again, with the input
    await focusShape(wrapper, ERP)
    expect(host.get('[data-testid="entity-details"]').element).toBe(panel)
    expect((panel as HTMLElement).style.display).not.toBe('none')
    expect((field().element as HTMLTextAreaElement).value).toBe('Core ERP')
    expect(selectionState.current?.kind).toBe('canvas')
  })

  it('selects the diagram with a click on the free canvas', async () => {
    const { wrapper } = await mountCanvas()
    await focusShape(wrapper, ERP)
    wrapper.findComponent({ name: 'VueFlow' }).vm.$emit('pane-click', new MouseEvent('click'))
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'diagram', id: diagramView(SHAPES).diagram.id })
  })

  it('leaves the entity of the shape selected when the page is left', async () => {
    const { wrapper } = await mountCanvas()
    await focusShape(wrapper, ERP)
    wrapper.unmount()
    mounted.splice(0)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 12 })
  })

  it('stays collapsed on a click, expands for "Details" in the context menu', async () => {
    setCollapsed('properties', true)
    const { wrapper } = await mountCanvas()
    await focusShape(wrapper, ERP)
    expect(layout.properties.collapsed).toBe(true)
    wrapper.findComponent({ name: 'VueFlow' }).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id: ERP } })
    await flushPromises()
    ;(inBody().get('[data-testid="canvas-menu-details"]').element as HTMLElement).click()
    await flushPromises()
    expect(layout.properties.collapsed).toBe(false)
  })

  it('keeps the panel on Escape on the canvas and returns the focus to the canvas on Escape in the panel', async () => {
    const { wrapper, host } = await mountCanvas()
    await focusShape(wrapper, ERP)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'Escape' })
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
    await host.get('[data-testid="entity-details"]').trigger('keydown', { key: 'Escape' })
    expect(document.activeElement).toBe(wrapper.get('[data-testid="canvas-surface"]').element)
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
  })

  it('closes beside the canvas with Escape on the canvas, as before', async () => {
    const { wrapper, canvas } = await mountCanvas({ host: false })
    await focusShape(wrapper, ERP)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'Escape' })
    expect(canvas.find('[data-testid="entity-details"]').exists()).toBe(false)
  })

  it('moves the panels with the host element without mounting them again', async () => {
    const { wrapper, host } = await mountCanvas()
    await focusShape(wrapper, ERP)
    const panel = host.get('[data-testid="entity-details"]').element
    // from 1,023 px the properties panel lies over the work area, closed at first, which only hides it
    for (const width of [1024, 1023, 1024]) {
      await windowAt(width)
      expect(host.get('[data-testid="entity-details"]').element).toBe(panel)
    }
  })

  it('selects the diagram when someone else removes the selected shape: the panel is never empty', async () => {
    const { wrapper, presence, host } = await mountCanvas()
    await focusShape(wrapper, ERP)
    await byMichael(presence, { kind: 'shape.remove', target: ERP })
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(false)
    expect(selectionState.current).toMatchObject({ kind: 'diagram' })
  })

  it('keeps the selection of the explorer when the shape of the canvas is removed or renamed', async () => {
    const { wrapper, presence } = await mountCanvas()
    await focusShape(wrapper, ERP)
    select({ kind: 'entity', entityId: 99, name: 'Other' })
    await byMichael(presence, { kind: 'entity.set', target: '12', attribute: 'name', value: 'SAP S/4' })
    await byMichael(presence, { kind: 'shape.remove', target: ERP }, 6)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 99 })
  })

  it('takes a rename of someone else into the hidden panel, and leaves the entity with its new name', async () => {
    setCollapsed('properties', true)
    const { wrapper, presence, reads, renamed, host } = await mountCanvas()
    await focusShape(wrapper, ERP)
    const before = reads.length
    renamed.name = 'SAP S/4'
    await byMichael(presence, { kind: 'entity.set', target: '12', attribute: 'name', value: 'SAP S/4' })
    // the hidden panel reads the entity again, and the shape shows the name
    expect(reads.slice(before).filter((url) => url.includes('12'))).toHaveLength(1)
    expect(host.get('[data-testid="entity-details"]').text()).toContain('SAP S/4')
    expect(wrapper.get(`[data-testid="shape-${ERP}"]`).text()).toContain('SAP S/4')
    expect(layout.properties.collapsed).toBe(true)
    wrapper.unmount()
    mounted.splice(0)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 12, name: 'SAP S/4' })
  })

  it('expands a collapsed panel for the n-connections, and "Details" leads back to the connection', async () => {
    setCollapsed('properties', true)
    const { wrapper, host } = await mountCanvas()
    const menu = async (entry: string) => {
      await wrapper.get(`[data-testid="edge-hit-${EDGE}"]`).trigger('contextmenu', { clientX: 5, clientY: 5 })
      await flushPromises()
      ;(inBody().get(`[data-testid="${entry}"]`).element as HTMLElement).click()
      await flushPromises()
    }
    await menu('canvas-menu-nconnections')
    expect(layout.properties.collapsed).toBe(false)
    expect(host.find('[data-testid="n-panel"]').exists()).toBe(true)
    await menu('canvas-menu-details')
    expect(host.find('[data-testid="n-panel"]').exists()).toBe(false)
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
  })

  it('expands a collapsed panel for the jump to a conflict and shows its shape', async () => {
    setCollapsed('properties', true)
    const conflicts = SHAPES.map((entry) => (entry.id === CRM ? { ...entry, conflict: true } : entry))
    const { wrapper, host } = await mountCanvas({ shapes: conflicts })
    wrapper.getComponent({ name: 'ConflictsPanel' }).vm.$emit('select', { id: CRM, kind: 'shape', name: 'Salesforce', entityId: 13 })
    await flushPromises()
    expect(layout.properties.collapsed).toBe(false)
    expect(host.find('[data-testid="entity-details"]').exists()).toBe(true)
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { entityId: 13 } })
  })

  it.each([
    ['the shown shape', ERP, false],
    ['another shape', CRM, true],
  ])('a rejected input of %s leaves the panel collapsed: %s', async (_name, target, collapsed) => {
    const { wrapper } = await mountCanvas({ answer: () => ({ ok: false, code: 'invalid', target, index: 0, message: 'Not allowed.' }) as never })
    await focusShape(wrapper, ERP)
    setCollapsed('properties', true)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await vi.waitFor(() => expect(wrapper.find('[data-testid="canvas-rejected"]').exists()).toBe(true))
    expect(layout.properties.collapsed).toBe(collapsed)
  })

  it('keeps an input made offline in the panel while the panel is hidden, and sends it after the connection returned', async () => {
    const { server } = harness()
    const host = document.createElement('div')
    document.body.append(host)
    const { wrapper, presence } = await mountOffline(server, { host })
    await focusShape(wrapper, ERP)
    await loseConnection(presence)
    const field = host.querySelector<HTMLTextAreaElement>('[data-testid="details-field-description"] textarea')!
    field.value = 'Offline text'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    field.dispatchEvent(new Event('change', { bubbles: true }))
    field.dispatchEvent(new FocusEvent('blur'))
    field.dispatchEvent(new FocusEvent('focusout', { bubbles: true }))
    await settle()
    select({ kind: 'entity', entityId: 99, name: 'Other' })
    setCollapsed('properties', true)
    await settle()
    await vi.waitFor(() => expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device'))
    expect(host.querySelector<HTMLTextAreaElement>('[data-testid="details-field-description"] textarea')!.value).toBe('Offline text')
    await reconnect(presence)
    await vi.waitFor(() => expect(JSON.stringify([presence.replays, presence.sent])).toContain('Offline text'))
    unmountAll()
    reset()
  })
})
