import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { CANVAS_LIMITS, type DiagramEdge, type DiagramShape } from '../api/diagramView'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { editingSession, presenceOf } from '../../../test/collaboration'
import { inBody } from '../../../test/body'
import type { AppliedOperation } from '../collab/session'
import DiagramCanvas from './DiagramCanvas.vue'

// spec diagram/diagram-connections "Bend points on the grid" (US-123, design D1 to D4 of us-123-bend-points), on the canvas

const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const SHAPES: DiagramShape[] = [
  shape({ id: ERP, x: 100, y: 50 }),
  shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50 }),
]
const AUTHOR = { participantId: 'p2', personId: 2, displayName: 'Michael Meier' }

const mounted: VueWrapper[] = []
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
})

async function mountCanvas(edges: DiagramEdge[] = [edge()], editable = true, shapes: DiagramShape[] = SHAPES, presence = editingSession()) {
  const fetchFn = diagramApi({ relaxed: true, me: editable ? ME_DIAGRAM_WRITER : ME_DIAGRAM_READER, shapes, edges })
  const view = diagramView(shapes, {}, edges)
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable, fetchFn, presence },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const hit = (wrapper: VueWrapper, id = EDGE) => wrapper.get(`[data-testid="edge-hit-${id}"]`)
const bend = (wrapper: VueWrapper, index = 0, id = EDGE) => wrapper.get(`[data-testid="edge-bend-${id}-${index}"]`)
const bends = (wrapper: VueWrapper, id = EDGE) => wrapper.findAll(`[data-testid^="edge-bend-${id}-"]`)
const points = (wrapper: VueWrapper, id = EDGE) => (wrapper.vm as unknown as { edges: { id: string; points: { x: number; y: number }[] }[] }).edges.find((entry) => entry.id === id)!.points
const sentPoints = (wrapper: VueWrapper) =>
  presenceOf(wrapper)
    .sent.flat()
    .map((op) => op as unknown as { kind: string; points?: { x: number; y: number }[]; undoOf?: number })
    .filter((op) => op.kind === 'edge.set')

/** A click in the order of the browser: press, focus of the line (which selects it), release without a movement; px are 4/3 of the pt of the diagram. */
async function click(wrapper: VueWrapper, x: number, y: number, id = EDGE) {
  await hit(wrapper, id).trigger('pointerdown', { button: 0, clientX: x, clientY: y })
  ;(hit(wrapper, id).element as SVGElement).focus()
  await flushPromises()
  await hit(wrapper, id).trigger('click', { button: 0, clientX: x, clientY: y })
  await flushPromises()
}

async function selectLine(wrapper: VueWrapper) {
  await click(wrapper, 300, 100)
  expect(wrapper.get(`[data-testid="edge-${EDGE}"]`).attributes('data-selected')).toBe('true')
}

const move = (x: number, y: number) => window.dispatchEvent(new MouseEvent('pointermove', { clientX: x, clientY: y }))
async function grab(wrapper: VueWrapper, x: number, y: number, index = 0) {
  await bend(wrapper, index).trigger('pointerdown', { button: 0, clientX: x, clientY: y })
}
const release = async (x = 0, y = 0) => {
  window.dispatchEvent(new MouseEvent('pointerup', { clientX: x, clientY: y }))
  await flushPromises()
}
const keydown = (_wrapper: VueWrapper, target: ReturnType<typeof hit>, key: string, init: KeyboardEventInit = {}) =>
  target.trigger('keydown', { key, ...init }).then(() => flushPromises())

