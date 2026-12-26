import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { commands, page } from 'vitest/browser'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { i18n, setLanguage } from '../../i18n'
import { session } from '../../shared/state/session'
import type { Me } from '../../shared/api/session'
import { editingSession } from '../../test/collaboration'
import { diagramApi, diagramView, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../../test/diagrams'
import '../../style.css'
import DiagramCanvas from '../../features/diagram/components/DiagramCanvas.vue'

// A stencil dragged with the real mouse of the browser onto the canvas (task 5.1 of us-171-stencil-list): the browser fires dragstart, dragover
// and drop itself, and the canvas must put the shape where the pointer is released, at the zoom of the canvas, in Chromium and in Firefox.

let wrapper: VueWrapper | undefined

const dragTo = (commands as unknown as { dragTo: (source: string, target: string, dx: number, dy: number) => Promise<void> }).dragTo
const SURFACE = '[data-testid="canvas-surface"]'

async function start() {
  setLanguage('en')
  await page.viewport(1400, 900)
  localStorage.clear()
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
  const shapes = [shape({ id: 'd1000000-0000-4000-8000-000000000001', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 20, y: 20 })]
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
}

const box = (selector: string) => document.querySelector(selector)!.getBoundingClientRect()
const created = () => [...document.querySelectorAll<HTMLElement>('.vue-flow__node')].filter((node) => !node.dataset.id!.endsWith('0001'))

beforeEach(() => {
  document.body.innerHTML = ''
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('a stencil dragged with the real mouse', () => {
  it.each([
    ['the zoom of 100 %', 0],
    ['a smaller zoom', -2],
    ['a larger zoom', 2],
  ])('puts the new shape where the mouse is released at %s', async (_name, zoomSteps) => {
    await start()
    for (let step = 0; step < Math.abs(zoomSteps); step += 1) {
      ;(document.querySelector(`[data-testid="canvas-zoom-${zoomSteps < 0 ? 'out' : 'in'}"]`) as HTMLElement).click()
      await flushPromises()
    }
    const surface = box(SURFACE)
    await dragTo(`[data-testid="stencil-${METATYPE_COMPONENT}"]`, SURFACE, 600, 300)
    await expect.poll(() => document.querySelector('[data-testid="stencil-popup"]')).not.toBeNull()
    expect(created()).toHaveLength(0)
    const input = document.querySelector<HTMLInputElement>('[data-testid="stencil-popup-name"]')!
    await expect.poll(() => document.activeElement).toBe(input)
    await page.getByTestId('stencil-popup-name').fill('Browser Test Entity')
    await page.getByTestId('stencil-popup-create').click()
    await expect.poll(() => created().length).toBe(1)
    const shapeBox = created()[0]!.getBoundingClientRect()
    // the center of the shape lies at the release point, 600 px and 300 px right of and below the corner of the canvas, but for the snapping of the
    // corner to the grid (US-121): at most half a grid step away on each axis, and 0.5 px for the rounding of the browser
    const step = Number(document.querySelector<SVGElement>('[data-testid="canvas-grid-thin"]')!.dataset.step)
    const offX = Math.abs(shapeBox.left + shapeBox.width / 2 - (surface.left + 600))
    const offY = Math.abs(shapeBox.top + shapeBox.height / 2 - (surface.top + 300))
    expect(offX, `x at a grid step of ${step} px`).toBeLessThanOrEqual(step / 2 + 0.5)
    expect(offY, `y at a grid step of ${step} px`).toBeLessThanOrEqual(step / 2 + 0.5)
    // and the corner lies on a drawn line, whose origin is the pan of the canvas
    const lines = document.querySelector('[data-testid="canvas-grid"] pattern')!
    const drawn = box('[data-testid="canvas-grid"]')
    const offLine = (value: number) => Math.abs(value / step - Math.round(value / step)) * step
    expect(offLine(shapeBox.left - drawn.left - Number(lines.getAttribute('x')))).toBeLessThanOrEqual(0.5)
    expect(offLine(shapeBox.top - drawn.top - Number(lines.getAttribute('y')))).toBeLessThanOrEqual(0.5)
  })

  it('opens no pop-up for a drag that is released outside the canvas', async () => {
    await start()
    await dragTo(`[data-testid="stencil-${METATYPE_COMPONENT}"]`, '[data-testid="stencil-list"]', 20, 5)
    expect(document.querySelector('[data-testid="stencil-popup"]')).toBeNull()
  })
})
