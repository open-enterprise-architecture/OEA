import { describe, expect, it } from 'vitest'
import type { WireOperation } from '../collab/session'
import type { UndoEntry } from '../collab/undo'
import type { CanvasShape } from '../state/canvasModel'
import type { CanvasEdge } from '../state/edgeModel'
import { applyInverse, removeEntity } from './localChanges'
import type { ShownState } from './offlineContent'

// design D9 and D10 of us-164-offline-diagram-editing: the local deletion of an entity and the inverse of a confirmed gesture applied to the shown state

const shape = (id: string, entityId: number, extra: Partial<CanvasShape> = {}): CanvasShape => ({ id, entityId, name: `E${entityId}`, metatypeId: 'm', x: 10, y: 20, width: 100, height: 40, missingMandatory: [], ...extra })
const edge = (id: string, source: string, target: string, connectionId?: number): CanvasEdge => ({ id, connectionId, name: 'c', metatypeId: 'm', sourceShapeId: source, targetShapeId: target, points: [], routing: 'straight', missingMandatory: [] })

function state(): ShownState {
  return {
    shapes: [shape('a', 1), shape('b', 2, { parentEntityId: 1, parentShapeId: 'a' }), shape('c', 3)],
    edges: [edge('e1', 'a', 'c', 50), edge('e2', 'c', 'c', 51)],
    lines: [{ id: 'l1', parentShapeId: 'a', childShapeId: 'b' }],
    edits: { 1: { version: 2, name: 'New', properties: {} }, 3: { version: 1, properties: {} } },
    parents: { 1: { version: 2, parent: null } },
    assignmentEdits: { added: [], removed: [], created: [] },
    nEdits: { added: [], removed: [] },
    incomplete: {},
    kept: [],
  } as unknown as ShownState
}

const entry = (inverse: unknown[], extra: Partial<UndoEntry> = {}): UndoEntry => ({ inverse: inverse as WireOperation[], ...extra })

describe('removeEntity', () => {
  it('takes the entity, its known children, their edges, lines and edits, and returns them', () => {
    const { state: next, taken } = removeEntity(state(), 1)
    expect(next.shapes.map((s) => s.id)).toEqual(['c'])
    expect(next.edges.map((e) => e.id)).toEqual(['e2'])
    expect(next.lines).toEqual([])
    expect(next.edits).toEqual({ 3: { version: 1, properties: {} } })
    expect(next.parents).toEqual({})
    expect(taken.shapes.map((s) => s.id)).toEqual(['a', 'b'])
    expect(taken.edges.map((e) => e.id)).toEqual(['e1'])
    expect(taken.lines).toHaveLength(1)
    expect(taken.edit).toEqual({ version: 2, name: 'New', properties: {} })
  })

  it('takes also the edges whose connection is the entity', () => {
    const { state: next, taken } = removeEntity(state(), 51)
    expect(taken.shapes).toEqual([])
    expect(taken.edges.map((e) => e.id)).toEqual(['e2'])
    expect(next.edges.map((e) => e.id)).toEqual(['e1'])
  })

  it('changes nothing for an entity that is not shown', () => {
    const { state: next, taken } = removeEntity(state(), 99)
    expect(next.shapes).toHaveLength(3)
    expect(taken.shapes).toEqual([])
  })

  it('frees a shape nested in a removed container that belongs to another entity', () => {
    const base = state()
    base.shapes.push(shape('d', 4, { parentShapeId: 'a' }))
    const { state: next } = removeEntity(base, 1)
    expect(next.shapes.find((s) => s.id === 'd')?.parentShapeId).toBeUndefined()
  })
})

