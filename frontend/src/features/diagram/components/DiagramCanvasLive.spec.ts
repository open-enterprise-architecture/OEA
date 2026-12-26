import ui from '@nuxt/ui/vue-plugin'
import { useVueFlow, VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape, type DiagramApi } from '../../../test/diagrams'
import { editingSession, PEOPLE, waitingSession } from '../../../test/collaboration'
import { testRouter } from '../../../test/router'
import type { DiagramShape, DiagramView } from '../api/diagramView'
import type { AppliedOperation, DragShape, SubmitResult } from '../collab/session'
import { ptToPx } from '../state/canvasModel'
import DiagramCanvas from './DiagramCanvas.vue'
import EntityShape from './EntityShape.vue'

// spec diagram/collaboration-editing "Display of the drags of others", "Own drag keeps its shape" and "Structural changes of others without
// reload" (US-163; design D1, D3, D4, D5 of us-163-live-shape-movement)

const A = 'd1000000-0000-4000-8000-000000000001'
const B = 'd1000000-0000-4000-8000-000000000002'
const CONTAINER = 'd1000000-0000-4000-8000-000000000003'
const NESTED = 'd1000000-0000-4000-8000-000000000004'
const NEW = 'd1000000-0000-4000-8000-0000000000a1'
const NEW2 = 'd1000000-0000-4000-8000-0000000000a2'
const NEW3 = 'd1000000-0000-4000-8000-0000000000a3'
const MICHAEL = PEOPLE[1]!
const AUTHOR = { participantId: MICHAEL.participantId, personId: 2, displayName: 'Michael Meier' }
const mounted: VueWrapper[] = []

const entity = (id: number, name: string) => ({ id, name, metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false })
const base = (): DiagramShape[] => [
  shape({ id: A, entity: entity(12, 'SAP ERP'), x: 100, y: 50, width: 120, height: 40 }),
  shape({ id: B, entity: entity(13, 'Salesforce'), x: 400, y: 50, width: 120, height: 40 }),
  shape({ id: CONTAINER, entity: entity(14, 'Order Processing'), x: 10, y: 200, width: 400, height: 200 }),
  shape({ id: NESTED, entity: entity(15, 'Invoice Approval'), x: 30, y: 220, width: 100, height: 40, parentShapeId: CONTAINER }),
]
const added = (id: string, name: string, entityId: number, x = 10, y = 10, parentShapeId: string | null = null): DiagramShape => shape({ id, entity: entity(entityId, name), x, y, width: 100, height: 40, parentShapeId })

type Presence = ReturnType<typeof editingSession>

/** The view the background read returns; the other requests are answered by the fixtures of the diagram. */
function readingApi(shapes: DiagramShape[], current: { view: () => Promise<Response> | Response }) {
  const api: DiagramApi = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes })
  const state = { reads: 0 }
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    if (new URL(url, 'http://localhost').pathname === `/api/v1/views/diagrams/${diagramView().diagram.id}` && (init?.method ?? 'GET') === 'GET') {
      state.reads += 1
      return current.view()
    }
    return api(input, init)
  }) as typeof fetch
  return { fetchFn, state }
}

const json = (view: DiagramView, status = 200) => new Response(JSON.stringify(view), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })

async function mountCanvas(options: { shapes?: DiagramShape[]; presence?: Presence; editable?: boolean; read?: () => Promise<Response> | Response; edges?: ReturnType<typeof edge>[] } = {}) {
  const shapes = options.shapes ?? base()
  const presence = options.presence ?? editingSession()
  presence.state.participants.push(MICHAEL)
  // any shape is a container in the notations other than `bpmn2`
  const plain = diagramView(shapes, {}, options.edges ?? [])
  const view = { ...plain, viewpoint: { ...plain.viewpoint, notation: 'generic' as const } }
  const reader = readingApi(shapes, { view: options.read ?? (() => json(view)) })
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: options.editable ?? true, fetchFn: reader.fetchFn, presence },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, presence, reads: reader.state }
}

const model = (wrapper: VueWrapper) => wrapper.vm as unknown as { shapes: { id: string; x: number; y: number; width: number; height: number; name: string; parentEntityId?: number | null; missingMandatory: string[] }[]; saved: { id: string; x: number; y: number }[]; lines: { id: string }[] }
const flow = (wrapper: VueWrapper) => wrapper.findComponent(VueFlow)
const nodeEl = (wrapper: VueWrapper, id: string) => wrapper.find<HTMLElement>(`.vue-flow__node[data-id="${id}"]`)
const names = (wrapper: VueWrapper) => wrapper.findAllComponents(EntityShape).map((node) => node.props('data').name)

