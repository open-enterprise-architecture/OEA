import ui from '@nuxt/ui/vue-plugin'
import { VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { DiagramEdge, DiagramShape, DiagramView } from '../api/diagramView'
import { assignment, bpmnShape, bpmnView, withAssignments } from '../../../test/bpmn'
import { diagramView, edge, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import { PROCESS_NOTE, withNotes } from '../../../test/portalDiagram'
import { testRouter } from '../../../test/router'
import { editingSession } from '../../../test/collaboration'
import { session } from '../../../shared/state/session'
import DiagramCanvas from './DiagramCanvas.vue'
import EntityDetailsPanel from './EntityDetailsPanel.vue'
import EntityShape from './EntityShape.vue'
import NConnectionPanel from './NConnectionPanel.vue'
import { inBody } from '../../../test/body'

// spec portal/portal-entity-documentation "Embedded OEA diagrams in the portal" (design D4 of
// us-071-portal-entity-documentation): `interactive` false draws the diagram as stored, with pan, zoom and "Fit" only. The
// existing specs of the canvas run with `interactive` true (the default) and show the work area unchanged.
const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'

const SHAPES: DiagramShape[] = [
  shape({ id: ERP, x: 100, y: 50, missingMandatory: ['Process Owner'] }),
  shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 2, parentEntityId: null, imported: false }, x: 400, y: 50, conflict: true }),
]
const EDGES: DiagramEdge[] = [
  edge({ id: EDGE, missingMandatory: ['Protocol'], conflict: true, nConnectionCount: 3, nConnections: [{ metatypeId: 'c0000000-0000-4000-8000-00000000ca01', metatypeName: 'Carries Data', count: 3 }] }),
]

const mounted: VueWrapper[] = []

async function mountCanvas(view: DiagramView, interactive: boolean | undefined) {
  const requests: string[] = []
  const fetchFn = vi.fn(async (input: RequestInfo | URL) => {
    requests.push(typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url)
    return new Response(JSON.stringify({ title: 'no request expected', status: 500 }), { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
  }) as unknown as typeof fetch
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: false, fetchFn, presence: editingSession(), ...(interactive === undefined ? {} : { interactive }) },
    global: { plugins: [ui, router] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, requests }
}

const view = () => diagramView(SHAPES, {}, EDGES)
const flow = (wrapper: VueWrapper) => wrapper.findComponent(VueFlow).vm
const selected = (wrapper: VueWrapper) => wrapper.findAllComponents(EntityShape).map((node) => node.props('selected'))

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
})

