import { describe, expect, it } from 'vitest'
import { applyInPlace, applyOperation, sameState, visibleShapes } from './apply'
import { diagramOf, op } from './testing'
import type { Operation } from './operations'

// Spec diagram/collaboration-operations, requirements "Operations of a co-edited diagram" and "Application in server order"
// (design D2 and D7 of us-160-collaboration-spike).

describe('applying one operation', () => {
  it('shape.add sets the whole shape', () => {
    const { state, dropped } = applyOperation(diagramOf(2, 1), op({ kind: 'shape.add', shapeId: 'n1', entityId: 3, x: 1, y: 2, width: 40, height: 20 }))
    expect(dropped).toBeUndefined()
    expect(state.shapes.get('n1')).toEqual({ id: 'n1', entityId: 3, x: 1, y: 2, width: 40, height: 20, deleted: false })
  })

  it('shape.move sets the position as one attribute and keeps the size', () => {
    const { state } = applyOperation(diagramOf(1), op({ kind: 'shape.move', shapeId: 's1', x: -5, y: 7 }))
    expect(state.shapes.get('s1')).toMatchObject({ x: -5, y: 7, width: 90, height: 30 })
  })

  it('shape.resize sets the size and keeps the position', () => {
    const { state } = applyOperation(diagramOf(1), op({ kind: 'shape.resize', shapeId: 's1', width: 120, height: 60 }))
    expect(state.shapes.get('s1')).toMatchObject({ x: 10, y: 5, width: 120, height: 60 })
  })

  it('shape.delete leaves a tombstone and the entity', () => {
    const { state } = applyOperation(diagramOf(1), op({ kind: 'shape.delete', shapeId: 's1' }))
    expect(state.shapes.get('s1')?.deleted).toBe(true)
    expect(visibleShapes(state)).toHaveLength(0)
    expect(state.names.get(1)).toBe('Entity 1')
  })

  it('entity.rename sets the name of the entity', () => {
    const { state } = applyOperation(diagramOf(1), op({ kind: 'entity.rename', entityId: 1, name: 'ERP' }))
    expect(state.names.get(1)).toBe('ERP')
  })

  it('a later operation on the same attribute wins', () => {
    const state = diagramOf(1)
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 1, y: 1 }, 'a', 1))
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 2, y: 3 }, 'b', 1))
    expect(state.shapes.get('s1')).toMatchObject({ x: 2, y: 3 })
  })

  it('operations on different attributes are all kept', () => {
    const state = diagramOf(1)
    applyInPlace(state, op({ kind: 'entity.rename', entityId: 1, name: 'ERP' }, 'a', 1))
    applyInPlace(state, op({ kind: 'shape.move', shapeId: 's1', x: 50, y: 60 }, 'b', 1))
    applyInPlace(state, op({ kind: 'shape.resize', shapeId: 's1', width: 100, height: 50 }, 'c', 1))
    expect(state.names.get(1)).toBe('ERP')
    expect(state.shapes.get('s1')).toMatchObject({ x: 50, y: 60, width: 100, height: 50 })
  })

  it('a rename of the entity of a deleted shape is applied', () => {
    const state = diagramOf(1)
    applyInPlace(state, op({ kind: 'shape.delete', shapeId: 's1' }))
    expect(applyInPlace(state, op({ kind: 'entity.rename', entityId: 1, name: 'Retired' }))).toBeUndefined()
    expect(state.names.get(1)).toBe('Retired')
  })
})