/** The place and size of a node in pt, as Vue Flow was given it. */
function placeOf(wrapper: VueWrapper, id: string) {
  const element = nodeEl(wrapper, id).element
  const match = /translate\(([-\d.]+)px, ([-\d.]+)px\)/.exec(element.style.transform)!
  return { x: Math.round((Number(match[1]) * 0.75) * 100) / 100, y: Math.round((Number(match[2]) * 0.75) * 100) / 100, width: Math.round(parseFloat(element.style.width) * 75) / 100, height: Math.round(parseFloat(element.style.height) * 75) / 100 }
}

const drag = (shape_: DragShape) => shape_
const remote = (presence: Presence, shapes: DragShape[], participantId = MICHAEL.participantId) => {
  presence.state.drags[participantId] = { shapes, at: Date.now() }
}
const applied = (op: Record<string, unknown>, serverSeq: number): AppliedOperation => ({ serverSeq, diagramVersion: serverSeq, author: AUTHOR, op })
const deliver = (presence: Presence, op: Record<string, unknown>, serverSeq: number) => presence.handlers.applied?.(applied(op, serverSeq))

const px = (pt: number) => ptToPx(pt)
const start = (wrapper: VueWrapper, id: string) => flow(wrapper).vm.$emit('node-drag-start', { node: { id } })
const moveTo = (wrapper: VueWrapper, id: string, x: number, y: number) => flow(wrapper).vm.$emit('node-drag', { node: { id, computedPosition: { x: px(x), y: px(y) } } })
const stopAt = async (wrapper: VueWrapper, id: string, x: number, y: number) => {
  flow(wrapper).vm.$emit('node-drag-stop', { node: { id, position: { x: px(x), y: px(y) }, computedPosition: { x: px(x), y: px(y) } } })
  await flushPromises()
}
const shapeData = (wrapper: VueWrapper, id: string) => wrapper.findAllComponents(EntityShape).find((node) => node.props('id') === id)!.props('data')
const keydown = (key: string) => document.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }))

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] })
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('sending the own drag', () => {
  it('sends the absolute position of a nested shape, and only the container for a moved container', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, NESTED)
    moveTo(wrapper, NESTED, 50, 240)
    expect(presence.drags).toEqual([{ shapes: [{ id: NESTED, x: 50, y: 240, width: 100, height: 40 }], immediate: false }])
    await stopAt(wrapper, NESTED, 50, 240)
    presence.drags.length = 0
    start(wrapper, CONTAINER)
    moveTo(wrapper, CONTAINER, 110, 300)
    expect(presence.drags[0]!.shapes).toEqual([{ id: CONTAINER, x: 110, y: 300, width: 400, height: 200 }])
    expect(presence.drags[0]!.shapes).toHaveLength(1)
  })

  it('sends the new x and width of a resize from the left edge, with the container position added for a nested shape', async () => {
    const { wrapper, presence } = await mountCanvas()
    const data = shapeData(wrapper, NESTED)
    data.resizeStart!()
    // relative to the container at x = 10 and y = 200: the left edge dragged 8 pt to the left; the others see the box on the grid (US-121)
    data.resizing!({ x: px(12), y: px(20), width: px(108), height: px(40) })
    expect(presence.drags[0]!.shapes).toEqual([{ id: NESTED, x: 20, y: 220, width: 110, height: 40 }])
    // a lane or pool resizes alone, whatever is nested in it
    const container = shapeData(wrapper, CONTAINER)
    container.resizeStart!()
    container.resizing!({ x: px(0), y: px(0), width: px(500), height: px(200) })
    expect(presence.drags.at(-1)!.shapes).toEqual([{ id: CONTAINER, x: 0, y: 0, width: 500, height: 200 }])
  })

  it('sends nothing for a resize that was not started, and nothing from a reader', async () => {
    const { wrapper, presence } = await mountCanvas()
    shapeData(wrapper, A).resizing!({ x: 0, y: 0, width: px(100), height: px(40) })
    expect(presence.drags).toEqual([])
    wrapper.unmount()
    const reader = await mountCanvas({ editable: false })
    start(reader.wrapper, A)
    moveTo(reader.wrapper, A, 150, 80)
    await stopAt(reader.wrapper, A, 150, 80)
    expect(reader.presence.events).toEqual([])
  })

  it('sends the last geometry, then the operations of the drop, then the end', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    await stopAt(wrapper, A, 150, 80)
    expect(presence.events).toEqual(['drag', 'drag', 'op', 'end'])
    expect(presence.drags[1]).toEqual({ shapes: [{ id: A, x: 150, y: 80, width: 120, height: 40 }], immediate: true })
    expect(presence.sent).toEqual([[{ kind: 'shape.set', target: A, x: 150, y: 80 }]])
  })

  it('sends the order drag, operations, end also for a resize', async () => {
    const { wrapper, presence } = await mountCanvas()
    const data = shapeData(wrapper, A)
    data.resizeStart!()
    data.resizing!({ x: px(100), y: px(50), width: px(150), height: px(40) })
    data.resized({ x: px(90), y: px(50), width: px(160), height: px(40) })
    await flushPromises()
    expect(presence.events).toEqual(['drag', 'drag', 'op', 'end'])
    expect(presence.drags[1]).toEqual({ shapes: [{ id: A, x: 90, y: 50, width: 160, height: 40 }], immediate: true })
    expect(presence.sent[0]).toEqual([{ kind: 'shape.set', target: A, x: 90, width: 160 }])
  })

  it('sends the end and no operation for a drop at the start position', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    await stopAt(wrapper, A, 100, 50)
    expect(presence.events).toEqual(['drag', 'drag', 'end'])
    expect(presence.sent).toEqual([])
  })

  it('sends the end at once on Escape and the drop sends no operation', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    keydown('Escape')
    expect(presence.events).toEqual(['drag', 'end'])
    // the person releases the shape: it goes back, and nothing is sent
    moveTo(wrapper, A, 140, 80)
    await stopAt(wrapper, A, 150, 80)
    expect(presence.events).toEqual(['drag', 'end'])
    expect(presence.sent).toEqual([])
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 100, y: 50 })
  })

  it.each([
    ['another key', () => keydown('Enter'), ['drag']],
    ['the blur of the window', () => window.dispatchEvent(new Event('blur')), ['drag', 'end']],
  ])('%s during a drag: the end is sent only when the gesture is lost', async (_name, act, expected) => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    act()
    expect(presence.events).toEqual(expected)
  })

  it('sends the end when edit access ends during the drag', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    presence.state.canEdit = false
    await flushPromises()
    expect(presence.events).toEqual(['drag', 'end'])
    await stopAt(wrapper, A, 150, 80)
    expect(presence.events).toEqual(['drag', 'end'])
  })

  it('sends the end after a refused drop', async () => {
    const refuse = (): SubmitResult => ({ ok: false, code: 'forbidden', target: A, index: 0, message: '' })
    const { wrapper, presence } = await mountCanvas({ presence: editingSession(refuse) })
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    await stopAt(wrapper, A, 150, 80)
    expect(presence.events).toEqual(['drag', 'drag', 'op', 'end'])
  })

  it('sends the end after a drop whose operations never get an answer, because they are sent', async () => {
    const { wrapper, presence } = await mountCanvas({ presence: waitingSession() })
    start(wrapper, A)
    moveTo(wrapper, A, 130, 70)
    await stopAt(wrapper, A, 150, 80)
    expect(presence.events).toEqual(['drag', 'drag', 'op', 'end'])
  })

  it('sends the end at once when "New parent?" opens, before any operation', async () => {
    const shapes = [
      shape({ id: A, entity: { ...entity(12, 'SAP ERP'), parentEntityId: 99 }, x: 600, y: 50, width: 120, height: 40 }),
      shape({ id: CONTAINER, entity: { ...entity(14, 'Order Processing'), childCount: 1 }, x: 10, y: 200, width: 400, height: 200 }),
    ]
    const { wrapper, presence } = await mountCanvas({ shapes })
    start(wrapper, A)
    moveTo(wrapper, A, 100, 250)
    await stopAt(wrapper, A, 100, 250)
    await vi.advanceTimersByTimeAsync(500)
    expect(document.body.querySelector('[data-testid="new-parent-dialog"]')).not.toBeNull()
    // the end does not wait for the answer of the question; the position of the drop follows as an operation
    expect(presence.events).toEqual(['drag', 'drag', 'end', 'op'])
    expect(presence.sent.flat().every((op) => op.kind === 'shape.set')).toBe(true)
  })

  it('sends nothing for a press that never moved', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    await stopAt(wrapper, A, 100, 50)
    expect(presence.events).toEqual([])
  })
})

