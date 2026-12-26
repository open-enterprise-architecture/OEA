import ui from '@nuxt/ui/vue-plugin'
import { useVueFlow, VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, METATYPE_PROCESS, shape } from '../../../test/diagrams'
import { editingSession, presenceOf } from '../../../test/collaboration'
import { testRouter } from '../../../test/router'
import { clickStencil, dropStencil, nameInPopup } from '../../../test/stencils'
import type { DiagramShape } from '../api/diagramView'
import type { AppliedOperation } from '../collab/session'
import { ptToPx } from '../state/canvasModel'
import { GRID_STORAGE_KEY, gridPrefs, reloadGridPrefs } from '../state/gridPrefs'
import DiagramCanvas from './DiagramCanvas.vue'
import EntityShape from './EntityShape.vue'

// specs diagram/diagram-canvas "Grid of the canvas" and "Shapes snap to the grid" (US-121, design D1 to D5 of us-121-canvas-grid)

const A = 'd1000000-0000-4000-8000-000000000001'
const B = 'd1000000-0000-4000-8000-000000000002'
const CONTAINER = 'd1000000-0000-4000-8000-000000000003'
const CHILD = 'd1000000-0000-4000-8000-000000000004'
const mounted: VueWrapper[] = []

const entity = (id: number, name: string) => ({ id, name, metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false })
const px = (pt: number) => ptToPx(pt)

interface Options {
  shapes?: DiagramShape[]
  editable?: boolean
  stencils?: boolean
  interactive?: boolean
  presence?: ReturnType<typeof editingSession>
}

async function mountCanvas(options: Options = {}) {
  const shapes = options.shapes ?? [shape({ id: A, entity: entity(12, 'CRM'), x: 12, y: 13, width: 90, height: 30 })]
  const plain = diagramView(shapes)
  // any shape is a container in the notations other than `bpmn2`
  const view = { ...plain, viewpoint: { ...plain.viewpoint, notation: 'generic' as const } }
  const fetchFn = diagramApi({ relaxed: true, me: options.editable === false ? ME_DIAGRAM_READER : ME_DIAGRAM_WRITER, shapes })
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: options.editable ?? true, fetchFn, presence: options.presence ?? editingSession(), interactive: options.interactive ?? true, ...(options.stencils === undefined ? {} : { stencils: options.stencils }) },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, presence: presenceOf(wrapper) }
}

const flow = (wrapper: VueWrapper) => wrapper.findComponent(VueFlow)
const flowState = (wrapper: VueWrapper) => useVueFlow(flow(wrapper).props('id') as string)
const surface = (wrapper: VueWrapper) => wrapper.get('[data-testid="canvas-surface"]')
const gridLines = (wrapper: VueWrapper) => wrapper.find('[data-testid="canvas-grid"]')
const toggle = (wrapper: VueWrapper) => wrapper.find('[data-testid="canvas-grid-toggle"]')
const shapeData = (wrapper: VueWrapper, id: string) => wrapper.findAllComponents(EntityShape).find((node) => node.props('id') === id)!.props('data')
const model = (wrapper: VueWrapper) => wrapper.vm as unknown as { shapes: { id: string; x: number; y: number; width: number; height: number }[] }
const nodeEl = (wrapper: VueWrapper, id: string) => wrapper.get<HTMLElement>(`.vue-flow__node[data-id="${id}"]`)

/** The place of a node in pt, as Vue Flow was given it. */
function placeOf(wrapper: VueWrapper, id: string) {
  const element = nodeEl(wrapper, id).element
  const match = /translate\(([-\d.]+)px, ([-\d.]+)px\)/.exec(element.style.transform)!
  return { x: Math.round(Number(match[1]) * 75) / 100, y: Math.round(Number(match[2]) * 75) / 100 }
}

