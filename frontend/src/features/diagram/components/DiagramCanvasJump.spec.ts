import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, provide, shallowRef } from 'vue'
import { measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { PROPERTIES_HOST } from '../../../shared/layout/propertiesHost'
import { canvasShowing } from '../../../shared/state/jump'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_WRITER } from '../../../test/diagrams'
import { shape } from '../../../test/diagrams'
import { editingSession } from '../../../test/collaboration'
import { testRouter } from '../../../test/router'
import type { DiagramShape } from '../api/diagramView'
import DiagramCanvas from './DiagramCanvas.vue'

// spec platform/message-log "Jump to the field" on a canvas (US-172 AC4, design D8 of us-172-message-log): a shape or an edge is
// selected and moved into view; what is hidden in a collapsed sub-process, and a comparing canvas, count as not drawn
const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const CHILD = 'd1000000-0000-4000-8000-000000000003'
const OTHER_ERP = 'd1000000-0000-4000-8000-000000000004'
const mounted: VueWrapper[] = []

const crm = (id = CRM, extra: Partial<DiagramShape> = {}) => shape({ id, entity: { id: 13, name: 'Salesforce', metatypeId: '', childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50, ...extra })

async function mountCanvas(shapes: DiagramShape[], options: { interactive?: boolean; edges?: ReturnType<typeof edge>[] } = {}) {
  const host = shallowRef<HTMLElement | null>(null)
  const requests: string[] = []
  const api = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes, edges: options.edges ?? [] })
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    if (init?.method && init.method !== 'GET') requests.push(`${init.method} ${String(input)}`)
    return api(input, init)
  }) as typeof fetch
  const view = diagramView(shapes, {}, options.edges ?? [])
  const Harness = defineComponent({
    setup() {
      provide(PROPERTIES_HOST, host)
      return () =>
        h('div', [
          h('div', { ref: (element: unknown) => (host.value = element as HTMLElement | null) }),
          h(DiagramCanvas, { view, version: view.diagram.version, editable: true, fetchFn, presence: editingSession(), panelsInProperties: true, interactive: options.interactive ?? true }),
        ])
    },
  })
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(Harness, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, requests }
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

describe('the canvas that shows an entity', () => {
  it('draws a shape visibly, selects it and publishes it as the subject of the properties panel', async () => {
    await mountCanvas([shape(), crm()])
    const handle = canvasShowing(12)!
    expect(handle).toBeDefined()
    expect(handle.show(12)).toBe(true)
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 12, name: 'SAP ERP' } })
  })

  it('selects the first of several shapes of the entity', async () => {
    await mountCanvas([shape(), crm(), shape({ id: OTHER_ERP, x: 700 })])
    expect(canvasShowing(12)!.show(12)).toBe(true)
    await flushPromises()
    const ring = (id: string) => document.querySelector(`[data-testid="shape-${id}"]`)?.className.includes('ring-primary') ?? document.querySelector(`[data-testid="shape-${id}"] .ring-primary`) !== null
    expect(ring(ERP)).toBe(true)
    expect(ring(OTHER_ERP)).toBe(false)
  })

  it('selects the edge of a connection', async () => {
    await mountCanvas([shape(), crm()], { edges: [edge()] })
    const handle = canvasShowing(21)!
    expect(handle).toBeDefined()
    expect(handle.show(21)).toBe(true)
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 21, connection: true } })
  })

  it('does not draw an entity that is not on the canvas', async () => {
    await mountCanvas([shape(), crm()])
    expect(canvasShowing(99)).toBeUndefined()
  })

  it('counts a shape hidden in a collapsed sub-process as not drawn, and changes nothing for others', async () => {
    const parent = shape({ id: CRM, entity: { id: 40, name: 'Group', metatypeId: '', childCount: 1, parentEntityId: null, imported: false }, collapsed: true, x: 400 })
    const child = shape({ id: CHILD, entity: { id: 41, name: 'Hidden child', metatypeId: '', childCount: 0, parentEntityId: 40, imported: false }, parentShapeId: CRM, x: 410, y: 60, width: 60, height: 30 })
    const { requests } = await mountCanvas([shape(), parent, child])
    expect(canvasShowing(41)).toBeUndefined()
    expect(canvasShowing(40)).toBeDefined()
    await flushPromises()
    expect(requests).toEqual([])
    expect(selectionState.current).toBeUndefined()
  })

  it('does not offer a comparing canvas', async () => {
    await mountCanvas([shape(), crm()], { interactive: false })
    expect(canvasShowing(12)).toBeUndefined()
  })

  it('is gone from the registry with the canvas', async () => {
    const { wrapper } = await mountCanvas([shape(), crm()])
    expect(canvasShowing(12)).toBeDefined()
    wrapper.unmount()
    mounted.splice(0)
    expect(canvasShowing(12)).toBeUndefined()
  })
})