describe('showing the drag of another participant', () => {
  const geometry = (id: string, x: number, y: number, width = 120, height = 40): DragShape => drag({ id, x, y, width, height })

  it('draws the shape at the relayed geometry with an outline in the colour of the person and changes nothing else', async () => {
    const { wrapper, presence } = await mountCanvas()
    const before = JSON.stringify([model(wrapper).shapes, model(wrapper).saved])
    remote(presence, [geometry(A, 300, 80, 150, 60)])
    await flushPromises()
    expect(placeOf(wrapper, A)).toEqual({ x: 300, y: 80, width: 150, height: 60 })
    expect(shapeData(wrapper, A).remoteDrag).toBe(true)
    expect(shapeData(wrapper, A).remoteColour).toBe(MICHAEL.colour)
    expect(wrapper.get(`[data-testid="shape-${A}"]`).attributes('data-remote-drag')).toBe('true')
    expect(wrapper.get(`[data-testid="shape-${A}"]`).attributes('style')).toContain('outline')
    expect(wrapper.get(`[data-testid="shape-${A}"]`).attributes('data-unsaved')).toBeUndefined()
    // the shown, confirmed and candidate states and the sent operations are unchanged
    expect(JSON.stringify([model(wrapper).shapes, model(wrapper).saved])).toBe(before)
    await vi.advanceTimersByTimeAsync(500)
    expect(presence.sent).toEqual([])
    expect((wrapper.vm as unknown as { sentRequests: () => unknown[] }).sentRequests()).toEqual([])
  })

  it('draws a nested shape relative to its container, and a container with everything nested in it', async () => {
    const { wrapper, presence } = await mountCanvas()
    // the geometry of a drag is absolute, and so is the place the node is drawn at
    expect(placeOf(wrapper, NESTED)).toMatchObject({ x: 30, y: 220 })
    remote(presence, [geometry(NESTED, 60, 260, 100, 40)])
    await flushPromises()
    expect(placeOf(wrapper, NESTED)).toMatchObject({ x: 60, y: 260 })
    expect(placeOf(wrapper, CONTAINER)).toMatchObject({ x: 10, y: 200 })
    delete presence.state.drags[MICHAEL.participantId]
    remote(presence, [geometry(CONTAINER, 110, 300, 400, 200)])
    await flushPromises()
    expect(placeOf(wrapper, CONTAINER)).toMatchObject({ x: 110, y: 300 })
    // the nested shape keeps its position relative to the container (20 pt, 20 pt)
    expect(placeOf(wrapper, NESTED)).toMatchObject({ x: 130, y: 320 })
    expect(model(wrapper).shapes.find((entry) => entry.id === NESTED)).toMatchObject({ x: 30, y: 220 })
  })

  it('moves the end of an edge with the shape', async () => {
    const { wrapper, presence } = await mountCanvas({ edges: [edge({ sourceShapeId: A, targetShapeId: B })] })
    const line = () => wrapper.get(`[data-testid="edge-hit-f1000000-0000-4000-8000-000000000001"]`).attributes('points') ?? wrapper.get(`[data-testid="edge-hit-f1000000-0000-4000-8000-000000000001"]`).attributes('d')
    const before = line()
    remote(presence, [geometry(A, 300, 300)])
    await flushPromises()
    expect(line()).not.toBe(before)
  })

  it('keeps the drag at 1999 ms after the last message and shows the confirmed geometry at 2000 ms', async () => {
    const { wrapper, presence } = await mountCanvas()
    remote(presence, [geometry(A, 300, 80)])
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1999)
    expect(placeOf(wrapper, A)).toMatchObject({ x: 300, y: 80 })
    await vi.advanceTimersByTimeAsync(1)
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
    expect(shapeData(wrapper, A).remoteDrag).toBe(false)
  })

  it('counts the 2000 ms from the last message: a message at 1500 ms keeps the drag until 3500 ms', async () => {
    const { wrapper, presence } = await mountCanvas()
    remote(presence, [geometry(A, 300, 80)])
    await vi.advanceTimersByTimeAsync(1500)
    remote(presence, [geometry(A, 320, 90)])
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1999)
    expect(placeOf(wrapper, A)).toMatchObject({ x: 320, y: 90 })
    await vi.advanceTimersByTimeAsync(1)
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
  })

  it('shows a timed out drag again when the person sends a new message', async () => {
    const { wrapper, presence } = await mountCanvas()
    remote(presence, [geometry(A, 300, 80)])
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
    await vi.advanceTimersByTimeAsync(10)
    remote(presence, [geometry(A, 330, 85)])
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 330, y: 85 })
  })

  it.each([
    ['the end message', (presence: Presence) => delete presence.state.drags[MICHAEL.participantId]],
    ['the participant leaving', (presence: Presence) => { delete presence.state.drags[MICHAEL.participantId]; presence.state.participants.pop() }],
  ])('ends the drag at %s', async (_name, end) => {
    const { wrapper, presence } = await mountCanvas()
    remote(presence, [geometry(A, 300, 80)])
    await flushPromises()
    end(presence)
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
  })

  it('shows the dropped geometry between the applied operation and the end, without the old one in between', async () => {
    const { wrapper, presence } = await mountCanvas()
    const seen: { x: number; y: number }[] = []
    const note = () => seen.push(placeOf(wrapper, A))
    remote(presence, [geometry(A, 300, 80)])
    await flushPromises()
    note()
    deliver(presence, { kind: 'shape.set', target: A, x: 300, y: 80 }, 5)
    await flushPromises()
    note()
    delete presence.state.drags[MICHAEL.participantId]
    await flushPromises()
    note()
    expect(seen.map((place) => `${place.x}/${place.y}`)).toEqual(['300/80', '300/80', '300/80'])
  })

  it('ignores an ID the canvas does not show and a hidden shape, and the last message wins between two people', async () => {
    const { wrapper, presence } = await mountCanvas()
    remote(presence, [geometry('d1000000-0000-4000-8000-0000000000ff', 5, 5)])
    await flushPromises()
    expect(names(wrapper)).toHaveLength(4)
    expect(placeOf(wrapper, A)).toMatchObject({ x: 100, y: 50 })
    presence.state.participants.push(PEOPLE[2]!)
    presence.state.drags[PEOPLE[2]!.participantId] = { shapes: [geometry(A, 200, 60)], at: Date.now() }
    await vi.advanceTimersByTimeAsync(10)
    remote(presence, [geometry(A, 250, 70)])
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 250, y: 70 })
    expect(shapeData(wrapper, A).remoteColour).toBe(MICHAEL.colour)
  })

  it('sets the transition class without reduced motion and leaves it out with it', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: false, media: query, addEventListener: () => undefined, removeEventListener: () => undefined }))
    const normal = await mountCanvas()
    remote(normal.presence, [geometry(A, 300, 80)])
    await flushPromises()
    expect(nodeEl(normal.wrapper, A).classes()).toContain('oea-remote-drag')
    expect(nodeEl(normal.wrapper, B).classes()).not.toContain('oea-remote-drag')
    // one canvas at a time: Vue Flow shares its store between the canvases of a page
    normal.wrapper.unmount()
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query.includes('reduce'), media: query, addEventListener: () => undefined, removeEventListener: () => undefined }))
    const reduced = await mountCanvas()
    remote(reduced.presence, [geometry(A, 300, 80)])
    await flushPromises()
    expect(placeOf(reduced.wrapper, A)).toMatchObject({ x: 300, y: 80 })
    expect(nodeEl(reduced.wrapper, A).classes()).not.toContain('oea-remote-drag')
  })

  it('does not outline a shape for a drag any more once it has ended, but for a change of someone else', async () => {
    const { wrapper, presence } = await mountCanvas()
    deliver(presence, { kind: 'shape.set', target: B, x: 420 }, 5)
    await flushPromises()
    expect(wrapper.get(`[data-testid="shape-${B}"]`).attributes('data-remote-change')).toBe('true')
    expect(wrapper.get(`[data-testid="shape-${B}"]`).attributes('data-remote-drag')).toBeUndefined()
  })
})