const start = (wrapper: VueWrapper, id: string) => flow(wrapper).vm.$emit('node-drag-start', { node: { id } })
const moveTo = (wrapper: VueWrapper, id: string, x: number, y: number) => flow(wrapper).vm.$emit('node-drag', { node: { id, computedPosition: { x: px(x), y: px(y) } } })
async function stopAt(wrapper: VueWrapper, id: string, x: number, y: number) {
  flow(wrapper).vm.$emit('node-drag-stop', { node: { id, position: { x: px(x), y: px(y) }, computedPosition: { x: px(x), y: px(y) } } })
  await flushPromises()
}
async function drag(wrapper: VueWrapper, id: string, x: number, y: number) {
  start(wrapper, id)
  moveTo(wrapper, id, x, y)
  await stopAt(wrapper, id, x, y)
}

async function press(wrapper: VueWrapper, key: string, init: KeyboardEventInit = {}, target: Element = surface(wrapper).element) {
  target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init }))
  await flushPromises()
}

async function select(wrapper: VueWrapper, id: string) {
  nodeEl(wrapper, id).element.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
  await flushPromises()
}

/** What the canvas sent, flattened (the gestures are sent after a short pause). */
async function sent(wrapper: VueWrapper) {
  await flushPromises()
  await new Promise((resolve) => setTimeout(resolve, 450))
  await flushPromises()
  return presenceOf(wrapper).sent.flat() as unknown as Record<string, unknown>[]
}

const kinds = (ops: Record<string, unknown>[]) => ops.map((op) => op.kind)

beforeEach(() => {
  localStorage.clear()
  reloadGridPrefs()
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
  localStorage.clear()
  reloadGridPrefs()
})

