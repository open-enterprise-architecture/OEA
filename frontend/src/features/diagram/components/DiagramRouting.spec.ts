import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { DiagramEdge, DiagramShape } from '../api/diagramView'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { editingSession, presenceOf } from '../../../test/collaboration'
import { inBody } from '../../../test/body'
import type { AppliedOperation } from '../collab/session'
import DiagramCanvas from './DiagramCanvas.vue'

// spec diagram/diagram-connections "Course of a connection" (US-122, design D1 to D6 of us-122-connection-routing), on the canvas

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

async function mountCanvas(edges: DiagramEdge[], editable = true, presence = editingSession()) {
  const fetchFn = diagramApi({ relaxed: true, me: editable ? ME_DIAGRAM_WRITER : ME_DIAGRAM_READER, shapes: SHAPES, edges })
  const view = diagramView(SHAPES, {}, edges)
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable, fetchFn, presence },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const hit = (wrapper: VueWrapper) => wrapper.get(`[data-testid="edge-hit-${EDGE}"]`)
const model = (wrapper: VueWrapper) => (wrapper.vm as unknown as { edges: { id: string; points: { x: number; y: number }[]; routing: string }[] }).edges.find((entry) => entry.id === EDGE)!
const sentSets = (wrapper: VueWrapper) =>
  presenceOf(wrapper)
    .sent.flat()
    .map((op) => op as unknown as { kind: string; points?: unknown; routing?: string; undoOf?: number })
    .filter((op) => op.kind === 'edge.set')

async function select(wrapper: VueWrapper) {
  await hit(wrapper).trigger('pointerdown', { button: 0, clientX: 300, clientY: 100 })
  ;(hit(wrapper).element as SVGElement).focus()
  await flushPromises()
}

const stored = (routing: 'straight' | 'curved' | 'orthogonal', points: { x: number; y: number }[] = []) => edge({ routing, points })

describe('the drawn course', () => {
  it.each([
    ['straight', /^M[\d.]+,[\d.]+ L[\d.]+,[\d.]+$/],
    ['orthogonal', /^M[\d.]+,[\d.]+ L/],
    ['curved', /C/],
  ] as const)('draws a %s line with its path', async (routing, pattern) => {
    const wrapper = await mountCanvas([stored(routing, routing === 'straight' ? [] : [{ x: 300, y: 150 }])])
    expect(wrapper.get(`[data-testid="edge-${EDGE}"] path`).attributes('d')).toMatch(pattern)
  })

  it('keeps the order of the lines for Tab, whichever makes the arc', async () => {
    const lower = 'f1000000-0000-4000-8000-000000000000'
    const wrapper = await mountCanvas([stored('straight'), { ...stored('straight', [{ x: 300, y: 0 }]), id: lower }])
    const order = wrapper.findAll('[data-testid^="edge-hit-"]').map((line) => line.attributes('data-testid'))
    expect(order).toEqual([`edge-hit-${EDGE}`, `edge-hit-${lower}`])
  })

  it('gives a right-angled line only horizontal and vertical pieces', async () => {
    const wrapper = await mountCanvas([stored('orthogonal', [{ x: 300, y: 150 }])])
    const d = wrapper.get(`[data-testid="edge-${EDGE}"] path`).attributes('d')!
    const points = [...d.matchAll(/[ML]([\d.-]+),([\d.-]+)/g)].map((match) => ({ x: Number(match[1]), y: Number(match[2]) }))
    expect(points.length).toBeGreaterThan(2)
    points.slice(1).forEach((point, index) => expect(point.x === points[index]!.x || point.y === points[index]!.y).toBe(true))
  })
})

