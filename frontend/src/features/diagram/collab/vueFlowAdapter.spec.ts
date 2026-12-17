import { describe, expect, it } from 'vitest'
import { ptToPx } from '../state/canvasModel'
import { applyInPlace } from './apply'
import { op, diagramOf } from './testing'
import { CanvasAdapter } from './vueFlowAdapter'

// Design D4 and D7 of us-160-collaboration-spike: the mapping of the displayed state to the nodes of Vue Flow.

describe('nodes', () => {
  it('maps the displayed state to nodes in px and leaves out deleted shapes', () => {
    const state = diagramOf(2)
    applyInPlace(state, op({ kind: 'shape.delete', shapeId: 's2' }))
    const nodes = new CanvasAdapter().nodes(state)
    expect(nodes).toEqual([{ id: 's1', type: 'collab', position: { x: ptToPx(10), y: ptToPx(5) }, style: { width: '120px', height: '40px' }, data: { name: 'Entity 1' } }])
  })
})

describe('dragging', () => {
  it('keeps the dragged node at the reported position while a remote move of another shape moves that node', () => {
    const adapter = new CanvasAdapter()
    const state = diagramOf(2)
    adapter.dragStart('s1', { x: 13, y: 7 })
    adapter.dragMove('s1', { x: 100, y: 50 })
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 300, y: 300 }, 'other'))
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's2', x: 30, y: 60 }, 'other'))
    const nodes = adapter.nodes(state)
    expect(nodes.find((node) => node.id === 's1')?.position).toEqual({ x: 100, y: 50 })
    expect(nodes.find((node) => node.id === 's2')?.position).toEqual({ x: 40, y: 80 })
  })

  it('follows the displayed state after the release', () => {
    const adapter = new CanvasAdapter()
    const state = diagramOf(1)
    adapter.dragStart('s1', { x: 13, y: 7 })
    adapter.dragStop('s1', { x: 100, y: 50 })
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 75, y: 37.5 }))
    expect(adapter.nodes(state)[0]?.position).toEqual({ x: 100, y: 50 })
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 3, y: 6 }))
    expect(adapter.nodes(state)[0]?.position).toEqual({ x: 4, y: 8 })
  })

  it('creates exactly one shape.move at the release, in pt with two decimals', () => {
    const adapter = new CanvasAdapter()
    adapter.dragStart('s1', { x: 0, y: 0 })
    adapter.dragMove('s1', { x: 50, y: 20 })
    expect(adapter.dragStop('s1', { x: 100.5, y: 20 })).toEqual({ kind: 'shape.move', shapeId: 's1', x: 75.38, y: 15 })
    expect(adapter.draggedId).toBeUndefined()
    expect(adapter.dragStop('s1', { x: 100.5, y: 20 })).toBeUndefined()
  })

  it.each<[string, number, number]>([
    ['at 100000 pt', 100000 * (4 / 3), 100000],
    ['beyond 100000 pt', 100000.01 * (4 / 3) + 1000, 100000],
    ['at -100000 pt', -100000 * (4 / 3), -100000],
    ['beyond -100000 pt', -100000.01 * (4 / 3) - 1000, -100000],
  ])('the release %s becomes a move within the limit', (_title, px, pt) => {
    const adapter = new CanvasAdapter()
    adapter.dragStart('s1', { x: 0, y: 0 })
    expect(adapter.dragStop('s1', { x: px, y: 0 })).toMatchObject({ x: pt, y: 0 })
  })

  it('a remote delete of the dragged shape ends the drag and the release sends no move', () => {
    const adapter = new CanvasAdapter()
    const state = diagramOf(2)
    adapter.dragStart('s1', { x: 13, y: 7 })
    applyInPlace(state, op({ kind: 'shape.delete', shapeId: 's1' }, 'other'))
    adapter.sync(state)
    expect(adapter.draggedId).toBeUndefined()
    expect(adapter.nodes(state).map((node) => node.id)).toEqual(['s2'])
    expect(adapter.dragStop('s1', { x: 50, y: 50 })).toBeUndefined()
  })

  it('a remote delete of another shape does not end the drag', () => {
    const adapter = new CanvasAdapter()
    const state = diagramOf(2)
    adapter.dragStart('s1', { x: 13, y: 7 })
    applyInPlace(state, op({ kind: 'shape.delete', shapeId: 's2' }, 'other'))
    adapter.sync(state)
    expect(adapter.draggedId).toBe('s1')
  })
})