describe('the own drag keeps its shape', () => {
  it('ignores the remote drag and the applied geometry of the shape until the drop, then sends the own geometry', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    remote(presence, [{ id: A, x: 300, y: 300, width: 120, height: 40 }])
    deliver(presence, { kind: 'shape.set', target: A, x: 400, y: 60 }, 5)
    await flushPromises()
    expect(placeOf(wrapper, A)).toMatchObject({ x: 150, y: 80 })
    // the confirmed state took the remote geometry, the shown state did not
    expect(model(wrapper).saved.find((entry) => entry.id === A)).toMatchObject({ x: 400, y: 60 })
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 100, y: 50 })
    await stopAt(wrapper, A, 150, 80)
    expect(presence.sent).toEqual([[{ kind: 'shape.set', target: A, x: 150, y: 80 }]])
  })

  it('shows a remote drag of the shape again after the drop', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    remote(presence, [{ id: A, x: 300, y: 300, width: 120, height: 40 }])
    await flushPromises()
    await stopAt(wrapper, A, 150, 80)
    expect(placeOf(wrapper, A)).toMatchObject({ x: 300, y: 300 })
  })

  it('keeps the shape under the pointer when the nodes are made new by a change of another shape', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    deliver(presence, { kind: 'shape.set', target: B, x: 450 }, 5)
    await flushPromises()
    expect(placeOf(wrapper, B)).toMatchObject({ x: 450 })
    expect(placeOf(wrapper, A)).toMatchObject({ x: 150, y: 80 })
  })

  it('does not move what is nested in the dragged container with a remote drag of it', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, CONTAINER)
    moveTo(wrapper, CONTAINER, 60, 250)
    remote(presence, [{ id: NESTED, x: 500, y: 500, width: 100, height: 40 }])
    deliver(presence, { kind: 'shape.set', target: NESTED, x: 90 }, 5)
    await flushPromises()
    // 50 pt to the right and 50 pt down with the container, whatever the other person did to the nested shape
    expect(placeOf(wrapper, NESTED)).toMatchObject({ x: 80, y: 270 })
    expect(model(wrapper).shapes.find((entry) => entry.id === NESTED)).toMatchObject({ x: 30 })
    expect(model(wrapper).saved.find((entry) => entry.id === NESTED)).toMatchObject({ x: 90 })
  })

  it('ends the drag without an operation when another person removes the shape, and says who removed it', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    const { snapToGrid } = useVueFlow(wrapper.findComponent(VueFlow).props('id') as string)
    expect(snapToGrid.value).toBe(true)
    deliver(presence, { kind: 'shape.remove', target: A }, 5)
    await flushPromises()
    expect(presence.events).toEqual(['drag', 'end'])
    // the library does not go on snapping, although it reports no end of the drag (US-121)
    expect(snapToGrid.value).toBe(false)
    expect(wrapper.find(`[data-testid="shape-${A}"]`).exists()).toBe(false)
    expect(wrapper.get('[data-testid="canvas-notice"]').text()).toBe('Michael Meier removed this element.')
    await stopAt(wrapper, A, 150, 80)
    expect(presence.sent).toEqual([])
    expect(presence.events).toEqual(['drag', 'end'])
  })

  it('ends the drag when the entity of the shape is deleted from the repository', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    deliver(presence, { kind: 'entity.delete', target: '12', expectedVersion: 1, deleted: [12] }, 5)
    await flushPromises()
    expect(presence.events).toEqual(['drag', 'end'])
    expect(wrapper.find(`[data-testid="shape-${A}"]`).exists()).toBe(false)
    expect(wrapper.get('[data-testid="canvas-notice"]').text()).toBe('Michael Meier removed this element.')
  })

  it('does not end the drag when another shape is removed', async () => {
    const { wrapper, presence } = await mountCanvas()
    start(wrapper, A)
    moveTo(wrapper, A, 150, 80)
    deliver(presence, { kind: 'shape.remove', target: B }, 5)
    await flushPromises()
    expect(presence.events).toEqual(['drag'])
    expect(wrapper.find('[data-testid="canvas-notice"]').exists()).toBe(false)
  })
})