describe('the course of a line from the menu and the toolbar', () => {
  it('offers the three courses in the order right-angled, straight, curved, with the current one checked', async () => {
    const wrapper = await mountCanvas([stored('straight')])
    await select(wrapper)
    await hit(wrapper).trigger('contextmenu', { clientX: 300, clientY: 100 })
    const items = inBody().findAll('[role="menuitemradio"]')
    expect(items.map((item) => item.text())).toEqual(['Right-angled', 'Straight', 'Curved'])
    expect(items.map((item) => item.attributes('aria-checked'))).toEqual(['false', 'true', 'false'])
  })

  it('shows the courses in the toolbar of a selected line, and marks the current one pressed', async () => {
    const wrapper = await mountCanvas([stored('curved')])
    expect(wrapper.find('[data-testid="canvas-routing"]').exists()).toBe(false)
    await select(wrapper)
    expect(['orthogonal', 'straight', 'curved'].map((routing) => wrapper.get(`[data-testid="canvas-routing-${routing}"]`).attributes('aria-pressed'))).toEqual(['false', 'false', 'true'])
  })

  it('changes the course with the menu and sends one edge.set with the course only', async () => {
    const wrapper = await mountCanvas([stored('straight', [{ x: 250, y: 85 }])])
    await select(wrapper)
    await hit(wrapper).trigger('contextmenu', { clientX: 300, clientY: 100 })
    await inBody().get('[data-testid="canvas-menu-routing-curved"]').trigger('click')
    expect(model(wrapper).routing).toBe('curved')
    expect(model(wrapper).points).toEqual([{ x: 250, y: 85 }])
    await vi.waitFor(() => expect(sentSets(wrapper)).toHaveLength(1))
    expect(sentSets(wrapper)[0]).toEqual({ kind: 'edge.set', target: EDGE, routing: 'curved' })
  })

  it('snaps the bend points to the grid in the same message when the line becomes right-angled', async () => {
    const wrapper = await mountCanvas([stored('straight', [{ x: 252, y: 87 }, { x: 251, y: 86 }, { x: 330, y: 120 }])])
    await select(wrapper)
    await wrapper.get('[data-testid="canvas-routing-orthogonal"]').trigger('click')
    expect(model(wrapper).points).toEqual([{ x: 250, y: 85 }, { x: 330, y: 120 }])
    await vi.waitFor(() => expect(sentSets(wrapper)).toHaveLength(1))
    expect(sentSets(wrapper)[0]).toEqual({ kind: 'edge.set', target: EDGE, routing: 'orthogonal', points: [{ x: 250, y: 85 }, { x: 330, y: 120 }] })
  })

  it('keeps the points off the grid when the line becomes curved or straight', async () => {
    const wrapper = await mountCanvas([stored('orthogonal', [{ x: 252, y: 87 }])])
    await select(wrapper)
    await wrapper.get('[data-testid="canvas-routing-curved"]').trigger('click')
    expect(model(wrapper).points).toEqual([{ x: 252, y: 87 }])
    await vi.waitFor(() => expect(sentSets(wrapper)).toHaveLength(1))
    expect(sentSets(wrapper)[0]).toEqual({ kind: 'edge.set', target: EDGE, routing: 'curved' })
  })

  it('sends nothing for the course the line has', async () => {
    const wrapper = await mountCanvas([stored('straight')])
    await select(wrapper)
    await wrapper.get('[data-testid="canvas-routing-straight"]').trigger('click')
    expect(sentSets(wrapper)).toEqual([])
  })

  it('takes the course back with one undo, and the points with it', async () => {
    const wrapper = await mountCanvas([stored('straight', [{ x: 252, y: 87 }])], true, editingSession(() => ({ ok: true, serverSeq: 1, lastServerSeq: 1, diagramVersion: 1, old: [{ routing: 'straight', points: [{ x: 252, y: 87 }] }], created: {} })))
    await select(wrapper)
    await wrapper.get('[data-testid="canvas-routing-orthogonal"]').trigger('click')
    await vi.waitFor(() => expect(sentSets(wrapper)).toHaveLength(1))
    await vi.waitFor(() => expect(wrapper.get('[data-testid="canvas-undo"]').attributes('disabled')).toBeUndefined())
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await vi.waitFor(() => expect(sentSets(wrapper)).toHaveLength(2))
    expect(sentSets(wrapper)[1]).toMatchObject({ routing: 'straight', points: [{ x: 252, y: 87 }], undoOf: expect.any(Number) })
  })

  it('brings a removed line back with its course and its points', async () => {
    const old = { connectionId: 21, sourceShapeId: ERP, targetShapeId: CRM, points: [{ x: 250, y: 85 }], routing: 'curved' }
    const wrapper = await mountCanvas([stored('curved', [{ x: 250, y: 85 }])], true, editingSession(() => ({ ok: true, serverSeq: 4, lastServerSeq: 4, diagramVersion: 1, old: [old], created: {} })))
    const sent = () => presenceOf(wrapper).sent.flat() as unknown as { kind: string }[]
    await select(wrapper)
    await wrapper.get('[data-testid="canvas-remove"]').trigger('click')
    await vi.waitFor(() => expect(sent().map((op) => op.kind)).toEqual(['edge.remove']))
    await vi.waitFor(() => expect(wrapper.get('[data-testid="canvas-undo"]').attributes('disabled')).toBeUndefined())
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await vi.waitFor(() => expect(sent()).toHaveLength(2))
    expect(sent()[1]).toEqual({ kind: 'edge.add', target: EDGE, undoOf: 4, ...old })
  })

  it('offers a reader no change of the course', async () => {
    const wrapper = await mountCanvas([stored('straight')], false)
    await select(wrapper)
    expect(wrapper.find('[data-testid="canvas-routing"]').exists()).toBe(false)
    await hit(wrapper).trigger('contextmenu', { clientX: 300, clientY: 100 })
    expect(inBody().find('[role="menuitemradio"]').exists()).toBe(false)
  })
})

describe('changes of other persons', () => {
  const apply = async (wrapper: VueWrapper, op: Record<string, unknown>) => {
    const applied: AppliedOperation = { serverSeq: 5, diagramVersion: 5, author: AUTHOR, op: { kind: 'edge.set', target: EDGE, ...op } as never }
    presenceOf(wrapper).handlers.applied?.(applied)
    await flushPromises()
  }

  it('applies only the attribute the message names: the course keeps the points', async () => {
    const wrapper = await mountCanvas([stored('straight', [{ x: 250, y: 85 }])])
    await apply(wrapper, { routing: 'curved' })
    expect(model(wrapper)).toMatchObject({ routing: 'curved', points: [{ x: 250, y: 85 }] })
  })

  it('applies only the attribute the message names: the points keep the course', async () => {
    const wrapper = await mountCanvas([stored('curved', [{ x: 250, y: 85 }])])
    await apply(wrapper, { points: [] })
    expect(model(wrapper)).toMatchObject({ routing: 'curved', points: [] })
  })

  it('applies both attributes of one message', async () => {
    const wrapper = await mountCanvas([stored('straight')])
    await apply(wrapper, { routing: 'orthogonal', points: [{ x: 300, y: 150 }] })
    expect(model(wrapper)).toMatchObject({ routing: 'orthogonal', points: [{ x: 300, y: 150 }] })
  })
})