describe('DiagramCanvas, interactive false', () => {
  it('draws the shapes and the edge as stored, with no marker for incomplete, conflicting or n-connections', async () => {
    const { wrapper } = await mountCanvas(view(), false)
    expect(wrapper.findAllComponents(EntityShape).map((node) => node.props('data').name)).toEqual(['SAP ERP', 'Salesforce'])
    expect(wrapper.find(`[data-testid="edge-${EDGE}"]`).exists()).toBe(true)
    expect(wrapper.get('[data-testid="edge-label"]').text()).toBe('SAP ERP → Salesforce')
    for (const marker of ['shape-incomplete', 'shape-conflict', 'edge-indicator-count', 'canvas-conflicts-blocked']) {
      expect(wrapper.find(`[data-testid="${marker}"]`).exists(), marker).toBe(false)
    }
    expect(wrapper.find(`[data-testid="edge-${EDGE}"]`).attributes('data-conflict')).toBeUndefined()
    expect(wrapper.text()).not.toContain('Incomplete')
    expect(wrapper.find('[data-testid="canvas-read-only"]').exists()).toBe(true)
  })

  it('shows the same markers with interactive true, with and without the prop', async () => {
    for (const interactive of [true, undefined]) {
      const { wrapper } = await mountCanvas(view(), interactive)
      expect(wrapper.find('[data-testid="shape-incomplete"]').exists()).toBe(true)
      expect(wrapper.find('[data-testid="shape-conflict"]').exists()).toBe(true)
      expect(wrapper.find(`[data-testid="edge-indicator-${EDGE}"]`).exists()).toBe(true)
      expect(wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(true)
      // the click of the next specs selects here: it is the contrast of "selects nothing"
      flow(wrapper).$emit('node-click', { node: { id: ERP } })
      await flushPromises()
      expect(selected(wrapper)).toEqual([true, false])
      wrapper.unmount()
    }
  })

  it('selects nothing on a click, a keyboard selection, the context menu key or an edge, and opens no panel or menu', async () => {
    const { wrapper, requests } = await mountCanvas(view(), false)
    flow(wrapper).$emit('node-click', { node: { id: ERP } })
    await flushPromises()
    expect(selected(wrapper)).toEqual([false, false])
    // focus (the keyboard selection)
    wrapper.get(`[data-testid="shape-${ERP}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await flushPromises()
    expect(selected(wrapper)).toEqual([false, false])
    // the context menu by mouse and by keyboard
    flow(wrapper).$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id: ERP } })
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'F10', shiftKey: true })
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ContextMenu' })
    await flushPromises()
    expect(inBody().find('[data-testid="canvas-menu"]').exists()).toBe(false)
    expect(selected(wrapper)).toEqual([false, false])
    expect(wrapper.findComponent(EntityDetailsPanel).exists()).toBe(false)
    expect(wrapper.findComponent(NConnectionPanel).exists()).toBe(false)
    // the edge has no hit area, no focus target and no indicator
    expect(wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(false)
    expect(wrapper.find(`[data-testid="edge-indicator-${EDGE}"]`).exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-conflicts-panel"], [data-testid="conflicts-panel"]').exists()).toBe(false)
    expect(requests).toEqual([])
  })

  it('moves nothing with the arrow keys and removes nothing with Delete', async () => {
    const { wrapper, requests } = await mountCanvas(view(), false)
    flow(wrapper).$emit('node-click', { node: { id: ERP } })
    for (const key of ['ArrowRight', 'ArrowDown', 'Delete', 'Escape']) {
      await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key })
    }
    await flushPromises()
    expect(wrapper.findAllComponents(EntityShape)).toHaveLength(2)
    expect(wrapper.findAllComponents(EntityShape).map((node) => node.props('data').unsaved)).toEqual([false, false])
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
    expect(requests).toEqual([])
  })

  it('offers pan, zoom and "Fit" and nothing that edits, and sends no request', async () => {
    const { wrapper, requests } = await mountCanvas(view(), false)
    for (const testid of ['canvas-zoom-in', 'canvas-zoom-out', 'canvas-fit-view']) {
      const button = wrapper.get(`[data-testid="${testid}"]`)
      expect(button.attributes('disabled')).toBeUndefined()
      await button.trigger('click')
    }
    await flushPromises()
    for (const testid of ['stencil-list', 'canvas-add-existing', 'canvas-save', 'canvas-remove', 'canvas-change-viewpoint']) {
      expect(wrapper.find(`[data-testid="${testid}"]`).exists(), testid).toBe(false)
    }
    expect(requests).toEqual([])
  })

  // US-186 AC4: the notes of a diagram embedded in the documentation of the portal are drawn once they are released
  it('draws the notes read-only with `showNotes`, and none without it or without notes', async () => {
    const { wrapper } = await mountCanvas(withNotes(view()), false)
    expect(wrapper.find('[data-testid="note-layer"]').exists()).toBe(false)
    await wrapper.setProps({ showNotes: true })
    expect(wrapper.get(`[data-testid="note-text-${PROCESS_NOTE.id}"]`).text()).toBe('The limit changes in March.')
    expect(wrapper.find(`[data-testid="note-actions-${PROCESS_NOTE.id}"]`).exists()).toBe(false)
    await wrapper.setProps({ view: view() })
    expect(wrapper.find('[data-testid="note-layer"]').exists()).toBe(false)
  })

  it('does not ask for the children of a container', async () => {
    const container = shape({ id: ERP, entity: { id: 12, name: 'Finance Suite', metatypeId: METATYPE_COMPONENT, childCount: 3, parentEntityId: null, imported: false } })
    const { wrapper, requests } = await mountCanvas(diagramView([container]), false)
    flow(wrapper).$emit('node-click', { node: { id: ERP } })
    flow(wrapper).$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id: ERP } })
    await flushPromises()
    expect(inBody().find('[data-testid="canvas-menu-children"]').exists()).toBe(false)
    expect(requests).toEqual([])
  })

  it('draws the assignments of a BPMN diagram and reads neither the organization model nor the metatypes', async () => {
    const lane = withAssignments(bpmnShape('lane', 'Purchasing', 'lane', 30, 0, 570, 100, 'pool'), { orgUnits: [assignment('Purchasing Department', 700)], roles: [assignment('Approver', 801)] })
    const bpmn = bpmnView([bpmnShape('pool', 'Customer', 'pool', 0, 0, 600, 200), lane])
    const interactive = await mountCanvas(bpmn, false)
    expect(interactive.wrapper.get('[data-testid="shape-lane"] [data-testid="assignment-badge"]').text()).toContain('Purchasing Department')
    expect(interactive.wrapper.findAll('[data-testid="shape-lane"] [data-testid="assignment-chip"]').map((chip) => chip.text())).toEqual(['Approver'])
    flow(interactive.wrapper).$emit('node-click', { node: { id: 'lane' } })
    await flushPromises()
    expect(interactive.requests).toEqual([])
    // the same view with interactive true reads the organization model (the contrast of the test above)
    const work = await mountCanvas(bpmn, true)
    expect(work.requests.length).toBeGreaterThan(0)
  })
})