describe('the grid is shown', () => {
  it('to a person who may edit, from the first opening, with the button pressed', async () => {
    const { wrapper } = await mountCanvas()
    expect(gridLines(wrapper).exists()).toBe(true)
    expect(wrapper.find('[data-testid="canvas-grid-thin"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="canvas-grid-major"]').exists()).toBe(true)
    expect(toggle(wrapper).attributes('aria-pressed')).toBe('true')
    expect(toggle(wrapper).text()).toBe('Grid')
  })

  it('and hidden by the key G with the focus in the canvas and by the button, and kept on the device', async () => {
    const { wrapper } = await mountCanvas()
    await press(wrapper, 'g')
    expect(gridLines(wrapper).exists()).toBe(false)
    expect(toggle(wrapper).attributes('aria-pressed')).toBe('false')
    expect(localStorage.getItem(GRID_STORAGE_KEY)).toBe('{"shown":false}')
    // the next diagram opened on this device starts without lines
    const other = await mountCanvas()
    expect(gridLines(other.wrapper).exists()).toBe(false)
    expect(toggle(other.wrapper).attributes('aria-pressed')).toBe('false')
    await press(other.wrapper, 'G', { shiftKey: true })
    expect(gridLines(other.wrapper).exists()).toBe(true)
    await toggle(other.wrapper).trigger('click')
    expect(gridLines(other.wrapper).exists()).toBe(false)
    await toggle(other.wrapper).trigger('click')
    expect(gridLines(other.wrapper).exists()).toBe(true)
    expect(localStorage.getItem(GRID_STORAGE_KEY)).toBe('{"shown":true}')
  })

  it('in two canvases side by side alike', async () => {
    const first = await mountCanvas()
    const second = await mountCanvas()
    await press(first.wrapper, 'g')
    expect(gridLines(first.wrapper).exists()).toBe(false)
    expect(gridLines(second.wrapper).exists()).toBe(false)
    expect(toggle(second.wrapper).attributes('aria-pressed')).toBe('false')
  })

  it('reads the choice of an earlier visit from the device', async () => {
    localStorage.setItem(GRID_STORAGE_KEY, '{"shown":false}')
    reloadGridPrefs()
    const { wrapper } = await mountCanvas()
    expect(gridLines(wrapper).exists()).toBe(false)
  })

  it.each([
    ['Ctrl+G', { ctrlKey: true }],
    ['Alt+G', { altKey: true }],
    ['Meta+G', { metaKey: true }],
  ])('and stays as it is with %s', async (_name, init) => {
    const { wrapper } = await mountCanvas()
    await press(wrapper, 'g', init)
    expect(gridLines(wrapper).exists()).toBe(true)
    expect(gridPrefs.shown).toBe(true)
  })

  it.each([
    ['an input', () => document.createElement('input')],
    ['a text area', () => document.createElement('textarea')],
    ['a selection list', () => document.createElement('select')],
    [
      'an editable element',
      () => {
        const element = document.createElement('div')
        element.setAttribute('contenteditable', 'true')
        return element
      },
    ],
    [
      'an element inside an editable one',
      () => {
        const outer = document.createElement('div')
        outer.setAttribute('contenteditable', 'true')
        const inner = document.createElement('span')
        outer.append(inner)
        document.body.append(outer)
        return inner
      },
    ],
  ])('and stays as it is while a letter is typed in %s', async (_name, make) => {
    const { wrapper } = await mountCanvas()
    const field = make()
    surface(wrapper).element.append(field)
    await press(wrapper, 'g', {}, field)
    await press(wrapper, 'G', { shiftKey: true }, field)
    expect(gridLines(wrapper).exists()).toBe(true)
    expect(gridPrefs.shown).toBe(true)
  })

  it('and stays as it is while the name of a shape is typed', async () => {
    const { wrapper } = await mountCanvas()
    await clickStencil(wrapper, METATYPE_PROCESS)
    const input = wrapper.get('[data-testid="stencil-popup-name"]')
    await input.setValue('Gateway')
    await input.trigger('keydown', { key: 'g' })
    expect(gridLines(wrapper).exists()).toBe(true)
    expect(gridPrefs.shown).toBe(true)
  })

  it('and stays while write access is lost for a moment or changes of the offline phase are merged', async () => {
    const { wrapper, presence } = await mountCanvas()
    ;(presence.state as { canEdit: boolean }).canEdit = false
    await flushPromises()
    expect(gridLines(wrapper).exists()).toBe(true)
    expect(toggle(wrapper).exists()).toBe(true)
    ;(presence.state as { canEdit: boolean }).canEdit = true
    await flushPromises()
    expect(gridLines(wrapper).exists()).toBe(true)
  })

  it('and snapping goes on when the grid is hidden', async () => {
    const { wrapper } = await mountCanvas()
    await press(wrapper, 'g')
    await drag(wrapper, A, 302.4, 82.5)
    expect(await sent(wrapper)).toEqual([{ kind: 'shape.set', target: A, x: 300, y: 85 }])
  })
})

describe('the grid is not shown', () => {
  it('to a reader: no lines, no button, and the key G does nothing', async () => {
    const { wrapper } = await mountCanvas({ editable: false })
    expect(gridLines(wrapper).exists()).toBe(false)
    expect(toggle(wrapper).exists()).toBe(false)
    await press(wrapper, 'g')
    expect(gridPrefs.shown).toBe(true)
    expect(localStorage.getItem(GRID_STORAGE_KEY)).toBeNull()
  })

  it('in a comparison or an embedded diagram: neither interactive nor with the stencil list', async () => {
    for (const options of [{ stencils: false }, { interactive: false }, { editable: false, interactive: false }]) {
      const { wrapper } = await mountCanvas(options)
      expect(gridLines(wrapper).exists()).toBe(false)
      expect(toggle(wrapper).exists()).toBe(false)
      await press(wrapper, 'g')
      expect(gridPrefs.shown).toBe(true)
    }
  })

  it('does not toggle for an editor either when the page keeps the stencil list away', async () => {
    const { wrapper } = await mountCanvas({ stencils: false })
    await press(wrapper, 'g')
    expect(localStorage.getItem(GRID_STORAGE_KEY)).toBeNull()
  })
})

