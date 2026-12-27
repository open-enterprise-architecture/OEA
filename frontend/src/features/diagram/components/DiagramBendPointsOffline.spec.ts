import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { edge, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import { harness, loseConnection, mountOffline, reconnect, reset, settle, unmountAll, type Mounted, type Server } from '../../../test/offlineHarness'

// spec diagram/diagram-connections "Bend points on the grid" while offline (US-123, task 2.4 of us-123-bend-points)

const ERP = 'd1000000-0000-4000-8000-000000000001'
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const SHAPES = [
  shape({ id: ERP, x: 100, y: 50 }),
  shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50 }),
]

let server: Server
beforeEach(() => {
  server = harness().server
})
afterEach(() => {
  unmountAll()
  reset()
})

const points = (wrapper: Mounted['wrapper']) => (wrapper.vm as unknown as { edges: { points: { x: number; y: number }[] }[] }).edges[0]!.points
const hit = (wrapper: Mounted['wrapper']) => wrapper.get(`[data-testid="edge-hit-${EDGE}"]`)
const bend = (wrapper: Mounted['wrapper']) => wrapper.get(`[data-testid="edge-bend-${EDGE}-0"]`)
const edgeOps = (presence: Mounted['presence']) => presence.sent.flat().filter((op) => (op as unknown as { kind: string }).kind === 'edge.set')

async function click(wrapper: Mounted['wrapper'], x: number, y: number) {
  await hit(wrapper).trigger('pointerdown', { button: 0, clientX: x, clientY: y })
  await hit(wrapper).trigger('click', { button: 0, clientX: x, clientY: y })
  await settle()
}

describe('bend points while offline', () => {
  it('keeps a set point and a drag with many moves as one gesture each, and undoes them one at a time', async () => {
    const { wrapper, presence } = await mountOffline(server, { shapes: SHAPES, edges: [edge()] })
    await loseConnection(presence)
    await click(wrapper, 300, 100)
    await click(wrapper, 300, 100)
    expect(points(wrapper)).toHaveLength(1)
    const placed = { ...points(wrapper)[0]! }
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 300, clientY: 100 })
    for (let step = 1; step <= 20; step += 1) window.dispatchEvent(new MouseEvent('pointermove', { clientX: 300 + step * 10, clientY: 100 + step * 5 }))
    window.dispatchEvent(new MouseEvent('pointerup', { clientX: 500, clientY: 200 }))
    await bend(wrapper).trigger('click', { button: 0, clientX: 500, clientY: 200 })
    await settle()
    const dragged = { ...points(wrapper)[0]! }
    expect(dragged).not.toEqual(placed)
    expect(edgeOps(presence)).toHaveLength(0)
    // one undo takes back the drag, the next the point
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await settle()
    expect(points(wrapper)).toEqual([placed])
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await settle()
    expect(points(wrapper)).toEqual([])
    expect(wrapper.get('[data-testid="canvas-undo"]').attributes('disabled')).toBeDefined()
  })

  it('removes a point offline with a click', async () => {
    const { wrapper, presence } = await mountOffline(server, { shapes: SHAPES, edges: [edge({ points: [{ x: 250, y: 100 }] })] })
    await loseConnection(presence)
    await click(wrapper, 300, 100)
    await bend(wrapper).trigger('click', { button: 0 })
    await settle()
    expect(points(wrapper)).toEqual([])
  })

  it('sends no operation for opening, reading or replaying a diagram with points off the grid', async () => {
    const { wrapper, presence } = await mountOffline(server, { shapes: SHAPES, edges: [edge({ points: [{ x: 12.34, y: 7 }, { x: 301.1, y: 99.9 }] })] })
    await settle(40)
    expect(presence.sent).toEqual([])
    await loseConnection(presence)
    await reconnect(presence)
    await flushPromises()
    expect(presence.sent).toEqual([])
    expect(presence.replays).toEqual([])
    expect(points(wrapper)).toEqual([{ x: 12.34, y: 7 }, { x: 301.1, y: 99.9 }])
  })
})
