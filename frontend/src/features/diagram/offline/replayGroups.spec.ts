import { describe, expect, it } from 'vitest'
import type { WireOperation } from '../collab/session'
import { groupOperations, MAX_REPLAY_BYTES, packGroups, paceDelay, replayFrameBytes, type ElementLookup } from './replayGroups'

// spec diagram/collaboration-editing "Replay" (US-164, design D4 of us-164-offline-diagram-editing): grouping per element and packing

const op = (value: Record<string, unknown>) => value as unknown as WireOperation
const LOOKUP: ElementLookup = {
  entityOfShape: (id) => ({ 's-erp-1': '12', 's-erp-2': '12', 's-crm': '14' })[id],
  connectionOfEdge: (id) => ({ 'x-1': '40' })[id],
}
const lookup: ElementLookup = { entityOfShape: (id) => LOOKUP.entityOfShape(id), connectionOfEdge: (id) => LOOKUP.connectionOfEdge(id) }
const group = (ops: Record<string, unknown>[]) => groupOperations(ops.map(op), lookup).map((g) => g.map((o) => (o as unknown as { kind: string; target: string }).target))

describe('groupOperations', () => {
  it('groups an entity with its shapes, and a connection with its edges', () => {
    const groups = group([
      { kind: 'shape.set', target: 's-erp-1', x: 1 },
      { kind: 'entity.set', target: '12', attribute: 'name', value: 'ERP Core' },
      { kind: 'shape.set', target: 's-erp-2', x: 2 },
      { kind: 'shape.set', target: 's-crm', x: 3 },
      { kind: 'edge.set', target: 'x-1', points: [] },
      { kind: 'entity.set', target: '40', attribute: 'name', value: 'Link' },
    ])
    expect(groups).toEqual([['s-erp-1', '12', 's-erp-2'], ['s-crm'], ['x-1', '40']])
  })

  it('puts a line in a group of its own', () => {
    expect(group([{ kind: 'line.add', target: 'l-1', parentShapeId: 's-crm', childShapeId: 's-erp-1' }, { kind: 'shape.set', target: 's-crm', x: 1 }])).toEqual([['l-1'], ['s-crm']])
  })

  it('keeps a new entity and its shapes in one group', () => {
    const groups = group([
      { kind: 'entity.create', target: 'k1', newEntityKey: 'k1', name: 'Billing' },
      { kind: 'shape.add', target: 'n-1', newEntityKey: 'k1' },
      { kind: 'shape.set', target: 's-crm', x: 1 },
    ])
    expect(groups).toEqual([['k1', 'n-1'], ['s-crm']])
  })

  it('merges a new connection between two new entities with both, and an existing shape moved into a new container', () => {
    expect(
      group([
        { kind: 'entity.create', target: 'k1', newEntityKey: 'k1' },
        { kind: 'entity.create', target: 'k2', newEntityKey: 'k2' },
        { kind: 'shape.add', target: 'n-1', newEntityKey: 'k1' },
        { kind: 'shape.add', target: 'n-2', newEntityKey: 'k2' },
        { kind: 'connection.create', target: 'c1', newConnectionKey: 'c1', sourceShapeId: 'n-1', targetNewEntityKey: 'k2' },
        { kind: 'edge.add', target: 'x-9', newConnectionKey: 'c1', sourceShapeId: 'n-1', targetShapeId: 'n-2' },
      ]),
    ).toEqual([['k1', 'k2', 'n-1', 'n-2', 'c1', 'x-9']])
    expect(
      group([
        { kind: 'entity.create', target: 'k1', newEntityKey: 'k1' },
        { kind: 'shape.add', target: 'n-1', newEntityKey: 'k1' },
        { kind: 'shape.set', target: 's-crm', parentShapeId: 'n-1' },
        { kind: 'shape.set', target: 's-erp-1', x: 5 },
      ]),
    ).toEqual([['k1', 'n-1', 's-crm'], ['s-erp-1']])
  })

  it('keeps a line to a new shape with the new entity', () => {
    expect(
      group([
        { kind: 'entity.create', target: 'k1', newEntityKey: 'k1' },
        { kind: 'shape.add', target: 'n-1', newEntityKey: 'k1' },
        { kind: 'line.add', target: 'l-1', parentShapeId: 'n-1', childShapeId: 's-crm' },
      ]),
    ).toEqual([['k1', 'n-1', 'l-1']])
  })

  it('keeps the deletion from the repository in the group of the entity', () => {
    expect(group([{ kind: 'shape.set', target: 's-erp-1', x: 1 }, { kind: 'entity.delete', target: '12', expectedVersion: 3 }])).toEqual([['s-erp-1', '12']])
  })
})