describe('setting a bend point', () => {
  it('only selects on the first click and sets a point on the grid on the second', async () => {
    const wrapper = await mountCanvas()
    await click(wrapper, 300, 100)
    expect(points(wrapper)).toEqual([])
    expect(bends(wrapper)).toHaveLength(0)
    // 203.2 px are 152.4 pt, 110 px are 82.5 pt
    await click(wrapper, 203.2, 110)
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
    expect(bends(wrapper)).toHaveLength(1)
    await vi.waitFor(() => expect(sentPoints(wrapper)).toEqual([{ kind: 'edge.set', target: EDGE, points: [{ x: 150, y: 85 }] }]))
  })

  it('sets one point for a double click on a selected line and for a double click on a line that is not selected', async () => {
    const wrapper = await mountCanvas()
    await hit(wrapper).trigger('pointerdown', { button: 0, clientX: 300, clientY: 100 })
    await hit(wrapper).trigger('click', { button: 0, clientX: 300, clientY: 100, detail: 1 })
    await hit(wrapper).trigger('pointerdown', { button: 0, clientX: 300, clientY: 100 })
    await hit(wrapper).trigger('click', { button: 0, clientX: 300, clientY: 100, detail: 2 })
    await flushPromises()
    expect(points(wrapper)).toHaveLength(1)
    await hit(wrapper).trigger('pointerdown', { button: 0, clientX: 300, clientY: 100 })
    await hit(wrapper).trigger('click', { button: 0, clientX: 300, clientY: 100, detail: 3 })
    expect(points(wrapper)).toHaveLength(1)
  })

  it('keeps a point off the grid where it is when another one is set', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 12.34, y: 7 }] })])
    await selectLine(wrapper)
    await click(wrapper, 400, 100)
    expect(points(wrapper)).toHaveLength(2)
    expect(points(wrapper)).toContainEqual({ x: 12.34, y: 7 })
  })

  it('accepts the 50th bend point and refuses the 51st with a notice', async () => {
    const many = Array.from({ length: CANVAS_LIMITS.bendPoints - 1 }, (_, index) => ({ x: 200 + index * 5, y: 500 }))
    const wrapper = await mountCanvas([edge({ points: many })])
    await selectLine(wrapper)
    await click(wrapper, 900, 100)
    expect(points(wrapper)).toHaveLength(CANVAS_LIMITS.bendPoints)
    expect(wrapper.find('[data-testid="canvas-notice"]').exists()).toBe(false)
    await click(wrapper, 700, 100)
    expect(points(wrapper)).toHaveLength(CANVAS_LIMITS.bendPoints)
    expect(wrapper.get('[data-testid="canvas-notice"]').text()).toBe('An edge has at most 50 bend points.')
  })

  it('sets no point and shows no handle for a reader', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })], false)
    await selectLine(wrapper)
    await click(wrapper, 300, 100)
    await click(wrapper, 300, 100)
    expect(points(wrapper)).toHaveLength(1)
    expect(bends(wrapper)).toHaveLength(0)
  })

  it('places a comment at the edge and sets no point when a comment is being placed', async () => {
    const wrapper = await mountCanvas()
    await selectLine(wrapper)
    // the button "Comment" takes the focus: pressing the line then focuses it, which places the comment before the click arrives
    ;(document.activeElement as HTMLElement | null)?.blur()
    ;(wrapper.vm as unknown as { commentMode: boolean }).commentMode = true
    await flushPromises()
    await click(wrapper, 300, 100)
    expect(points(wrapper)).toHaveLength(0)
    expect(wrapper.emitted('comment-at')).toHaveLength(1)
    expect(wrapper.emitted('comment-at')![0]![0]).toMatchObject({ kind: 'edge', targetId: EDGE })
  })

  it('places a comment at an edge by a click on a handle and removes no point', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    ;(wrapper.vm as unknown as { commentMode: boolean }).commentMode = true
    await bend(wrapper).trigger('click', { button: 0 })
    expect(points(wrapper)).toHaveLength(1)
    expect(wrapper.emitted('comment-at')).toHaveLength(1)
  })

  it('only selects while a note is being linked, on a selected line and on a handle', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    ;(wrapper.vm as unknown as { linkingNote: string }).linkingNote = 'n1'
    await click(wrapper, 300, 100)
    await bend(wrapper).trigger('click', { button: 0 })
    expect(points(wrapper)).toHaveLength(1)
  })
})