describe('moving a shape snaps it to the grid', () => {
  it.each([
    [302.4, 82.5, 300, 85],
    [302.5, 82.4, 305, 80],
    [302.49, 82.51, 300, 85],
    [-2.5, -2.51, 0, -5],
  ])('drops at (%f, %f) at (%f, %f), and the others see the same place', async (x, y, expectedX, expectedY) => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, x, y)
    // the live geometry is on the grid as well
    expect(presence.drags.at(-1)!.shapes[0]).toMatchObject({ id: A, x: expectedX, y: expectedY })
    await stopAt(wrapper, A, x, y)
    expect(presence.drags.at(-1)).toMatchObject({ shapes: [{ id: A, x: expectedX, y: expectedY, width: 90, height: 30 }], immediate: true })
    expect(await sent(wrapper)).toEqual([{ kind: 'shape.set', target: A, x: expectedX, y: expectedY }])
  })

  it('moves what is nested in a container by the same difference: it keeps its place in it', async () => {
    const { wrapper } = await mountCanvas({
      shapes: [
        shape({ id: CONTAINER, entity: entity(14, 'ERP'), x: 12, y: 12, width: 200, height: 150 }),
        shape({ id: CHILD, entity: entity(15, 'Finance'), x: 25, y: 40, width: 90, height: 30, parentShapeId: CONTAINER }),
      ],
    })
    await drag(wrapper, CONTAINER, 101, 101)
    const places = new Map(model(wrapper).shapes.map((entry) => [entry.id, entry]))
    expect(places.get(CONTAINER)).toMatchObject({ x: 100, y: 100 })
    expect(places.get(CHILD)).toMatchObject({ x: 113, y: 128 })
  })

  it('snaps the absolute position of a nested shape that is dragged inside its container', async () => {
    const { wrapper } = await mountCanvas({
      shapes: [
        shape({ id: CONTAINER, entity: entity(14, 'ERP'), x: 12, y: 12, width: 300, height: 200 }),
        shape({ id: CHILD, entity: entity(15, 'Finance'), x: 25, y: 40, width: 90, height: 30, parentShapeId: CONTAINER }),
      ],
    })
    await drag(wrapper, CHILD, 61.3, 83)
    expect(model(wrapper).shapes.find((entry) => entry.id === CHILD)).toMatchObject({ x: 60, y: 85 })
  })

  it('lets the library snap during the own drag only: from the start of the drag to its end', async () => {
    const { wrapper } = await mountCanvas()
    const state = flowState(wrapper)
    expect(state.snapToGrid.value).toBe(false)
    // 5 pt are 20/3 px
    expect(state.snapGrid.value[0]).toBeCloseTo(20 / 3)
    expect(state.snapGrid.value[1]).toBeCloseTo(20 / 3)
    start(wrapper, A)
    expect(state.snapToGrid.value).toBe(true)
    moveTo(wrapper, A, 40, 40)
    expect(state.snapToGrid.value).toBe(true)
    await stopAt(wrapper, A, 40, 40)
    expect(state.snapToGrid.value).toBe(false)
  })

  it('does not snap a reader, who cannot drag', async () => {
    const { wrapper } = await mountCanvas({ editable: false })
    start(wrapper, A)
    expect(flowState(wrapper).snapToGrid.value).toBe(false)
  })

  it('takes a drag cancelled with Escape back to the former place, off the grid as well, and sends nothing', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 12.34, y: 7, width: 90, height: 30 })] })
    start(wrapper, A)
    moveTo(wrapper, A, 200, 100)
    expect(flowState(wrapper).snapToGrid.value).toBe(true)
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    expect(flowState(wrapper).snapToGrid.value).toBe(false)
    await stopAt(wrapper, A, 200, 100)
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 12.34, y: 7 })
    expect(await sent(wrapper)).toEqual([])
    expect(presence.sent).toEqual([])
  })

  it('draws the shapes of an existing diagram at their stored place and sends nothing for opening, a press and a click', async () => {
    const { wrapper, presence } = await mountCanvas({
      shapes: [
        shape({ id: A, entity: entity(12, 'CRM'), x: 12.34, y: 7.77, width: 91.3, height: 30.2 }),
        shape({ id: B, entity: entity(13, 'ERP'), x: 301.1, y: 82.45, width: 90, height: 30 }),
      ],
    })
    expect(placeOf(wrapper, A)).toEqual({ x: 12.34, y: 7.77 })
    expect(placeOf(wrapper, B)).toEqual({ x: 301.1, y: 82.45 })
    expect(flowState(wrapper).snapToGrid.value).toBe(false)
    // a press and a click on a shape and on a handle without a movement: the library sends no drag events
    await select(wrapper, A)
    await nodeEl(wrapper, A).trigger('click')
    const data = shapeData(wrapper, A)
    data.resizeStart!()
    data.resized({ x: px(12.34), y: px(7.77), width: px(91.3), height: px(30.2) })
    await flushPromises()
    expect(await sent(wrapper)).toEqual([])
    expect(presence.sent).toEqual([])
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 12.34, y: 7.77, width: 91.3, height: 30.2 })
  })
})