describe('dropped operations change nothing', () => {
  const deleted = (): ReturnType<typeof diagramOf> => {
    const state = diagramOf(2, 1)
    applyInPlace(state, op({ kind: 'shape.delete', shapeId: 's1' }))
    return state
  }

  it.each<[string, Operation, 'deleted' | 'duplicate' | 'unknown']>([
    ['move of a deleted shape', op({ kind: 'shape.move', shapeId: 's1', x: 1, y: 1 }), 'deleted'],
    ['resize of a deleted shape', op({ kind: 'shape.resize', shapeId: 's1', width: 5, height: 5 }), 'deleted'],
    ['delete of a deleted shape', op({ kind: 'shape.delete', shapeId: 's1' }), 'deleted'],
    ['add with the ID of a deleted shape', op({ kind: 'shape.add', shapeId: 's1', entityId: 3, x: 0, y: 0, width: 10, height: 10 }), 'duplicate'],
    ['add with the ID of a live shape', op({ kind: 'shape.add', shapeId: 's2', entityId: 3, x: 0, y: 0, width: 10, height: 10 }), 'duplicate'],
    ['move of an unknown shape', op({ kind: 'shape.move', shapeId: 'zzz', x: 1, y: 1 }), 'unknown'],
    ['resize of an unknown shape', op({ kind: 'shape.resize', shapeId: 'zzz', width: 5, height: 5 }), 'unknown'],
    ['delete of an unknown shape', op({ kind: 'shape.delete', shapeId: 'zzz' }), 'unknown'],
    ['add for an unknown entity', op({ kind: 'shape.add', shapeId: 'n1', entityId: 999, x: 0, y: 0, width: 10, height: 10 }), 'unknown'],
    ['rename of an entity no shape shows', op({ kind: 'entity.rename', entityId: 3, name: 'X' }), 'unknown'],
    ['rename of an unknown entity', op({ kind: 'entity.rename', entityId: 999, name: 'X' }), 'unknown'],
  ])('%s is dropped as %s', (_title, operation, reason) => {
    const before = deleted()
    const result = applyOperation(before, operation)
    expect(result.dropped).toBe(reason)
    expect(result.state).toBe(before)
    expect(sameState(result.state, deleted())).toBe(true)
  })
})

describe('limits', () => {
  const move = (x: number, y = 0): Operation => op({ kind: 'shape.move', shapeId: 's1', x, y })
  const resize = (width: number, height = 30): Operation => op({ kind: 'shape.resize', shapeId: 's1', width, height })
  const add = (x: number, y: number, width: number, height: number): Operation => op({ kind: 'shape.add', shapeId: 'n1', entityId: 2, x, y, width, height })
  const rename = (name: string): Operation => op({ kind: 'entity.rename', entityId: 1, name })

  it.each<[string, Operation, boolean]>([
    ['x = -100000', move(-100000), true],
    ['x = 100000', move(100000), true],
    ['x = -100000.01', move(-100000.01), false],
    ['x = 100000.01', move(100000.01), false],
    ['y = -100000', move(0, -100000), true],
    ['y = 100000', move(0, 100000), true],
    ['y = -100000.01', move(0, -100000.01), false],
    ['y = 100000.01', move(0, 100000.01), false],
    ['x = 12.34', move(12.34), true],
    ['x = 12.345', move(12.345), false],
    ['y = 12.345', move(0, 12.345), false],
    ['x = NaN', move(Number.NaN), false],
    ['add at x = 100000', add(100000, 0, 10, 10), true],
    ['add at y = 100000.01', add(0, 100000.01, 10, 10), false],
    ['add with width 10000', add(0, 0, 10000, 10), true],
    ['add with height 10000.01', add(0, 0, 10, 10000.01), false],
  ])('position and add: %s accepted = %s', (_title, operation, accepted) => {
    const before = diagramOf(2)
    const result = applyOperation(before, operation)
    expect(result.dropped).toBe(accepted ? undefined : 'invalid')
    if (!accepted) expect(result.state).toBe(before)
  })

  it.each<[string, Operation, boolean]>([
    ['width 1', resize(1), true],
    ['width 10000', resize(10000), true],
    ['width 0.99', resize(0.99), false],
    ['width 10000.01', resize(10000.01), false],
    ['height 1', resize(90, 1), true],
    ['height 10000', resize(90, 10000), true],
    ['height 0.99', resize(90, 0.99), false],
    ['height 10000.01', resize(90, 10000.01), false],
    ['width 12.34', resize(12.34), true],
    ['width 12.345', resize(12.345), false],
  ])('size: %s accepted = %s', (_title, operation, accepted) => {
    const result = applyOperation(diagramOf(1), operation)
    expect(result.dropped).toBe(accepted ? undefined : 'invalid')
  })

  it.each<[string, string, boolean]>([
    ['1 character', 'a', true],
    ['255 characters', 'a'.repeat(255), true],
    ['256 characters', 'a'.repeat(256), false],
    ['empty', '', false],
    ['only blanks', '   ', false],
  ])('name: %s accepted = %s', (_title, name, accepted) => {
    const before = diagramOf(1)
    const result = applyOperation(before, rename(name))
    expect(result.dropped).toBe(accepted ? undefined : 'invalid')
    expect(result.state.names.get(1)).toBe(accepted ? name : 'Entity 1')
  })
})