describe('removing a bend point', () => {
  it('removes it with a click and puts the focus on the line', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    await grab(wrapper, 400, 133)
    await release(400, 133)
    await bend(wrapper).trigger('click', { button: 0, clientX: 400, clientY: 133 })
    await flushPromises()
    expect(points(wrapper)).toEqual([])
    expect(bends(wrapper)).toHaveLength(0)
    expect(document.activeElement).toBe(hit(wrapper).element)
    expect(wrapper.get(`[data-testid="edge-${EDGE}"]`).attributes('data-selected')).toBe('true')
    await vi.waitFor(() => expect(sentPoints(wrapper)).toEqual([{ kind: 'edge.set', target: EDGE, points: [] }]))
  })

  it('removes it with "Remove bend point" in its context menu, opened with the mouse', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }, { x: 500, y: 100 }] })])
    await selectLine(wrapper)
    await bend(wrapper, 1).trigger('contextmenu', { clientX: 400, clientY: 133 })
    expect(inBody().find('[data-testid="canvas-menu-add-bend"]').exists()).toBe(false)
    await inBody().get('[data-testid="canvas-menu-remove-bend"]').trigger('click')
    await flushPromises()
    expect(points(wrapper)).toEqual([{ x: 300, y: 100 }])
    await hit(wrapper).trigger('contextmenu', { clientX: 400, clientY: 133 })
    expect(inBody().find('[data-testid="canvas-menu-remove-bend"]').exists()).toBe(false)
    expect(inBody().find('[data-testid="canvas-menu-add-bend"]').exists()).toBe(true)
  })

  it('offers "Remove bend point" in the menu that a handle opens from the keyboard, and removes the point', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    await keydown(wrapper, bend(wrapper), 'F10', { shiftKey: true })
    const entry = inBody().get('[data-testid="canvas-menu-remove-bend"]')
    expect(inBody().find('[data-testid="canvas-menu-add-bend"]').exists()).toBe(false)
    await entry.trigger('click')
    await flushPromises()
    expect(points(wrapper)).toEqual([])
    expect(inBody().find('[data-testid="canvas-menu"]').exists()).toBe(false)
    expect(document.activeElement).toBe(hit(wrapper).element)
  })
})

describe('the context menu of a line', () => {
  it('sets a bend point at the pointer with "Add bend point"', async () => {
    const wrapper = await mountCanvas()
    await hit(wrapper).trigger('contextmenu', { clientX: 203.2, clientY: 110 })
    await inBody().get('[data-testid="canvas-menu-add-bend"]').trigger('click')
    await flushPromises()
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
  })

  it('opens from the keyboard at the focused line and sets the point in the middle of the longest segment', async () => {
    const wrapper = await mountCanvas()
    const line = hit(wrapper)
    line.element.getBoundingClientRect = () => ({ left: 120, bottom: 240, top: 100, right: 300, width: 180, height: 140, x: 120, y: 100, toJSON: () => ({}) })
    await line.trigger('focus')
    await keydown(wrapper, line, 'F10', { shiftKey: true })
    const menu = inBody().get('[data-testid="canvas-menu"]')
    expect(menu.attributes('style')).toContain('left: 120px')
    expect(menu.attributes('style')).toContain('top: 240px')
    await inBody().get('[data-testid="canvas-menu-add-bend"]').trigger('click')
    await flushPromises()
    expect(points(wrapper)).toHaveLength(1)
    // the middle of the longest (here the only) segment, snapped
    expect(points(wrapper)[0]!.x % 5).toBe(0)
    expect(points(wrapper)[0]!.y % 5).toBe(0)
  })

  it('offers nothing to set a point to a reader', async () => {
    const wrapper = await mountCanvas([edge()], false)
    await hit(wrapper).trigger('contextmenu', { clientX: 300, clientY: 100 })
    expect(inBody().find('[data-testid="canvas-menu"]').exists()).toBe(true)
    expect(inBody().find('[data-testid="canvas-menu-add-bend"]').exists()).toBe(false)
  })

  it('refuses the 51st from the menu with the notice', async () => {
    const many = Array.from({ length: CANVAS_LIMITS.bendPoints }, (_, index) => ({ x: 200 + index * 5, y: 500 }))
    const wrapper = await mountCanvas([edge({ points: many })])
    await hit(wrapper).trigger('contextmenu', { clientX: 300, clientY: 100 })
    await inBody().get('[data-testid="canvas-menu-add-bend"]').trigger('click')
    await flushPromises()
    expect(points(wrapper)).toHaveLength(CANVAS_LIMITS.bendPoints)
    expect(wrapper.get('[data-testid="canvas-notice"]').text()).toBe('An edge has at most 50 bend points.')
  })
})