describe('resizing a shape snaps all its edges', () => {
  it('to the grid: "CRM" at (12, 13) dragged at its lower right corner to (118, 61) lies at (10, 15) with 110 x 45 pt', async () => {
    const { wrapper, presence } = await mountCanvas()
    const data = shapeData(wrapper, A)
    data.resizeStart!()
    const box = { x: px(12), y: px(13), width: px(106), height: px(48) }
    data.resizing!(box)
    expect(presence.drags.at(-1)!.shapes[0]).toEqual({ id: A, x: 10, y: 15, width: 110, height: 45 })
    data.resized(box)
    expect(await sent(wrapper)).toEqual([{ kind: 'shape.set', target: A, x: 10, y: 15, width: 110, height: 45 }])
  })

  it.each([
    [2.4, 5],
    [2.5, 5],
    [7.4, 5],
    [7.5, 10],
  ])('keeps a width of %f pt at least one grid step: %f', async (width, expected) => {
    const { wrapper } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 10, y: 10, width: 90, height: 30 })] })
    const data = shapeData(wrapper, A)
    data.resizeStart!()
    data.resizing!({ x: px(10), y: px(10), width: px(width), height: px(30) })
    data.resized({ x: px(10), y: px(10), width: px(width), height: px(30) })
    await flushPromises()
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 10, width: expected })
  })

  it('keeps the width at the last valid size of 10 000 pt and the first invalid one gives the same', async () => {
    const { wrapper } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 0, y: 0, width: 90, height: 30 })] })
    for (const width of [10_000, 10_001]) {
      const data = shapeData(wrapper, A)
      data.resizeStart!()
      data.resizing!({ x: 0, y: 0, width: px(width), height: px(30) })
      data.resized({ x: 0, y: 0, width: px(width), height: px(30) })
      await flushPromises()
      expect(model(wrapper).shapes[0]).toMatchObject({ x: 0, width: 10_000 })
    }
  })

  it('changes nothing for a press on a handle without a movement, off the grid as well', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 12.34, y: 7, width: 91.3, height: 30.2 })] })
    const data = shapeData(wrapper, A)
    data.resizeStart!()
    data.resized({ x: px(12.34), y: px(7), width: px(91.3), height: px(30.2) })
    await flushPromises()
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 12.34, y: 7, width: 91.3, height: 30.2 })
    expect(await sent(wrapper)).toEqual([])
    expect(presence.drags).toEqual([])
  })

  it('snaps the box of a container, which keeps the room of what is nested in it', async () => {
    const { wrapper } = await mountCanvas({
      shapes: [
        shape({ id: CONTAINER, entity: entity(14, 'ERP'), x: 0, y: 0, width: 400, height: 200 }),
        shape({ id: CHILD, entity: entity(15, 'Finance'), x: 10, y: 30, width: 120, height: 40, parentShapeId: CONTAINER }),
      ],
    })
    const data = shapeData(wrapper, CONTAINER)
    data.resizeStart!()
    data.resizing!({ x: 0, y: 0, width: px(50), height: px(20) })
    data.resized({ x: 0, y: 0, width: px(50), height: px(20) })
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === CONTAINER)).toMatchObject({ x: 0, y: 0, width: 130, height: 70 })
    // a wider container is snapped
    const again = shapeData(wrapper, CONTAINER)
    again.resizeStart!()
    again.resizing!({ x: 0, y: 0, width: px(303), height: px(151) })
    again.resized({ x: 0, y: 0, width: px(303), height: px(151) })
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === CONTAINER)).toMatchObject({ width: 305, height: 150 })
  })
})

