import { describe, expect, it } from 'vitest'
import { createUndoStack, inverseOf, MAX_UNDO } from './undo'
import type { WireOperation } from './session'

const ack = (serverSeq: number, old: unknown[]) => ({ ok: true as const, serverSeq, lastServerSeq: serverSeq + old.length - 1, diagramVersion: 2, old, created: {} })
const move = (target: string, x: number) => ({ kind: 'shape.set', target, x }) as unknown as WireOperation

describe('inverseOf', () => {
  it('sets a moved shape back to its old position and names the operation it undoes', () => {
    expect(inverseOf({ kind: 'shape.set', target: 's1', x: 50 }, { x: 10 }, 7)).toEqual({ kind: 'shape.set', target: 's1', x: 10, undoOf: 7 })
  })

  it.each([
    [{ routing: 'curved' }, { routing: 'straight', points: [{ x: 1, y: 1 }] }, { routing: 'straight' }],
    [{ points: [] }, { routing: 'straight', points: [{ x: 1, y: 1 }] }, { points: [{ x: 1, y: 1 }] }],
    [{ points: [], routing: 'curved' }, { routing: 'straight', points: [{ x: 1, y: 1 }] }, { routing: 'straight', points: [{ x: 1, y: 1 }] }],
  ])('names for an edge only the attributes the operation set (US-122): %j', (op, old, expected) => {
    expect(inverseOf({ kind: 'edge.set', target: 'e1', ...op }, old, 4)).toEqual({ kind: 'edge.set', target: 'e1', undoOf: 4, ...expected })
  })

  it('restores the old name of a renamed entity', () => {
    expect(inverseOf({ kind: 'entity.set', target: '5', attribute: 'name', value: 'B' }, { name: 'A' }, 3)).toMatchObject({
      kind: 'entity.set',
      attribute: 'name',
      value: 'A',
      undoOf: 3,
    })
  })

  it.each([
    ['shape.add', 'shape.remove'],
    ['edge.add', 'edge.remove'],
    ['line.add', 'line.remove'],
    ['shape.remove', 'shape.add'],
  ])('undoes %s with %s', (kind, expected) => {
    expect(inverseOf({ kind, target: 't' }, {}, 1)).toMatchObject({ kind: expected, target: 't', undoOf: 1 })
  })

  it('adds a removed edge again with all it had, its course included (US-122)', () => {
    const old = { connectionId: 9, sourceShapeId: 'a', targetShapeId: 'b', points: [{ x: 5, y: 10 }], routing: 'curved' }
    expect(inverseOf({ kind: 'edge.remove', target: 'e1' }, old, 6)).toEqual({ kind: 'edge.add', target: 'e1', undoOf: 6, ...old })
  })

  it('adds a removed hierarchy line again between its shapes', () => {
    const old = { parentShapeId: 'a', childShapeId: 'b' }
    expect(inverseOf({ kind: 'line.remove', target: 'l1' }, old, 6)).toEqual({ kind: 'line.add', target: 'l1', undoOf: 6, ...old })
  })

  it('has no inverse for a deletion from the repository', () => {
    expect(inverseOf({ kind: 'entity.delete', target: '5' }, {}, 1)).toBeUndefined()
  })
})

describe('the undo stack', () => {
  it('keeps the inverse of a batch in reverse order with the numbers of its operations', () => {
    const stack = createUndoStack()
    stack.record([move('a', 5), move('b', 6)], ack(10, [{ x: 1 }, { x: 2 }]))
    expect(stack.peek()?.inverse).toEqual([
      { kind: 'shape.set', target: 'b', x: 2, undoOf: 11 },
      { kind: 'shape.set', target: 'a', x: 1, undoOf: 10 },
    ])
  })

  it('does not keep a gesture with an operation that cannot be undone', () => {
    const stack = createUndoStack()
    stack.record([{ kind: 'entity.delete', target: '5' } as unknown as WireOperation], ack(1, [{}]))
    expect(stack.size()).toBe(0)
  })

  it('keeps the last 100 gestures: the 100th is kept and the 101st drops the first', () => {
    const stack = createUndoStack()
    for (let index = 1; index <= MAX_UNDO; index++) {
      stack.record([move('a', index)], ack(index, [{ x: 0 }]))
    }
    expect(stack.size()).toBe(100)
    stack.record([move('a', 101)], ack(101, [{ x: 0 }]))
    expect(stack.size()).toBe(100)
    expect(stack.peek()?.inverse[0]).toMatchObject({ undoOf: 101 })
  })

  it('drops the last gesture', () => {
    const stack = createUndoStack()
    stack.record([move('a', 5)], ack(1, [{ x: 0 }]))
    expect(stack.drop()).toBeDefined()
    expect(stack.peek()).toBeUndefined()
  })
})

describe('the undo of a shape removal with note links (US-165)', () => {
  it('adds the shape again and links the notes that pointed to it, each undoing the removal', () => {
    const stack = createUndoStack()
    const cascade = { shapes: [], edges: [], lines: [], noteLinks: [{ noteId: 'n1', shapeId: 's1' }, { noteId: 'n2', shapeId: 's1' }] }
    stack.record([{ kind: 'shape.remove', target: 's1' } as unknown as WireOperation], ack(10, [{ cascade }]))
    expect(stack.peek()?.inverse).toEqual([
      { kind: 'shape.add', target: 's1', undoOf: 10 },
      { kind: 'note.link', target: 'n1', shapeId: 's1', undoOf: 10 },
      { kind: 'note.link', target: 'n2', shapeId: 's1', undoOf: 10 },
    ])
  })

  it('adds only the shape when no note pointed to it', () => {
    const stack = createUndoStack()
    stack.record([{ kind: 'shape.remove', target: 's1' } as unknown as WireOperation], ack(10, [{ cascade: { shapes: [], edges: [], lines: [], noteLinks: [] } }]))
    expect(stack.peek()?.inverse).toEqual([{ kind: 'shape.add', target: 's1', undoOf: 10 }])
  })
})