describe('packGroups', () => {
  const sized = (count: number, text = 'x') => Array.from({ length: count }, (_, index) => op({ kind: 'shape.set', target: `s${index}`, x: 1, note: text }))

  it('sends 1,200 operations as three messages', () => {
    const groups = Array.from({ length: 1200 }, (_, index) => [op({ kind: 'shape.set', target: `s${index}`, x: 1 })])
    const { messages, limited } = packGroups(5, groups)
    expect(messages.map((message) => message.reduce((sum, g) => sum + g.length, 0))).toEqual([500, 500, 200])
    expect(limited).toEqual([])
  })

  it.each([
    [500, 1, true],
    [501, 1, false],
  ])('a group of %i operations is %s', (count, _label, fits) => {
    const { messages, limited } = packGroups(0, [sized(count)])
    expect(messages.length).toBe(fits ? 1 : 0)
    expect(limited.length).toBe(fits ? 0 : 1)
  })

  it('does not split a group: two groups of 250 and 251 go in two messages', () => {
    const { messages } = packGroups(0, [sized(250), sized(251)])
    expect(messages.map((message) => message.length)).toEqual([1, 1])
  })

  it('sends a message of exactly 262,144 bytes and puts a group that needs one byte more in the list', () => {
    const base = replayFrameBytes(0, [[op({ kind: 'entity.set', target: '1', attribute: 'name', value: '' })]])
    const exact = [op({ kind: 'entity.set', target: '1', attribute: 'name', value: 'a'.repeat(MAX_REPLAY_BYTES - base) })]
    const over = [op({ kind: 'entity.set', target: '1', attribute: 'name', value: 'a'.repeat(MAX_REPLAY_BYTES - base + 1) })]
    expect(replayFrameBytes(0, [exact])).toBe(MAX_REPLAY_BYTES)
    expect(replayFrameBytes(0, [over])).toBe(MAX_REPLAY_BYTES + 1)
    expect(packGroups(0, [exact])).toEqual({ messages: [[exact]], limited: [] })
    expect(packGroups(0, [over])).toEqual({ messages: [], limited: [over] })
  })

  it('starts a new message when the next group would pass the byte limit', () => {
    const base = replayFrameBytes(0, [[op({ kind: 'entity.set', target: '1', attribute: 'name', value: '' })]])
    const big = (text: string) => [op({ kind: 'entity.set', target: '1', attribute: 'name', value: text })]
    const { messages } = packGroups(0, [big('a'.repeat(MAX_REPLAY_BYTES - base - 200)), big('b'.repeat(300))])
    expect(messages).toHaveLength(2)
  })
})

describe('paceDelay', () => {
  it('lets a message go while the budget holds, and waits for the window to pass otherwise', () => {
    expect(paceDelay([], 500, 0)).toBe(0)
    expect(paceDelay([{ at: 0, operations: 500 }], 1, 100)).toBe(950)
    expect(paceDelay([{ at: 0, operations: 499 }], 1, 100)).toBe(0)
    expect(paceDelay([{ at: 0, operations: 500 }], 1, 1_050)).toBe(0)
  })

  it('allows 20 messages in the window and delays the 21st', () => {
    const sent = Array.from({ length: 19 }, (_, index) => ({ at: index, operations: 1 }))
    expect(paceDelay(sent, 1, 50)).toBe(0)
    expect(paceDelay([...sent, { at: 19, operations: 1 }], 1, 50)).toBeGreaterThan(0)
  })
})

describe('groupOperations of notes (US-165)', () => {
  it('groups the operations of one note, and keeps the notes apart', () => {
    expect(group([
      { kind: 'note.add', target: 'n1', text: 'a' },
      { kind: 'note.set', target: 'n2', color: 'blue' },
      { kind: 'note.link', target: 'n1', shapeId: 's-crm' },
      { kind: 'shape.set', target: 's-crm', x: 3 },
    ])).toEqual([['n1', 'n1'], ['n2'], ['s-crm']])
  })

  it('merges a note with the new shape it links to', () => {
    const groups = groupOperations([
      op({ kind: 'shape.add', target: 'new-shape', newEntityKey: 'k1' }),
      op({ kind: 'entity.create', target: 'k1', newEntityKey: 'k1', name: 'Billing' }),
      op({ kind: 'note.add', target: 'n1', text: 'a' }),
      op({ kind: 'note.link', target: 'n1', shapeId: 'new-shape' }),
    ], lookup)
    expect(groups).toHaveLength(1)
    expect(groups[0]).toHaveLength(4)
  })
})