describe('the arrow keys go to the next line of the grid', () => {
  it('"CRM" at (7, 20): the right arrow key twice to 10 and 15, then with Shift to 25', async () => {
    const { wrapper } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 7, y: 20, width: 90, height: 30 })] })
    await select(wrapper, A)
    await press(wrapper, 'ArrowRight')
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 10, y: 20 })
    await press(wrapper, 'ArrowRight')
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 15, y: 20 })
    await press(wrapper, 'ArrowRight', { shiftKey: true })
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 25, y: 20 })
    expect(await sent(wrapper)).toEqual([
      { kind: 'shape.set', target: A, x: 10 },
      { kind: 'shape.set', target: A, x: 15 },
      { kind: 'shape.set', target: A, x: 25 },
    ])
  })

  it.each([
    ['ArrowLeft', false, { x: 7, y: 20 }, { x: 5, y: 20 }],
    ['ArrowUp', false, { x: 7, y: 22 }, { x: 7, y: 20 }],
    ['ArrowDown', true, { x: 7, y: 22 }, { x: 7, y: 25 }],
    ['ArrowRight', false, { x: 99_995, y: 0 }, { x: 100_000, y: 0 }],
    ['ArrowRight', false, { x: 100_000, y: 0 }, { x: 100_000, y: 0 }],
    ['ArrowLeft', false, { x: -100_000, y: 0 }, { x: -100_000, y: 0 }],
  ])('%s (Shift: %s) from %j goes to %j', async (key, shiftKey, from, to) => {
    const { wrapper } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), ...from, width: 90, height: 30 })] })
    await select(wrapper, A)
    await press(wrapper, key, { shiftKey })
    expect(model(wrapper).shapes[0]).toMatchObject(to)
  })

  it('does not move with the arrow keys typed in an input or without a selection', async () => {
    const { wrapper } = await mountCanvas()
    await press(wrapper, 'ArrowRight')
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 12 })
    await select(wrapper, A)
    const input = document.createElement('input')
    surface(wrapper).element.append(input)
    await press(wrapper, 'ArrowRight', {}, input)
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 12 })
  })

  it('names the new steps in the hint of the canvas', async () => {
    const { wrapper } = await mountCanvas()
    expect(wrapper.get('.sr-only').text()).toContain('next grid line of 5 pt')
    expect(wrapper.get('.sr-only').text()).toContain('Shift: to the next stronger line of 25 pt')
  })
})

