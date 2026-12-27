import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { useVueFlow, VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { commands, page, userEvent } from 'vitest/browser'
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

// Bend points set, moved and removed with the real mouse and keyboard of the browser (US-123, task 2.6 of us-123-bend-points), at the zoom of 1
// and of 0.5, in Chromium and in Firefox: pointer, focus and click events differ between the browsers.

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
  const edges = [edge()]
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

const points = () => (wrapper!.findComponent(DiagramCanvas).vm as unknown as { edges: { points: { x: number; y: number }[] }[] }).edges[0]!.points
const sentEdgeOps = () => presence.sent.flat().filter((op) => (op as unknown as { kind: string }).kind === 'edge.set')
const onGrid = (value: number) => Math.abs(value / 5 - Math.round(value / 5)) < 1e-9
const handles = () => document.querySelectorAll(`[data-testid^="edge-bend-${EDGE}-"]`).length

beforeEach(() => {
  document.body.innerHTML = ''
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe.each([1, 0.5])('a bend point handled with the real mouse and keyboard at the zoom of %f', (zoom) => {
  it('is set by the second click, moved by a drag, moved by the keyboard and removed by a click', async () => {
    await start(zoom)
    const line = page.getByTestId(`edge-hit-${EDGE}`)
    // the first click only selects
    await line.click()
    await expect.poll(() => document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
    expect(points()).toEqual([])
    expect(handles()).toBe(0)
    // the second sets a point on the grid
    await line.click()
    await expect.poll(() => points().length).toBe(1)
    expect(onGrid(points()[0]!.x)).toBe(true)
    expect(onGrid(points()[0]!.y)).toBe(true)
    await expect.poll(() => handles()).toBe(1)
    await expect.poll(() => sentEdgeOps().length).toBe(1)
    // a drag moves it on the grid and sends one change
    const from = { ...points()[0]! }
    await dragBy(HANDLE, 57, 33)
    await expect.poll(() => points()[0]!.x !== from.x).toBe(true)
    expect(onGrid(points()[0]!.x)).toBe(true)
    expect(onGrid(points()[0]!.y)).toBe(true)
    await expect.poll(() => sentEdgeOps().length).toBe(2)
    expect(points()).toHaveLength(1)
    // Tab from the line reaches the handle, the arrow key moves it by one grid line
    await (document.querySelector(LINE) as unknown as SVGElement).focus()
    await userEvent.keyboard('{Tab}')
    await expect.poll(() => document.activeElement?.getAttribute('data-testid')).toBe(`edge-bend-${EDGE}-0`)
    const moved = { ...points()[0]! }
    await userEvent.keyboard('{ArrowRight}')
    await expect.poll(() => points()[0]!.x).toBe(moved.x + 5)
    await userEvent.keyboard('{Delete}')
    await expect.poll(() => points()).toEqual([])
    await expect.poll(() => document.activeElement?.getAttribute('data-testid')).toBe(`edge-hit-${EDGE}`)
    // set again and remove by a click on the point
    await line.click()
    await expect.poll(() => points().length).toBe(1)
    await page.getByTestId(`edge-bend-${EDGE}-0`).click()
    await expect.poll(() => points()).toEqual([])
    expect(document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
  })

  it('sets one point for a double click on the line', async () => {
    await start(zoom)
    const line = page.getByTestId(`edge-hit-${EDGE}`)
    await line.click()
    await expect.poll(() => document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
    await line.dblClick()
    await expect.poll(() => points().length).toBe(1)
    // no second point follows the double click
    await new Promise((resolve) => setTimeout(resolve, 200))
    expect(points()).toHaveLength(1)
  })

  it('sets no point and does not pan when the press is on the line and the release on the pane', async () => {
    const state = await start(zoom)
    const line = page.getByTestId(`edge-hit-${EDGE}`)
    await line.click()
    await expect.poll(() => document.querySelector(`[data-testid="edge-${EDGE}"]`)?.getAttribute('data-selected')).toBe('true')
    const viewport = { ...state.viewport.value }
    await dragBy(LINE, 0, 120)
    await flushPromises()
    expect(points()).toEqual([])
    expect(state.viewport.value).toEqual(viewport)
  })
})
