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
import { diagramApi, diagramView, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../test/diagrams'
import '../style.css'
import DiagramCanvas from '../features/diagram/components/DiagramCanvas.vue'

// A shape moved and resized with the real mouse of the browser ends on the grid of 5 pt (US-121, task 2.5 of us-121-canvas-grid), at the zoom
// of 1 and of 0.5, in Chromium and in Firefox: the library snaps the drag in px, the canvas the drop in pt, and the resizer is not snapped by the library.

let wrapper: VueWrapper | undefined

const dragBy = (commands as unknown as { dragBy: (source: string, dx: number, dy: number) => Promise<void> }).dragBy
const SHAPE = 'd1000000-0000-4000-8000-000000000001'
const NODE = `.vue-flow__node[data-id="${SHAPE}"]`

async function start(zoom: number) {
  setLanguage('en')
  await page.viewport(1400, 900)
  localStorage.clear()
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
  // the shape lies off the grid: it snaps only when it is moved or resized
  const shapes = [shape({ id: SHAPE, entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 103.3, y: 61.7, width: 121, height: 41 })]
  const view = diagramView(shapes)
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { render: () => h('div') } }] })
  await router.push('/')
  wrapper = mount(
    defineComponent({
      render: () =>
        h(UApp, null, () =>
          h('div', { style: 'width: 1300px; height: 800px; display: flex; flex-direction: column' }, [
            h(DiagramCanvas, { view, version: view.diagram.version, editable: true, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, relaxed: true, shapes }), presence: editingSession() }),
          ]),
        ),
    }),
    { global: { plugins: [ui, i18n, router] }, attachTo: document.body },
  )
  await flushPromises()
  const flow = wrapper.findComponent(VueFlow)
  const state = useVueFlow(flow.props('id') as string)
  await expect.poll(() => document.querySelector(NODE)).not.toBeNull()
  await state.setViewport({ x: 40, y: 30, zoom })
  await flushPromises()
  return state
}

const places = () => (wrapper!.findComponent(DiagramCanvas).vm as unknown as { shapes: { x: number; y: number; width: number; height: number }[] }).shapes[0]!
const onGrid = (value: number) => Math.abs(value / 5 - Math.round(value / 5)) < 1e-9

beforeEach(() => {
  document.body.innerHTML = ''
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe.each([1, 0.5])('a shape moved and resized with the real mouse at the zoom of %f', (zoom) => {
  it.each([
    [57, 33],
    [-41, 18],
    [3, -2],
  ])('ends on the grid after a move by %i and %i px', async (dx, dy) => {
    const state = await start(zoom)
    expect(state.snapToGrid.value).toBe(false)
    await dragBy(NODE, dx, dy)
    await expect.poll(() => places().x !== 103.3).toBe(true)
    const moved = places()
    expect(onGrid(moved.x)).toBe(true)
    expect(onGrid(moved.y)).toBe(true)
    // the size is not touched by a move
    expect(moved).toMatchObject({ width: 121, height: 41 })
    expect(state.snapToGrid.value).toBe(false)
  })

  it('puts all four edges on the grid when the lower right handle is dragged', async () => {
    await start(zoom)
    await page.getByTestId(`shape-${SHAPE}`).click()
    await expect.poll(() => document.querySelector(`${NODE} .vue-flow__resize-control.bottom.right`)).not.toBeNull()
    await dragBy(`${NODE} .vue-flow__resize-control.bottom.right`, 53, 29)
    await expect.poll(() => places().width !== 121).toBe(true)
    const resized = places()
    for (const value of [resized.x, resized.y, resized.width, resized.height]) expect(onGrid(value)).toBe(true)
    expect(resized.width).toBeGreaterThan(121)
  })

  it('leaves a shape off the grid alone that is pressed without a movement', async () => {
    await start(zoom)
    await page.getByTestId(`shape-${SHAPE}`).click()
    await flushPromises()
    expect(places()).toMatchObject({ x: 103.3, y: 61.7, width: 121, height: 41 })
  })
})
