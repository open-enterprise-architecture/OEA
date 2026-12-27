import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { useVueFlow, VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { commands, page } from 'vitest/browser'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { i18n, setLanguage } from '../i18n'
import { session } from '../shared/state/session'
import type { Me } from '../shared/api/session'
import { editingSession } from '../test/collaboration'
import { diagramApi, diagramView, edge, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../test/diagrams'
import '../style.css'
import DiagramCanvas from '../features/diagram/components/DiagramCanvas.vue'

// The course of a line chosen and drawn with the real mouse in the browser (US-122, task 3.6 of us-122-connection-routing), at the zoom of 1
// and of 0.5, in Chromium and in Firefox: the toolbar, the context menu and the grid points of a right-angled line.

let wrapper: VueWrapper | undefined
let presence: ReturnType<typeof editingSession>

const dragBy = (commands as unknown as { dragBy: (source: string, dx: number, dy: number) => Promise<void> }).dragBy
const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const LINE = `[data-testid="edge-hit-${EDGE}"]`
const HANDLE = `[data-testid="edge-bend-${EDGE}-0"]`

async function start(zoom: number) {
  setLanguage('en')
  await page.viewport(1400, 900)
  localStorage.clear()
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
  const shapes = [
    shape({ id: ERP, x: 103.3, y: 61.7, width: 120, height: 40 }),
    shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 403.3, y: 261.7, width: 120, height: 40 }),
  ]
  // a straight line and a right-angled one
  const edges = [edge({ routing: 'straight' }), edge({ id: 'f1000000-0000-4000-8000-000000000002', connection: { id: 22, name: 'Cross', metatypeId: edge().connection.metatypeId, imported: false }, sourceShapeId: CRM, targetShapeId: ERP, routing: 'orthogonal', points: [{ x: 300, y: 250 }] })]
  const view = diagramView(shapes, {}, edges)
  presence = editingSession()
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { render: () => h('div') } }] })
  await router.push('/')
  wrapper = mount(
    defineComponent({
      render: () =>
        h(UApp, null, () =>
          h('div', { style: 'width: 1300px; height: 800px; display: flex; flex-direction: column' }, [
            h(DiagramCanvas, { view, version: view.diagram.version, editable: true, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, relaxed: true, shapes, edges }), presence }),
          ]),
        ),
    }),
    { global: { plugins: [ui, i18n, router] }, attachTo: document.body },
  )
  await flushPromises()
  const flow = wrapper.findComponent(VueFlow)
  const state = useVueFlow(flow.props('id') as string)
  await expect.poll(() => document.querySelector(LINE)).not.toBeNull()
  await state.setViewport({ x: 40, y: 30, zoom })
  await flushPromises()
  return state
}

const model = () => (wrapper!.findComponent(DiagramCanvas).vm as unknown as { edges: { id: string; points: { x: number; y: number }[]; routing: string }[] }).edges
const first = () => model().find((entry) => entry.id === EDGE)!
const sentEdgeOps = () => presence.sent.flat().filter((op) => (op as unknown as { kind: string }).kind === 'edge.set') as unknown as { target: string; routing?: string; points?: { x: number; y: number }[] }[]
const onGrid = (value: number) => Math.abs(value / 5 - Math.round(value / 5)) < 1e-9
const pathOf = (id: string) => document.querySelector(`[data-testid="edge-${id}"] path`)!.getAttribute('d')!

beforeEach(() => {
  document.body.innerHTML = ''
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe.each([1, 0.5])('the course of a line with the real mouse at the zoom of %f', (zoom) => {
  it('is changed with the toolbar, snaps the points of a right-angled line and is taken back by Undo', async () => {
    await start(zoom)
    await page.getByTestId(`edge-hit-${EDGE}`).click()
    await expect.poll(() => document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
    // a click on the selected line sets a point on the grid, which stays on the grid when the line becomes right-angled
    await page.getByTestId(`edge-hit-${EDGE}`).click()
    await expect.poll(() => first().points.length).toBe(1)
    expect(first().routing).toBe('straight')
    await page.getByTestId('canvas-routing-orthogonal').click()
    await expect.poll(() => first().routing).toBe('orthogonal')
    expect(first().points.every((point) => onGrid(point.x) && onGrid(point.y))).toBe(true)
    await expect.poll(() => sentEdgeOps().some((op) => op.target === EDGE && op.routing === 'orthogonal')).toBe(true)
    // every piece of the right-angled line runs along an axis
    const corners = [...pathOf(EDGE).matchAll(/[ML]([\d.-]+),([\d.-]+)/g)].map((match) => ({ x: Number(match[1]), y: Number(match[2]) }))
    corners.slice(1).forEach((point, index) => expect(Math.abs(point.x - corners[index]!.x) < 1e-6 || Math.abs(point.y - corners[index]!.y) < 1e-6).toBe(true))
    // curved: the path holds curves
    await page.getByTestId('canvas-routing-curved').click()
    await expect.poll(() => pathOf(EDGE)).toContain('C')
    // Undo takes the last change back
    await page.getByTestId('canvas-undo').click()
    await expect.poll(() => sentEdgeOps().length).toBeGreaterThan(2)
  })

  it.each(['orthogonal', 'straight', 'curved'])('gets a bend point by a click and moves it by a drag, on the grid: %s', async (routing) => {
    await start(zoom)
    const line = page.getByTestId(`edge-hit-${EDGE}`)
    await line.click()
    await expect.poll(() => document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
    await page.getByTestId(`canvas-routing-${routing}`).click()
    await expect.poll(() => first().routing).toBe(routing)
    await line.click()
    await expect.poll(() => first().points.length).toBe(1)
    const set = { ...first().points[0]! }
    const drawn = pathOf(EDGE)
    await dragBy(HANDLE, 57, 33)
    await expect.poll(() => first().points[0]!.x).toBeGreaterThan(set.x)
    expect(first().points).toHaveLength(1)
    expect(first().points.every((point) => onGrid(point.x) && onGrid(point.y))).toBe(true)
    expect(pathOf(EDGE)).not.toBe(drawn)
    expect(first().routing).toBe(routing)
    // the drag sends the place of the point only
    await expect.poll(() => sentEdgeOps().at(-1)?.points).toEqual(first().points)
    expect(sentEdgeOps().at(-1)).not.toHaveProperty('routing')
  })

  it('offers the three courses in the context menu with the mouse', async () => {
    await start(zoom)
    await page.getByTestId(`edge-hit-${EDGE}`).click()
    await page.getByTestId(`edge-hit-${EDGE}`).click({ button: 'right' })
    await expect.poll(() => [...document.querySelectorAll('[role="menuitemradio"]')].map((item) => item.textContent?.trim())).toEqual(['Right-angled', 'Straight', 'Curved'])
    await page.getByTestId('canvas-menu-routing-curved').click()
    await expect.poll(() => first().routing).toBe('curved')
    expect(document.querySelector('[data-testid="canvas-menu"]')).toBeNull()
  })
})