describe('placing a shape puts its top left corner on the grid', () => {
  it('a stencil with the default size 90 x 30 pt dropped with its centre at (100, 51) lies at (55, 35)', async () => {
    const { wrapper } = await mountCanvas({ shapes: [] })
    // 133.33 px and 68 px are 100 pt and 51 pt
    await dropStencil(wrapper, METATYPE_PROCESS, px(100), px(51))
    await nameInPopup(wrapper, 'Dropped')
    expect(model(wrapper).shapes[0]).toMatchObject({ x: 55, y: 35, width: 90, height: 30 })
  })

  it('a stencil chosen with a click goes to the visible centre on the grid, and a second one lies 10 pt beside it, not on it', async () => {
    const { wrapper } = await mountCanvas({ shapes: [] })
    await clickStencil(wrapper, METATYPE_PROCESS)
    await nameInPopup(wrapper, 'First')
    await clickStencil(wrapper, METATYPE_PROCESS)
    await nameInPopup(wrapper, 'Second')
    const [first, second] = model(wrapper).shapes
    expect(first!.x / 5).toBe(Math.round(first!.x / 5))
    expect(first!.y / 5).toBe(Math.round(first!.y / 5))
    expect([second!.x - first!.x, second!.y - first!.y]).toEqual([10, 10])
  })
})

describe('at the limit of the canvas', () => {
  it('a shape is placed although another one has the last place, instead of searching for ever', async () => {
    const { wrapper } = await mountCanvas({ shapes: [shape({ id: A, entity: entity(12, 'CRM'), x: 100_000, y: 100_000, width: 90, height: 30 })] })
    await dropStencil(wrapper, METATYPE_PROCESS, px(100_045), px(100_015))
    await nameInPopup(wrapper, 'Last')
    expect(model(wrapper).shapes[1]).toMatchObject({ x: 100_000, y: 100_000 })
  })
})

describe('"Add existing" and "Add connected element" put the corner on the grid', () => {
  async function addExisting(wrapper: VueWrapper) {
    await wrapper.get('[data-testid="canvas-add-existing"]').trigger('click')
    await flushPromises()
    const query = document.body.querySelector<HTMLInputElement>('[data-testid="add-existing-query"]')!
    query.value = 'sap'
    query.dispatchEvent(new Event('input'))
    await vi.waitFor(() => expect(document.body.querySelector('[data-testid="add-existing-12"]')).not.toBeNull())
    document.body.querySelector<HTMLButtonElement>('[data-testid="add-existing-12"]')!.click()
    await flushPromises()
  }

  it('the entity lies on the grid, and a second one at the same visible centre lies 10 pt beside it, not on it', async () => {
    const { wrapper } = await mountCanvas({ shapes: [] })
    await addExisting(wrapper)
    const first = model(wrapper).shapes[0]!
    expect(first.x / 5).toBe(Math.round(first.x / 5))
    expect(first.y / 5).toBe(Math.round(first.y / 5))
    await addExisting(wrapper)
    const second = model(wrapper).shapes[1]!
    expect([second.x - first.x, second.y - first.y]).toEqual([10, 10])
  })
})

describe('nothing snaps without a gesture', () => {
  const off = (): DiagramShape[] => [
    shape({ id: A, entity: entity(12, 'CRM'), x: 12.34, y: 7, width: 91.3, height: 30.2 }),
    shape({ id: B, entity: entity(13, 'ERP'), x: 301.1, y: 82.45, width: 90, height: 30 }),
  ]

  it('a change of another person keeps its value as it was sent, and the own shapes off the grid', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: off() })
    const applied: AppliedOperation = { serverSeq: 5, diagramVersion: 5, author: { participantId: 'p-2', personId: 2, displayName: 'Michael Meier' }, op: { kind: 'shape.set', target: B, x: 401.7 } as never }
    presence.handlers.applied?.(applied)
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === B)).toMatchObject({ x: 401.7, y: 82.45 })
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 12.34, y: 7 })
    expect(await sent(wrapper)).toEqual([])
  })

  it('a shape moved is the only one that snaps: the others of the diagram stay where they were', async () => {
    const { wrapper } = await mountCanvas({ shapes: off() })
    await drag(wrapper, B, 303, 83)
    expect(model(wrapper).shapes.find((entry) => entry.id === B)).toMatchObject({ x: 305, y: 85 })
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 12.34, y: 7, width: 91.3, height: 30.2 })
    expect(kinds(await sent(wrapper))).toEqual(['shape.set'])
  })
})