describe('applyInverse', () => {
  it('sets the geometry back with shape.set', () => {
    const result = applyInverse(state(), entry([{ kind: 'shape.set', target: 'a', x: 1, y: 2, width: 3, height: 4 }]))
    expect(result.ok && result.state.shapes[0]).toMatchObject({ x: 1, y: 2, width: 3, height: 4 })
  })

  it('sets back parent, collapsed and orientation, and clears them', () => {
    const base = state()
    base.shapes[0] = shape('a', 1, { collapsed: true, orientation: 'vertical', parentShapeId: 'c' })
    const result = applyInverse(base, entry([{ kind: 'shape.set', target: 'a', parentShapeId: null, collapsed: false, orientation: 'horizontal' }]))
    expect(result.ok && result.state.shapes[0]).toMatchObject({ parentShapeId: undefined, collapsed: undefined, orientation: undefined })
  })

  it('sets back the bend points of an edge', () => {
    const result = applyInverse(state(), entry([{ kind: 'edge.set', target: 'e1', points: [{ x: 1, y: 1 }] }]))
    expect(result.ok && result.state.edges[0]!.points).toEqual([{ x: 1, y: 1 }])
  })

  it('sets back only the course of an edge and keeps its points (US-122)', () => {
    const withPoints = { ...state(), edges: [{ ...state().edges[0]!, points: [{ x: 3, y: 3 }], routing: 'curved' as const }] }
    const result = applyInverse(withPoints, entry([{ kind: 'edge.set', target: 'e1', routing: 'orthogonal' }]))
    expect(result.ok && result.state.edges[0]).toMatchObject({ routing: 'orthogonal', points: [{ x: 3, y: 3 }] })
  })

  it('sets back both attributes of an edge when the inverse names both (US-122)', () => {
    const result = applyInverse(state(), entry([{ kind: 'edge.set', target: 'e1', routing: 'curved', points: [{ x: 2, y: 2 }] }]))
    expect(result.ok && result.state.edges[0]).toMatchObject({ routing: 'curved', points: [{ x: 2, y: 2 }] })
  })

  it.each([
    ['name', 'Old', { name: 'Old' }],
    ['description', 'Text', { description: 'Text' }],
    ['value:p1', 'v', { properties: { p1: 'v' } }],
  ])('sets back entity attribute %s', (attribute, value, expected) => {
    const result = applyInverse(state(), entry([{ kind: 'entity.set', target: '3', attribute, value }]))
    expect(result.ok && result.state.edits[3]).toMatchObject(expected)
  })

  it('sets back the parent of an entity', () => {
    const result = applyInverse(state(), entry([{ kind: 'entity.parent', target: '3', parentEntityId: 1 }]))
    expect(result.ok && result.state.parents[3]!.parent).toEqual({ entityId: 1 })
  })

  it('removes a shape with its edges and lines and frees the children (undo of an add)', () => {
    const result = applyInverse(state(), entry([{ kind: 'shape.remove', target: 'a' }]))
    expect(result.ok && result.state.shapes.map((s) => s.id)).toEqual(['b', 'c'])
    expect(result.ok && result.state.shapes[0]!.parentShapeId).toBeUndefined()
    expect(result.ok && result.state.edges.map((e) => e.id)).toEqual(['e2'])
    expect(result.ok && result.state.lines).toEqual([])
  })

  it('removes an edge and a line', () => {
    const result = applyInverse(state(), entry([{ kind: 'edge.remove', target: 'e1' }, { kind: 'line.remove', target: 'l1' }]))
    expect(result.ok && result.state.edges.map((e) => e.id)).toEqual(['e2'])
    expect(result.ok && result.state.lines).toEqual([])
  })

  it('brings back what the gesture removed, once', () => {
    const base = state()
    const removed = { shapes: [shape('z', 9)], edges: [edge('ez', 'z', 'c')], lines: [{ id: 'lz', parentShapeId: 'z', childShapeId: 'c' }] }
    const inverse = [{ kind: 'shape.add', target: 'z' }, { kind: 'edge.add', target: 'ez' }, { kind: 'line.add', target: 'lz' }]
    const once = applyInverse(base, entry(inverse, { removed }))
    expect(once.ok && once.state.shapes.map((s) => s.id)).toContain('z')
    const twice = applyInverse((once as { state: ShownState }).state, entry(inverse, { removed }))
    expect(twice.ok && twice.state.shapes.filter((s) => s.id === 'z')).toHaveLength(1)
    expect(twice.ok && twice.state.edges.filter((e) => e.id === 'ez')).toHaveLength(1)
  })

  it.each(['shape.add', 'edge.add', 'line.add'])('refuses %s without the removed data', (kind) => {
    expect(applyInverse(state(), entry([{ kind, target: 'z' }]))).toEqual({ ok: false, reason: 'cannot-undo' })
  })

  it('removes an own creation locally and keeps it as entity.delete with undoOf', () => {
    const result = applyInverse(state(), entry([{ kind: 'entity.delete', target: '3', undoOf: 42 }]))
    expect(result.ok && result.state.shapes.map((s) => s.id)).toEqual(['a', 'b'])
    expect(result.ok && result.kept).toMatchObject({ kind: 'undo-creation', entityId: 3, name: 'E3', undoOf: 42 })
    expect(result.ok && result.kept?.shapes).toHaveLength(1)
  })

  it('refuses a blocked entry (a confirmed deletion from the repository) and an unknown operation, and changes nothing', () => {
    const base = state()
    expect(applyInverse(base, { inverse: [], blocked: true })).toEqual({ ok: false, reason: 'cannot-undo' })
    expect(applyInverse(base, entry([{ kind: 'something.else', target: 'a' }]))).toEqual({ ok: false, reason: 'cannot-undo' })
    expect(base.shapes).toHaveLength(3)
  })
})

describe('applyInverse of notes (US-165)', () => {
  const note = { id: 'n1', text: 'Check', color: 'yellow', hiddenInExport: false, x: 1, y: 2, width: 160, height: 100, z: 0, links: ['a'] }
  const withNotes = (): ShownState => ({ ...state(), notes: [note as never] })

  it('restores the colour, removes an added note and brings a removed note back', () => {
    const set = applyInverse({ ...withNotes(), notes: [{ ...note, color: 'blue' } as never] }, entry([{ kind: 'note.set', target: 'n1', color: 'yellow' }]))
    expect(set.ok && set.state.notes?.[0]?.color).toBe('yellow')
    const removed = applyInverse(withNotes(), entry([{ kind: 'note.remove', target: 'n1' }]))
    expect(removed.ok && removed.state.notes).toEqual([])
    const added = applyInverse({ ...withNotes(), notes: [] }, entry([{ kind: 'note.add', target: 'n1', text: 'Check', color: 'yellow', hiddenInExport: false, x: 1, y: 2, width: 160, height: 100, z: 0 }, { kind: 'note.link', target: 'n1', shapeId: 'a' }]))
    expect(added.ok && added.state.notes?.[0]).toMatchObject({ id: 'n1', links: ['a'] })
  })

  it('links and unlinks', () => {
    const unlinked = applyInverse(withNotes(), entry([{ kind: 'note.unlink', target: 'n1', shapeId: 'a' }]))
    expect(unlinked.ok && unlinked.state.notes?.[0]?.links).toEqual([])
    const linked = applyInverse(withNotes(), entry([{ kind: 'note.link', target: 'n1', shapeId: 'c' }]))
    expect(linked.ok && linked.state.notes?.[0]?.links).toEqual(['a', 'c'])
  })
})