describe('structural changes of others without a reload', () => {
  const view = (shapes: DiagramShape[], operationSeq: number, extra: Partial<DiagramView> = {}): DiagramView => ({ ...diagramView(shapes), operationSeq, ...extra })
  const withNew = (...fresh: DiagramShape[]) => [...base(), ...fresh]
  const later = async (ms: number) => {
    await vi.advanceTimersByTimeAsync(ms)
    await flushPromises()
  }

  it('shows an added shape through one background read 250 ms later and does not reload the page', async () => {
    const { wrapper, presence, reads } = await mountCanvas({ read: () => json(view(withNew(added(NEW, 'CRM Cloud', 20)), 6)) })
    presence.viewRead = vi.fn()
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20, x: 10, y: 10, width: 100, height: 40 }, 6)
    await later(249)
    expect(reads.reads).toBe(0)
    expect(names(wrapper)).not.toContain('CRM Cloud')
    await later(1)
    expect(reads.reads).toBe(1)
    expect(names(wrapper)).toContain('CRM Cloud')
    expect(wrapper.emitted('reload')).toBeUndefined()
    expect(presence.viewRead).not.toHaveBeenCalled()
    expect(presence.state.operationSeq).toBe(0)
  })

  it('reads once for shapes added at 0 ms and 249 ms, and again for one added at 250 ms, after the first read ended', async () => {
    const results = [view(withNew(added(NEW, 'First', 20), added(NEW2, 'Second', 21)), 7), view(withNew(added(NEW, 'First', 20), added(NEW2, 'Second', 21), added(NEW3, 'Third', 22)), 8)]
    let read = 0
    const { wrapper, presence, reads } = await mountCanvas({ read: () => json(results[Math.min(read++, 1)]!) })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(249)
    deliver(presence, { kind: 'shape.add', target: NEW2, entityId: 21 }, 7)
    await later(1)
    expect(reads.reads).toBe(1)
    expect(names(wrapper)).toEqual(expect.arrayContaining(['First', 'Second']))
    deliver(presence, { kind: 'shape.add', target: NEW3, entityId: 22 }, 8)
    await later(249)
    expect(reads.reads).toBe(1)
    await later(1)
    expect(reads.reads).toBe(2)
    expect(names(wrapper)).toEqual(expect.arrayContaining(['First', 'Second', 'Third']))
  })

  it('starts the next read after the running one ended, not during it', async () => {
    let release: (() => void) | undefined
    let read = 0
    const first = view(withNew(added(NEW, 'First', 20)), 6)
    const second = view(withNew(added(NEW, 'First', 20), added(NEW2, 'Second', 21)), 8)
    const { wrapper, presence, reads } = await mountCanvas({
      read: () => (read++ === 0 ? new Promise<Response>((resolve) => (release = () => resolve(json(first)))) : json(second)),
    })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(reads.reads).toBe(1)
    deliver(presence, { kind: 'shape.add', target: NEW2, entityId: 21 }, 7)
    await later(500)
    // the first read is still running: the second waits
    expect(reads.reads).toBe(1)
    release!()
    await later(0)
    expect(reads.reads).toBe(2)
    expect(names(wrapper)).toEqual(expect.arrayContaining(['First', 'Second']))
  })

  it('keeps the selection, the open panel, the own unconfirmed move and the position of the view while it merges', async () => {
    const { wrapper, presence } = await mountCanvas({ presence: waitingSession(), read: () => json(view(withNew(added(NEW, 'CRM Cloud', 20)), 6)) })
    wrapper.get(`[data-testid="shape-${A}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await flushPromises()
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 105 })
    const panel = wrapper.find('[data-testid="entity-details"]').exists()
    const viewProp = wrapper.props('view')
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(names(wrapper)).toContain('CRM Cloud')
    expect(nodeEl(wrapper, A).classes()).toContain('selected')
    expect(wrapper.find('[data-testid="entity-details"]').exists()).toBe(panel)
    expect(model(wrapper).shapes.find((entry) => entry.id === A)).toMatchObject({ x: 105 })
    expect(placeOf(wrapper, A)).toMatchObject({ x: 105 })
    expect(wrapper.props('view')).toBe(viewProp)
    expect(wrapper.emitted('reload')).toBeUndefined()
  })

  it('applies a change that arrived while the read ran to the new shape when its number is greater than the read, and not otherwise', async () => {
    let release: (() => void) | undefined
    const result = view(withNew(added(NEW, 'CRM Cloud', 20, 10, 10), added(NEW2, 'Billing', 21, 20, 20)), 7)
    const { wrapper, presence } = await mountCanvas({ read: () => new Promise<Response>((resolve) => (release = () => resolve(json(result)))) })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 5)
    deliver(presence, { kind: 'shape.add', target: NEW2, entityId: 21 }, 6)
    await later(250)
    // 7 is in the result already; 8 is after it
    deliver(presence, { kind: 'shape.set', target: NEW, x: 99 }, 7)
    deliver(presence, { kind: 'shape.set', target: NEW2, x: 500 }, 8)
    release!()
    await later(0)
    expect(model(wrapper).shapes.find((entry) => entry.id === NEW)).toMatchObject({ x: 10 })
    expect(model(wrapper).shapes.find((entry) => entry.id === NEW2)).toMatchObject({ x: 500 })
    expect(model(wrapper).saved.find((entry) => entry.id === NEW2)).toMatchObject({ x: 500 })
  })

  it('leaves out a new shape that a buffered removal removed', async () => {
    let release: (() => void) | undefined
    const result = view(withNew(added(NEW, 'CRM Cloud', 20)), 6)
    const { wrapper, presence } = await mountCanvas({ read: () => new Promise<Response>((resolve) => (release = () => resolve(json(result)))) })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    deliver(presence, { kind: 'shape.remove', target: NEW }, 7)
    release!()
    await later(0)
    expect(names(wrapper)).not.toContain('CRM Cloud')
    expect(model(wrapper).shapes.map((entry) => entry.id)).not.toContain(NEW)
  })

  it('needs no read for a shape that a read has brought already, and merges the next change without a resync', async () => {
    const { wrapper, presence, reads } = await mountCanvas({ read: () => json(view(withNew(added(NEW, 'CRM Cloud', 20)), 6)) })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(reads.reads).toBe(1)
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    deliver(presence, { kind: 'shape.set', target: NEW, x: 77 }, 7)
    await later(500)
    expect(reads.reads).toBe(1)
    expect(model(wrapper).shapes.find((entry) => entry.id === NEW)).toMatchObject({ x: 77 })
    expect(wrapper.emitted('reload')).toBeUndefined()
  })

  it('shows an added edge and entity creations through the read, and takes the display data of the shown shapes where no own change stands', async () => {
    const renamed = base().map((entry) => (entry.id === A ? { ...entry, entity: { ...entry.entity, name: 'SAP S/4' }, missingMandatory: ['Owner'] } : entry))
    const { wrapper, presence, reads } = await mountCanvas({
      read: () => json({ ...view([...renamed, added(NEW, 'CRM Cloud', 20)], 8), edges: [edge({ id: 'f1000000-0000-4000-8000-0000000000e1', sourceShapeId: A, targetShapeId: NEW })] }),
    })
    deliver(presence, { kind: 'entity.create', target: 'k1', newEntityKey: 'k1', metatypeId: METATYPE_COMPONENT, name: 'CRM Cloud', created: { entityId: 20 } }, 6)
    deliver(presence, { kind: 'edge.add', target: 'f1000000-0000-4000-8000-0000000000e1' }, 7)
    await later(250)
    expect(reads.reads).toBe(1)
    expect(wrapper.find('[data-testid="edge-hit-f1000000-0000-4000-8000-0000000000e1"]').exists()).toBe(true)
    expect(names(wrapper)).toContain('SAP S/4')
    expect(model(wrapper).shapes.find((entry) => entry.id === A)!.missingMandatory).toEqual(['Owner'])
    expect(model(wrapper).saved.find((entry) => entry.id === A)).toMatchObject({ x: 100 })
  })

  it('keeps an own unconfirmed edit of the name and takes the name of a shape without one', async () => {
    const renamed = base().map((entry) => ({ ...entry, entity: { ...entry.entity, name: `${entry.entity.name} (read)` } }))
    const { wrapper, presence } = await mountCanvas({ read: () => json(view([...renamed, added(NEW, 'CRM Cloud', 20)], 6)) })
    flow(wrapper).vm.$emit('node-click', { node: { id: A } })
    await later(50)
    await wrapper.get('[data-testid="details-name"]').setValue('Mine')
    await flushPromises()
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(names(wrapper)).toContain('Mine')
    expect(names(wrapper)).not.toContain('SAP ERP (read)')
    expect(names(wrapper)).toContain('Salesforce (read)')
  })

  it('makes a shape the container of an existing one when the read brings the new container', async () => {
    // the child comes before its container in the read: the canvas puts the container first
    const { wrapper, presence } = await mountCanvas({ read: () => json(view([...base(), added(NEW2, 'Child', 21, 90, 40, NEW), added(NEW, 'Group', 20, 80, 30)], 6)) })
    deliver(presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 5)
    await later(250)
    const ids = model(wrapper).shapes.map((entry) => entry.id)
    expect(ids).toEqual(expect.arrayContaining([NEW, NEW2]))
    expect(ids.indexOf(NEW)).toBeLessThan(ids.indexOf(NEW2))
  })

  it('emits reload when the read fails, and when it returns nothing', async () => {
    const failing = await mountCanvas({ read: () => new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } }) })
    deliver(failing.presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(failing.wrapper.emitted('reload')).toHaveLength(1)
    const gone = await mountCanvas({ read: () => new Response('{}', { status: 404, headers: { 'Content-Type': 'application/problem+json' } }) })
    deliver(gone.presence, { kind: 'shape.add', target: NEW, entityId: 20 }, 6)
    await later(250)
    expect(gone.wrapper.emitted('reload')).toHaveLength(1)
  })

  it('merges line.add, entity.parent and entity.delete directly, without a read', async () => {
    const { wrapper, presence, reads } = await mountCanvas({ edges: [edge({ sourceShapeId: A, targetShapeId: B })] })
    deliver(presence, { kind: 'line.add', target: 'f1000000-0000-4000-8000-0000000000b1', parentShapeId: CONTAINER, childShapeId: A }, 5)
    await flushPromises()
    expect(wrapper.find('[data-testid="edge-hit-f1000000-0000-4000-8000-0000000000b1"]').exists()).toBe(true)
    deliver(presence, { kind: 'line.add', target: 'f1000000-0000-4000-8000-0000000000b1', parentShapeId: CONTAINER, childShapeId: A }, 6)
    await flushPromises()
    expect(model(wrapper).lines.filter((line) => line.id === 'f1000000-0000-4000-8000-0000000000b1')).toHaveLength(1)
    deliver(presence, { kind: 'entity.parent', target: '13', expectedVersion: 1, parentEntityId: 14 }, 7)
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === B)!.parentEntityId).toBe(14)
    deliver(presence, { kind: 'entity.parent', target: '13', expectedVersion: 2 }, 8)
    await flushPromises()
    expect(model(wrapper).shapes.find((entry) => entry.id === B)!.parentEntityId).toBeNull()
    // the entity 14 is deleted with its connection 21 and the shape nested in it is freed
    deliver(presence, { kind: 'entity.delete', target: '14', expectedVersion: 1, deleted: [14, 21] }, 9)
    await flushPromises()
    expect(names(wrapper)).toEqual(['SAP ERP', 'Salesforce', 'Invoice Approval'])
    expect(wrapper.find('[data-testid="edge-hit-f1000000-0000-4000-8000-000000000001"]').exists()).toBe(false)
    expect(model(wrapper).shapes.find((entry) => entry.id === NESTED)).toMatchObject({ x: 30, y: 220 })
    await later(1000)
    expect(reads.reads).toBe(0)
    expect(wrapper.emitted('reload')).toBeUndefined()
  })

  it('reads for an entity.parent whose new parent was created in the same message', async () => {
    const { presence, reads } = await mountCanvas()
    deliver(presence, { kind: 'entity.parent', target: '13', expectedVersion: 1, parentNewEntityKey: 'k1' }, 5)
    await later(250)
    expect(reads.reads).toBe(1)
  })

  it('does not read for the kinds that merge directly, and reads for an unknown one', async () => {
    const { presence, reads } = await mountCanvas()
    for (const [i, op] of [{ kind: 'shape.set', target: A, x: 1 }, { kind: 'edge.remove', target: 'x' }, { kind: 'line.remove', target: 'x' }, { kind: 'entity.set', target: '12', attribute: 'name', value: 'N' }].entries()) {
      deliver(presence, op, 5 + i)
    }
    await later(1000)
    expect(reads.reads).toBe(0)
    deliver(presence, { kind: 'shape.rotate', target: A }, 20)
    await later(250)
    expect(reads.reads).toBe(1)
  })

  it('takes a read for the connection IDs of an own assignment without reloading the page', async () => {
    const { wrapper, presence, reads } = await mountCanvas()
    deliver(presence, { kind: 'connection.create', target: 'k1', newConnectionKey: 'k1', metatypeId: METATYPE_COMPONENT, sourceShapeId: A, targetEntityId: 13 }, 5)
    await later(250)
    expect(reads.reads).toBe(1)
    expect(wrapper.emitted('reload')).toBeUndefined()
  })
})