describe('dragging a bend point', () => {
  async function start(edges = [edge({ points: [{ x: 150, y: 85 }] })], presence = editingSession()) {
    const wrapper = await mountCanvas(edges, true, SHAPES, presence)
    await selectLine(wrapper)
    return wrapper
  }

  it('moves it from grid point to grid point, sends one change on release, and one undo returns it', async () => {
    // the server answers with the old points, from which the undo is made
    const wrapper = await start(undefined, editingSession(() => ({ ok: true, serverSeq: 1, lastServerSeq: 1, diagramVersion: 1, old: [{ points: [{ x: 150, y: 85 }] }], created: {} })))
    // 198 pt, 121 pt are 264 px and 161.33 px; the point lies at 200, 113.33 px
    await grab(wrapper, 200, 113.33)
    move(204, 113.33)
    move(230, 140)
    move(264, 161.33)
    await flushPromises()
    // the draft is drawn, the model and the server know nothing yet
    expect(bend(wrapper).attributes('transform')).toMatch(/^translate\(266\.66\d* 160\)/)
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
    expect(sentPoints(wrapper)).toEqual([])
    await release(264, 161.33)
    expect(points(wrapper)).toEqual([{ x: 200, y: 120 }])
    await vi.waitFor(() => expect(sentPoints(wrapper)).toHaveLength(1))
    expect(sentPoints(wrapper)[0]).toEqual({ kind: 'edge.set', target: EDGE, points: [{ x: 200, y: 120 }] })
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await vi.waitFor(() => expect(sentPoints(wrapper)).toHaveLength(2))
    expect(sentPoints(wrapper)[1]).toMatchObject({ points: [{ x: 150, y: 85 }], undoOf: expect.any(Number) })
  })

  it('treats a press that moves 3 px as a click and one that moves 4 px as a drag', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(203, 113)
    await release(203, 113)
    await bend(wrapper).trigger('click', { button: 0, clientX: 203, clientY: 113 })
    expect(points(wrapper)).toEqual([])
    await click(wrapper, 300, 100)

    const other = await start()
    await grab(other, 200, 113)
    move(204, 113)
    await release(204, 113)
    await bend(other).trigger('click', { button: 0, clientX: 204, clientY: 113 })
    // 204 px are 153 pt: the point is moved to 155 and not removed
    expect(points(other)).toEqual([{ x: 155, y: 85 }])
  })

  it('sends nothing when it is released where the snapped place is the stored one', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(210, 113)
    // 201 px are 150.75 pt: back on the stored place
    move(201, 114)
    await release(201, 114)
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('snaps a point off the grid that is released near its place', async () => {
    const wrapper = await start([edge({ points: [{ x: 12.34, y: 7 }] })])
    await grab(wrapper, 16.45, 9.33)
    move(25, 9.33)
    move(16.45, 9.33)
    await release(16.45, 9.33)
    expect(points(wrapper)).toEqual([{ x: 10, y: 5 }])
    await vi.waitFor(() => expect(sentPoints(wrapper)).toHaveLength(1))
  })

  it('leaves a point off the grid where it is when Escape ends the drag', async () => {
    const wrapper = await start([edge({ points: [{ x: 12.34, y: 7 }] })])
    await grab(wrapper, 16.45, 9.33)
    move(100, 100)
    await flushPromises()
    expect(bend(wrapper).attributes('transform')).not.toContain('translate(16.45')
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    await flushPromises()
    move(200, 200)
    await release(200, 200)
    expect(points(wrapper)).toEqual([{ x: 12.34, y: 7 }])
    expect(bend(wrapper).attributes('transform')).toMatch(/^translate\(16\.45/)
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('ends when the window loses the focus', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(300, 200)
    window.dispatchEvent(new Event('blur'))
    await flushPromises()
    await release(300, 200)
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('ends when the person may not edit any more', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(300, 200)
    presenceOf(wrapper).state.canEdit = false
    await flushPromises()
    await release(300, 200)
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }])
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('ends with the change of another person, who wins', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(300, 200)
    const applied: AppliedOperation = { serverSeq: 5, diagramVersion: 5, author: AUTHOR, op: { kind: 'edge.set', target: EDGE, points: [{ x: 150, y: 85 }, { x: 500, y: 85 }] } as never }
    presenceOf(wrapper).handlers.applied?.(applied)
    await flushPromises()
    await release(300, 200)
    expect(points(wrapper)).toEqual([{ x: 150, y: 85 }, { x: 500, y: 85 }])
    expect(sentPoints(wrapper)).toEqual([])
    expect(bends(wrapper)).toHaveLength(2)
  })

  it('ends when the edge is removed by another person', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(300, 200)
    presenceOf(wrapper).handlers.applied?.({ serverSeq: 6, diagramVersion: 6, author: AUTHOR, op: { kind: 'edge.remove', target: EDGE } as never })
    await flushPromises()
    await release(300, 200)
    expect(wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(false)
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('moves a point to the limit of the position and no further', async () => {
    const wrapper = await start()
    await grab(wrapper, 200, 113)
    move(200_000, 113)
    await release(200_000, 113)
    expect(points(wrapper)).toEqual([{ x: 100_000, y: 85 }])
  })
})

describe('the keyboard', () => {
  it('moves a point by one grid line and removes it with Delete, keeping the edge', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 152, y: 85 }] })])
    await selectLine(wrapper)
    const handle = bend(wrapper)
    await keydown(wrapper, handle, 'ArrowRight')
    expect(points(wrapper)).toEqual([{ x: 155, y: 85 }])
    await keydown(wrapper, handle, 'ArrowDown', { shiftKey: true })
    expect(points(wrapper)).toEqual([{ x: 155, y: 100 }])
    await vi.waitFor(() => expect(sentPoints(wrapper)).toHaveLength(2))
    await keydown(wrapper, handle, 'Delete')
    expect(points(wrapper)).toEqual([])
    expect(wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(true)
    expect(document.activeElement).toBe(hit(wrapper).element)
  })

  it('does not move a point at the limit and sends nothing', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 100_000, y: 0 }] })])
    await selectLine(wrapper)
    await keydown(wrapper, bend(wrapper), 'ArrowRight')
    expect(points(wrapper)).toEqual([{ x: 100_000, y: 0 }])
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(sentPoints(wrapper)).toEqual([])
  })

  it('lets Ctrl+Delete on a handle start the deletion of the connection from the repository', async () => {
    const fetchFn = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: [edge({ points: [{ x: 300, y: 100 }] })] })
    const view = diagramView(SHAPES, {}, [edge({ points: [{ x: 300, y: 100 }] })])
    const wrapper = mount(DiagramCanvas, { props: { view, version: view.diagram.version, editable: true, canDelete: true, fetchFn, presence: editingSession() }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await selectLine(wrapper)
    await keydown(wrapper, bend(wrapper), 'Delete', { ctrlKey: true })
    await vi.waitFor(() => expect(document.body.querySelector('[data-testid="repository-delete-dialog"]')).not.toBeNull())
    expect(points(wrapper)).toHaveLength(1)
  })

  it('does not scroll the page with the arrow keys', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    const event = new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true, cancelable: true })
    bend(wrapper).element.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(true)
  })

  it('removes the edge from the diagram with Delete on the line, as before', async () => {
    const wrapper = await mountCanvas([edge({ points: [{ x: 300, y: 100 }] })])
    await selectLine(wrapper)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'Delete' })
    expect(wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(false)
  })
})

describe('a connection of a shape to itself', () => {
  it('keeps its loop of three points, snapped, when a point is set', async () => {
    const loop = edge({ sourceShapeId: ERP, targetShapeId: ERP })
    const wrapper = await mountCanvas([loop])
    await click(wrapper, 400, 100)
    await click(wrapper, 400, 100)
    expect(points(wrapper)).toHaveLength(4)
    for (const point of points(wrapper)) {
      expect(Math.abs(point.x % 5)).toBe(0)
      expect(Math.abs(point.y % 5)).toBe(0)
    }
  })
})
